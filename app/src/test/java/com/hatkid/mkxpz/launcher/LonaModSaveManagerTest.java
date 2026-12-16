package com.hatkid.mkxpz.launcher;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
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
}
