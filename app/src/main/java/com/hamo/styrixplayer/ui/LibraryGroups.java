package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Library;
import com.hamo.styrixplayer.data.Song;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Albums, artists and folders of the songs on the phone, and the list rows that show them. */
final class LibraryGroups {
    static final int ALBUMS = 1, ARTISTS = 2, FOLDERS = 3;

    static final class Group {
        String title, subtitle;
        final List<Song> songs = new ArrayList<>();

        java.util.Set<Long> ids() {
            java.util.Set<Long> out = new java.util.HashSet<>();
            for (Song s : songs) out.add(s.id);
            return out;
        }
    }

    private LibraryGroups() {}

    static List<Group> build(List<Song> all, int kind, String query) {
        Map<String, Group> map = new LinkedHashMap<>();
        for (Song s : all) {
            String key, title, sub = null;
            if (kind == ALBUMS) {
                String al = s.album == null ? "" : s.album.trim();
                title = al.isEmpty() ? "Unknown album" : al;
                key = title.toLowerCase(Locale.ROOT);
                sub = s.artist;
            } else if (kind == ARTISTS) {
                String ar = s.artist == null ? "" : s.artist.trim();
                title = ar.isEmpty() ? "Unknown artist" : ar;
                key = title.toLowerCase(Locale.ROOT);
            } else {
                String path = Library.folderOf(s.id);
                key = path.toLowerCase(Locale.ROOT);
                String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
                int cut = trimmed.lastIndexOf('/');
                title = trimmed.isEmpty() ? "Other" : trimmed.substring(cut + 1);
                sub = trimmed.isEmpty() ? null : trimmed;
            }
            Group g = map.get(key);
            if (g == null) {
                g = new Group();
                g.title = title;
                g.subtitle = sub;
                map.put(key, g);
            } else if (kind == ALBUMS && g.subtitle != null && sub != null && !g.subtitle.equalsIgnoreCase(sub)) {
                g.subtitle = "Various artists";
            }
            g.songs.add(s);
        }
        List<Group> out = new ArrayList<>();
        for (Group g : map.values()) {
            if (!query.isEmpty() && !g.title.toLowerCase(Locale.getDefault()).contains(query)) continue;
            int n = g.songs.size();
            String count = n + (n == 1 ? " song" : " songs");
            g.subtitle = g.subtitle == null || g.subtitle.isEmpty() ? count : g.subtitle + " \u2022 " + count;
            out.add(g);
        }
        Collections.sort(out, (a, b) -> a.title.compareToIgnoreCase(b.title));
        return out;
    }

    interface OnOpen {
        void open(Group g);
    }

    /** One row per group: a cover (of its first song), the name and a second line. */
    static final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        private final List<Group> groups;
        private final OnOpen onOpen;

        Adapter(List<Group> groups, OnOpen onOpen) {
            this.groups = groups;
            this.onOpen = onOpen;
        }

        static final class Holder extends RecyclerView.ViewHolder {
            final ImageView art;
            final TextView name, sub;

            Holder(View v, ImageView art, TextView name, TextView sub) {
                super(v);
                this.art = art;
                this.name = name;
                this.sub = sub;
            }
        }

        private static int dp(Context c, int v) {
            return Math.round(v * c.getResources().getDisplayMetrics().density);
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context c = parent.getContext();
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            int ink = MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurface);
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(dp(c, 24));
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf((ink & 0x00FFFFFF) | 0x22000000), null, mask));
            row.setClickable(true);

            ImageView art = new ImageView(c);
            art.setBackgroundResource(R.drawable.bg_art_small);
            art.setClipToOutline(true);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            row.addView(art, new LinearLayout.LayoutParams(dp(c, 56), dp(c, 56)));

            LinearLayout texts = new LinearLayout(c);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.setMarginStart(dp(c, 14));
            row.addView(texts, tp);

            TextView name = new TextView(c);
            name.setTextSize(16);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setTextColor(ink);
            texts.addView(name);

            TextView sub = new TextView(c);
            sub.setTextSize(13);
            sub.setMaxLines(1);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setTextColor(MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurfaceVariant));
            texts.addView(sub);
            return new Holder(row, art, name, sub);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            Group g = groups.get(position);
            h.name.setText(g.title);
            h.sub.setText(g.subtitle);
            ArtLoader.load(h.itemView.getContext(), g.songs.get(0), h.art, 168);
            h.itemView.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) onOpen.open(groups.get(p));
            });
        }

        @Override
        public int getItemCount() {
            return groups.size();
        }
    }
}
