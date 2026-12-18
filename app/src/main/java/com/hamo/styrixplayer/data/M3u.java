package com.hamo.styrixplayer.data;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Playlists as .m3u8 files, the format almost every player understands. Export writes the file paths
 * (plus title, artist and length); import finds your songs again by path, then by file name, then by
 * "artist - title", so a list made on another phone or another player still mostly lands.
 */
public final class M3u {

    private M3u() {}

    public static final class Imported {
        public String name = "Imported playlist";
        public final List<Long> ids = new ArrayList<>();
        public final List<String> missing = new ArrayList<>();
        public int total;
    }

    private static final class Row {
        long id;
        String path = "", title = "", artist = "";
        long durationMs;
    }

    @SuppressWarnings("deprecation")
    private static List<Row> library(Context c, @Nullable List<Long> only) {
        final List<Row> out = new ArrayList<>();
        final String[] cols = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION};
        final ContentResolver cr = c.getContentResolver();
        if (only == null) {
            query(cr, cols, null, null, out);
        } else {
            for (int from = 0; from < only.size(); from += 400) {
                final List<Long> part = only.subList(from, Math.min(only.size(), from + 400));
                final StringBuilder sel = new StringBuilder(MediaStore.Audio.Media._ID + " IN (");
                for (int i = 0; i < part.size(); i++) sel.append(i == 0 ? "" : ",").append(part.get(i));
                sel.append(")");
                query(cr, cols, sel.toString(), null, out);
            }
        }
        return out;
    }

    private static void query(ContentResolver cr, String[] cols, @Nullable String sel, @Nullable String[] args,
                              List<Row> out) {
        try (Cursor cur = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, sel, args, null)) {
            if (cur == null) return;
            while (cur.moveToNext()) {
                final Row r = new Row();
                r.id = cur.getLong(0);
                r.path = nz(cur.getString(1));
                r.title = nz(cur.getString(2));
                r.artist = nz(cur.getString(3));
                r.durationMs = cur.getLong(4);
                out.add(r);
            }
        } catch (Exception ignored) {
            // nothing readable: the caller sees an empty library
        }
    }

    private static String nz(@Nullable String s) {
        return s == null ? "" : s;
    }

    // ---------- export ----------

    /** Writes the songs, in order, as an extended M3U (UTF-8). Returns how many were written. */
    public static int export(Context c, String name, List<Long> ids, Uri out) throws IOException {
        final Map<Long, Row> byId = new HashMap<>();
        for (Row r : library(c, ids)) byId.put(r.id, r);
        final StringBuilder sb = new StringBuilder("#EXTM3U\n#PLAYLIST:").append(clean(name)).append('\n');
        int n = 0;
        for (Long id : ids) {
            final Row r = byId.get(id);
            if (r == null || r.path.isEmpty()) continue;
            final String label = r.artist.isEmpty() || "<unknown>".equals(r.artist)
                    ? r.title : r.artist + " - " + r.title;
            sb.append("#EXTINF:").append(r.durationMs > 0 ? r.durationMs / 1000 : -1).append(',')
                    .append(clean(label)).append('\n').append(r.path).append('\n');
            n++;
        }
        try (OutputStream os = c.getContentResolver().openOutputStream(out, "wt")) {
            if (os == null) throw new IOException("Can't write there");
            os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
        return n;
    }

    private static String clean(String s) {
        return s.replace('\r', ' ').replace('\n', ' ').trim();
    }

    // ---------- import ----------

    public static Imported read(Context c, Uri in) throws IOException {
        final Imported res = new Imported();
        res.name = baseName(c, in);
        final List<Row> lib = library(c, null);
        final Map<String, List<Row>> byBase = new HashMap<>();
        final Map<String, List<Row>> byKey = new HashMap<>();
        final Map<String, Row> byPath = new HashMap<>();
        for (Row r : lib) {
            byPath.put(r.path.toLowerCase(Locale.ROOT), r);
            byBase.computeIfAbsent(base(r.path), k -> new ArrayList<>()).add(r);
            byKey.computeIfAbsent(key(r.artist + r.title), k -> new ArrayList<>()).add(r);
            byKey.computeIfAbsent(key(r.title), k -> new ArrayList<>()).add(r);
        }

        final Set<Long> seen = new LinkedHashSet<>();
        String label = null;
        long secs = -1;
        try (InputStream is = c.getContentResolver().openInputStream(in)) {
            if (is == null) throw new IOException("Can't open that file");
            final BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            String line;
            boolean first = true;
            while ((line = br.readLine()) != null) {
                if (first) {
                    first = false;
                    if (!line.isEmpty() && line.charAt(0) == '\uFEFF') line = line.substring(1);
                }
                line = line.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("#")) {
                    if (line.regionMatches(true, 0, "#PLAYLIST:", 0, 10)) {
                        final String n = line.substring(10).trim();
                        if (!n.isEmpty()) res.name = n;
                    } else if (line.regionMatches(true, 0, "#EXTINF:", 0, 8)) {
                        final int comma = line.indexOf(',');
                        label = comma < 0 ? null : line.substring(comma + 1).trim();
                        try {
                            secs = Long.parseLong((comma < 0 ? line.substring(8) : line.substring(8, comma)).trim().split(" ")[0]);
                        } catch (Exception e) {
                            secs = -1;
                        }
                    }
                    continue;
                }
                res.total++;
                final Row hit = find(line, label, secs, byPath, byBase, byKey);
                if (hit == null) {
                    res.missing.add(label != null && !label.isEmpty() ? label : lastPart(line));
                } else if (seen.add(hit.id)) {
                    res.ids.add(hit.id);
                }
                label = null;
                secs = -1;
            }
        }
        return res;
    }

    @Nullable
    private static Row find(String raw, @Nullable String label, long secs, Map<String, Row> byPath,
                            Map<String, List<Row>> byBase, Map<String, List<Row>> byKey) {
        String p = raw.replace('\\', '/');
        if (p.startsWith("file:")) p = Uri.decode(p.substring(5));
        if (p.startsWith("http://") || p.startsWith("https://")) return null;
        final String lower = p.toLowerCase(Locale.ROOT);
        Row r = byPath.get(lower);
        if (r != null) return r;
        // same file name: when several, the one whose folders match the most
        final List<Row> same = byBase.get(base(p));
        if (same != null) {
            Row best = null;
            int bestScore = -1;
            for (Row cand : same) {
                final int score = commonTail(lower, cand.path.toLowerCase(Locale.ROOT).replace('\\', '/'));
                if (score > bestScore) { bestScore = score; best = cand; }
            }
            if (best != null && (same.size() == 1 || bestScore > 1)) return best;
        }
        // "Artist - Title" from the #EXTINF line (or the file name)
        final String text = label != null && !label.isEmpty() ? label : stripExt(lastPart(p));
        final int dash = text.indexOf(" - ");
        final String[] keys = dash > 0
                ? new String[]{key(text.substring(0, dash) + text.substring(dash + 3)), key(text.substring(dash + 3)), key(text)}
                : new String[]{key(text)};
        for (String k : keys) {
            final List<Row> hit = byKey.get(k);
            if (hit == null || k.isEmpty()) continue;
            for (Row cand : hit) {
                if (secs <= 0 || cand.durationMs <= 0 || Math.abs(cand.durationMs / 1000 - secs) <= 4) return cand;
            }
        }
        return null;
    }

    private static int commonTail(String a, String b) {
        final String[] x = a.split("/"), y = b.split("/");
        int n = 0;
        while (n < x.length && n < y.length && x[x.length - 1 - n].equals(y[y.length - 1 - n])) n++;
        return n;
    }

    private static String lastPart(String path) {
        final String p = path.replace('\\', '/');
        final int i = p.lastIndexOf('/');
        return i < 0 ? p : p.substring(i + 1);
    }

    private static String stripExt(String name) {
        final int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(0, i) : name;
    }

    private static String base(String path) {
        return lastPart(path).toLowerCase(Locale.ROOT);
    }

    /** Letters and digits only, lower case: "Artist - Title (Official)" and "artist title" meet halfway. */
    private static String key(String s) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            final int cp = s.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) sb.appendCodePoint(Character.toLowerCase(cp));
            i += Character.charCount(cp);
        }
        return sb.toString();
    }

    private static String baseName(Context c, Uri uri) {
        String name = null;
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cur != null && cur.moveToFirst()) name = cur.getString(0);
        } catch (Exception ignored) {
            // fall through to the default
        }
        if (name == null || name.trim().isEmpty()) return "Imported playlist";
        name = stripExt(name.trim());
        return name.isEmpty() ? "Imported playlist" : name;
    }
}
