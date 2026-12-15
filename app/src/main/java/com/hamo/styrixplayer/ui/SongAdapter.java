package com.hamo.styrixplayer.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Song;

import android.graphics.Typeface;

import java.util.List;
import java.util.Locale;

public class SongAdapter extends RecyclerView.Adapter<SongAdapter.Holder> {

    public interface OnSongClick {
        void onClick(int position);
    }

    public interface OnSongLongClick {
        void onLongClick(int position, View anchor);
    }

    private final List<Song> songs;
    private final OnSongClick listener;
    private final OnSongLongClick longListener;

    public interface SelectionListener {
        void onSelectionChanged(int count);
    }

    private boolean selecting;
    private final java.util.LinkedHashSet<Long> selected = new java.util.LinkedHashSet<>();
    @Nullable private SelectionListener selListener;

    public void setSelectionListener(@Nullable SelectionListener l) {
        selListener = l;
    }

    public boolean isSelecting() {
        return selecting;
    }

    public void startSelection(Song first) {
        selecting = true;
        selected.clear();
        selected.add(first.id);
        notifyDataSetChanged();
        if (selListener != null) selListener.onSelectionChanged(selected.size());
    }

    public void stopSelection() {
        if (!selecting) return;
        selecting = false;
        selected.clear();
        notifyDataSetChanged();
        if (selListener != null) selListener.onSelectionChanged(0);
    }

    public void selectAll() {
        if (!selecting) return;
        for (Song s : songs) selected.add(s.id);
        notifyDataSetChanged();
        if (selListener != null) selListener.onSelectionChanged(selected.size());
    }

    /** The picked songs, in list order. */
    public List<Song> selectedSongs() {
        final List<Song> out = new java.util.ArrayList<>();
        for (Song s : songs) if (selected.contains(s.id)) out.add(s);
        return out;
    }

    private void toggle(int pos) {
        final long id = songs.get(pos).id;
        if (!selected.remove(id)) selected.add(id);
        if (selected.isEmpty()) {
            stopSelection();
            return;
        }
        notifyItemChanged(pos);
        if (selListener != null) selListener.onSelectionChanged(selected.size());
    }

