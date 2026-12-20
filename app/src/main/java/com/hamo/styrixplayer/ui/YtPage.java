package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListPopupWindow;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.session.MediaController;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.tabs.TabLayout;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Song;
import com.hamo.styrixplayer.yt.YtAuth;
import com.hamo.styrixplayer.yt.YtDownloads;
import com.hamo.styrixplayer.yt.YtItem;
import com.hamo.styrixplayer.yt.YtLikes;
import com.hamo.styrixplayer.yt.YtLocal;
import com.hamo.styrixplayer.yt.YtMusicApi;
import com.hamo.styrixplayer.yt.YtSaved;
import com.hamo.styrixplayer.yt.YouTubeResolver;
import com.hamo.styrixplayer.yt.YtTrack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The YouTube Music page inside the main screen (same family as Songs / Favorites / Playlists):
 * Home, Liked songs, Playlists and Search tabs, plus playlists and albums you can open and go back
 * from. Songs that exist on the phone play from the file.
 */
final class YtPage {

    interface Host {
        @Nullable MediaController controller();
        void setTitle(String title);
        void launchLogin();
        void openPlayer();
    }

    static final String ROOT_TITLE = "YouTube Music";
    private static final int TAB_HOME = 0, TAB_LIKED = 1, TAB_PLAYLISTS = 2, TAB_SEARCH = 3, TAB_SAVED = 4;

    private final Context app;
    private final Host host;
    private final List<YtItem> items = new ArrayList<>();
    private final Deque<String[]> stack = new ArrayDeque<>(); // {browseId, title}
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sugIo = Executors.newSingleThreadExecutor();   // guesses never wait behind a page load
    @Nullable private ListPopupWindow sugPopup;
    private Runnable sugTask;
    private int sugGen;
    private boolean sugSkip;                                                  // text set by us, don't suggest again

    private final TabLayout tabs;
    private final EditText searchInput;
    private final android.widget.HorizontalScrollView chipRow;
    private final android.widget.HorizontalScrollView listBar;
    private MaterialButton btnSave;
    private String filter = "all";
    private final MaterialButton signIn;
    private final ProgressBar progress;
    private final TextView empty;
    private final View emptyBox;
    private final ImageView emptyIcon;
    private final MaterialButton retry;
    private final PullRefreshLayout pull;
    private final ItemAdapter adapter = new ItemAdapter();

    private Map<String, Song> local = new HashMap<>();
    @Nullable private String playingId;
    private int generation;
    private int currentTab = TAB_HOME;
    private boolean loadedOnce;
    private boolean wasSignedIn;

