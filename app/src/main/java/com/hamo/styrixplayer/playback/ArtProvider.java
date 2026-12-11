package com.hamo.styrixplayer.playback;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.hamo.styrixplayer.data.Library;
import com.hamo.styrixplayer.data.Song;
import com.hamo.styrixplayer.ui.ArtLoader;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;

/**
 * Hands out covers to other apps (Android Auto) as content://...art/<songId>. Covers embedded in the
 * file's tags, which MediaStore does not know, work too, because they come through the same loader
 * as the player's own.
 */
public class ArtProvider extends ContentProvider {

    private static final int PX = 400;
    private static final StringBuilder LOG = new StringBuilder();

    public static synchronized String log() {
        if (skipped > 0 && LOG.indexOf("(phone notification:") != 0) {
            return "(phone notification: " + skipped + " requests hidden)\n" + LOG;
        }
        return LOG.length() == 0
                ? "Nothing yet. Connect Android Auto and open a song list, then open this again." : LOG.toString();
    }

    private static int skipped;

    private static synchronized void note(String what) {
        // the phone's own notification asks again every few seconds and would bury everything else
        if (what.contains("com.android.systemui")) {
            skipped++;
            return;
        }
        LOG.append(String.format(java.util.Locale.US, "%tT %s\n", System.currentTimeMillis(), what));
        if (LOG.length() > 5000) LOG.delete(0, LOG.length() - 3500);
    }

    public static Uri uri(Context c, long songId) {
        return Uri.parse("content://" + c.getPackageName() + ".art/" + songId);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        final Context c = getContext();
        if (c == null) throw new FileNotFoundException();
        final String who = getCallingPackage();
        final long id;
        try {
            id = Long.parseLong(uri.getLastPathSegment());
        } catch (NumberFormatException e) {
            note("bad uri " + uri);
            throw new FileNotFoundException();
        }
        final File dir = new File(c.getCacheDir(), "auto_art");
        final File f = new File(dir, id + ".jpg");
        if (!f.exists() || f.length() == 0) {
            Library.ensureLoaded(c);
            final Song s = Library.get(id);
            if (s == null) {
                note(id + ": song not in library (asked by " + who + ")");
                throw new FileNotFoundException();
            }
            Bitmap b = null;
            try {
                b = ArtLoader.decode(c, s.uri, s.artUri, PX);
            } catch (Throwable e) {
                note(id + ": decode threw " + e);
            }
            if (b == null) {
                note(id + ": no cover found (" + s.title + ")");
                throw new FileNotFoundException();
            }
            dir.mkdirs();
            final File tmp = new File(dir, id + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                b.compress(Bitmap.CompressFormat.JPEG, 88, o);
            } catch (Exception e) {
                throw new FileNotFoundException();
            }
            if (!tmp.renameTo(f)) throw new FileNotFoundException();
            note(id + ": made " + b.getWidth() + "x" + b.getHeight() + " for " + who);
        } else {
            note(id + ": served from cache to " + who);
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        note("getType " + uri.getLastPathSegment() + " by " + getCallingPackage());
        return "image/jpeg";
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] p, @Nullable String s, @Nullable String[] a,
                        @Nullable String o) {
        note("query " + uri.getLastPathSegment() + " by " + getCallingPackage());
        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues v) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String s, @Nullable String[] a) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues v, @Nullable String s, @Nullable String[] a) {
        return 0;
    }
}