    /** A round check on top of the cover of a picked song. */
    private android.graphics.drawable.Drawable checkMark(View v) {
        final float d = v.getResources().getDisplayMetrics().density;
        final int accent = liveAccent(v);
        final android.graphics.drawable.GradientDrawable disc = new android.graphics.drawable.GradientDrawable();
        disc.setColor((accent & 0x00FFFFFF) | (0xD8 << 24));
        disc.setCornerRadius(14 * d);
        final android.graphics.drawable.Drawable tick = androidx.core.content.ContextCompat
                .getDrawable(v.getContext(), R.drawable.ic_check).mutate();
        androidx.core.graphics.drawable.DrawableCompat.setTint(tick, MaterialColors.getColor(v,
                com.google.android.material.R.attr.colorOnPrimary, android.graphics.Color.WHITE));
        final android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{disc, tick});
        ld.setLayerSize(1, (int) (28 * d), (int) (28 * d));
        ld.setLayerGravity(1, android.view.Gravity.CENTER);
        return ld;
    }

    @Nullable private String playingId;
    private boolean colorsReady;
    private java.util.Set<Long> videoIds;
    private long videoIdsAt;
    private int activeColor, normalColor;

    public SongAdapter(List<Song> songs, OnSongClick listener, OnSongLongClick longListener) {
        this.songs = songs;
        this.listener = listener;
        this.longListener = longListener;
    }

    /** The playing row's color wash. It is colored straight from the live palette, never from a cached theme color. */
    private static final class Wash extends android.graphics.drawable.GradientDrawable {}

    private int washColor(View v) {
        AmbientTheme.Palette p = AmbientTheme.active(v.getContext()) ? AmbientTheme.current() : null;
        return p != null ? p.soft
                : MaterialColors.getColor(v, com.google.android.material.R.attr.colorPrimaryContainer);
    }

    private android.graphics.drawable.Drawable wash(View v) {
        Wash w = new Wash();
        w.setCornerRadius(24f * v.getResources().getDisplayMetrics().density);
        w.setColor(washColor(v));
        return w;
    }

    private int liveAccent(View v) {
        AmbientTheme.Palette p = AmbientTheme.active(v.getContext()) ? AmbientTheme.current() : null;
        return p != null ? p.accent
                : MaterialColors.getColor(v, com.google.android.material.R.attr.colorPrimary, activeColor);
    }

    private RecyclerView attachedTo;
    private final AmbientTheme.Listener paletteListener = p -> {
        RecyclerView rv = attachedTo;
        if (rv == null) return;
        for (int i = 0; i < rv.getChildCount(); i++) {
            View c = rv.getChildAt(i);
            if (c.getBackground() instanceof Wash) ((Wash) c.getBackground()).setColor(p.soft);
            TextView tg = c.findViewById(R.id.song_tags);
            if (tg != null) tg.setTextColor(p.accent);
        }
    };

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView rv) {
        attachedTo = rv;
        AmbientTheme.register(paletteListener);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView rv) {
        AmbientTheme.unregister(paletteListener);
        attachedTo = null;
    }

    /** Highlights the row of the song that is currently playing. */
    public void setPlayingId(@Nullable String id) {
        String old = playingId;
        if ((id == null && old == null) || (id != null && id.equals(old))) return;
        playingId = id;
        for (int i = 0; i < songs.size(); i++) {
            String sid = String.valueOf(songs.get(i).id);
            if (sid.equals(old) || sid.equals(id)) notifyItemChanged(i);
        }
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (!colorsReady) {
            activeColor = MaterialColors.getColor(parent, com.google.android.material.R.attr.colorPrimary);
            normalColor = MaterialColors.getColor(parent, com.google.android.material.R.attr.colorOnSurface);
            colorsReady = true;
        }
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_song, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        Song s = songs.get(position);
        boolean playing = String.valueOf(s.id).equals(playingId);
        final boolean picked = selecting && selected.contains(s.id);

        h.title.setText(s.cleanTitle);
        // colours are read live at every bind: rows inflated at different moments used to keep whatever
        // palette was active then, so neighbouring rows ended up in different colours
        final int accent = liveAccent(h.itemView);
        h.title.setTextColor(playing || picked ? accent : MaterialColors.getColor(h.itemView,
                com.google.android.material.R.attr.colorOnSurface, normalColor));
        // the playing row gets a real color wash (primary container follows the cover live)
        if (playing || picked) h.itemView.setBackground(wash(h.itemView));
        else h.itemView.setBackgroundResource(R.drawable.bg_song_row);
        h.title.setTypeface(Typeface.create("sans-serif-medium", playing ? Typeface.BOLD : Typeface.NORMAL));

        h.subtitle.setText(songLine(s));
        String tags = s.tagsText();
        h.tags.setText(tags);
        h.tags.setTextColor(accent);
        h.tags.setVisibility(tags.isEmpty() ? View.GONE : View.VISIBLE);
        long now = System.currentTimeMillis();
        if (videoIds == null || now - videoIdsAt > 3000) {
            videoIds = com.hamo.styrixplayer.yt.YtLocal.videoSongIds(h.itemView.getContext());
            videoIdsAt = now;
        }
        if (videoIds.contains(s.id)) {
            YtPage.videoPill(h.video);
            h.video.setVisibility(View.VISIBLE);
        } else {
            h.video.setVisibility(View.GONE);
        }
        h.duration.setText(formatTime(s.durationMs));
        ArtLoader.load(h.itemView.getContext(), s, h.art, 144);
        h.art.setForeground(picked ? checkMark(h.itemView) : null);

        h.itemView.setOnClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION) return;
            if (selecting) toggle(pos);
            else listener.onClick(pos);
        });
        h.itemView.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) ThemedPopupMenu.rememberTouch(ev);
            return false;
        });
        h.itemView.setOnLongClickListener(v -> {
            int pos = h.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION) return false;
            if (selecting) {
                toggle(pos);
                return true;
            }
            longListener.onLongClick(pos, v);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return songs.size();
    }

    /** "Artist • Album", but albums that only repeat the title or the app name are left out. */
    static String songLine(Song s) {
        String album = s.album == null ? "" : s.album.trim();
        if (album.isEmpty() || "<unknown>".equals(album)) return s.artistLine;
        String a = album.toLowerCase(Locale.ROOT);
        String title = s.title == null ? "" : s.title.toLowerCase(Locale.ROOT);
        String clean = s.cleanTitle == null ? "" : s.cleanTitle.toLowerCase(Locale.ROOT);
        boolean generic = a.equals("styrixplayer") || a.equals("download") || a.equals("downloads")
                || a.equals("music") || a.equals("unknown") || a.equals("0");
        boolean repeatsTitle = a.equals(title) || a.equals(clean)
                || a.equals(clean + " - single") || a.equals(title + " - single")
                || a.equals(clean + " - ep") || a.equals(title + " - ep")
                || a.startsWith(clean + " (") && a.endsWith("single)");
        if (generic || repeatsTitle) return s.artistLine;
        return s.artistLine + " • " + album;
    }

    static String formatTime(long ms) {
        long total = ms / 1000;
        return String.format(Locale.getDefault(), "%d:%02d", total / 60, total % 60);
    }

    static class Holder extends RecyclerView.ViewHolder {
        final ImageView art;
        final TextView title, subtitle, tags, duration, video;

        Holder(View v) {
            super(v);
            art = v.findViewById(R.id.song_art);
            title = v.findViewById(R.id.song_title);
            subtitle = v.findViewById(R.id.song_subtitle);
            tags = v.findViewById(R.id.song_tags);
            duration = v.findViewById(R.id.song_duration);
            video = v.findViewById(R.id.song_video);
        }
    }
}
