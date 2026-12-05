package com.hamo.styrixplayer.lyrics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Owner-only calls to the Styrics admin API (list what is waiting, read one row, approve / reject). */
public final class StyricsAdmin {
    private static final String BASE = "https://styrics.pages.dev/api/admin/";

    private StyricsAdmin() {}

    /** Ids of the rows waiting for review, most requested first. */
    public static List<Long> pending(String key) throws IOException {
        List<Long> ids = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(call(key, "GET", "list?state=pending&limit=100", null));
            for (int i = 0; i < a.length(); i++) ids.add(a.getJSONObject(i).getLong("id"));
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected answer");
        }
        return ids;
    }

    /** One row with its lyrics: trackName, artistName, albumName, duration (s), source, approved, *Lyrics. */
    public static JSONObject get(String key, long id) throws IOException {
        try {
            return new JSONObject(call(key, "GET", "get?id=" + id, null));
        } catch (org.json.JSONException e) {
            throw new IOException("Unexpected answer");
        }
    }

    /** state: "approve", "reject" or "pending". */
    public static void set(String key, long id, String state) throws IOException {
        call(key, "POST", "set", "{\"state\":\"" + state + "\",\"ids\":[" + id + "]}");
    }

    private static String call(String key, String method, String path, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(12000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setRequestProperty("User-Agent", "StyrixPlayer/1.0");
            if (body != null) {
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(b.length);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(b);
                }
            }
            int code = c.getResponseCode();
            if (code == 401) throw new IOException("Wrong publish key");
            if (code == 404) throw new IOException("Not found");
            if (code >= 400) throw new IOException("Server said " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }
}
