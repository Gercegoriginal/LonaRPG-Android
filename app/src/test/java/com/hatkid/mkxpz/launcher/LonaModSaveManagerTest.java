package com.hatkid.mkxpz.launcher;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class LonaModSaveManagerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private File archive(String name, String content) throws Exception {
        File file = temp.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            if (name != null) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(content.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return file;
    }

    @Test public void flatModUpdatesInPlaceWithoutTemporaryNames() throws Exception {
        File mods = temp.newFolder("game", "ModScripts", "_Mods");
        for (String version : new String[]{"one", "two"}) {
            File file = archive("main.rb", version);
            LonaModSaveManager.ModInstallResult result =
                    LonaModSaveManager.installModFile(file, "Тест.zip", mods);
            assertEquals("Тест", result.installed.get(0));
        }
        assertEquals(1, mods.list().length);
        assertEquals("two", Files.readString(mods.toPath().resolve("Тест/main.rb")));
        assertTrue(LonaModSaveManager.readLoadOrders(new File(temp.getRoot(), "game")).containsKey("Тест"));
    }

    @Test public void explicitModIdTakesPriority() throws Exception {
        File mods = temp.newFolder("game", "ModScripts", "_Mods");
        File file = archive("_ModInfo.json", "{\"id\":\"stable\",\"name\":\"My mod\"}");
        LonaModSaveManager.installModFile(file, "mod-v2.zip", mods);
        assertTrue(new File(mods, "stable/_ModInfo.json").isFile());
    }

    @Test public void emptyArchiveDoesNotCreateAMod() throws Exception {
        File mods = temp.newFolder("game", "ModScripts", "_Mods");
        File empty = archive(null, "");
        assertThrows(IOException.class, () -> LonaModSaveManager.installModFile(empty, "test.zip", mods));
        assertEquals(0, mods.list().length);
    }

    @Test public void failedSaveCopyKeepsPreviousContents() throws Exception {
        File save = temp.newFile("Save01.rvdata2");
        Files.writeString(save.toPath(), "old");
        File missing = new File(temp.getRoot(), "missing");
        assertThrows(IOException.class, () -> LonaModSaveManager.copyFile(missing, save));
        assertEquals("old", Files.readString(save.toPath()));
        assertEquals(1, temp.getRoot().list().length);
    }

    @Test public void emptyImportCannotReplaceSave() throws Exception {
        File saves = temp.newFolder("UserData");
        File slot = new File(saves, "Save01.rvdata2");
        Files.writeString(slot.toPath(), "old");
        File empty = temp.newFile();
        assertThrows(IOException.class, () -> LonaModSaveManager.importSaveFile(empty, saves, slot.getName()));
        assertEquals("old", Files.readString(slot.toPath()));
    }

    @Test public void importUpdatesPreviewRegardlessOfCase() throws Exception {
        File saves = temp.newFolder("UserData");
        File preview = new File(saves, "Save01.png");
        Files.writeString(preview.toPath(), "old");
        File src = temp.newFile();
        Files.writeString(src.toPath(), "new");
        LonaModSaveManager.importSaveFile(src, saves, "save01.PNG");
        assertEquals(1, saves.list().length);
        assertEquals("new", Files.readString(preview.toPath()));
    }

    @Test public void disabledModUpdatesInPlace() throws Exception {
        File mods = temp.newFolder("game", "ModScripts", "_Mods");
        File disabled = temp.newFolder("game", "ModScripts", "_Mods_Disabled", "Example");
        Files.writeString(disabled.toPath().resolve("settings"), "mine");
        LonaModSaveManager.installModFile(archive("example/main.rb", "new"), "mod.zip", mods);
        assertEquals(0, mods.list().length);
        assertEquals("new", Files.readString(disabled.toPath().resolve("main.rb")));
        assertEquals("mine", Files.readString(disabled.toPath().resolve("settings")));
        assertTrue(Files.readString(temp.getRoot().toPath().resolve("game/UserData/GameMods.ini"))
                .contains("Banned = 1"));
    }

    @Test public void conflictingCopiesAreBothLeftAlone() throws Exception {
        File active = temp.newFolder("game", "ModScripts", "_Mods", "Example");
        File disabled = temp.newFolder("game", "ModScripts", "_Mods_Disabled", "example");
        Files.writeString(active.toPath().resolve("main.rb"), "first");
        Files.writeString(disabled.toPath().resolve("main.rb"), "second");
        File zip = archive("example/main.rb", "new");
        assertThrows(IOException.class, () ->
                LonaModSaveManager.installModFile(zip, "example.zip", active.getParentFile()));
        assertEquals("first", Files.readString(active.toPath().resolve("main.rb")));
        assertEquals("second", Files.readString(disabled.toPath().resolve("main.rb")));
    }

    @Test public void positiveLoadOrdersComeFirstAndIgnoreCase() throws Exception {
        File dir = temp.newFolder("game", "UserData");
        Files.writeString(dir.toPath().resolve("GameMods.ini"),
                "\uFEFF[Zulu]\nLoadOrder = 2\n[alpha]\nLoadOrder = 0\n");
        File a = new File("alpha"), b = new File("beta"), z = new File("zulu");
        List<File> mods = new ArrayList<>(List.of(b, a, z));
        LonaModSaveManager.sortMods(dir.getParentFile(), mods);
        assertEquals(List.of(z, a, b), mods);
    }

    @Test public void iniUpdatesPreserveUnrelatedKeysAndAvoidDuplicateSections() throws Exception {
        File dir = temp.newFolder("game", "UserData");
        File ini = new File(dir, "GameMods.ini");
        Files.writeString(ini.toPath(), "\uFEFF[Demo]\nBannedNote = keep\nLoadOrderHint = 9\n");
        assertTrue(LonaModSaveManager.saveLoadOrders(dir.getParentFile(), List.of(new File("demo"))));
        assertTrue(LonaModSaveManager.setModEnabledInIni(dir.getParentFile(), "DEMO", false));
        assertEquals("[Demo]\nBannedNote = keep\nLoadOrderHint = 9\nLoadOrder = 1\nBanned = 1\n",
                Files.readString(ini.toPath()));
    }

    @Test public void failedIniChangesAreReported() throws Exception {
        File dir = temp.newFolder("game", "UserData", "GameMods.ini");
        File game = dir.getParentFile().getParentFile();
        assertFalse(LonaModSaveManager.setModEnabledInIni(game, "example", false));
        assertFalse(LonaModSaveManager.saveLoadOrders(game, List.of(new File("example"))));
        assertTrue(dir.isDirectory());
    }

    @Test public void mixedCaseUserDataAndLanguageSettingsAreReused() throws Exception {
        File data = temp.newFolder("game", "userdata");
        File game = data.getParentFile();
        File ini = new File(data, "gamelona.INI");
        Files.writeString(ini.toPath(), "\uFEFF[LonaRPG]\nLanguageFont = keep\nlanguage=eng\n[ACH]\na=1\n");
        assertEquals(data, LonaModSaveManager.userData(game));
        assertEquals("ENG", LonaModSaveManager.readLanguage(game));
        LonaModSaveManager.writeLanguage(game, "KOR");
        assertEquals("[LonaRPG]\nLanguageFont = keep\nLanguage = KOR\n[ACH]\na=1\n",
                Files.readString(ini.toPath()));
        assertEquals(1, game.list().length);
        assertEquals(1, data.list().length);
    }

    @Test public void addingLanguagePreservesOtherSections() throws Exception {
        File data = temp.newFolder("game", "UserData");
        File ini = new File(data, "GameLona.ini");
        Files.writeString(ini.toPath(), "[Other]\nLanguage = CHT\n[LonaRPG]\nMusic = 80\n");
        LonaModSaveManager.writeLanguage(data.getParentFile(), "ENG");
        assertEquals("[Other]\nLanguage = CHT\n[LonaRPG]\nLanguage = ENG\nMusic = 80\n",
                Files.readString(ini.toPath()));
        assertEquals("ENG", LonaModSaveManager.readLanguage(data.getParentFile()));
    }

    @Test public void newSettingsRoundTrip() throws Exception {
        File game = temp.newFolder("game");
        LonaModSaveManager.writeLanguage(game, "KOR");
        assertEquals("KOR", LonaModSaveManager.readLanguage(game));
        assertEquals(List.of("[LonaRPG]", "Language = KOR"), LonaModSaveManager.readSettings(game));
    }
}
