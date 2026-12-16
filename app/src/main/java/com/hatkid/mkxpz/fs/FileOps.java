package com.hatkid.mkxpz.fs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/** Recursive copy / move / delete across {@link FsEntry} backends. */
public class FileOps
{
    public interface Progress
    {
        /** Called from the worker thread. */
        void onProgress(String currentName, long bytesDone, long bytesTotal, int filesDone, int filesTotal);
    }

    public enum Conflict { REPLACE, SKIP, KEEP_BOTH }

    public static class CancelledException extends IOException
    {
        public CancelledException() { super("Cancelled"); }
    }

    private final Progress progress;
    private volatile boolean cancelled;

    private long bytesTotal, bytesDone;
    private int filesTotal, filesDone;
    private String current = "";
    private long lastReport;

    public FileOps(Progress progress)
    {
        this.progress = progress;
    }

    public void cancel()
    {
        cancelled = true;
    }

    public boolean isCancelled()
    {
        return cancelled;
    }

    private void check() throws CancelledException
    {
        if (cancelled)
            throw new CancelledException();
    }

    /** Counts files and bytes so progress can be shown in percent. */
    public void measure(List<FsEntry> sources) throws IOException
    {
        for (FsEntry e : sources)
            measure(e);
        report(true);
    }

    private void measure(FsEntry e) throws IOException
    {
        check();
        if (e.isDirectory()) {
            for (FsEntry c : e.list())
                measure(c);
        } else {
            filesTotal++;
            bytesTotal += Math.max(0, e.length());
        }
    }

    private void report(boolean force)
    {
        long now = System.currentTimeMillis();
        if (progress != null && (force || now - lastReport > 120)) {
            lastReport = now;
            progress.onProgress(current, bytesDone, bytesTotal, filesDone, filesTotal);
        }
    }

    /** Copies {@code src} (file or folder) into {@code dstDir}. Returns the new entry. */
    public FsEntry copy(FsEntry src, FsEntry dstDir, String name, Conflict conflict) throws IOException
    {
        return transfer(src, dstDir, name, conflict, false);
    }

    private FsEntry transfer(FsEntry src, FsEntry dstDir, String name, Conflict conflict, boolean move)
            throws IOException
    {
        check();
        if (dstDir.isInside(src) || dstDir.equals(src))
            throw new IOException("Cannot copy a folder into itself: " + src.getName());

        FsEntry existing = dstDir.child(name);
        if (existing != null && src.equals(existing) && conflict != Conflict.KEEP_BOTH) {
            skip(src);
            return src;
        }
        if (existing == null && move) {
            FsEntry moved = src.moveTo(dstDir, name);
            if (moved != null) {
                skip(moved);
                report(true);
                return moved;
            }
        }
        if (existing != null && conflict == Conflict.KEEP_BOTH) {
            name = uniqueName(dstDir, name, src.isDirectory());
            existing = null;
        }
        boolean merge = existing != null && src.isDirectory() && existing.isDirectory();
        if (existing != null && !merge && conflict == Conflict.SKIP) {
            skip(src);
            return existing;
        }

        FsEntry dst;
        if (src.isDirectory()) {
            if (existing != null && !merge && !existing.delete())
                throw new IOException("Cannot replace " + name);
            dst = merge ? existing : dstDir.mkdir(name);
            // Only a merge with SKIP can leave individual items behind. Otherwise
            // finish the entire copy before removing anything from the source.
            boolean partialMove = move && merge && conflict == Conflict.SKIP;
            for (FsEntry child : src.list())
                transfer(child, dst, child.getName(), conflict, partialMove);
            if (partialMove && !src.list().isEmpty())
                return dst;
        } else {
            dst = copyFile(src, dstDir, name, existing);
        }
        if (move) {
            check();
            if (!src.delete())
                throw new IOException("Copied, but could not delete the original: " + src.getName());
        }
        return dst;
    }

    private FsEntry copyFile(FsEntry src, FsEntry dstDir, String name, FsEntry existing)
            throws IOException
    {
        current = src.getName();
        // On local storage rename the completed file over the old one in a single step.
        boolean stage = dstDir instanceof LocalEntry && existing instanceof LocalEntry && !existing.isDirectory();
        FsEntry dst = null;
        try {
            try (InputStream in = src.openInput()) {
                if (stage) {
                    LocalEntry dir = (LocalEntry) dstDir;
                    dst = new LocalEntry(File.createTempFile(".copy-", ".tmp", dir.file), dir.getRoot());
                } else {
                    if (existing != null && !existing.delete())
                        throw new IOException("Cannot replace " + name);
                    dst = dstDir.createFile(name, src.mimeType());
                }
                try (OutputStream out = dst.openOutput()) {
                    byte[] buf = new byte[256 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        check();
                        out.write(buf, 0, r);
                        bytesDone += r;
                        report(false);
                    }
                    out.flush();
                }
            }
            check();
            if (stage) {
                if (!((LocalEntry) dst).file.renameTo(((LocalEntry) existing).file))
                    throw new IOException("Cannot replace " + name);
                dst = existing;
            }
        } catch (IOException e) {
            if (dst != null) dst.delete();
            throw e;
        }
        if (dst instanceof LocalEntry && src.lastModified() > 0)
            //noinspection ResultOfMethodCallIgnored
            ((LocalEntry) dst).file.setLastModified(src.lastModified());
        filesDone++;
        report(false);
        return dst;
    }

    private void skip(FsEntry src) throws IOException
    {
        if (src.isDirectory()) {
            for (FsEntry c : src.list())
                skip(c);
        } else {
            filesDone++;
            bytesDone += Math.max(0, src.length());
        }
    }

    /** Moves {@code src} into {@code dstDir}: fast rename when possible, else copy + delete. */
    public FsEntry move(FsEntry src, FsEntry dstDir, Conflict conflict) throws IOException
    {
        check();
        if (dstDir.isInside(src) || dstDir.equals(src))
            throw new IOException("Cannot move a folder into itself: " + src.getName());

        FsEntry parent = src.parent();
        if (parent != null && parent.equals(dstDir))
            return src; // already there

        return transfer(src, dstDir, src.getName(), conflict, true);
    }

    public void delete(FsEntry e) throws IOException
    {
        check();
        current = e.getName();
        if (!e.delete() && e.exists())
            throw new IOException("Cannot delete " + e.getName());
        filesDone++;
        report(false);
    }

    public static String uniqueName(FsEntry dir, String name, boolean isDir) throws IOException
    {
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (!isDir && dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 1; i < 100000; i++) {
            String candidate = base + " (" + i + ")" + ext;
            if (dir.child(candidate) == null)
                return candidate;
        }
        return base + " (" + System.currentTimeMillis() + ")" + ext;
    }
}
