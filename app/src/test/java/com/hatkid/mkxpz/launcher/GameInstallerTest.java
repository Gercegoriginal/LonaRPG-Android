package com.hatkid.mkxpz.launcher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class GameInstallerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private Path game;
    private GameInstaller installer;

    @Before public void setup() throws Exception {
        game = temp.newFolder("games", "LonaRPG").toPath();
        installer = new GameInstaller(game.toFile());
        write("Data/Scripts.rvdata2", "old");
        write("Graphics/obsolete.png", "old");
        write("UserData/Save01.rvdata2", "my save");
        write("UserData/Save01.png", "my preview");
        write("ModScripts/_Mods/x/main.rb", "active");
        write("ModScripts/_Mods_Disabled/y/main.rb", "disabled");
    }

    private void write(String name, String data) throws Exception {
        Files.createDirectories(game.resolve(name).getParent());
        Files.writeString(game.resolve(name), data);
    }

    private byte[] zip(String... names) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(new byte[]{1, 2, 3});
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private void install(byte[] bytes) throws Exception {
        installer.install(new ByteArrayInputStream(bytes), n -> {}, dir -> {});
    }

    private void unchanged() throws IOException {
        assertEquals("old", Files.readString(game.resolve("Data/Scripts.rvdata2")));
        assertEquals("my save", Files.readString(game.resolve("UserData/Save01.rvdata2")));
        assertFalse(temp.getRoot().toPath().resolve(".lona-import").toFile().exists());
    }

    @Test public void rejectsWrongArchiveBeforeDeletingAnything() throws Exception {
        byte[] wrong = zip("Game.ini", "README.txt");
        assertThrows(IOException.class, () -> install(wrong));
        unchanged();
    }

    @Test public void truncatedZipKeepsOldGame() throws Exception {
        byte[] bytes = zip("Data/Scripts.rvdata2", "Game.ini");
        assertThrows(IOException.class, () -> install(Arrays.copyOf(bytes, bytes.length - 22)));
        unchanged();
    }

    @Test public void preparationFailureLeavesOldGame() throws Exception {
        byte[] bytes = zip("Data/Scripts.rvdata2");
        assertThrows(IOException.class, () -> installer.install(new ByteArrayInputStream(bytes),
                n -> {}, dir -> { throw new IOException("out of space"); }));
        unchanged();
    }

    @Test public void updateKeepsSavesAndBothModFolders() throws Exception {
        install(zip("outer/game/Game.ini", "outer/game/Data/Scripts.rvdata2", "outer/game/UserData/Save01.rvdata2",
                "outer/game/ModScripts/_Mods/x/main.rb", "outer/game/ModScripts/_Mods_Disabled/y/main.rb",
                "outer/game/Graphics/new.png", "outer/game/Custom/icons/new.png"));
        assertArrayEquals(new byte[]{1,2,3}, Files.readAllBytes(game.resolve("Data/Scripts.rvdata2")));
        assertFalse(Files.exists(game.resolve("Graphics/obsolete.png")));
        assertTrue(Files.exists(game.resolve("Graphics/new.png")));
        assertTrue(Files.exists(game.resolve("Custom/icons/new.png")));
        assertEquals("my save", Files.readString(game.resolve("UserData/Save01.rvdata2")));
        assertEquals("my preview", Files.readString(game.resolve("UserData/Save01.png")));
        assertEquals("active", Files.readString(game.resolve("ModScripts/_Mods/x/main.rb")));
        assertEquals("disabled", Files.readString(game.resolve("ModScripts/_Mods_Disabled/y/main.rb")));
    }

    @Test public void interruptedSwitchIsRecoverable() throws Exception {
        Path backup = temp.newFolder(".lona-import").toPath().resolve("previous");
        Files.move(game, backup);
        assertTrue(installer.recover());
        assertEquals("my save", Files.readString(game.resolve("UserData/Save01.rvdata2")));
    }

    @Test public void firstInstallWorksWithNoOldFolder() throws Exception {
        Files.move(game, game.resolveSibling("elsewhere"));
        install(zip("Game.ini", "Game.rgss3a"));
        assertTrue(Files.isRegularFile(game.resolve("Game.rgss3a")));
    }

    @Test public void bundledModRespectsPreviouslyDisabledState() throws Exception {
        install(zip("Data/Scripts.rvdata2", "ModScripts/_Mods/Y/new.rb"));
        assertFalse(Files.exists(game.resolve("ModScripts/_Mods/Y")));
        assertTrue(Files.exists(game.resolve("ModScripts/_Mods_Disabled/y/new.rb")));
        assertEquals("disabled", Files.readString(game.resolve("ModScripts/_Mods_Disabled/y/main.rb")));
    }

    @Test public void compressionTimeoutCannotPublishUnfinishedFiles() throws Exception {
        byte[] bytes = zip("Data/Scripts.rvdata2");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        CountDownLatch blocked = new CountDownLatch(1);
        try {
            pool.submit(() -> { blocked.await(); return null; });
            assertThrows(IOException.class, () -> installer.install(new ByteArrayInputStream(bytes), n -> {},
                    dir -> GameInstaller.finishCompression(pool, 1, TimeUnit.MILLISECONDS)));
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            unchanged();
        } finally {
            blocked.countDown();
            pool.shutdownNow();
        }
    }
}
