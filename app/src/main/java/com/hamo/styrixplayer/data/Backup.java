package com.hamo.styrixplayer.data;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;

import com.hamo.styrixplayer.AppInfo;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Backup and restore: playlists, liked songs, lyrics you saved, per-song settings, app settings,
 * the YouTube login, and your own cover photos, in one .zip. Works between two installs of the app
 * (also under a different package name) because it never copies raw database or settings files:
 * it writes the content out and puts it back in through the normal APIs.
 *
 * Songs on the phone are matched by their media-library id, so restoring on the same phone keeps
 * every playlist entry. The file contains the YouTube login, so it must be kept private.
 */
public final class Backup {
    private static final int FORMAT = 1;
    private static final String[] PREFS = {"settings", "player", "yt_account", "yt_likes", "yt_downloads",
            "video_ids", "heat", "replays", "yt_links"};
    private static final String[] DIRS = {"art", "covers"};

    private Backup() {}

    public static final class Result {
        public int playlists, favorites, files, prefs;
        public String fromVersion = "?";
    }

    // ------------------------------------------------------------------ write

    public static void write(Context c, OutputStream os) throws Exception {
        write(c, os, true);
    }

    /** {@code includeLogin} false leaves the YouTube sign-in out of the file. */
    public static void write(Context c, OutputStream os, boolean includeLogin) throws Exception {
        ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(os));
        z.putNextEntry(new ZipEntry("backup.json"));
        JsonWriter w = new JsonWriter(new OutputStreamWriter(z, "UTF-8"));
        w.beginObject();
        w.name("format").value(FORMAT);
        w.name("app").value(c.getPackageName());
        w.name("version").value(AppInfo.VERSION_NAME);
        w.name("created").value(System.currentTimeMillis());
        w.name("filesDir").value(c.getFilesDir().getAbsolutePath());
        String session = includeLogin ? com.hamo.styrixplayer.yt.YtAuth.cookies(c) : null;   // the sign-in lives in its own file
        w.name("ytSession").value(session == null ? "" : session);

