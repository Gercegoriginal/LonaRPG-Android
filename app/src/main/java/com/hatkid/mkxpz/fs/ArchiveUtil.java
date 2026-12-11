package com.hatkid.mkxpz.fs;

import android.content.Context;
import android.net.Uri;

import com.github.junrar.Junrar;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class ArchiveUtil {
    private ArchiveUtil() {}

    public static void extractUri(Context ctx, Uri uri, File destDir) throws Exception {
        File tmp = new File(ctx.getCacheDir(), "lona_arc_" + System.currentTimeMillis() + ".bin");
        try {
            try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                if (in == null) throw new Exception("Не удалось открыть файл");
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            extractFile(tmp, destDir);
        } finally {
            tmp.delete();
        }
    }

    public static void extractFile(File archive, File destDir) throws Exception {
        if (!destDir.exists()) destDir.mkdirs();
        byte[] hdr = new byte[8];
        try (FileInputStream fis = new FileInputStream(archive)) {
            fis.read(hdr);
        }
        // 7z magic: 37 7A BC AF 27 1C
        if (hdr[0] == 0x37 && hdr[1] == 0x7A && (hdr[2] & 0xFF) == 0xBC && (hdr[3] & 0xFF) == 0xAF) {
            extract7z(archive, destDir);
            return;
        }
        // RAR magic: 52 61 72 21 ("Rar!")
        if (hdr[0] == 0x52 && hdr[1] == 0x61 && hdr[2] == 0x72 && hdr[3] == 0x21) {
            Junrar.extract(archive, destDir);
            return;
        }
        // Default: ZIP
        extractZip(archive, destDir);
    }

    private static void extractZip(File archive, File destDir) throws Exception {
        String baseCanon = destDir.getCanonicalPath() + File.separator;
        byte[] buf = new byte[16384];
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                File out = new File(destDir, e.getName());
                if (!out.getCanonicalPath().startsWith(baseCanon)) continue;
                if (e.isDirectory()) {
                    out.mkdirs();
                } else {
                    File p = out.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                }
                zis.closeEntry();
            }
        }
    }

    private static void extract7z(File archive, File destDir) throws Exception {
        String baseCanon = destDir.getCanonicalPath() + File.separator;
        byte[] buf = new byte[16384];
        try (SevenZFile sz = new SevenZFile(archive)) {
            SevenZArchiveEntry e;
            while ((e = sz.getNextEntry()) != null) {
                File out = new File(destDir, e.getName());
                if (!out.getCanonicalPath().startsWith(baseCanon)) continue;
                if (e.isDirectory()) {
                    out.mkdirs();
                } else {
                    File p = out.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        int n;
                        while ((n = sz.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                }
            }
        }
    }
}
