package com.hatkid.mkxpz.fs;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class FileOpsTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final FileOps ops = new FileOps(null);

    private LocalEntry entry(String path) {
        return new LocalEntry(new File(temp.getRoot(), path), temp.getRoot());
    }

    private void write(String path, String value) throws IOException {
        File file = entry(path).file;
        file.getParentFile().mkdirs();
        Files.writeString(file.toPath(), value);
    }

    private String read(String path) throws IOException {
        return Files.readString(entry(path).file.toPath());
    }

    @Test public void skippedMoveKeepsBothFiles() throws Exception {
        write("from/a.txt", "original");
        write("to/a.txt", "other");
        ops.move(entry("from/a.txt"), entry("to"), FileOps.Conflict.SKIP);
        assertEquals("original", read("from/a.txt"));
        assertEquals("other", read("to/a.txt"));
    }

    @Test public void mergeMovesOnlyNonConflictingFiles() throws Exception {
        write("from/a/sub/1.txt", "keep");
        write("to/a/sub/1.txt", "existing");
        write("from/a/sub/2.txt", "move");
        write("from/a/b/3.txt", "move too");
        temp.newFolder("to", "a", "b");
        ops.move(entry("from/a"), entry("to"), FileOps.Conflict.SKIP);
        assertEquals("keep", read("from/a/sub/1.txt"));
        assertEquals("existing", read("to/a/sub/1.txt"));
        assertEquals("move", read("to/a/sub/2.txt"));
        assertEquals("move too", read("to/a/b/3.txt"));
        assertFalse(entry("from/a/sub/2.txt").exists());
        assertFalse(entry("from/a/b").exists());
    }

    @Test public void replacingSelfIsHarmless() throws Exception {
        write("from/a.txt", "original");
        ops.copy(entry("from/a.txt"), entry("from"), "a.txt", FileOps.Conflict.REPLACE);
        assertEquals("original", read("from/a.txt"));
    }

    @Test public void keepBothStillCreatesSibling() throws Exception {
        write("from/a.txt", "original");
        ops.copy(entry("from/a.txt"), entry("from"), "a.txt", FileOps.Conflict.KEEP_BOTH);
        assertEquals("original", read("from/a (1).txt"));
    }

    @Test public void failedReadPreservesExistingDestination() throws Exception {
        write("to/a.txt", "existing");
        assertThrows(IOException.class, () ->
                ops.copy(entry("missing.txt"), entry("to"), "a.txt", FileOps.Conflict.REPLACE));
        assertEquals("existing", read("to/a.txt"));
    }

    @Test public void cancelledOverwriteKeepsBothFiles() throws Exception {
        write("from/a.txt", "incoming");
        write("to/a.txt", "old");
        FileOps[] job = new FileOps[1];
        job[0] = new FileOps((name, done, bytes, count, files) -> job[0].cancel());
        assertThrows(FileOps.CancelledException.class, () ->
                job[0].move(entry("from/a.txt"), entry("to"), FileOps.Conflict.REPLACE));
        assertEquals("incoming", read("from/a.txt"));
        assertEquals("old", read("to/a.txt"));
        assertEquals(1, entry("to").list().size());
    }

    @Test public void successfulReplacementMovesContents() throws Exception {
        write("from/a.txt", "incoming");
        write("to/a.txt", "old");
        ops.move(entry("from/a.txt"), entry("to"), FileOps.Conflict.REPLACE);
        assertEquals("incoming", read("to/a.txt"));
        assertFalse(entry("from/a.txt").exists());
    }
}