        w.name("prefs").beginObject();
        for (String n : PREFS) {
            SharedPreferences sp = c.getSharedPreferences(n, Context.MODE_PRIVATE);
            w.name(n).beginObject();
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) writePref(w, e.getKey(), e.getValue());
            w.endObject();
        }
        w.endObject();

        w.name("tables").beginObject();
        SQLiteDatabase db = Db.get(c).getReadableDatabase();
        List<String> tables = new ArrayList<>();
        try (Cursor t = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' "
                + "AND name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'", null)) {
            while (t.moveToNext()) tables.add(t.getString(0));
        }
        for (String t : tables) writeTable(db, w, t);
        w.endObject();

        w.endObject();
        w.flush();          // not close(): that would close the zip too
        z.closeEntry();

        for (String d : DIRS) addDir(z, new File(c.getFilesDir(), d), "files/" + d);
        z.finish();
        z.flush();
    }

    private static void writePref(JsonWriter w, String key, Object v) throws IOException {
        if (v == null) return;
        w.name(key).beginObject();
        if (v instanceof Boolean) w.name("t").value("b").name("v").value((Boolean) v);
        else if (v instanceof Integer) w.name("t").value("i").name("v").value(((Integer) v).longValue());
        else if (v instanceof Long) w.name("t").value("l").name("v").value((Long) v);
        else if (v instanceof Float) w.name("t").value("f").name("v").value(((Float) v).doubleValue());
        else if (v instanceof Set) {
            w.name("t").value("set").name("v").beginArray();
            for (Object o : (Set<?>) v) w.value(String.valueOf(o));
            w.endArray();
        } else w.name("t").value("s").name("v").value(String.valueOf(v));
        w.endObject();
    }

    private static void writeTable(SQLiteDatabase db, JsonWriter w, String table) throws IOException {
        try (Cursor q = db.rawQuery("SELECT * FROM \"" + table + "\"", null)) {
            w.name(table).beginObject();
            String[] cols = q.getColumnNames();
            w.name("cols").beginArray();
            for (String c : cols) w.value(c);
            w.endArray();
            w.name("rows").beginArray();
            while (q.moveToNext()) {
                w.beginArray();
                for (int i = 0; i < cols.length; i++) {
                    switch (q.getType(i)) {
                        case Cursor.FIELD_TYPE_NULL: w.nullValue(); break;
                        case Cursor.FIELD_TYPE_INTEGER: w.value(q.getLong(i)); break;
                        case Cursor.FIELD_TYPE_FLOAT: w.value(q.getDouble(i)); break;
                        case Cursor.FIELD_TYPE_BLOB:
                            w.beginObject().name("b")
                                    .value(Base64.encodeToString(q.getBlob(i), Base64.NO_WRAP)).endObject();
                            break;
                        default: w.value(q.getString(i));
                    }
                }
                w.endArray();
            }
            w.endArray();
            w.endObject();
        }
    }

    private static void addDir(ZipOutputStream z, File dir, String prefix) throws IOException {
        File[] list = dir.listFiles();
        if (list == null) return;
        byte[] buf = new byte[16384];
        for (File f : list) {
            if (f.isDirectory()) { addDir(z, f, prefix + "/" + f.getName()); continue; }
            z.putNextEntry(new ZipEntry(prefix + "/" + f.getName()));
            try (InputStream in = new FileInputStream(f)) {
                int n;
                while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
            }
            z.closeEntry();
        }
    }

    // ------------------------------------------------------------------ restore

    public static Result restore(Context c, InputStream in) throws Exception {
        ZipInputStream z = new ZipInputStream(new BufferedInputStream(in));
        Result res = new Result();
        boolean sawJson = false;
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            String name = e.getName();
            if (name.equals("backup.json")) {
                readJson(c, z, res);
                sawJson = true;
            } else if (name.startsWith("files/") && !e.isDirectory()) {
                if (!sawJson) throw new IOException("This is not a StyrixPlayer backup");
                if (copyFile(c, name.substring(6), z)) res.files++;
            }
        }
        if (!sawJson) throw new IOException("This is not a StyrixPlayer backup");
        return res;
    }

    private static boolean copyFile(Context c, String rel, InputStream in) throws IOException {
        if (rel.contains("..") || rel.startsWith("/")) return false;
        boolean ok = false;
        for (String d : DIRS) if (rel.startsWith(d + "/")) ok = true;
        if (!ok) return false;
        File root = c.getFilesDir();
        File out = new File(root, rel);
        if (!out.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) return false;
        //noinspection ResultOfMethodCallIgnored
        out.getParentFile().mkdirs();
        byte[] buf = new byte[16384];
        try (OutputStream o = new FileOutputStream(out)) {
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        }
        return true;
    }

    private static void readJson(Context c, InputStream in, Result res) throws Exception {
        JsonReader r = new JsonReader(new InputStreamReader(in, "UTF-8"));   // not closed: the zip goes on
        String oldFiles = null;
        String newFiles = c.getFilesDir().getAbsolutePath();
        r.beginObject();
        while (r.hasNext()) {
            String k = r.nextName();
            switch (k) {
                case "format":
                    if (r.nextInt() > FORMAT) throw new IOException("This backup was made by a newer version of the app");
                    break;
                case "version": res.fromVersion = r.nextString(); break;
                case "filesDir": oldFiles = r.nextString(); break;
                case "ytSession": {
                    String ck = r.nextString();
                    if (!ck.isEmpty()) com.hamo.styrixplayer.yt.YtAuth.save(c, ck);
                    break;
                }
                case "prefs": readPrefs(c, r, oldFiles, newFiles, res); break;
                case "tables": readTables(c, r, oldFiles, newFiles, res); break;
                default: r.skipValue();
            }
        }
        r.endObject();
    }

    private static String fix(String s, String oldFiles, String newFiles) {
        if (s == null || oldFiles == null || oldFiles.isEmpty() || oldFiles.equals(newFiles)) return s;
        return s.contains(oldFiles) ? s.replace(oldFiles, newFiles) : s;
    }

    private static void readPrefs(Context c, JsonReader r, String oldFiles, String newFiles, Result res)
            throws IOException {
        Set<String> allowed = new HashSet<>();
        for (String n : PREFS) allowed.add(n);
        r.beginObject();
        while (r.hasNext()) {
            String name = r.nextName();
            if (!allowed.contains(name)) { r.skipValue(); continue; }
            SharedPreferences.Editor ed = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear();
            r.beginObject();
            while (r.hasNext()) {
                String key = r.nextName();
                String t = null;
                r.beginObject();
                while (r.hasNext()) {
                    String f = r.nextName();
                    if (f.equals("t")) { t = r.nextString(); continue; }
                    if (!f.equals("v") || t == null) { r.skipValue(); continue; }
                    switch (t) {
                        case "b": ed.putBoolean(key, r.nextBoolean()); break;
                        case "i": ed.putInt(key, r.nextInt()); break;
                        case "l": ed.putLong(key, r.nextLong()); break;
                        case "f": ed.putFloat(key, (float) r.nextDouble()); break;
                        case "set": {
                            Set<String> set = new HashSet<>();
                            r.beginArray();
                            while (r.hasNext()) set.add(fix(r.nextString(), oldFiles, newFiles));
                            r.endArray();
                            ed.putStringSet(key, set);
                            break;
                        }
                        default: ed.putString(key, fix(r.nextString(), oldFiles, newFiles));
                    }
                }
                r.endObject();
            }
            r.endObject();
            ed.commit();
            res.prefs++;
        }
        r.endObject();
        // the all-files permission belongs to this install, so a restored "on" would be a lie
        if (!com.hamo.styrixplayer.lyrics.LocalLyrics.canRead()) {
            Prefs.setBool(c, Prefs.LOCAL_LYRICS, false);
        }
    }

    private static void readTables(Context c, JsonReader r, String oldFiles, String newFiles, Result res)
            throws IOException {
        SQLiteDatabase db = Db.get(c).getWritableDatabase();
        r.beginObject();
        while (r.hasNext()) {
            String table = r.nextName();
            Set<String> have = columnsOf(db, table);   // empty: the table does not exist here
            List<String> cols = new ArrayList<>();
            boolean open = false;
            r.beginObject();
            try {
                while (r.hasNext()) {
                    String k = r.nextName();
                    if (k.equals("cols")) {
                        r.beginArray();
                        while (r.hasNext()) cols.add(r.nextString());
                        r.endArray();
                    } else if (k.equals("rows")) {
                        if (!have.isEmpty()) {
                            db.beginTransaction();
                            open = true;
                            db.delete("\"" + table + "\"", null, null);
                        }
                        r.beginArray();
                        while (r.hasNext()) {
                            ContentValues cv = new ContentValues();
                            r.beginArray();
                            int i = 0;
                            while (r.hasNext()) {
                                String col = i < cols.size() ? cols.get(i) : null;
                                i++;
                                boolean keep = col != null && have.contains(col);
                                JsonToken tk = r.peek();
                                if (tk == JsonToken.NULL) {
                                    r.nextNull();
                                    if (keep) cv.putNull(col);
                                } else if (tk == JsonToken.NUMBER) {
                                    String num = r.nextString();
                                    if (keep) {
                                        if (num.contains(".") || num.contains("e") || num.contains("E")) {
                                            cv.put(col, Double.parseDouble(num));
                                        } else {
                                            cv.put(col, Long.parseLong(num));
                                        }
                                    }
                                } else if (tk == JsonToken.BEGIN_OBJECT) {
                                    r.beginObject();
                                    byte[] blob = null;
                                    while (r.hasNext()) {
                                        if (r.nextName().equals("b")) blob = Base64.decode(r.nextString(), Base64.NO_WRAP);
                                        else r.skipValue();
                                    }
                                    r.endObject();
                                    if (keep && blob != null) cv.put(col, blob);
                                } else {
                                    String s = fix(r.nextString(), oldFiles, newFiles);
                                    if (keep) cv.put(col, s);
                                }
                            }
                            r.endArray();
                            if (open && cv.size() > 0) {
                                db.insertWithOnConflict("\"" + table + "\"", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                                if (table.equals("playlists")) res.playlists++;
                                else if (table.equals("favorites")) res.favorites++;
                            }
                        }
                        r.endArray();
                        if (open) db.setTransactionSuccessful();
                    } else {
                        r.skipValue();
                    }
                }
            } finally {
                if (open) db.endTransaction();
            }
            r.endObject();
        }
        r.endObject();
    }

    private static Set<String> columnsOf(SQLiteDatabase db, String table) {
        Set<String> cols = new HashSet<>();
        try (Cursor q = db.rawQuery("PRAGMA table_info(\"" + table + "\")", null)) {
            while (q.moveToNext()) cols.add(q.getString(1));
        } catch (Exception ignored) {
            // no such table
        }
        return cols;
    }

    /** Starts the app fresh so nothing keeps the old in-memory state. */
    public static void restart(Activity a) {
        Intent i = a.getPackageManager().getLaunchIntentForPackage(a.getPackageName());
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            a.startActivity(i);
        }
        a.finishAffinity();
        new Handler(Looper.getMainLooper()).postDelayed(
                () -> android.os.Process.killProcess(android.os.Process.myPid()), 400);
    }
}
