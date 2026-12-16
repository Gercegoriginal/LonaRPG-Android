package com.hatkid.mkxpz.launcher;

import com.hatkid.mkxpz.fs.LocalEntry;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Prepare a complete replacement on the same filesystem before switching games. */
final class GameInstaller {
    interface Progress { void extracted(int count); }
    interface Prepare { void apply(File dir) throws Exception; }

    private final File game;
    private final File work;
    private final File previous;
    private final File staged;
    private final File archive;
    private static final Object SWITCH = new Object();

    GameInstaller(File game) {
        this.game = game;
        // Outside games/ so the library cannot launch an incomplete installation.
        work = new File(game.getParentFile().getParentFile(), ".lona-import");
        previous = new File(work, "previous");
        staged = new File(work, "staged");
        archive = new File(work, "game.zip");
    }

    /** If the process died between the two renames, restore the previous game. */
    boolean recover() {
        synchronized (SWITCH) {
            return game.exists() || !previous.exists() || previous.renameTo(game);
        }
    }

    void install(InputStream input, Progress progress, Prepare prepare) throws Exception {
        synchronized (GameInstaller.class) {
            if (input == null || !recover()) throw new IOException("Cannot open game or restore backup");
            if (!LocalEntry.deleteRecursive(previous) || !LocalEntry.deleteRecursive(staged)
                    || !staged.mkdirs()) throw new IOException("Cannot prepare import folder");
            try {
                byte[] buffer = new byte[65536];
                // ZipFile checks the central directory even when the stream ends on an entry boundary.
                try (FileOutputStream out = new FileOutputStream(archive)) {
                    transfer(input, out, buffer, null);
                }
                try (ZipFile zip = new ZipFile(archive)) {
                    extract(zip, buffer, progress);
                } finally {
                    archive.delete();
                }
                if (!nonEmpty("Data/Scripts.rvdata2") && !(nonEmpty("Game.ini") && nonEmpty("Game.rgss3a")))
                    throw new IOException("Missing Data/Scripts.rvdata2 or Game.ini + Game.rgss3a");
                prepare.apply(staged);
                if (game.exists()) preserveFiles(buffer);
                synchronized (SWITCH) {
                    if (game.exists() && !game.renameTo(previous))
                        throw new IOException("Cannot back up current game");
                    if (!staged.renameTo(game)) {
                        if (!recover()) throw new IOException("Restore game from " + previous);
                        throw new IOException("Cannot install new game");
                    }
                }
                LocalEntry.deleteRecursive(previous);
            } finally {
                archive.delete();
                LocalEntry.deleteRecursive(staged);
                work.delete(); // never recursively remove an unrecovered backup
            }
        }
    }

    static void finishCompression(ExecutorService pool, long timeout, TimeUnit unit) throws IOException {
        pool.shutdown();
        try {
            if (pool.awaitTermination(timeout, unit)) return;
            pool.shutdownNow();
            throw new IOException("Compression timed out. Retry without compression.");
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
            throw new IOException("Compression interrupted", e);
        }
    }

    private boolean nonEmpty(String name) {
        File file = new File(staged, name);
        return file.isFile() && file.length() > 0;
    }

