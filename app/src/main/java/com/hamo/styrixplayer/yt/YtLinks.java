package com.hamo.styrixplayer.yt;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import java.util.List;

/**
 * Which YouTube video a song on the phone belongs to, and the share links built from it.
 * A link is stored the first time a song is shared and you pick its video (so it is exact from then
 * on); songs downloaded from the app already know theirs.
 */
public final class YtLinks {
    private static final String PREFS = "yt_links";
    /** YouTube's temporary-playlist link takes about this many ids. */
    private static final int MAX_IDS = 50;

    private YtLinks() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void set(Context c, long songId, String videoId) {
        if (songId <= 0 || videoId == null || videoId.isEmpty()) return;
        sp(c).edit().putString(String.valueOf(songId), videoId).apply();
    }

    public static void clear(Context c, long songId) {
        sp(c).edit().remove(String.valueOf(songId)).apply();
    }

    /** The video id of a song, from your pick or from the download it came from; null when unknown. */
    @Nullable
    public static String get(Context c, long songId) {
        final String own = sp(c).getString(String.valueOf(songId), null);
        if (own != null && !own.isEmpty()) return own;
        return YtLocal.videoIdForSong(c, songId);
    }

    public static String songUrl(String videoId) {
        return "https://youtu.be/" + videoId;
    }

    /** A YouTube playlist link from a browse id ("VLPL..." becomes list=PL...). */
    @Nullable
    public static String playlistUrl(@Nullable String browseId) {
        if (browseId == null || !browseId.startsWith("VL") || browseId.length() < 4) return null;
        return "https://www.youtube.com/playlist?list=" + browseId.substring(2);
    }

    /** One link that opens all of these videos as a playlist (the first 50). */
    public static String idsUrl(List<String> ids) {
        final StringBuilder sb = new StringBuilder("https://www.youtube.com/watch_videos?video_ids=");
        for (int i = 0; i < ids.size() && i < MAX_IDS; i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        return sb.toString();
    }

    public static String songText(String title, String artist, String videoId) {
        final String head = artist == null || artist.trim().isEmpty() ? title : title + " — " + artist;
        return head + "\n" + songUrl(videoId);
    }

    public static void shareText(Context c, String text) {
        final Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text);
        final Intent chooser = Intent.createChooser(send, null);
        if (!(c instanceof Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(chooser);
    }
}
