package com.hamo.styrixplayer.yt;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.ui.MainActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Downloads a whole playlist as one job: one notification for everything, a foreground service so
 * the system doesn't kill it in the background, retries for songs that fail, a pause when YouTube
 * starts refusing, and a saved queue that carries on if the app is closed or the phone restarts.
 */
public final class BatchDownloadService extends Service {

    private static final String CHANNEL = "downloads";
    private static final int NOTIF = 9100, FINAL_NOTIF = 9101;
    private static final String A_ADD = "add", A_PAUSE = "pause", A_CANCEL = "cancel", A_RETRY = "retry";
    private static final String FILE = "batch_queue.json";
    private static final long MIN_GAP = 700;

    private static final class Item {
        final String id, title, artist, thumb;

        Item(String id, String title, String artist, String thumb) {
            this.id = id;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.thumb = thumb == null ? "" : thumb;
        }
    }

    // The job lives in statics because the service can be restarted by the system.
    private static final Object lock = new Object();
    private static final ArrayDeque<Item> queue = new ArrayDeque<>();
    private static final List<Item> failed = new ArrayList<>();
    private static String name = "";
    private static int total, done, saved, skipped;
    private static boolean running;
    private static volatile boolean paused, cancelled;
    private static volatile String current = "";
    private static volatile String note = "";
    private static final AtomicBoolean cancelFlag = new AtomicBoolean(false);

    private long lastPost;
    private PowerManager.WakeLock wake;

    // ---------- public ----------

    /** Adds songs to the running playlist download, or starts one. */
    public static void enqueue(Context c, String playlistName, List<YtTrack> tracks) {
        final Context app = c.getApplicationContext();
        int added = 0;
        synchronized (lock) {
            if (!running && queue.isEmpty()) {
                total = done = saved = skipped = 0;
                failed.clear();
                name = playlistName == null ? "" : playlistName;
                paused = false;
                cancelled = false;
                cancelFlag.set(false);
            } else if (playlistName != null && !playlistName.equals(name)) {
                name = "Playlist downloads";
            }
            final Set<String> have = new HashSet<>();
            for (Item i : queue) have.add(i.id);
            for (YtTrack t : tracks) {
                if (have.add(t.videoId)) {
                    queue.add(new Item(t.videoId, t.title, t.artist, t.thumbUrl));
                    added++;
                    total++;
                }
            }
            save(app);
        }
        if (added > 0) start(app, A_ADD);
    }

    private static void start(Context app, String action) {
        final Intent i = new Intent(app, BatchDownloadService.class).setAction(action);
        ContextCompat.startForegroundService(app, i);
    }