    YtPage(Context context, View root, Host host) {
        this.app = context.getApplicationContext();
        this.host = host;
        tabs = root.findViewById(R.id.yt_tabs);
        searchInput = root.findViewById(R.id.yt_search);
        signIn = root.findViewById(R.id.yt_sign_in);
        chipRow = buildChips(context);
        listBar = buildListBar(context);
        progress = root.findViewById(R.id.yt_progress);
        empty = root.findViewById(R.id.yt_empty);
        emptyBox = root.findViewById(R.id.yt_state);
        emptyIcon = root.findViewById(R.id.yt_state_icon);
        retry = root.findViewById(R.id.yt_retry);
        pull = root.findViewById(R.id.yt_pull);

        RecyclerView list = root.findViewById(R.id.yt_list);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setAdapter(adapter);

        tabs.addTab(tabs.newTab().setText("Home"));
        tabs.addTab(tabs.newTab().setText("Liked songs"));
        tabs.addTab(tabs.newTab().setText("Playlists"));
        tabs.addTab(tabs.newTab().setText("Search"));
        tabs.addTab(tabs.newTab().setText("Saved"));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                currentTab = tab.getPosition();
                searchInput.setVisibility(currentTab == TAB_SEARCH ? View.VISIBLE : View.GONE);
                chipRow.setVisibility(currentTab == TAB_SEARCH ? View.VISIBLE : View.GONE);
                load();
                if (currentTab == TAB_SEARCH) searchInput.requestFocus();
            }

            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { load(); }
        });

        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                InputMethodManager imm = context.getSystemService(InputMethodManager.class);
                if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
                load();
                return true;
            }
            return false;
        });

        setupSearchBox(context);
        setupSuggestions(context);
        signIn.setOnClickListener(v -> host.launchLogin());
        retry.setOnClickListener(v -> load());
        pull.setOnRefreshListener(this::load);
        wasSignedIn = YtAuth.isSignedIn(app);
        updateChrome();
    }

    /** Magnifier at the start, a clear (x) at the end once something is typed. */
    private void setupSearchBox(Context context) {
        final int tint = com.google.android.material.color.MaterialColors.getColor(searchInput,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        final android.graphics.drawable.Drawable search = tinted(context, R.drawable.ic_search, tint);
        final android.graphics.drawable.Drawable close = tinted(context, R.drawable.ic_close, tint);
        searchInput.setCompoundDrawablePadding((int) (10 * context.getResources().getDisplayMetrics().density));
        searchInput.setCompoundDrawablesRelativeWithIntrinsicBounds(search, null, null, null);
        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                searchInput.setCompoundDrawablesRelativeWithIntrinsicBounds(search, null,
                        e.length() == 0 ? null : close, null);
            }
        });
        searchInput.setOnTouchListener((v, ev) -> {
            if (ev.getAction() != android.view.MotionEvent.ACTION_UP) return false;
            android.graphics.drawable.Drawable end = searchInput.getCompoundDrawablesRelative()[2];
            if (end == null) return false;
            boolean rtl = searchInput.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            boolean hit = rtl ? ev.getX() <= searchInput.getPaddingStart() + end.getIntrinsicWidth() + 16
                    : ev.getX() >= searchInput.getWidth() - searchInput.getPaddingEnd() - end.getIntrinsicWidth() - 16;
            if (!hit) return false;
            searchInput.setText("");
            return true;
        });
    }

    private static android.graphics.drawable.Drawable tinted(Context c, int res, int color) {
        android.graphics.drawable.Drawable d = androidx.core.content.ContextCompat.getDrawable(c, res).mutate();
        d.setBounds(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        androidx.core.graphics.drawable.DrawableCompat.setTint(d, color);
        return d;
    }

    // ---------- lifecycle hooks (called by MainActivity) ----------

    /** The page became visible. */
    void onShown() {
        host.setTitle(stack.isEmpty() ? ROOT_TITLE : stack.peek()[1]);
        if (!loadedOnce) load();
    }

    /** The activity resumed: pick up sign-in changes and new downloads. */
    void onResume() {
        boolean now = YtAuth.isSignedIn(app);
        if (now != wasSignedIn) {
            wasSignedIn = now;
            updateChrome();
            if (loadedOnce) load();
            return;
        }
        if (loadedOnce && !items.isEmpty()) refreshLocal();
    }

    /** The phone's library finished scanning: re-check which songs are already on it. */
    void onLibraryLoaded() {
        if (loadedOnce && !items.isEmpty()) refreshLocal();
    }

    /** Back inside the page: leaves an opened playlist. Returns false at the top level. */
    boolean back() {
        if (stack.isEmpty()) return false;
        stack.pop();
        updateChrome();
        host.setTitle(stack.isEmpty() ? ROOT_TITLE : stack.peek()[1]);
        load();
        return true;
    }

    void destroy() {
        generation++;
        io.shutdownNow();
    }

    // ---------- loading ----------

    private void updateChrome() {
        boolean root = stack.isEmpty();
        tabs.setVisibility(root ? View.VISIBLE : View.GONE);
        searchInput.setVisibility(root && currentTab == TAB_SEARCH ? View.VISIBLE : View.GONE);
        chipRow.setVisibility(root && currentTab == TAB_SEARCH ? View.VISIBLE : View.GONE);
        if (root) listBar.setVisibility(View.GONE);
        signIn.setVisibility(root && !YtAuth.isSignedIn(app) && currentTab != TAB_SAVED ? View.VISIBLE : View.GONE);
    }

    /** The All / Songs / Videos / Albums / Artists / Playlists chips under the search box. */
    private android.widget.HorizontalScrollView buildChips(Context ctx) {
        final String[][] defs = {{"All", "all"}, {"Songs", "songs"}, {"Videos", "videos"},
                {"Albums", "albums"}, {"Artists", "artists"}, {"Playlists", "playlists"}};
        float d = ctx.getResources().getDisplayMetrics().density;
        android.widget.HorizontalScrollView sv = new android.widget.HorizontalScrollView(ctx);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setVisibility(View.GONE);
        com.google.android.material.chip.ChipGroup group = new com.google.android.material.chip.ChipGroup(ctx);
        group.setSingleSelection(true);
        group.setSelectionRequired(true);
        group.setSingleLine(true);
        group.setPadding((int) (16 * d), 0, (int) (16 * d), (int) (4 * d));
        for (String[] def : defs) {
            com.google.android.material.chip.Chip chip = new com.google.android.material.chip.Chip(ctx);
            chip.setText(def[0]);
            chip.setCheckable(true);
            chip.setCheckedIconVisible(false);
            chip.setId(View.generateViewId());
            chip.setTag(def[1]);
            chip.setChecked(def[1].equals(filter));
            chip.setOnClickListener(v -> {
                String f = (String) v.getTag();
                if (f.equals(filter)) return;
                filter = f;
                if (stack.isEmpty() && currentTab == TAB_SEARCH
                        && !searchInput.getText().toString().trim().isEmpty()) load();
            });
            group.addView(chip);
        }
        sv.addView(group);
        ViewGroup parent = (ViewGroup) searchInput.getParent();
        parent.addView(sv, parent.indexOfChild(searchInput) + 1,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private static final String RECENT_PREF = "yt_recent_searches";

    private List<String> recents() {
        List<String> out = new ArrayList<>();
        String raw = app.getSharedPreferences("yt_search", Context.MODE_PRIVATE).getString(RECENT_PREF, "");
        for (String s : raw.split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    private void saveRecent(String q) {
        if (q.isEmpty()) return;
        List<String> all = recents();
        all.remove(q);
        all.add(0, q);
        while (all.size() > 8) all.remove(all.size() - 1);
        app.getSharedPreferences("yt_search", Context.MODE_PRIVATE).edit()
                .putString(RECENT_PREF, android.text.TextUtils.join("\n", all)).apply();
    }

    /** Guesses under the search box while typing (your recent searches when it is empty). */
    private void setupSuggestions(Context context) {
        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                if (sugSkip) return;
                scheduleSuggestions(e.toString().trim());
            }
        });
        searchInput.setOnFocusChangeListener((v, focused) -> {
            if (focused && currentTab == TAB_SEARCH && stack.isEmpty()
                    && searchInput.getText().toString().trim().isEmpty()) {
                scheduleSuggestions("");
            } else if (!focused) {
                dismissSuggestions();
            }
        });
    }

    private void scheduleSuggestions(String text) {
        if (sugTask != null) main.removeCallbacks(sugTask);
        final int gen = ++sugGen;
        if (currentTab != TAB_SEARCH || !stack.isEmpty() || !searchInput.hasFocus()) {
            dismissSuggestions();
            return;
        }
        if (text.isEmpty()) {
            showSuggestions(recents(), true);
            return;
        }
        sugTask = () -> sugIo.execute(() -> {
            List<String> got;
            try {
                got = YtMusicApi.suggestions(app, text);
            } catch (Exception e) {
                return;   // no guesses is fine, the search itself still works
            }
            final List<String> list = got;
            main.post(() -> {
                if (gen == sugGen) showSuggestions(list, false);
            });
        });
        main.postDelayed(sugTask, 220);
    }

    private void showSuggestions(List<String> list, boolean recent) {
        if (list.isEmpty() || !searchInput.hasFocus() || currentTab != TAB_SEARCH) {
            dismissSuggestions();
            return;
        }
        final Context ctx = searchInput.getContext();
        final float d = ctx.getResources().getDisplayMetrics().density;
        final int ink = com.google.android.material.color.MaterialColors.getColor(searchInput,
                com.google.android.material.R.attr.colorOnSurface);
        final int soft = com.google.android.material.color.MaterialColors.getColor(searchInput,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        final int surface = com.google.android.material.color.MaterialColors.getColor(searchInput,
                com.google.android.material.R.attr.colorSurfaceContainerHigh, 0xFF2B2B2B);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(ctx, 0, list) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convert, @NonNull ViewGroup parent) {
                TextView t = convert instanceof TextView ? (TextView) convert : new TextView(ctx);
                t.setText(getItem(position));
                t.setTextColor(ink);
                t.setTextSize(16);
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.setGravity(android.view.Gravity.CENTER_VERTICAL);
                t.setMinHeight((int) (48 * d));
                t.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
                android.graphics.drawable.Drawable ic = ctx.getDrawable(R.drawable.ic_search);
                if (ic != null) {
                    ic = ic.mutate();
                    ic.setTint(soft);
                    ic.setBounds(0, 0, (int) (20 * d), (int) (20 * d));
                    t.setCompoundDrawablesRelative(ic, null, null, null);
                    t.setCompoundDrawablePadding((int) (14 * d));
                }
                return t;
            }
        };
        if (sugPopup == null) {
            sugPopup = new ListPopupWindow(ctx);
            sugPopup.setAnchorView(searchInput);
            sugPopup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NEEDED);   // keyboard stays open
            sugPopup.setOnItemClickListener((p, v, pos, id) -> {
                Object o = p.getItemAtPosition(pos);
                if (o == null) return;
                sugSkip = true;
                searchInput.setText(o.toString());
                searchInput.setSelection(searchInput.length());
                sugSkip = false;
                dismissSuggestions();
                InputMethodManager imm = ctx.getSystemService(InputMethodManager.class);
                if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
                load();
            });
        }
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(surface);
        bg.setCornerRadius(20 * d);
        sugPopup.setBackgroundDrawable(bg);
        sugPopup.setAdapter(ad);
        sugPopup.setWidth(searchInput.getWidth());
        sugPopup.setHeight(Math.min((int) (48 * d) * list.size() + (int) (8 * d), (int) (330 * d)));
        if (!sugPopup.isShowing()) sugPopup.show();
        else sugPopup.show();   // refreshes the size and the rows
        if (sugPopup.getListView() != null) sugPopup.getListView().setVerticalScrollBarEnabled(false);
    }

    private void dismissSuggestions() {
        if (sugTask != null) main.removeCallbacks(sugTask);
        sugGen++;
        if (sugPopup != null && sugPopup.isShowing()) sugPopup.dismiss();
    }

    private void load() {
        loadedOnce = true;
        dismissSuggestions();
        final int gen = ++generation;
        final boolean signedIn = YtAuth.isSignedIn(app);
        final String query = searchInput.getText().toString().trim();
        final String browseId = stack.isEmpty() ? null : stack.peek()[0];
        final int tab = currentTab;
        final String filterNow = filter;

        if (browseId == null && tab == TAB_SAVED) {
            showSavedFolders();
            return;
        }
        if (browseId == null && (tab == TAB_LIKED || tab == TAB_PLAYLISTS) && !signedIn) {
            show(new ArrayList<>(), new HashMap<>(), "Sign in with your Google account to see your library here.");
            return;
        }
        if (browseId == null && tab == TAB_SEARCH && query.isEmpty()) {
            show(new ArrayList<>(), new HashMap<>(), "Type a song or artist and press search, or paste a YouTube link.");
            return;
        }
        if (browseId == null && tab == TAB_SEARCH) {
            // a pasted playlist link opens that playlist right here
            final String listId = playlistIdFrom(query);
            if (listId != null) {
                sugSkip = true;
                searchInput.setText("");
                sugSkip = false;
                stack.push(new String[]{"VL" + listId, "YouTube playlist"});
                updateChrome();
                host.setTitle("YouTube playlist");
                load();
                return;
            }
        }
        final boolean videoLink = browseId == null && tab == TAB_SEARCH && query.contains("youtu")
                && YouTubeResolver.parseVideoId(query) != null;

        if (browseId == null && tab == TAB_SEARCH) saveRecent(query);

        emptyBox.setVisibility(View.GONE);
        listBar.setVisibility(View.GONE);
        if (!pull.isRefreshing()) {
            items.clear();
            adapter.notifyDataSetChanged();
            progress.setVisibility(View.VISIBLE);
        }

        io.execute(() -> {
            List<YtItem> result = null;
            String error = null;
            try {
                if (browseId != null && browseId.startsWith(YtSaved.ID_PREFIX)) result = savedItems(browseId);
                else if (browseId != null) result = YtMusicApi.playlist(app, browseId);
                else if (videoLink) result = linkedVideo(query);
                else if (tab == TAB_HOME) result = YtMusicApi.home(app);
                else if (tab == TAB_LIKED) result = YtMusicApi.liked(app);
                else if (tab == TAB_PLAYLISTS) result = YtMusicApi.libraryPlaylists(app);
                else if (!"all".equals(filterNow)) result = YtMusicApi.searchFiltered(app, query, filterNow);
                else result = YtMusicApi.searchAll(app, query);
            } catch (Exception e) {
                error = friendly(e);
            }
            final List<YtItem> r = result;
            final String err = error;
            final Map<String, Song> found = new HashMap<>();
            if (r != null) {
                List<YtTrack> tracks = new ArrayList<>();
                List<String> ids = new ArrayList<>();
                for (YtItem i : r) {
                    if (!i.isSong()) continue;
                    tracks.add(i.track);
                    ids.add(i.track.videoId);
                }
                found.putAll(YtLocal.match(app, tracks));
                if (browseId == null && tab == TAB_LIKED) YtLikes.replaceAll(app, ids);
            }
            main.post(() -> {
                if (gen != generation) return;
                pull.setRefreshing(false);
                if (err != null) {
                    show(new ArrayList<>(), found, err);
                    emptyIcon.setVisibility(View.VISIBLE);
                    retry.setVisibility(View.VISIBLE);
                } else {
                    show(r, found, r.isEmpty() ? "Nothing here yet." : null);
                }
            });
        });
    }

    private void refreshLocal() {
        final int gen = generation;
        final List<YtTrack> tracks = new ArrayList<>();
        for (YtItem i : items) if (i.isSong()) tracks.add(i.track);
        io.execute(() -> {
            final Map<String, Song> found = YtLocal.match(app, tracks);
            main.post(() -> {
                if (gen != generation) return;
                local = found;
                adapter.notifyDataSetChanged();
            });
        });
    }

    private void show(List<YtItem> list, Map<String, Song> found, @Nullable String message) {
        progress.setVisibility(View.GONE);
        pull.setRefreshing(false);
        local = found;
        items.clear();
        items.addAll(list);
        adapter.notifyDataSetChanged();
        empty.setText(message);
        emptyIcon.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        emptyBox.setVisibility(message == null ? View.GONE : View.VISIBLE);
        updateListBar();
    }

    /** A calm sentence instead of a raw exception message. */
    private static String friendly(Exception e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        Throwable t = e;
        boolean net = false;
        while (t != null) {
            if (t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException
                    || t instanceof java.net.SocketTimeoutException || t instanceof javax.net.ssl.SSLException) {
                net = true;
            }
            t = t.getCause();
        }
        String low = m.toLowerCase(Locale.ROOT);
        if (net || low.contains("unable to resolve host") || low.contains("no address associated")
                || low.contains("timeout") || low.contains("timed out") || low.contains("failed to connect")
                || low.contains("network is unreachable")) {
            return "You're offline\nCheck your connection, then try again. Songs on your phone still play.";
        }
        return "Couldn't load YouTube Music\nSomething went wrong on the way. Try again in a moment.";
    }

    /** The media id of the song that is playing now (null if none): its row gets the color wash. */
    void setPlayingId(@Nullable String id) {
        if ((id == null && playingId == null) || (id != null && id.equals(playingId))) return;
        playingId = id;
        adapter.notifyDataSetChanged();
    }

    private boolean isPlaying(YtItem it) {
        if (playingId == null || !it.isSong()) return false;
        if (playingId.equals(it.track.mediaId())) return true;
        Song s = local.get(it.track.videoId); // playing from the copy on the phone
        return s != null && playingId.equals(String.valueOf(s.id));
    }

    // ---------- pasted links ----------

    /** The playlist id inside a pasted YouTube link (or a bare playlist id), or null. */
    @Nullable
    private static String playlistIdFrom(String text) {
        if (text == null) return null;
        final String t = text.trim();
        if (t.isEmpty() || t.indexOf(' ') >= 0) return null;
        if (t.contains("youtu")) {
            try {
                final String list = Uri.parse(t).getQueryParameter("list");
                if (list != null && list.length() >= 10 && !list.startsWith("RD")) return list;
            } catch (Exception ignored) {
                // not a link we can read
            }
            return null;
        }
        if (t.matches("^(PL|OLAK5uy_)[A-Za-z0-9_-]{10,}$")) return t;
        return null;
    }

    /** One pasted video link shown as a single song, ready to play or download. */
    private List<YtItem> linkedVideo(String link) throws java.io.IOException {
        final YouTubeResolver.Info info = YouTubeResolver.resolve(link);
        final YtTrack t = new YtTrack(info.videoId, info.title, info.author, "", info.durationSec * 1000L,
                info.coverUrl != null ? info.coverUrl : info.thumbUrl);
        final List<YtItem> out = new ArrayList<>();
        out.add(YtItem.song(t));
        return out;
    }

    // ---------- saved playlists ----------

    private void showSavedFolders() {
        final List<YtItem> list = new ArrayList<>();
        for (YtSaved.Entry e : YtSaved.all(app)) {
            final String sub = e.tracksSaved ? e.tracks.size() + " songs saved on your phone" : "Link only \u00B7 always up to date";
            final String thumb = e.tracksSaved && !e.tracks.isEmpty() ? e.tracks.get(0).thumbUrl : null;
            list.add(YtItem.folder(YtSaved.ID_PREFIX + e.id, e.name, sub, thumb));
        }
        show(list, new HashMap<>(), list.isEmpty()
                ? "Nothing saved yet. Open a playlist (or paste a YouTube playlist link in Search) and tap Save."
                : null);
    }

    /** The songs of a saved list: the stored ones, or fetched live for a link-only list. */
    private List<YtItem> savedItems(String savedBrowseId) throws java.io.IOException {
        final YtSaved.Entry e = YtSaved.get(app, savedBrowseId.substring(YtSaved.ID_PREFIX.length()));
        final List<YtItem> out = new ArrayList<>();
        if (e == null) return out;
        if (e.tracksSaved) {
            for (YtTrack t : e.tracks) out.add(YtItem.song(t));
            return out;
        }
        if (e.browseId == null) return out;
        return YtMusicApi.playlist(app, e.browseId);
    }

    private static List<YtTrack> tracksOf(List<YtItem> items) {
        final List<YtTrack> out = new ArrayList<>();
        for (YtItem i : items) if (i.isSong()) out.add(i.track);
        return out;
    }

    private void savedMenu(View anchor, final YtItem folder) {
        final String id = folder.browseId.substring(YtSaved.ID_PREFIX.length());
        final YtSaved.Entry e = YtSaved.get(app, id);
        if (e == null) return;
        final android.app.Activity act = YtLinkSheet.activityOf(anchor.getContext());
        if (act == null) return;
        final String url = com.hamo.styrixplayer.yt.YtLinks.playlistUrl(e.browseId);
        ThemedPopupMenu pm = new ThemedPopupMenu(anchor.getContext(), anchor);
        pm.getMenu().add(0, 1, 0, "Download all");
        pm.getMenu().add(0, 2, 1, "Rename");
        if (e.browseId != null) {
            pm.getMenu().add(0, 3, 2, e.tracksSaved ? "Refresh songs from YouTube" : "Keep all songs on this phone");
            if (e.tracksSaved) pm.getMenu().add(0, 4, 3, "Keep the link only");
        }
        if (url != null) pm.getMenu().add(0, 5, 4, "Share link");
        pm.getMenu().add(0, 6, 5, "Remove from saved");
        pm.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 1:
                    Toast.makeText(app, "Loading\u2026", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        try {
                            final List<YtTrack> tracks = tracksOf(savedItems(folder.browseId));
                            act.runOnUiThread(() -> {
                                if (tracks.isEmpty()) {
                                    Toast.makeText(app, "No songs found here", Toast.LENGTH_SHORT).show();
                                } else {
                                    YtLinkSheet.downloadAll(act, e.name, tracks);
                                }
                            });
                        } catch (Exception ex) {
                            act.runOnUiThread(() -> Toast.makeText(app, "Couldn't load this playlist",
                                    Toast.LENGTH_LONG).show());
                        }
                    }, "yt-saved-dl").start();
                    break;
                case 2:
                    SongActions.promptName(act, "Rename", e.name, name -> {
                        YtSaved.rename(app, id, name);
                        load();
                    });
                    break;
                case 3:
                    Toast.makeText(app, "Loading\u2026", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        try {
                            final List<YtTrack> tracks = tracksOf(YtMusicApi.playlist(app, e.browseId));
                            act.runOnUiThread(() -> {
                                if (tracks.isEmpty()) {
                                    Toast.makeText(app, "Couldn't get any songs. The playlist may be private now.",
                                            Toast.LENGTH_LONG).show();
                                    return;
                                }
                                YtSaved.setTracks(app, id, tracks);
                                Toast.makeText(app, tracks.size() + " songs saved on this phone", Toast.LENGTH_SHORT).show();
                                load();
                            });
                        } catch (Exception ex) {
                            act.runOnUiThread(() -> Toast.makeText(app, "Couldn't load this playlist",
                                    Toast.LENGTH_LONG).show());
                        }
                    }, "yt-saved-refresh").start();
                    break;
                case 4:
                    YtSaved.dropTracks(app, id);
                    load();
                    break;
                case 5:
                    com.hamo.styrixplayer.yt.YtLinks.shareText(anchor.getContext(), e.name + "\n" + url);
                    break;
                default:
                    new ThemedDialogBuilder(act)
                            .setTitle("Remove \"" + e.name + "\"?")
                            .setMessage("Only the saved entry goes. Downloaded songs stay on your phone.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Remove", (d, w) -> {
                                YtSaved.remove(app, id);
                                load();
                            })
                            .show();
                    break;
            }
            return true;
        });
        pm.show();
    }

    // ---------- the bar over an opened playlist: play, shuffle, download, save ----------

    private android.widget.HorizontalScrollView buildListBar(Context ctx) {
        final float d = ctx.getResources().getDisplayMetrics().density;
        final android.widget.HorizontalScrollView sv = new android.widget.HorizontalScrollView(ctx);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setVisibility(View.GONE);
        final android.widget.LinearLayout row = new android.widget.LinearLayout(ctx);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setPadding((int) (16 * d), (int) (4 * d), (int) (16 * d), (int) (8 * d));
        row.addView(barButton(ctx, "Play", v -> playOpened(false)));
        row.addView(barButton(ctx, "Shuffle", v -> playOpened(true)));
        row.addView(barButton(ctx, "Download all", v -> {
            final android.app.Activity act = YtLinkSheet.activityOf(v.getContext());
            final List<YtTrack> tracks = tracksOf(items);
            if (act != null && !tracks.isEmpty()) {
                YtLinkSheet.downloadAll(act, stack.isEmpty() ? "YouTube playlist" : stack.peek()[1], tracks);
            }
        }));
        btnSave = barButton(ctx, "Save", v -> askSave(v.getContext()));
        row.addView(btnSave);
        sv.addView(row);
        final ViewGroup parent = (ViewGroup) searchInput.getParent();
        parent.addView(sv, parent.indexOfChild(chipRow) + 1,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private MaterialButton barButton(Context ctx, String text, View.OnClickListener l) {
        final float d = ctx.getResources().getDisplayMetrics().density;
        final MaterialButton b = new MaterialButton(ctx, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        final android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd((int) (8 * d));
        b.setLayoutParams(lp);
        return b;
    }

    /** Shows the bar when a list of songs is open (not an artist page), and says whether it is saved already. */
    private void updateListBar() {
        if (stack.isEmpty()) {
            listBar.setVisibility(View.GONE);
            return;
        }
        final String id = stack.peek()[0];
        boolean songs = false;
        for (YtItem i : items) if (i.isSong()) { songs = true; break; }
        listBar.setVisibility(songs && !id.startsWith("UC") && !id.startsWith("radio:") ? View.VISIBLE : View.GONE);
        final boolean canSave = !id.startsWith(YtSaved.ID_PREFIX) && !id.startsWith("radio:");
        btnSave.setVisibility(canSave ? View.VISIBLE : View.GONE);
        final boolean already = YtSaved.hasSource(app, id);
        btnSave.setText(already ? "Saved" : "Save");
        btnSave.setEnabled(!already);
    }

    private void playOpened(boolean shuffle) {
        final MediaController c = host.controller();
        if (c == null) {
            Toast.makeText(app, R.string.not_ready, Toast.LENGTH_SHORT).show();
            return;
        }
        final List<MediaItem> queue = new ArrayList<>();
        for (YtItem it : items) if (it.isSong()) queue.add(YtLocal.itemFor(it.track, local));
        if (queue.isEmpty()) return;
        c.setShuffleModeEnabled(shuffle);
        c.setMediaItems(queue, 0, 0);
        c.prepare();
        c.play();
    }

    /** Link only, or all the songs. */
    private void askSave(Context ctx) {
        final android.app.Activity act = YtLinkSheet.activityOf(ctx);
        if (act == null || stack.isEmpty()) return;
        final String browseId = stack.peek()[0];
        final List<YtTrack> tracks = tracksOf(items);
        final android.widget.EditText input = new android.widget.EditText(act);
        input.setSingleLine();
        input.setText(stack.peek()[1]);
        input.setSelection(input.length());
        input.setHint("Name");
        final android.widget.FrameLayout box = new android.widget.FrameLayout(act);
        final int pad = (int) (24 * act.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input);
        final android.widget.LinearLayout col = new android.widget.LinearLayout(act);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        final TextView info = new TextView(act);
        info.setPadding(pad, pad / 2, pad, 0);
        info.setText("All songs keeps the list on your phone: it opens at once and still works if the playlist is "
                + "made private or deleted later.\n\nLink only keeps just the address: it always shows the latest "
                + "songs, but needs the playlist to stay public.");
        col.addView(info);
        col.addView(box);
        new ThemedDialogBuilder(act)
                .setTitle("Save this playlist")
                .setView(col)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Link only", (d, w) -> {
                    YtSaved.add(app, nameOf(input), browseId, false, tracks);
                    Toast.makeText(app, "Saved the link", Toast.LENGTH_SHORT).show();
                    updateListBar();
                })
                .setPositiveButton("All songs", (d, w) -> {
                    YtSaved.add(app, nameOf(input), browseId, true, tracks);
                    Toast.makeText(app, "Saved " + tracks.size() + " songs", Toast.LENGTH_SHORT).show();
                    updateListBar();
                })
                .show();
    }

    private String nameOf(android.widget.EditText input) {
        final String n = input.getText().toString().trim();
        return n.isEmpty() ? "YouTube playlist" : n;
    }

    // ---------- playback ----------

    private void onItemClick(int position) {
        YtItem item = items.get(position);
        if (item.isHeader()) return;
        if (!item.isSong()) {
            stack.push(new String[]{item.browseId, item.title});
            updateChrome();
            host.setTitle(item.title);
            load();
            return;
        }
        MediaController c = host.controller();
        if (c == null) {
            Toast.makeText(app, R.string.not_ready, Toast.LENGTH_SHORT).show();
            return;
        }
        MediaItem now = c.getCurrentMediaItem();
        if (now != null && isPlaying(item)) {
            host.openPlayer(); // already playing this one: just open it
            return;
        }
        List<MediaItem> queue = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < items.size(); i++) {
            YtItem it = items.get(i);
            if (!it.isSong()) continue;
            if (i == position) start = queue.size();
            queue.add(YtLocal.itemFor(it.track, local)); // the file on the phone when there is one
        }
        c.setMediaItems(queue, start, 0);
        c.prepare();
        c.play();
    }

    private void onItemLongClick(int position, View anchor) {
        final YtItem item = items.get(position);
        if (!item.isSong() && item.browseId != null && item.browseId.startsWith(YtSaved.ID_PREFIX)) {
            savedMenu(anchor, item);
            return;
        }
        if (!item.isSong()) {
            if (item.browseId == null || item.browseId.startsWith("UC")
                    || item.browseId.startsWith("radio:") || item.isHeader()) return;
            final String url = com.hamo.styrixplayer.yt.YtLinks.playlistUrl(item.browseId);
            ThemedPopupMenu pp = new ThemedPopupMenu(anchor.getContext(), anchor);
            pp.getMenu().add(0, 2, 0, "Download all");
            if (url != null) pp.getMenu().add(0, 1, 1, "Share playlist");
            pp.setOnMenuItemClickListener(mi -> {
                if (mi.getItemId() == 1 && url != null) {
                    com.hamo.styrixplayer.yt.YtLinks.shareText(anchor.getContext(), item.title + "\n" + url);
                    return true;
                }
                final android.app.Activity act = YtLinkSheet.activityOf(anchor.getContext());
                if (act == null) return true;
                Toast.makeText(app, "Loading playlist\u2026", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    try {
                        final List<com.hamo.styrixplayer.yt.YtTrack> tracks = new ArrayList<>();
                        for (YtItem it : YtMusicApi.playlist(app, item.browseId)) {
                            if (it.isSong()) tracks.add(it.track);
                        }
                        act.runOnUiThread(() -> {
                            if (tracks.isEmpty()) {
                                Toast.makeText(app, "No songs found here", Toast.LENGTH_SHORT).show();
                            } else {
                                YtLinkSheet.downloadAll(act, item.title, tracks);
                            }
                        });
                    } catch (Exception e) {
                        act.runOnUiThread(() -> Toast.makeText(app, "Couldn't load this playlist",
                                Toast.LENGTH_LONG).show());
                    }
                }, "yt-dl-folder").start();
                return true;
            });
            pp.show();
            return;
        }
        ThemedPopupMenu pm = new ThemedPopupMenu(anchor.getContext(), anchor);
        pm.getMenu().add(0, 1, 0, "Play next");
        pm.getMenu().add(0, 2, 1, "Add to queue");
        if (!local.containsKey(item.track.videoId)) pm.getMenu().add(0, 3, 2, "Download to phone");
        pm.getMenu().add(0, 4, 3, "Share");
        final List<com.hamo.styrixplayer.yt.YtTrack> shown = new ArrayList<>();
        if (!stack.isEmpty()) {
            for (YtItem it : items) if (it.isSong()) shown.add(it.track);
            if (shown.size() > 1) pm.getMenu().add(0, 5, 4, "Download all " + shown.size() + " songs");
        }
        pm.setOnMenuItemClickListener(mi -> {
            if (mi.getItemId() == 5) {
                final android.app.Activity act = YtLinkSheet.activityOf(anchor.getContext());
                if (act != null) YtLinkSheet.downloadAll(act, stack.peek()[1], shown);
                return true;
            }
            if (mi.getItemId() == 4) {
                com.hamo.styrixplayer.yt.YtLinks.shareText(anchor.getContext(),
                        com.hamo.styrixplayer.yt.YtLinks.songText(item.track.title, item.track.artist,
                                item.track.videoId));
                return true;
            }
            if (mi.getItemId() == 3) {
                YtDownloads.start(app, item.track.videoId, item.track.title, item.track.artist,
                        item.track.thumbUrl);
                return true;
            }
            MediaController c = host.controller();
            if (c == null) {
                Toast.makeText(app, R.string.not_ready, Toast.LENGTH_SHORT).show();
                return true;
            }
            MediaItem mi2 = YtLocal.itemFor(item.track, local);
            if (c.getMediaItemCount() == 0) {
                c.setMediaItem(mi2);
                c.prepare();
                c.play();
            } else if (mi.getItemId() == 1) {
                c.addMediaItem(c.getCurrentMediaItemIndex() + 1, mi2);
                Toast.makeText(app, "Playing next", Toast.LENGTH_SHORT).show();
            } else {
                c.addMediaItem(mi2);
                Toast.makeText(app, "Added to queue", Toast.LENGTH_SHORT).show();
            }
            return true;
        });
        pm.show();
    }

    // ---------- list ----------

    private final class ItemAdapter extends RecyclerView.Adapter<ItemAdapter.Holder> {

        @Override
        public int getItemViewType(int position) {
            YtItem it = items.get(position);
            return it.isHeader() ? 1 : it.top ? 2 : 0;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(viewType == 1 ? R.layout.item_section_header
                                    : viewType == 2 ? R.layout.item_yt_top : R.layout.item_song,
                            parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            YtItem it = items.get(position);
            h.title.setText(it.title);
            if (it.isHeader()) return;
            boolean playing = isPlaying(it);
            h.title.setTextColor(playing
                    ? com.google.android.material.color.MaterialColors.getColor(h.itemView,
                            com.google.android.material.R.attr.colorPrimary)
                    : com.google.android.material.color.MaterialColors.getColor(h.itemView,
                            com.google.android.material.R.attr.colorOnSurface));
            h.title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", playing ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
            h.itemView.setBackgroundResource(playing ? R.drawable.bg_song_row_playing : R.drawable.bg_song_row);
            boolean offline = it.isSong() && local.containsKey(it.track.videoId);
            h.subtitle.setText(offline ? it.subtitle + " • On phone" : it.subtitle);
            if (it.isSong() && it.track.video) {
                videoPill(h.tags);
                h.tags.setVisibility(View.VISIBLE);
            } else {
                h.tags.setVisibility(View.GONE);
            }
            View playButton = h.itemView.findViewById(R.id.yt_top_play);
            if (playButton != null) {
                playButton.setOnClickListener(v -> h.itemView.performClick());
            }
            long ms = it.isSong() ? it.track.durationMs : 0;
            h.duration.setText(!it.isSong() ? "›" : ms > 0 ? formatTime(ms) : "");
            String key = it.isSong() ? it.track.mediaId() : "b:" + it.browseId;
            ArtLoader.load(h.itemView.getContext(), key.hashCode(), null,
                    it.thumbUrl == null ? null : Uri.parse(it.thumbUrl), h.art, it.top ? 288 : 144,
                    R.drawable.ic_art_placeholder);
            h.itemView.setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) onItemClick(p);
            });
            h.itemView.setOnLongClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p == RecyclerView.NO_POSITION) return false;
                onItemLongClick(p, v);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ImageView art;
            final TextView title, subtitle, tags, duration;

            Holder(View v) {
                super(v);
                art = v.findViewById(R.id.song_art);
                title = v.findViewById(R.id.song_title);
                subtitle = v.findViewById(R.id.song_subtitle);
                tags = v.findViewById(R.id.song_tags);
                duration = v.findViewById(R.id.song_duration);
            }
        }
    }

    /** The small "VIDEO" pill under a result that is a music video / upload and not an audio track. */
    static void videoPill(TextView tv) {
        android.content.Context c = tv.getContext();
        float d = c.getResources().getDisplayMetrics().density;
        int fill = com.google.android.material.color.MaterialColors.getColor(tv,
                com.google.android.material.R.attr.colorSecondaryContainer, 0xFF3C4050);
        int ink = com.google.android.material.color.MaterialColors.getColor(tv,
                com.google.android.material.R.attr.colorOnSecondaryContainer, 0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(8 * d);
        tv.setBackground(bg);
        tv.setTag("video_pill");
        tv.setText("VIDEO");
        tv.setTextColor(ink);
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setLetterSpacing(0.08f);
        tv.setPadding(Math.round(8 * d), Math.round(2 * d), Math.round(8 * d), Math.round(2 * d));
        ViewGroup.LayoutParams lp = tv.getLayoutParams();
        if (lp != null && lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            tv.setLayoutParams(lp);
        }
    }

    private static String formatTime(long ms) {
        long total = ms / 1000;
        return String.format(Locale.getDefault(), "%d:%02d", total / 60, total % 60);
    }
}
