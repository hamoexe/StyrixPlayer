package com.hamo.styrixplayer.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.OnBackPressedCallback;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.tabs.TabLayout;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Library;
import com.hamo.styrixplayer.data.Song;
import com.hamo.styrixplayer.playback.PlayerConnection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Albums, Artists and Folders of the songs on the phone. A group opens as a song list with Play / Shuffle. */
public class BrowseActivity extends BaseActivity {

    private static final int ALBUMS = 0, ARTISTS = 1, FOLDERS = 2;
    private static final String[] TITLES = {"Albums", "Artists", "Folders"};

    private static final class Group {
        String title, subtitle;
        final List<Song> songs = new ArrayList<>();
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Group> groups = new ArrayList<>();
    private final List<Song> songs = new ArrayList<>();

    private RecyclerView list;
    private TextView titleView, emptyView;
    private View actions;
    private TabLayout tabs;
    private SongAdapter songAdapter;
    private GroupAdapter groupAdapter;

    private int kind = ALBUMS;
    @Nullable private Group open;

    private PlayerConnection connection;
    @Nullable private MediaController controller;

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
            updatePlaying();
        }
    };

    private final OnBackPressedCallback closeGroup = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            showGroups();
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_browse);
        padSystemBars(findViewById(R.id.browse_root), true, true);

        titleView = findViewById(R.id.br_title);
        emptyView = findViewById(R.id.br_empty);
        actions = findViewById(R.id.br_actions);
        tabs = findViewById(R.id.br_tabs);
        list = findViewById(R.id.br_list);

        groupAdapter = new GroupAdapter();
        songAdapter = new SongAdapter(songs,
                pos -> play(pos, false),
                (pos, anchor) -> SongActions.showMenu(this, anchor, songs.get(pos),
                        controller, -1, this::reload));
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(groupAdapter);

        for (String t : TITLES) tabs.addTab(tabs.newTab().setText(t));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                kind = tab.getPosition();
                open = null;
                build();
            }

            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { showGroups(); }
        });

        findViewById(R.id.br_back).setOnClickListener(v -> {
            if (open != null) showGroups();
            else finish();
        });
        findViewById(R.id.br_play).setOnClickListener(v -> play(0, false));
        findViewById(R.id.br_shuffle).setOnClickListener(v -> {
            if (!songs.isEmpty()) play(new Random().nextInt(songs.size()), true);
        });
        getOnBackPressedDispatcher().addCallback(this, closeGroup);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        SongActions.handleActivityResult(requestCode, resultCode);
    }

    @Override
    protected void onStart() {
        super.onStart();
        connection = new PlayerConnection(this);
        connection.connect(c -> {
            controller = c;
            c.addListener(playerListener);
            updatePlaying();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onStop() {
        if (controller != null) {
            controller.removeListener(playerListener);
            controller = null;
        }
        if (connection != null) connection.release();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private final List<Song> everything = new ArrayList<>();

    private void reload() {
        io.execute(() -> {
            Library.ensureLoaded(getApplicationContext());
            final List<Song> all = Library.all();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                everything.clear();
                everything.addAll(all);
                build();
            });
        });
    }

    /** Groups the library for the selected tab; keeps an open group open (with fresh songs). */
    private void build() {
        String openTitle = open == null ? null : open.title;
        groups.clear();
        Map<String, Group> map = new LinkedHashMap<>();
        for (Song s : everything) {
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
        groups.addAll(map.values());
        Collections.sort(groups, (a, b) -> a.title.compareToIgnoreCase(b.title));
        for (Group g : groups) {
            int n = g.songs.size();
            String count = n + (n == 1 ? " song" : " songs");
            g.subtitle = g.subtitle == null || g.subtitle.isEmpty() ? count : g.subtitle + " • " + count;
        }
        Group again = null;
        if (openTitle != null) for (Group g : groups) if (g.title.equals(openTitle)) again = g;
        if (again != null) showSongs(again);
        else showGroups();
    }

    private void showGroups() {
        open = null;
        closeGroup.setEnabled(false);
        titleView.setText("Browse");
        actions.setVisibility(View.GONE);
        list.setAdapter(groupAdapter);
        groupAdapter.notifyDataSetChanged();
        emptyView.setText("Nothing here yet");
        emptyView.setVisibility(groups.isEmpty() ? View.VISIBLE : View.GONE);
        tabs.setVisibility(View.VISIBLE);
    }

    private void showSongs(Group g) {
        open = g;
        closeGroup.setEnabled(true);
        songs.clear();
        songs.addAll(g.songs);
        titleView.setText(g.title);
        actions.setVisibility(View.VISIBLE);
        tabs.setVisibility(View.GONE);
        list.setAdapter(songAdapter);
        songAdapter.notifyDataSetChanged();
        list.scrollToPosition(0);
        emptyView.setVisibility(View.GONE);
        updatePlaying();
    }

    private void play(int index, boolean shuffle) {
        if (songs.isEmpty() || controller == null) return;
        SongActions.playList(controller, songs, index, shuffle);
    }

    private void updatePlaying() {
        String id = null;
        if (controller != null && controller.getCurrentMediaItem() != null) {
            id = controller.getCurrentMediaItem().mediaId;
        }
        songAdapter.setPlayingId(id);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** One row per album / artist / folder: a cover (of its first song), the name and a second line. */
    private final class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.Holder> {
        final class Holder extends RecyclerView.ViewHolder {
            final ImageView art;
            final TextView name, sub;

            Holder(View v, ImageView art, TextView name, TextView sub) {
                super(v);
                this.art = art;
                this.name = name;
                this.sub = sub;
            }
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), dp(8), dp(18), dp(8));
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setBackgroundResource(android.R.drawable.list_selector_background);
            row.setClickable(true);

            ImageView art = new ImageView(row.getContext());
            art.setBackgroundResource(R.drawable.bg_art_small);
            art.setClipToOutline(true);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            row.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));

            LinearLayout texts = new LinearLayout(row.getContext());
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.setMarginStart(dp(14));
            row.addView(texts, tp);

            TextView name = new TextView(row.getContext());
            name.setTextSize(16);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setTextColor(MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurface));
            texts.addView(name);

            TextView sub = new TextView(row.getContext());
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
                if (p != RecyclerView.NO_POSITION) showSongs(groups.get(p));
            });
        }

        @Override
        public int getItemCount() {
            return groups.size();
        }
    }
}
