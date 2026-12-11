package com.moa.player;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.SearchView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Videos inside one folder. */
public class VideoListActivity extends BaseLibraryActivity {
    public static final String EXTRA_FOLDER = "folder";
    public static final String EXTRA_NAME = "name";

    private String folderPath;
    private List<VideoItem> videos = new ArrayList<>();
    private String query = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean firstResume = true;
    private MenuItem viewItem;
    /** Lists are shown in the order they were read: an older read finishing late is dropped. */
    private final AtomicInteger readSeq = new AtomicInteger();
    private int shownSeq;
    private int plainLoads;   // reads under way that show the round progress in the middle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        folderPath = getIntent().getStringExtra(EXTRA_FOLDER);
        String name = getIntent().getStringExtra(EXTRA_NAME);
        if (folderPath == null) {
            finish();
            return;
        }
        toolbar.setTitle(name != null ? name : folderPath);
        toolbar.setNavigationIcon(R.drawable.ic_back);
        toolbar.setNavigationOnClickListener(v -> finish());
        grid.setAdapter(videoAdapter);
        grid.setOnItemClickListener((parent, view, pos, id) -> {
            if (!onVideoTapWhileSelecting(pos)) PlayerActivity.play(this, videoAdapter.getItems(), pos, false);
        });
        // long press selects (MX Player style): several files can then be moved, marked, deleted…
        grid.setOnItemLongClickListener((parent, view, pos, id) -> {
            onVideoLongPress(pos);
            return true;
        });
        fab.setOnClickListener(v -> playLastInFolder());
        List<VideoItem> cached = MediaRepo.cached();
        if (cached != null) {
            videos = MediaRepo.inFolder(cached, folderPath);
            refreshHistory();
            rebuild();
        } else {
            reload();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (firstResume) {
            firstResume = false;
        } else {
            refreshHistory();
            rebuild();
        }
    }

    @Override
    protected boolean showingVideoGrid() {
        return "grid".equals(Prefs.str(this, Prefs.VIEW, "list"));
    }

    @Override
    protected void load(final boolean deep) {
        if (folderPath == null) {
            if (deep) refreshDone();
            return;
        }
        if (!deep) {
            plainLoads++;
            progress.setVisibility(View.VISIBLE);
        }
        final Context app = getApplicationContext();
        final String folder = folderPath;
        new Thread(() -> {
            List<VideoItem> list = null;
            Map<String, HistoryDb.Entry> h = null;
            try {
                List<VideoItem> all = MediaRepo.load(app);
                if (deep) all = MediaRepo.syncWithStorage(app, all, folder);
                list = MediaRepo.inFolder(all, folder);
                h = HistoryDb.get(app).all();
            } catch (RuntimeException e) {
                Log.w("VideoListActivity", "load failed", e);
            }
            final int seq = readSeq.incrementAndGet();
            final List<VideoItem> fl = list;
            final Map<String, HistoryDb.Entry> fh = h;
            ui.post(() -> {
                if (deep) refreshDone();
                else plainLoads--;
                if (isDestroyed()) return;
                if (plainLoads <= 0) progress.setVisibility(View.GONE);
                if (fl == null || fh == null || seq < shownSeq) return;
                shownSeq = seq;
                videos = fl;
                history = fh;
                videoAdapter.setHistory(fh);
                rebuild();
            });
        }, deep ? "media-refresh" : "media-load").start();
    }

    @Override
    protected void onSortChanged() {
        rebuild();
    }

    private void rebuild() {
        List<VideoItem> shown = query.isEmpty() ? new ArrayList<>(videos) : MediaRepo.search(videos, query);
        MediaRepo.sortVideos(shown, sortBy(), sortDesc());
        videoAdapter.setGrid(showingVideoGrid());
        videoAdapter.setItems(shown);
        VideoItem last = lastInFolder();
        videoAdapter.setLastKey(last != null ? last.key() : null);
        syncSelection();
        applyColumns();
        toolbar.setSubtitle("동영상 " + videos.size() + "개");
        if (shown.isEmpty()) showEmpty(query.isEmpty() ? getString(R.string.no_videos) : "검색 결과가 없습니다", false);
        else hideEmpty();
        updateFab();
    }

    @Override
    protected void onHistoryChanged() {
        rebuild();
    }

    @Override
    protected void onSelectionModeChanged(boolean on) {
        updateFab();
    }

    private VideoItem lastInFolder() {
        VideoItem best = null;
        long bestT = 0;
        for (VideoItem v : videoAdapter.getItems()) {
            HistoryDb.Entry e = history.get(v.key());
            if (e != null && e.lastPlayed > bestT) {
                bestT = e.lastPlayed;
                best = v;
            }
        }
        return best;
    }

    private void updateFab() {
        fab.setVisibility(lastInFolder() != null && !selecting() ? View.VISIBLE : View.GONE);
    }

    private void playLastInFolder() {
        VideoItem v = lastInFolder();
        if (v == null) return;
        List<VideoItem> items = videoAdapter.getItems();
        PlayerActivity.play(this, items, items.indexOf(v), false);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        MenuItem si = menu.findItem(R.id.m_search);
        SearchView sv = (SearchView) si.getActionView();
        if (sv != null) {
            sv.setQueryHint(getString(R.string.search_hint));
            sv.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                @Override public boolean onQueryTextSubmit(String q) { sv.clearFocus(); return true; }
                @Override public boolean onQueryTextChange(String q) {
                    query = q == null ? "" : q.trim();
                    rebuild();
                    return true;
                }
            });
        }
        viewItem = menu.findItem(R.id.m_view);
        viewItem.setIcon(showingVideoGrid() ? R.drawable.ic_list : R.drawable.ic_grid);
        menu.findItem(R.id.m_network).setVisible(false);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.m_sort) {
            showSortDialog();
        } else if (id == R.id.m_view) {
            Prefs.put(this, Prefs.VIEW, showingVideoGrid() ? "list" : "grid");
            if (viewItem != null) viewItem.setIcon(showingVideoGrid() ? R.drawable.ic_list : R.drawable.ic_grid);
            rebuild();
        } else if (id == R.id.m_refresh) {
            refreshFromMenu();
        } else if (id == R.id.m_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }
}