    private static String gameRoot(ZipFile zip) throws IOException {
        String root = null;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName().replace('\\', '/');
            if (name.startsWith("__MACOSX/")) continue;
            for (String marker : new String[]{"Data/Scripts.rvdata2", "Game.rgss3a"}) {
                if (name.equals(marker) || name.endsWith("/" + marker)) {
                    String prefix = name.substring(0, name.length() - marker.length());
                    if (root != null && !root.equals(prefix)) throw new IOException("Multiple games in ZIP");
                    root = prefix;
                }
            }
        }
        if (root == null) throw new IOException("No LonaRPG game files found in ZIP");
        return root;
    }

    private void extract(ZipFile zip, byte[] buffer, Progress progress) throws IOException {
        String prefix = gameRoot(zip);
        String base = staged.getCanonicalPath() + File.separator;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        int count = 0;
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String path = entry.getName().replace('\\', '/');
            if (!path.startsWith(prefix) || path.equals(prefix) || path.startsWith("__MACOSX/")) continue;
            File dst = new File(staged, path.substring(prefix.length()));
            if (!dst.getCanonicalPath().startsWith(base)) throw new IOException("Invalid ZIP entry: " + path);
            if (path.endsWith("/")) {
                ensureDir(dst);
                continue;
            }
            ensureDir(dst.getParentFile());
            CRC32 crc = new CRC32();
            try (InputStream in = zip.getInputStream(entry); FileOutputStream out = new FileOutputStream(dst)) {
                transfer(in, out, buffer, crc);
            }
            if (crc.getValue() != entry.getCrc() || dst.length() != entry.getSize())
                throw new IOException("Corrupt ZIP entry: " + path);
            if (++count % 150 == 0) progress.extracted(count);
        }
    }

    private void preserveFiles(byte[] buffer) throws IOException {
        for (File src : children(game)) {
            String name = src.getName().toLowerCase(Locale.ROOT);
            File dest = new File(staged, src.getName());
            switch (name) {
                case "data": case "graphics": case "audio": case "text": case "fonts": case "system":
                case "game.ini": case "game.rgss3a": case ".lona_asset_ver":
                    break;
                case "modscripts":
                    File scripts = new File(staged, "ModScripts");
                    for (File folder : children(src)) {
                        if (folder.getName().equalsIgnoreCase("_Mods"))
                            preserveMods(folder, scripts, "_Mods", "_Mods_Disabled", buffer);
                        else if (folder.getName().equalsIgnoreCase("_Mods_Disabled"))
                            preserveMods(folder, scripts, "_Mods_Disabled", "_Mods", buffer);
                    }
                    break;
                default:
                    preserve(src, dest, name.equals("userdata") || (name.startsWith("sav")
                            && (name.endsWith(".rvdata2") || name.endsWith(".png"))), buffer);
            }
        }
    }

    private static void preserveMods(File oldDir, File newScripts, String current,
                                     String opposite, byte[] buffer) throws IOException {
        File newDir = new File(newScripts, current);
        File oldOpposite = LonaModSaveManager.resolveCaseInsensitive(oldDir.getParentFile(), opposite);
        File newOpposite = new File(newScripts, opposite);
        for (File old : children(oldDir)) {
            File dst = LonaModSaveManager.resolveCaseInsensitive(newDir, old.getName());
            File other = LonaModSaveManager.resolveCaseInsensitive(newOpposite, old.getName());
            // Only relocate a bundled copy in the staging area. Never discard either user copy.
            if (old.isDirectory() && other.isDirectory()
                    && !LonaModSaveManager.resolveCaseInsensitive(oldOpposite, old.getName()).exists()) {
                ensureDir(newDir);
                if (dst.exists() || !other.renameTo(dst))
                    throw new IOException("Conflicting bundled copies of " + old.getName());
            }
            preserve(old, dst, true, buffer);
        }
    }

    private static void preserve(File src, File dst, boolean overwrite, byte[] buffer) throws IOException {
        if (src.isDirectory()) {
            ensureDir(dst);
            for (File child : children(src))
                preserve(child, new File(dst, child.getName()), overwrite, buffer);
        } else if (overwrite || !dst.exists()) {
            ensureDir(dst.getParentFile());
            try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
                transfer(in, out, buffer, null);
            }
            dst.setLastModified(src.lastModified());
        }
    }

    private static void ensureDir(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
    }

    private static File[] children(File dir) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) throw new IOException("Cannot read " + dir);
        return files;
    }

    private static void transfer(InputStream in, FileOutputStream out, byte[] buffer, CRC32 crc) throws IOException {
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
            if (crc != null) crc.update(buffer, 0, n);
        }
    }
}
