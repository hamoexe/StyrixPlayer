package com.hamo.styrixplayer.lyrics;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Sends your own lyrics to the Styrics API (owner only: the request carries your publish key). */
public final class StyricsPublisher {
    public static final String KEY_PREF = "styrics_key";
    private static final String URL = "https://styrics.pages.dev/api/publish";

    /** Returned when the lyrics were received and now wait for the owner's approval. */
    public static final String PENDING = "pending";

    private StyricsPublisher() {}

    /**
     * @param synced line-timed text (no word stamps), or null
     * @param word   enhanced LRC with word stamps, or null
     * @param plain  untimed text, or null
     * @return null when published, {@link #PENDING} when the server kept it for review (a contributor key),
     *         otherwise a short reason to show the user
     */
    @Nullable
    public static String publish(String key, String title, String artist, @Nullable String album,
                                 double durationSec, @Nullable String plain, @Nullable String synced,
                                 @Nullable String word) {
        HttpURLConnection c = null;
        try {
            JSONObject o = new JSONObject();
            o.put("trackName", title);
            o.put("artistName", artist);
            o.put("albumName", album == null ? "" : album);
            o.put("duration", durationSec);
            if (plain != null) o.put("plainLyrics", plain);
            if (synced != null) o.put("syncedLyrics", synced);
            if (word != null) o.put("wordLyrics", word);
            byte[] body = o.toString().getBytes(StandardCharsets.UTF_8);

            c = (HttpURLConnection) new URL(URL).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(12000);
            c.setReadTimeout(15000);
            c.setDoOutput(true);
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("User-Agent", "StyrixPlayer/1.0");
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body);
            }
            int code = c.getResponseCode();
            if (code == 201 || code == 200) return null;
            if (code == 202) return PENDING;
            if (code == 401) return "Wrong publish key";
            if (code == 403) return "This key can't do that";
            if (code == 503) return "Publishing is not set up on the server";
            String msg = "";
            try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
                if (in != null) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[2048];
                    int n;
                    while ((n = in.read(buf)) > 0 && bo.size() < 4096) bo.write(buf, 0, n);
                    msg = new JSONObject(bo.toString("UTF-8")).optString("message", "");
                }
            } catch (Exception ignored) {
                // no readable error body
            }
            return "Server said " + code + (msg.isEmpty() ? "" : ": " + msg);
        } catch (IOException e) {
            return "No connection";
        } catch (Exception e) {
            return "Failed: " + e.getMessage();
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
