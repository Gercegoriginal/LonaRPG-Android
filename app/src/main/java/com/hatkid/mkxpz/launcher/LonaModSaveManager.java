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
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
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

    static File resolveCaseInsensitive(File parent, String name) {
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

            for (String key : new String[]{"dependencies", "requires", "require", "depend"}) {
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

    private static File installModPayload(File src, File modsDir, String folder) throws IOException {
        File active = resolveCaseInsensitive(modsDir, folder);
        File inactive = resolveCaseInsensitive(resolveCaseInsensitive(modsDir.getParentFile(), "_Mods_Disabled"), folder);
        if (active.exists() && inactive.exists())
            throw new IOException("Two copies of mod " + folder + " already exist");
        boolean enabled = !inactive.isDirectory();
        File target = enabled ? active : inactive;
        copyDirRecursive(src, target);
        if (!setModEnabledInIni(modsDir.getParentFile().getParentFile(), target.getName(), enabled))
            throw new IOException("Cannot update GameMods.ini for " + target.getName());
        return target;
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

                    installedDirs.add(installModPayload(root, modsDir, folderName));
                    res.installed.add(meta.name + (meta.version.isEmpty() ? "" : " v" + meta.version));
                }
            } else {
                File payload = unwrapSingleDir(tmpExtract);
                String folderName = payload.equals(tmpExtract) ? stripExt(fileName) : payload.getName();
                folderName = folderName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
                if (folderName.isEmpty()) folderName = "Mod_" + System.currentTimeMillis();

                installedDirs.add(installModPayload(payload, modsDir, folderName));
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

    static File userData(File gameDir) {
        return resolveCaseInsensitive(gameDir, "UserData");
    }

    private static File modIni(File gameDir) {
        return resolveCaseInsensitive(userData(gameDir), "GameMods.ini");
    }

    private static File gameSettings(File gameDir) {
        return resolveCaseInsensitive(userData(gameDir), "GameLona.ini");
    }

    static List<String> readSettings(File gameDir) throws IOException {
        return readIni(gameSettings(gameDir));
    }

    // Prefer [LonaRPG], keeping support for older files with a standalone Language key.
    private static int languageLine(List<String> lines) {
        boolean inGame = false, haveGameSection = false;
        int fallback = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.startsWith("[") && line.endsWith("]")) {
                inGame = line.equalsIgnoreCase("[LonaRPG]");
                haveGameSection |= inGame;
            } else if (hasKey(line, "Language")) {
                if (inGame) return i;
                if (fallback < 0) fallback = i;
            }
        }
        return haveGameSection ? -1 : fallback;
    }

    static String readLanguage(File gameDir) {
        try {
            List<String> lines = readSettings(gameDir);
            int i = languageLine(lines);
            if (i >= 0) {
                String line = lines.get(i);
                String lang = line.substring(line.indexOf('=') + 1).trim();
                if (!lang.isEmpty()) return lang.toUpperCase(Locale.ROOT);
            }
        } catch (IOException ignored) {}
        return "RUS";
    }

    static void writeLanguage(File gameDir, String language) throws IOException {
        File ini = gameSettings(gameDir);
        List<String> lines = readIni(ini);
        int i = languageLine(lines);
        String entry = "Language = " + language;
        if (i >= 0) {
            lines.set(i, entry);
        } else {
            int header = 0;
            while (header < lines.size() && !lines.get(header).trim().equalsIgnoreCase("[LonaRPG]"))
                header++;
            if (header == lines.size()) lines.add("[LonaRPG]");
            lines.add(header + 1, entry);
        }
        writeIni(ini, lines);
    }

    private static List<String> readIni(File ini) throws IOException {
        List<String> lines = new ArrayList<>();
        if (!ini.exists()) return lines;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(new FileInputStream(ini), "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (lines.isEmpty() && line.startsWith("\uFEFF")) line = line.substring(1);
                lines.add(line);
            }
        }
        return lines;
    }

    private static boolean hasKey(String line, String key) {
        int eq = line.indexOf('=');
        return eq > 0 && key.equalsIgnoreCase(line.substring(0, eq).trim());
    }

    // Write in the same directory so a failed update leaves the original intact.
    private static void writeIni(File ini, List<String> lines) throws IOException {
        File dir = ini.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        File tmp = File.createTempFile(".settings-", ".tmp", dir);
        try {
            try (FileOutputStream stream = new FileOutputStream(tmp)) {
                for (String line : lines) stream.write((line + "\n").getBytes("UTF-8"));
            }
            if (!tmp.renameTo(ini)) throw new IOException("Cannot replace " + ini);
        } finally {
            tmp.delete();
        }
    }

    private static synchronized boolean updateIni(File game, String key, Map<String, Integer> values) {
        File ini = modIni(game);
        try {
            List<String> out = new ArrayList<>();
            Set<String> seen = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            Integer value = null;
            boolean written = false;
            for (String line : readIni(ini)) {
                String tr = line.trim();
                if (tr.startsWith("[") && tr.endsWith("]")) {
                    if (value != null && !written) out.add(key + " = " + value);
                    String section = tr.substring(1, tr.length() - 1).trim();
                    seen.add(section);
                    value = values.get(section);
                    written = false;
                } else if (value != null && hasKey(tr, key)) {
                    if (!written) out.add(key + " = " + value);
                    written = true;
                    continue;
                }
                out.add(line);
            }
            if (value != null && !written) out.add(key + " = " + value);
            for (String name : values.keySet()) {
                if (seen.contains(name)) continue;
                if (!out.isEmpty() && !out.get(out.size() - 1).trim().isEmpty()) out.add("");
                out.add("[" + name + "]");
                out.add("Banned = " + (key.equals("Banned") ? values.get(name) : 0));
                out.add("LoadOrder = " + (key.equals("LoadOrder") ? values.get(name) : 0));
            }
            writeIni(ini, out);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public static boolean setModEnabledInIni(File game, String folder, boolean enabled) {
        if (game == null || folder == null || folder.trim().isEmpty()) return false;
        Map<String, Integer> flags = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        flags.put(folder, enabled ? 0 : 1);
        return updateIni(game, "Banned", flags);
    }

    public static Map<String, Integer> readLoadOrders(File gameDir) {
        Map<String, Integer> orders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        String section = null;
        try {
            for (String line : readIni(modIni(gameDir))) {
                String tr = line.trim();
                if (tr.startsWith("[") && tr.endsWith("]")) {
                    section = tr.substring(1, tr.length() - 1).trim();
                } else if (section != null && hasKey(tr, "LoadOrder")) {
                    try {
                        orders.put(section, Integer.parseInt(tr.substring(tr.indexOf('=') + 1).trim()));
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (IOException ignored) {}
        return orders;
    }

    // The Ruby loader applies explicit positive priorities before unordered mods.
    static void sortMods(File game, List<File> mods) {
        Map<String, Integer> orders = readLoadOrders(game);
        Collections.sort(mods, (a, b) -> {
            Integer left = orders.get(a.getName()), right = orders.get(b.getName());
            boolean first = left != null && left > 0;
            boolean second = right != null && right > 0;
            if (first != second) return first ? -1 : 1;
            if (first && !left.equals(right)) return Integer.compare(left, right);
            return a.getName().compareToIgnoreCase(b.getName());
        });
    }

    public static boolean saveLoadOrders(File gameDir, List<File> orderedMods) {
        if (gameDir == null || orderedMods == null) return false;
        Map<String, Integer> orders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < orderedMods.size(); i++) orders.put(orderedMods.get(i).getName(), i + 1);
        return updateIni(gameDir, "LoadOrder", orders);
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

    static void importSaveFile(File src, File userDataDir, String name) throws IOException {
        if (src.length() == 0) throw new IOException("Empty save or preview: " + name);
        copyFile(src, resolveCaseInsensitive(userDataDir, name));
    }

    private static void collectSavesRecursive(File dir, File userDataDir, SaveImportResult res) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if ("__MACOSX".equals(f.getName())) continue;
                collectSavesRecursive(f, userDataDir, res);
            } else if (isSaveRvdata2(f)) {
                importSaveFile(f, userDataDir, f.getName());
                res.savesCount++;
            } else if (isSavePreviewPng(f)) {
                importSaveFile(f, userDataDir, f.getName());
                res.previewsCount++;
            }
        }
    }

    public static SaveImportResult importSaves(Context ctx, List<Uri> uris, File gameDir) {
        SaveImportResult res = new SaveImportResult();
        File userDataDir = userData(gameDir);
        if (!userDataDir.exists()) userDataDir.mkdirs();

        for (Uri uri : uris) {
            String name = getDisplayName(ctx, uri);
            String low = name.toLowerCase(Locale.ROOT);
            File tmp = null, extDir = null;
            try {
                tmp = copyUriToTemp(ctx, uri);
                if (low.endsWith(".rvdata2")) {
                    importSaveFile(tmp, userDataDir, name);
                    res.savesCount++;
                } else if (low.endsWith(".png")) {
                    importSaveFile(tmp, userDataDir, name);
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
