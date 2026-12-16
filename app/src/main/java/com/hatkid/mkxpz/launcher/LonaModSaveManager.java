package com.hatkid.mkxpz.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.github.junrar.Archive;
import com.github.junrar.exception.UnsupportedRarV5Exception;
import com.github.junrar.rarfile.FileHeader;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class LonaModSaveManager {

    public static final class ModMeta {
        public String id = "";
        public String name = "";
        public String version = "";
        public String description = "";
        public String thumbnail = "";
        public final List<String> deps = new ArrayList<>();
    }

    public static final class ModInstallResult {
        public final List<String> installed = new ArrayList<>();
        public final List<String> missingDeps = new ArrayList<>();
    }

    public static final class SaveImportResult {
        public int savesCount = 0;
        public int previewsCount = 0;
        public int errorsCount = 0;
        public String lastError = "";
    }

    private LonaModSaveManager() {}

    public static String getDisplayName(Context ctx, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor c = ctx.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) name = c.getString(0);
            } catch (Exception ignored) {}
        }
        if (name == null || name.trim().isEmpty()) {
            String path = uri.getPath();
            if (path != null) {
                int cut = path.lastIndexOf('/');
                name = (cut >= 0) ? path.substring(cut + 1) : path;
            }
        }
        return (name != null && !name.trim().isEmpty()) ? name.trim() : "archive.zip";
    }

    private static File copyUriToTemp(Context ctx, Uri uri) throws IOException {
        File tmpDir = new File(ctx.getCacheDir(), "lona_tmp");
        if (!tmpDir.exists()) tmpDir.mkdirs();
        File out = File.createTempFile("import-", ".tmp", tmpDir);
        ContentResolver cr = ctx.getContentResolver();
        try (InputStream in = cr.openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(out)) {
            if (in == null) throw new IOException("Не удалось открыть файл");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        } catch (IOException | RuntimeException e) {
            out.delete();
            throw e;
        }
        return out;
    }

    // Never truncate an existing save or mod before the replacement has been fully written.
    static void copyFile(File src, File dst) throws IOException {
        File p = dst.getParentFile();
        if (p != null && !p.exists()) p.mkdirs();
        File tmp = File.createTempFile(".import-", ".tmp", p);
        try {
            try (FileInputStream in = new FileInputStream(src);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            if (!tmp.renameTo(dst)) throw new IOException("Cannot replace " + dst.getName());
        } finally {
            tmp.delete();
        }
    }

    private static File resolveCaseInsensitive(File parent, String name) {
        File exact = new File(parent, name);
        if (exact.exists()) return exact;
        File[] list = parent.listFiles();
        if (list != null) {
            for (File f : list) {
                if (f.getName().equalsIgnoreCase(name)) return f;
            }
        }
        return exact;
    }

    private static void copyDirRecursive(File src, File dst) throws IOException {
        if (src.isDirectory()) {
            if (!dst.exists()) dst.mkdirs();
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) {
                    if ("__MACOSX".equals(c.getName()) || ".DS_Store".equals(c.getName())) continue;
                    copyDirRecursive(c, resolveCaseInsensitive(dst, c.getName()));
                }
            }
        } else {
            copyFile(src, dst);
        }
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }

    private static String detectArchiveType(File f, String fileName) {
        byte[] h = new byte[8];
        int n = 0;
        try (FileInputStream fis = new FileInputStream(f)) { n = fis.read(h); } catch (Exception ignored) {}
        if (n >= 4 && h[0] == 0x50 && h[1] == 0x4B && (h[2] == 0x03 || h[2] == 0x05 || h[2] == 0x07)) return "zip";
        if (n >= 6 && h[0] == 0x37 && h[1] == 0x7A && (h[2] & 0xFF) == 0xBC && (h[3] & 0xFF) == 0xAF && h[4] == 0x27 && h[5] == 0x1C) return "7z";
        if (n >= 6 && h[0] == 0x52 && h[1] == 0x61 && h[2] == 0x72 && h[3] == 0x21 && h[4] == 0x1A && h[5] == 0x07) return "rar";
        String low = fileName.toLowerCase(Locale.ROOT);
        if (low.endsWith(".zip")) return "zip";
        if (low.endsWith(".7z")) return "7z";
        if (low.endsWith(".rar")) return "rar";
        return "";
    }

    public static void extractArchive(File archive, String fileName, File destDir) throws Exception {
        String type = detectArchiveType(archive, fileName);
        if (!destDir.exists()) destDir.mkdirs();
        if ("zip".equals(type)) extractZip(archive, destDir);
        else if ("7z".equals(type)) extract7z(archive, destDir);
        else if ("rar".equals(type)) extractRar(archive, destDir);
        else throw new IOException("Неподдерживаемый формат архива (нужен .zip, .7z или .rar)");
    }

    private static File safeTarget(File destDir, String destCanon, String rawName) throws IOException {
        String name = rawName.replace('\\', '/');
        while (name.startsWith("/")) name = name.substring(1);
        if (name.isEmpty() || name.startsWith("__MACOSX/") || name.endsWith("/.DS_Store")) return null;
        File out = new File(destDir, name);
        if (!out.getCanonicalPath().startsWith(destCanon)) return null;
        return out;
    }

    private static void extractZip(File archive, File destDir) throws Exception {
        String destCanon = destDir.getCanonicalPath() + File.separator;
        byte[] buf = new byte[65536];
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive), 65536))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                File out = safeTarget(destDir, destCanon, e.getName());
                if (out == null) continue;
                if (e.isDirectory()) out.mkdirs();
                else {
                    File p = out.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                }
            }
        }
    }

    private static void extract7z(File archive, File destDir) throws Exception {
        String destCanon = destDir.getCanonicalPath() + File.separator;
        byte[] buf = new byte[65536];
        try (SevenZFile sz = new SevenZFile(archive)) {
            SevenZArchiveEntry e;
            while ((e = sz.getNextEntry()) != null) {
                File out = safeTarget(destDir, destCanon, e.getName());
                if (out == null) continue;
                if (e.isDirectory()) out.mkdirs();
                else {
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

    private static void extractRar(File archive, File destDir) throws Exception {
        String destCanon = destDir.getCanonicalPath() + File.separator;
        try (Archive rar = new Archive(archive)) {
            FileHeader fh;
            while ((fh = rar.nextFileHeader()) != null) {
                String name = fh.getFileName();
                if (name == null) continue;
                File out = safeTarget(destDir, destCanon, name);
                if (out == null) continue;
                if (fh.isDirectory()) out.mkdirs();
                else {
                    File p = out.getParentFile();
                    if (p != null && !p.exists()) p.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        rar.extractFile(fh, fos);
                    }
                }
            }
        } catch (UnsupportedRarV5Exception v5) {
            throw new IOException("RAR5 не поддерживается — перепакуйте архив в .ZIP или .7z");
        }
    }

    public static ModMeta readModMeta(File modDir) {
        return readModMeta(modDir, modDir.getName());
    }

    private static ModMeta readModMeta(File modDir, String fallback) {
        ModMeta m = new ModMeta();
        m.name = fallback;
        m.id = fallback;
        if (new File(modDir, "preview.png").isFile()) m.thumbnail = "preview.png";
        File info = new File(modDir, "_ModInfo.json");
        if (!info.isFile()) return m;

        String raw;
        try (FileInputStream fis = new FileInputStream(info)) {
            byte[] data = new byte[(int) Math.min(info.length(), 256 * 1024)];
            int n = fis.read(data);
            if (n <= 0) return m;
            raw = new String(data, 0, n, "UTF-8");
        } catch (Exception e) { return m; }

        try {
            JSONObject o = new JSONObject(sanitizeJsonStrings(raw));
            String id = o.optString("id", "").trim();
            String name = o.optString("name", "").trim();
            String ver = o.has("version") ? String.valueOf(o.opt("version")).trim() : "";
            String desc = o.optString("description", "").trim();
            if (!id.isEmpty()) m.id = id;
            if (!name.isEmpty()) m.name = name;
            if (!ver.isEmpty() && !"null".equals(ver)) m.version = ver;
            if (!desc.isEmpty()) m.description = desc;
            String thumb = o.optString("thumbnail", "").trim();
            if (!thumb.isEmpty()) m.thumbnail = thumb;

            for (String key : new String[]{"dependencies", "requires", "require", "depend", "before"}) {
                JSONArray arr = o.optJSONArray(key);
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        String dep = arr.optString(i, "").trim();
                        if (!dep.isEmpty() && !"lonarpg".equalsIgnoreCase(dep) && !m.deps.contains(dep)) m.deps.add(dep);
                    }
                }
                JSONObject obj = o.optJSONObject(key);
                if (obj != null) {
                    java.util.Iterator<String> it = obj.keys();
                    while (it.hasNext()) {
                        String dep = it.next().trim();
                        if (!dep.isEmpty() && !"lonarpg".equalsIgnoreCase(dep) && !m.deps.contains(dep)) m.deps.add(dep);
                    }
                }
            }
        } catch (Exception ignored) {
            String id = extractJsonField(raw, "id");
            String name = extractJsonField(raw, "name");
            if (!id.isEmpty()) m.id = id;
            if (!name.isEmpty()) m.name = name;
        }
        return m;
    }

    private static String sanitizeJsonStrings(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        boolean inStr = false, esc = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) { sb.append(c); esc = false; }
                else if (c == '\\') { sb.append(c); esc = true; }
                else if (c == '"') { sb.append(c); inStr = false; }
                else if (c == '\n') sb.append("\\n");
                else if (c == '\r') {}
                else if (c == '\t') sb.append("\\t");
                else sb.append(c);
            } else {
                if (c == '"') inStr = true;
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String extractJsonField(String raw, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]+)\"").matcher(raw);
        return m.find() ? m.group(1).trim() : "";
    }

    private static void findModRoots(File dir, List<File> out, int depth) {
        if (depth > 5 || dir == null || !dir.isDirectory()) return;
        if (new File(dir, "_ModInfo.json").isFile()
                || new File(dir, "info.txt").isFile()
                || new File(dir, "main.rb").isFile()) { out.add(dir); return; }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            if (c.isDirectory() && !"__MACOSX".equals(c.getName()) && !c.getName().startsWith(".")) {
                findModRoots(c, out, depth + 1);
            }
        }
    }

    private static File unwrapSingleDir(File dir) {
        File cur = dir;
        for (int i = 0; i < 4; i++) {
            File[] items = cur.listFiles(f -> !"__MACOSX".equals(f.getName()) && !".DS_Store".equals(f.getName()));
            if (items != null && items.length == 1 && items[0].isDirectory()) cur = items[0];
            else break;
        }
        return cur;
    }

    public static ModInstallResult installModArchive(Context ctx, Uri uri, File modsDir) throws Exception {
        String fileName = getDisplayName(ctx, uri);
        File tmpArchive = copyUriToTemp(ctx, uri);
        try {
            return installModFile(tmpArchive, fileName, modsDir);
        } finally {
            tmpArchive.delete();
        }
    }

    static ModInstallResult installModFile(File tmpArchive, String fileName, File modsDir) throws Exception {
        File tmpExtract = new File(tmpArchive.getParentFile(), tmpArchive.getName() + ".extracted");
        if (!tmpExtract.mkdir()) throw new IOException("Cannot create extraction folder");
        try {
            extractArchive(tmpArchive, fileName, tmpExtract);
            File[] files = tmpExtract.listFiles();
            if (files == null || files.length == 0) throw new IOException("Empty mod archive");
            if (!modsDir.isDirectory() && !modsDir.mkdirs()) throw new IOException("Cannot create mods folder");

            List<File> modRoots = new ArrayList<>();
            findModRoots(tmpExtract, modRoots, 0);

            ModInstallResult res = new ModInstallResult();
            List<File> installedDirs = new ArrayList<>();

            if (!modRoots.isEmpty()) {
                for (File root : modRoots) {
                    boolean flat = root.equals(tmpExtract);
                    ModMeta meta = readModMeta(root, flat ? stripExt(fileName) : root.getName());
                    String folderName = flat ? meta.id : root.getName();
                    folderName = folderName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
                    if (folderName.isEmpty()) folderName = stripExt(fileName);

                    File target = resolveCaseInsensitive(modsDir, folderName);
                    copyDirRecursive(root, target);
                    installedDirs.add(target);
                    setModEnabledInIni(modsDir.getParentFile().getParentFile(), target.getName(), true);
                    res.installed.add(meta.name + (meta.version.isEmpty() ? "" : " v" + meta.version));
                }
            } else {
                File payload = unwrapSingleDir(tmpExtract);
                String folderName = payload.equals(tmpExtract) ? stripExt(fileName) : payload.getName();
                folderName = folderName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
                if (folderName.isEmpty()) folderName = "Mod_" + System.currentTimeMillis();

                File target = resolveCaseInsensitive(modsDir, folderName);
                copyDirRecursive(payload, target);
                installedDirs.add(target);
                setModEnabledInIni(modsDir.getParentFile().getParentFile(), target.getName(), true);
                res.installed.add(folderName);
            }

            Set<String> presentIds = new HashSet<>();
            File[] allMods = modsDir.listFiles();
            if (allMods != null) {
                for (File md : allMods) {
                    if (!md.isDirectory() || md.getName().startsWith(".")) continue;
                    presentIds.add(md.getName().toLowerCase(Locale.ROOT));
                    ModMeta mm = readModMeta(md);
                    if (!mm.id.isEmpty()) presentIds.add(mm.id.toLowerCase(Locale.ROOT));
                    if (!mm.name.isEmpty()) presentIds.add(mm.name.toLowerCase(Locale.ROOT));
                }
            }
            for (File inst : installedDirs) {
                ModMeta mm = readModMeta(inst);
                for (String dep : mm.deps) {
                    if (!presentIds.contains(dep.toLowerCase(Locale.ROOT)) && !res.missingDeps.contains(dep)) {
                        res.missingDeps.add(dep);
                    }
                }
            }
            return res;
        } finally {
            deleteRecursive(tmpExtract);
        }
    }


    public static void setModEnabledInIni(File gameDir, String folderName, boolean enabled) {
        if (gameDir == null || folderName == null || folderName.trim().isEmpty()) return;
        File ud = new File(gameDir, "UserData");
        if (!ud.exists()) ud.mkdirs();
        File ini = new File(ud, "GameMods.ini");
        String section = "[" + folderName + "]";
        List<String> lines = new ArrayList<>();
        if (ini.isFile()) {
            try (java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new FileInputStream(ini), "UTF-8"))) {
                String l;
                while ((l = br.readLine()) != null) lines.add(l);
            } catch (Exception ignored) {}
        }
        List<String> out = new ArrayList<>();
        boolean inTarget = false;
        boolean foundSec = false;
        boolean wroteBanned = false;
        for (String line : lines) {
            String tr = line.trim();
            if (tr.startsWith("[") && tr.endsWith("]")) {
                if (inTarget && !wroteBanned) out.add("Banned = " + (enabled ? "0" : "1"));
                inTarget = tr.equals(section);
                if (inTarget) { foundSec = true; wroteBanned = false; }
                out.add(line);
            } else if (inTarget && tr.toLowerCase(Locale.ROOT).startsWith("banned")) {
                out.add("Banned = " + (enabled ? "0" : "1"));
                wroteBanned = true;
            } else {
                out.add(line);
            }
        }
        if (inTarget && !wroteBanned) out.add("Banned = " + (enabled ? "0" : "1"));
        if (!foundSec) {
            if (!out.isEmpty() && !out.get(out.size() - 1).trim().isEmpty()) out.add("");
            out.add(section);
            out.add("Banned = " + (enabled ? "0" : "1"));
            out.add("LoadOrder = 0");
        }
        try (FileOutputStream fos = new FileOutputStream(ini)) {
            for (String l : out) fos.write((l + "\n").getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }


    public static final class CatalogItem {
        public String id = "";
        public String name = "";
        public String version = "";
        public String author = "";
        public String description = "";
        public String url = "";
        public String fileName = "";
        public final List<String> deps = new ArrayList<>();
    }

    public static java.util.Map<String, Integer> readLoadOrders(File gameDir) {
        java.util.Map<String, Integer> map = new java.util.HashMap<>();
        File ini = new File(new File(gameDir, "UserData"), "GameMods.ini");
        if (!ini.isFile()) return map;
        String curSec = null;
        try (java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(new FileInputStream(ini), "UTF-8"))) {
            String l;
            while ((l = br.readLine()) != null) {
                String tr = l.trim();
                if (tr.startsWith("[") && tr.endsWith("]")) {
                    curSec = tr.substring(1, tr.length() - 1).trim();
                } else if (curSec != null && tr.toLowerCase(Locale.ROOT).startsWith("loadorder")) {
                    int eq = tr.indexOf('=');
                    if (eq > 0) {
                        try { map.put(curSec, Integer.parseInt(tr.substring(eq + 1).trim())); }
                        catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    public static void saveLoadOrders(File gameDir, List<File> orderedMods) {
        if (gameDir == null || orderedMods == null) return;
        File ud = new File(gameDir, "UserData");
        if (!ud.exists()) ud.mkdirs();
        File ini = new File(ud, "GameMods.ini");
        java.util.Map<String, Integer> orderMap = new java.util.HashMap<>();
        for (int i = 0; i < orderedMods.size(); i++) {
            orderMap.put(orderedMods.get(i).getName(), i + 1);
        }
        List<String> lines = new ArrayList<>();
        if (ini.isFile()) {
            try (java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new FileInputStream(ini), "UTF-8"))) {
                String l;
                while ((l = br.readLine()) != null) lines.add(l);
            } catch (Exception ignored) {}
        }
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String curSec = null;
        boolean wroteOrder = false;
        for (String line : lines) {
            String tr = line.trim();
            if (tr.startsWith("[") && tr.endsWith("]")) {
                if (curSec != null && orderMap.containsKey(curSec) && !wroteOrder) {
                    out.add("LoadOrder = " + orderMap.get(curSec));
                }
                curSec = tr.substring(1, tr.length() - 1).trim();
                seen.add(curSec);
                wroteOrder = false;
                out.add(line);
            } else if (curSec != null && orderMap.containsKey(curSec)
                    && tr.toLowerCase(Locale.ROOT).startsWith("loadorder")) {
                out.add("LoadOrder = " + orderMap.get(curSec));
                wroteOrder = true;
            } else {
                out.add(line);
            }
        }
        if (curSec != null && orderMap.containsKey(curSec) && !wroteOrder) {
            out.add("LoadOrder = " + orderMap.get(curSec));
        }
        for (File f : orderedMods) {
            String n = f.getName();
            if (!seen.contains(n)) {
                if (!out.isEmpty() && !out.get(out.size() - 1).trim().isEmpty()) out.add("");
                out.add("[" + n + "]");
                out.add("Banned = 0");
                out.add("LoadOrder = " + orderMap.get(n));
            }
        }
        try (FileOutputStream fos = new FileOutputStream(ini)) {
            for (String l : out) fos.write((l + "\n").getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    public static List<CatalogItem> fetchCatalog(String urlStr) throws Exception {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(urlStr).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty("User-Agent", "LonaRPG-Android");
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            }
        } finally {
            conn.disconnect();
        }
        JSONObject root = new JSONObject(bos.toString("UTF-8"));
        JSONArray arr = root.optJSONArray("mods");
        List<CatalogItem> res = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                CatalogItem it = new CatalogItem();
                it.id = o.optString("id", "").trim();
                it.name = o.optString("name", it.id).trim();
                it.version = o.optString("version", "").trim();
                it.author = o.optString("author", "").trim();
                it.description = o.optString("description", "").trim();
                it.url = o.optString("url", "").trim();
                it.fileName = o.optString("file", it.id + ".zip").trim();
                JSONArray d = o.optJSONArray("deps");
                if (d != null) {
                    for (int j = 0; j < d.length(); j++) {
                        String dep = d.optString(j, "").trim();
                        if (!dep.isEmpty()) it.deps.add(dep);
                    }
                }
                if (!it.url.isEmpty()) res.add(it);
            }
        }
        return res;
    }

    public static ModInstallResult installModFromUrl(Context ctx, String urlStr, String fileName, File modsDir) throws Exception {
        File tmpDir = new File(ctx.getCacheDir(), "lona_dl");
        if (!tmpDir.exists()) tmpDir.mkdirs();
        if (fileName == null || fileName.isEmpty()) fileName = "mod.zip";
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(urlStr).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "LonaRPG-Android");
        File tmp = File.createTempFile("download-", ".tmp", tmpDir);
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("Ошибка загрузки HTTP " + code);
            try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            }
            return installModFile(tmp, fileName, modsDir);
        } finally {
            conn.disconnect();
            tmp.delete();
        }
    }

    private static String stripExt(String name) {
        int dot = name.lastIndexOf('.');
        return (dot > 0) ? name.substring(0, dot) : name;
    }

    private static boolean isSaveRvdata2(File f) {
        String low = f.getName().toLowerCase(Locale.ROOT);
        if (!low.endsWith(".rvdata2")) return false;
        File p = f.getParentFile();
        if (p != null && "data".equalsIgnoreCase(p.getName())) return false;
        if (low.startsWith("save") || low.startsWith("sav")) return true;
        return p != null && "userdata".equalsIgnoreCase(p.getName());
    }

    private static boolean isSavePreviewPng(File f) {
        String low = f.getName().toLowerCase(Locale.ROOT);
        return low.endsWith(".png") && (low.startsWith("save") || low.startsWith("sav"));
    }

    private static void collectSavesRecursive(File dir, File userDataDir, SaveImportResult res) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if ("__MACOSX".equals(f.getName())) continue;
                collectSavesRecursive(f, userDataDir, res);
            } else if (isSaveRvdata2(f)) {
                copyFile(f, new File(userDataDir, f.getName()));
                res.savesCount++;
            } else if (isSavePreviewPng(f)) {
                copyFile(f, new File(userDataDir, f.getName()));
                res.previewsCount++;
            }
        }
    }

    public static SaveImportResult importSaves(Context ctx, List<Uri> uris, File gameDir) {
        SaveImportResult res = new SaveImportResult();
        File userDataDir = new File(gameDir, "UserData");
        if (!userDataDir.exists()) userDataDir.mkdirs();

        for (Uri uri : uris) {
            String name = getDisplayName(ctx, uri);
            String low = name.toLowerCase(Locale.ROOT);
            File tmp = null, extDir = null;
            try {
                tmp = copyUriToTemp(ctx, uri);
                if (low.endsWith(".rvdata2")) {
                    copyFile(tmp, new File(userDataDir, name));
                    res.savesCount++;
                } else if (low.endsWith(".png")) {
                    copyFile(tmp, new File(userDataDir, name));
                    res.previewsCount++;
                } else if (!detectArchiveType(tmp, name).isEmpty()) {
                    extDir = new File(ctx.getCacheDir(), "lona_sav_ext_" + System.currentTimeMillis());
                    extractArchive(tmp, name, extDir);
                    collectSavesRecursive(extDir, userDataDir, res);
                } else {
                    res.errorsCount++;
                    res.lastError = "Неизвестный файл: " + name;
                }
            } catch (Exception e) {
                res.errorsCount++;
                res.lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            } finally {
                if (tmp != null) tmp.delete();
                if (extDir != null) deleteRecursive(extDir);
            }
        }
        return res;
    }
}