    // ---------- service ----------

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureChannel(this);
        final String act = intent == null ? null : intent.getAction();
        if (intent == null) {
            synchronized (lock) {
                if (!running && queue.isEmpty()) load(this);
            }
        } else if (A_PAUSE.equals(act)) {
            paused = !paused;
        } else if (A_CANCEL.equals(act)) {
            cancelled = true;
            cancelFlag.set(true);
        } else if (A_RETRY.equals(act)) {
            synchronized (lock) {
                if (!running && !failed.isEmpty()) {
                    queue.addAll(failed);
                    total = failed.size();
                    done = saved = skipped = 0;
                    failed.clear();
                    paused = false;
                    cancelled = false;
                    cancelFlag.set(false);
                    save(this);
                }
            }
        }
        final Notification n = notification(true);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF, n);
        }
        boolean launch;
        synchronized (lock) {
            launch = !running && !queue.isEmpty();
            if (launch) running = true;
        }
        if (launch) {
            new Thread(this::work, "batch-download").start();
        } else if (!running) {
            stopForeground(true);
            stopSelf();
        }
        return START_STICKY;
    }

    // ---------- the work ----------

    private void work() {
        final Context app = getApplicationContext();
        try {
            final PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "styrixplayer:batch");
                wake.acquire(6L * 60 * 60 * 1000);
            }
        } catch (Throwable ignored) {
            // the download works without it, just less reliably with the screen off
        }
        int consecutive = 0, cooldowns = 0;
        while (true) {
            final Item it;
            synchronized (lock) {
                it = cancelled ? null : queue.poll();
                if (it == null) {
                    running = false;
                    break;
                }
            }
            while (paused && !cancelled) {
                note = "Paused";
                post(false);
                sleep(700);
            }
            if (cancelled) {
                synchronized (lock) {
                    queue.addFirst(it);
                    running = false;
                }
                break;
            }
            note = "";
            current = it.title.isEmpty() ? it.id : it.title;
            post(true);

            if (YtLocal.songIdFor(app, it.id) > 0) {
                skipped++;
                done++;
                continue;
            }
            boolean ok = false;
            for (int attempt = 0; attempt < 3 && !cancelled && !ok; attempt++) {
                try {
                    final YouTubeResolver.Info info = YouTubeResolver.resolve(it.id);
                    if (!it.title.isEmpty()) info.title = it.title;
                    if (!it.artist.isEmpty()) info.author = it.artist;
                    if (!it.thumb.isEmpty()) info.coverUrl = it.thumb;
                    AudioDownloader.download(app, info, (d, t) -> post(false), cancelFlag);
                    ok = true;
                } catch (AudioDownloader.Cancelled e) {
                    break;
                } catch (Exception e) {
                    if (attempt < 2) {
                        note = "Retrying\u2026";
                        post(true);
                        sleep(attempt == 0 ? 3000 : 10000);
                    }
                }
            }
            if (cancelled && !ok) {
                synchronized (lock) {
                    running = false;
                }
                break;
            }
            done++;
            if (ok) {
                saved++;
                consecutive = 0;
            } else {
                synchronized (lock) {
                    failed.add(it);
                }
                consecutive++;
                if (consecutive >= 4 && cooldowns < 5) {
                    // YouTube is probably refusing or the network is down: wait before the next one
                    cooldowns++;
                    consecutive = 0;
                    note = "Waiting a minute, then continuing";
                    for (int s = 0; s < 60 && !cancelled; s++) {
                        post(false);
                        sleep(1000);
                    }
                }
            }
            if (done % 5 == 0) {
                synchronized (lock) {
                    save(app);
                }
            }
            if (saved > 0 && saved % 10 == 0 && ok) YtDownloads.fireDone();
        }
        finish(app);
    }

    private void finish(Context app) {
        final boolean wasCancelled = cancelled;
        final int nSaved, nFailed, nSkipped;
        synchronized (lock) {
            if (wasCancelled) queue.clear();
            nSaved = saved;
            nFailed = failed.size();
            nSkipped = skipped;
            if (queue.isEmpty()) {
                //noinspection ResultOfMethodCallIgnored
                new File(app.getFilesDir(), FILE).delete();
            }
        }
        try {
            if (wake != null && wake.isHeld()) wake.release();
        } catch (Throwable ignored) {
            // already released
        }
        YtDownloads.fireDone();
        stopForeground(true);
        final String text = (wasCancelled ? "Cancelled. " : "")
                + nSaved + " saved"
                + (nSkipped > 0 ? " \u00B7 " + nSkipped + " already on your phone" : "")
                + (nFailed > 0 ? " \u00B7 " + nFailed + " failed" : "");
        final NotificationCompat.Builder b = base(app, wasCancelled ? "Download cancelled" : "Playlist downloaded")
                .setContentText(text).setOngoing(false).setAutoCancel(true);
        if (nFailed > 0 && !wasCancelled) {
            final PendingIntent retry = PendingIntent.getForegroundService(app, 3,
                    new Intent(app, BatchDownloadService.class).setAction(A_RETRY),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(R.drawable.ic_download, "Retry failed", retry);
        }
        notify(app, FINAL_NOTIF, b.build());
        // someone may have queued more while this was finishing
        final boolean more;
        synchronized (lock) {
            more = !queue.isEmpty() && !running && !wasCancelled;
        }
        final boolean busy;
        synchronized (lock) {
            busy = running;
        }
        if (more) start(app, A_ADD);
        else if (!busy) stopSelf();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            // carry on
        }
    }

    // ---------- notification ----------

    private static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        final NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Downloads",
                    NotificationManager.IMPORTANCE_LOW));
        }
    }

    private static NotificationCompat.Builder base(Context c, String title) {
        final PendingIntent open = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentIntent(open)
                .setOnlyAlertOnce(true);
    }

    private Notification notification(boolean first) {
        final int t, d;
        final String n;
        synchronized (lock) {
            t = Math.max(total, 1);
            d = Math.min(done, t);
            n = name.isEmpty() ? "Downloading songs" : name;
        }
        final String line = !note.isEmpty() ? note : current.isEmpty() ? "Starting\u2026" : current;
        final NotificationCompat.Builder b = base(this, n)
                .setContentText((d + 1 > t ? t : d + 1) + " of " + t + " \u00B7 " + line)
                .setSubText(paused ? "Paused" : null)
                .setOngoing(true)
                .setProgress(t, d, first && d == 0);
        final PendingIntent pause = PendingIntent.getService(this, 1,
                new Intent(this, BatchDownloadService.class).setAction(A_PAUSE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        final PendingIntent cancel = PendingIntent.getService(this, 2,
                new Intent(this, BatchDownloadService.class).setAction(A_CANCEL),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        b.addAction(paused ? R.drawable.ic_play : R.drawable.ic_pause, paused ? "Resume" : "Pause", pause);
        b.addAction(R.drawable.ic_close, "Cancel", cancel);
        return b.build();
    }

    /** Updates the one ongoing notification at a calm pace (Android drops updates that come too fast). */
    private void post(boolean force) {
        final long now = System.currentTimeMillis();
        if (!force && now - lastPost < MIN_GAP) return;
        lastPost = now;
        notify(this, NOTIF, notification(false));
    }

    @SuppressLint("MissingPermission")
    private static void notify(Context c, int id, Notification n) {
        try {
            NotificationManagerCompat.from(c).notify(id, n);
        } catch (SecurityException ignored) {
            // notifications are off: the download still runs
        }
    }

    // ---------- saved queue ----------

    private static void save(Context c) {
        try {
            final JSONObject o = new JSONObject();
            o.put("name", name).put("total", total).put("done", done).put("saved", saved)
                    .put("skipped", skipped);
            o.put("queue", toJson(new ArrayList<>(queue)));
            o.put("failed", toJson(failed));
            try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), FILE))) {
                out.write(o.toString().getBytes("UTF-8"));
            }
        } catch (Exception ignored) {
            // a missed save only means less to resume after a restart
        }
    }

    private static JSONArray toJson(List<Item> items) throws Exception {
        final JSONArray a = new JSONArray();
        for (Item i : items) {
            a.put(new JSONObject().put("id", i.id).put("t", i.title).put("a", i.artist).put("c", i.thumb));
        }
        return a;
    }

    private static void load(Context c) {
        final File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return;
        try (FileInputStream in = new FileInputStream(f)) {
            final byte[] buf = new byte[(int) f.length()];
            int off = 0;
            while (off < buf.length) {
                final int r = in.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
            final JSONObject o = new JSONObject(new String(buf, 0, off, "UTF-8"));
            name = o.optString("name");
            total = o.optInt("total");
            done = o.optInt("done");
            saved = o.optInt("saved");
            skipped = o.optInt("skipped");
            queue.clear();
            failed.clear();
            readItems(o.optJSONArray("queue"), queue);
            readItems(o.optJSONArray("failed"), failed);
            paused = false;
            cancelled = false;
            cancelFlag.set(false);
        } catch (IOException | org.json.JSONException ignored) {
            // an unreadable file is simply dropped
        }
    }

    private static void readItems(@Nullable JSONArray a, java.util.Collection<Item> into) {
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            final JSONObject o = a.optJSONObject(i);
            if (o != null) into.add(new Item(o.optString("id"), o.optString("t"), o.optString("a"), o.optString("c")));
        }
    }
}
