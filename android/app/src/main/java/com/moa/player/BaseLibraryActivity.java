package com.moa.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Menu;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toolbar;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared toolbar, list, sorting, multi-select and file actions for the two library screens. */
public abstract class BaseLibraryActivity extends Activity {
    protected static final int REQ_DELETE = 41;
    protected static final int REQ_WRITE = 42;
    protected static final int REQ_DELETE_FOLDER = 43;

    protected Toolbar toolbar;
    protected GridView grid;
    protected View empty;
    protected TextView emptyText;
    protected Button emptyButton;
    protected ProgressBar progress;
    protected ImageButton fab;
    protected PullRefreshLayout refresher;
    protected VideoAdapter videoAdapter;
    /** The folder list (folder screen only; null elsewhere). */
    protected FolderAdapter folderAdapter;
    protected Map<String, HistoryDb.Entry> history = new HashMap<>();

    private List<VideoItem> pendingDelete;
    private VideoItem pendingRename;
    private String pendingRenameName;
    private List<FolderItem> pendingFolderDelete;
    /** Folders are being counted for "삭제" or deleted: another folder delete waits until it is over. */
    private boolean folderDeleteBusy;

    // multi-select (MX Player style): videos, or folders in the folder list
    private View selHeader, selBar, selRename, selMove, selCopy;
    private TextView selTitle;
    /** Keys of the selected videos, or paths of the selected folders. */
    private final Set<String> selected = new LinkedHashSet<>();
    private boolean selecting;
    /** What is being selected: folders (folder list) or videos. */
    private boolean selectingFolders;
    /** A refresh the user asked for (pull or menu) is running: the spinner turns until it is over. */
    private boolean userRefreshing;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_list);
        toolbar = findViewById(R.id.toolbar);
        setActionBar(toolbar);
        grid = findViewById(R.id.grid);
        empty = findViewById(R.id.empty);
        emptyText = findViewById(R.id.empty_text);
        emptyButton = findViewById(R.id.empty_button);
        progress = findViewById(R.id.progress);
        fab = findViewById(R.id.fab);
        refresher = findViewById(R.id.refresher);
        refresher.setTarget(grid);
        refresher.setOnRefreshListener(this::onPullRefresh);
        videoAdapter = new VideoAdapter(this);
        videoAdapter.setThumbs(Prefs.bool(this, Prefs.THUMBS, true));
        setupSelection();
    }

    @Override
    protected void onResume() {
        super.onResume();
        videoAdapter.setThumbs(Prefs.bool(this, Prefs.THUMBS, true));
        // get the next playback ready while browsing (spare player, codec list)
        PlayerEngine.get(this).warmUp();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyColumns();
    }

    /**
     * Reads the list again. {@code deep}: the user asked for it (pulled the list down or picked
     * "새로 고침"): files that other apps added or deleted are looked for on the storage too, and
     * {@link #refreshDone()} must be called once it is over.
     */
    protected abstract void load(boolean deep);

    /** Reads the list again from MediaStore (after a change made in the app, on return…). */
    protected void reload() {
        load(false);
    }

    private void onPullRefresh() {
        userRefreshing = true;
        load(true);
    }

    /** "새로 고침" in the menu: the same as pulling the list down, with the same spinner. */
    protected void refreshFromMenu() {
        if (userRefreshing) return;
        refresher.setRefreshing(true);
        onPullRefresh();
    }

    /** The refresh the user asked for is over: the spinner goes away. */
    protected void refreshDone() {
        userRefreshing = false;
        refresher.setRefreshing(false);
    }

    /** Another sort order was picked: the lists are sorted again (nothing needs reading again). */
    protected void onSortChanged() {
        reload();
    }

    protected abstract boolean showingVideoGrid();

    protected void applyColumns() {
        if (showingVideoGrid()) {
            int wdp = getResources().getConfiguration().screenWidthDp;
            int cols = Math.max(2, wdp / 180);
            grid.setNumColumns(cols);
            int pad = Util.dp(this, 6);
            grid.setPadding(pad, pad, pad, Util.dp(this, 96));
        } else {
            grid.setNumColumns(1);
            grid.setPadding(0, 0, 0, Util.dp(this, 96));
        }
    }

    protected String sortBy() {
        return Prefs.str(this, Prefs.SORT, "name");
    }

    protected boolean sortDesc() {
        return Prefs.bool(this, Prefs.SORT_DESC, false);
    }

    protected void showSortDialog() {
        final String[] keys = {"name", "date", "size", "duration"};
        final String[] labels = {"이름", "날짜", "크기", "재생 시간"};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Util.dp(this, 20);
        box.setPadding(p, Util.dp(this, 8), p, 0);
        final RadioGroup rg = new RadioGroup(this);
        String cur = sortBy();
        for (int i = 0; i < keys.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(labels[i]);
            rb.setId(1000 + i);
            rb.setTextSize(16);
            rg.addView(rb);
            if (keys[i].equals(cur)) rb.setChecked(true);
        }
        box.addView(rg);
        final CheckBox desc = new CheckBox(this);
        desc.setText("내림차순 (큰 것 / 최근 것 먼저)");
        desc.setChecked(sortDesc());
        desc.setPadding(0, Util.dp(this, 8), 0, 0);
        box.addView(desc);
        new AlertDialog.Builder(this)
                .setTitle("정렬")
                .setView(box)
                .setPositiveButton("확인", (d, w) -> {
                    int id = rg.getCheckedRadioButtonId();
                    int idx = id >= 1000 ? id - 1000 : 0;
                    Prefs.put(this, Prefs.SORT, keys[Util.clamp(idx, 0, keys.length - 1)]);
                    Prefs.put(this, Prefs.SORT_DESC, desc.isChecked());
                    onSortChanged();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    protected void showNetworkDialog() {
        final EditText et = new EditText(this);
        et.setHint("https://example.com/video.mp4  또는 .m3u8");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setSingleLine(true);
        LinearLayout box = new LinearLayout(this);
        int p = Util.dp(this, 20);
        box.setPadding(p, Util.dp(this, 8), p, 0);
        box.addView(et, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("네트워크 스트림 열기")
                .setView(box)
                .setPositiveButton("재생", (d, w) -> {
                    String url = et.getText().toString().trim();
                    if (url.isEmpty()) return;
                    if (!url.contains("://")) url = "http://" + url;
                    PlayerActivity.playUri(this, Uri.parse(url));
                })
                .setNegativeButton("취소", null)
                .show();
    }

    protected void refreshHistory() {
        history = HistoryDb.get(this).all();
        videoAdapter.setHistory(history);
    }

    /** The history changed (marks): the screens recompute the last played video, badges and buttons. */
    protected void onHistoryChanged() {
    }

    // ------------------------------------------------------------------ multi-select (MX Player style)

    private void setupSelection() {
        selHeader = findViewById(R.id.sel_header);
        selBar = findViewById(R.id.sel_bar);
        selTitle = findViewById(R.id.sel_title);
        selRename = findViewById(R.id.sel_rename);
        selMove = findViewById(R.id.sel_move);
        selCopy = findViewById(R.id.sel_copy);
        findViewById(R.id.sel_close).setOnClickListener(v -> exitSelection());
        findViewById(R.id.sel_play).setOnClickListener(v -> playSelected(false));
        findViewById(R.id.sel_info).setOnClickListener(v -> showSelectionInfo());
        findViewById(R.id.sel_more).setOnClickListener(this::showSelectionMenu);
        findViewById(R.id.sel_all).setOnClickListener(v -> selectAllOrNone());
        selMove.setOnClickListener(v -> moveOrCopySelected(false));
        selCopy.setOnClickListener(v -> moveOrCopySelected(true));
        findViewById(R.id.sel_mark).setOnClickListener(v -> showMarkDialog());
        selRename.setOnClickListener(v -> renameSelected());
        findViewById(R.id.sel_delete).setOnClickListener(v -> deleteSelected());
    }

    protected boolean selecting() {
        return selecting;
    }

    /** Selection mode started or ended: the screens hide or show their resume button. */
    protected void onSelectionModeChanged(boolean on) {
    }

    private void startSelection(boolean folders) {
        selecting = true;
        selectingFolders = folders;
        selected.clear();
        hideKeyboard();
        if (folders) folderAdapter.setSelection(selected);
        else videoAdapter.setSelection(selected);
        // folders: no move / copy (those work on files)
        selMove.setVisibility(folders ? View.GONE : View.VISIBLE);
        selCopy.setVisibility(folders ? View.GONE : View.VISIBLE);
        selHeader.setVisibility(View.VISIBLE);
        selBar.setVisibility(View.VISIBLE);
        refresher.setEnabled(false);   // no pull to refresh while picking
        onSelectionModeChanged(true);
    }

    /** Long press on a video: selection mode with that video (or one more while selecting). */
    protected void onVideoLongPress(int pos) {
        if (pos < 0 || pos >= videoAdapter.getCount() || (selecting && selectingFolders)) return;
        if (!selecting) startSelection(false);
        toggleSelected(videoAdapter.getItem(pos).key());
    }

    /** A tap while selecting picks or drops the video. False when not selecting (the tap plays). */
    protected boolean onVideoTapWhileSelecting(int pos) {
        if (!selecting) return false;
        if (!selectingFolders && pos >= 0 && pos < videoAdapter.getCount()) toggleSelected(videoAdapter.getItem(pos).key());
        return true;
    }

    /** Long press on a folder in the folder list: selection mode with that folder (or one more while selecting). */
    protected void onFolderLongPress(int pos) {
        if (folderAdapter == null || pos < 0 || pos >= folderAdapter.getCount() || (selecting && !selectingFolders)) return;
        if (!selecting) startSelection(true);
        toggleSelected(folderAdapter.getItem(pos).path);
    }

    /** A tap while selecting picks or drops the folder. False when not selecting (the tap opens it). */
    protected boolean onFolderTapWhileSelecting(int pos) {
        if (!selecting) return false;
        if (selectingFolders && pos >= 0 && pos < folderAdapter.getCount()) toggleSelected(folderAdapter.getItem(pos).path);
        return true;
    }

    private void toggleSelected(String key) {
        if (!selected.remove(key)) selected.add(key);
        if (selected.isEmpty()) {
            exitSelection();
            return;
        }
        selectionChanged();
    }

    /** The rows show the new selection, the header the new count. */
    private void selectionChanged() {
        if (selectingFolders) folderAdapter.notifyDataSetChanged();
        else videoAdapter.notifyDataSetChanged();
        updateSelectionBar();
    }

    protected void exitSelection() {
        if (!selecting) return;
        selecting = false;
        selected.clear();
        if (selectingFolders) folderAdapter.setSelection(null);
        else videoAdapter.setSelection(null);
        selectingFolders = false;
        selHeader.setVisibility(View.GONE);
        selBar.setVisibility(View.GONE);
        refresher.setEnabled(true);
        onSelectionModeChanged(false);
    }

    /** Keys of everything that can be selected now (folder paths or video keys), in list order. */
    private List<String> shownKeys() {
        List<String> out = new ArrayList<>();
        if (selectingFolders) {
            for (FolderItem f : folderAdapter.getItems()) out.add(f.path);
        } else {
            for (VideoItem v : videoAdapter.getItems()) out.add(v.key());
        }
        return out;
    }

    /** After the list was rebuilt: drop what is gone, update the count. */
    protected void syncSelection() {
        if (!selecting) return;
        selected.retainAll(new HashSet<>(shownKeys()));
        if (selected.isEmpty()) exitSelection();
        else updateSelectionBar();
    }

    private void updateSelectionBar() {
        int shown = selectingFolders ? folderAdapter.getCount() : videoAdapter.getCount();
        selTitle.setText(selected.size() + " / " + shown + " 선택됨");
        selRename.setAlpha(selected.size() == 1 ? 1f : 0.35f);   // like MX: one at a time
    }

    /** The selected videos in list order; with folders selected, all their videos (each folder sorted). */
    private List<VideoItem> selectedItems() {
        List<VideoItem> out = new ArrayList<>();
        if (selectingFolders) {
            for (FolderItem f : selectedFolders()) {
                List<VideoItem> list = new ArrayList<>(f.videos);
                MediaRepo.sortVideos(list, sortBy(), sortDesc());
                out.addAll(list);
            }
            return out;
        }
        for (VideoItem v : videoAdapter.getItems()) if (selected.contains(v.key())) out.add(v);
        return out;
    }

    /** The selected folders in list order (none while selecting videos). */
    private List<FolderItem> selectedFolders() {
        List<FolderItem> out = new ArrayList<>();
        if (!selectingFolders) return out;
        for (FolderItem f : folderAdapter.getItems()) if (selected.contains(f.path)) out.add(f);
        return out;
    }

    private void selectAllOrNone() {
        List<String> keys = shownKeys();
        if (selected.size() >= keys.size()) {
            exitSelection();
            return;
        }
        selected.addAll(keys);
        selectionChanged();
    }

    private void invertSelection() {
        Set<String> next = new LinkedHashSet<>();
        for (String k : shownKeys()) if (!selected.contains(k)) next.add(k);
        selected.clear();
        selected.addAll(next);
        if (selected.isEmpty()) {
            exitSelection();
            return;
        }
        selectionChanged();
    }

    @Override
    public void onBackPressed() {
        if (selecting) {
            exitSelection();
            return;
        }
        super.onBackPressed();
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
        f.clearFocus();
    }

    private void playSelected(boolean fromStart) {
        List<VideoItem> items = selectedItems();
        if (items.isEmpty()) return;
        exitSelection();
        PlayerActivity.play(this, items, 0, fromStart);
    }

    private void showSelectionMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "처음부터 재생");
        if (!selectingFolders) m.add(0, 2, 0, "공유");
        m.add(0, 3, 0, "선택 반전");
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: playSelected(true); break;
                case 2: share(selectedItems()); break;
                case 3: invertSelection(); break;
                default: return false;
            }
            return true;
        });
        pm.show();
    }

    private void showSelectionInfo() {
        if (selectingFolders) {
            showFolderInfo(selectedFolders());
            return;
        }
        List<VideoItem> items = selectedItems();
        if (items.isEmpty()) return;
        if (items.size() == 1) {
            showInfo(items.get(0));
            return;
        }
        long size = 0, dur = 0;
        Set<String> dirs = new LinkedHashSet<>();
        for (VideoItem v : items) {
            size += Math.max(0, v.size);
            dur += Math.max(0, v.duration);
            String d = v.path != null ? new File(v.path).getParent() : v.folderPath;
            if (d != null) dirs.add(d);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("선택한 동영상: ").append(items.size()).append("개\n");
        if (size > 0) sb.append("전체 크기: ").append(Util.size(size)).append('\n');
        if (dur > 0) sb.append("전체 재생 시간: ").append(Util.time(dur)).append('\n');
        if (dirs.size() == 1) sb.append("위치: ").append(FolderAdapter.shortPath(dirs.iterator().next()));
        else if (dirs.size() > 1) sb.append("위치: 폴더 ").append(dirs.size()).append("곳");
        new AlertDialog.Builder(this).setTitle("정보").setMessage(sb.toString().trim())
                .setPositiveButton("확인", null).show();
    }

    private void showFolderInfo(List<FolderItem> folders) {
        if (folders.isEmpty()) return;
        int videos = 0, fresh = 0;
        long size = 0, dur = 0;
        for (FolderItem f : folders) {
            videos += f.videos.size();
            fresh += f.newCount;
            size += Math.max(0, f.totalSize);
            dur += Math.max(0, f.totalDuration);
        }
        StringBuilder sb = new StringBuilder();
        if (folders.size() == 1) {
            FolderItem f = folders.get(0);
            sb.append("폴더: ").append(f.name).append('\n');
            if (f.path != null && f.path.startsWith("/")) sb.append("위치: ").append(FolderAdapter.shortPath(f.path)).append('\n');
        } else {
            sb.append("선택한 폴더: ").append(folders.size()).append("개\n");
        }
        sb.append("동영상: ").append(videos).append("개\n");
        if (fresh > 0) sb.append("새 파일: ").append(fresh).append("개\n");
        if (size > 0) sb.append("전체 크기: ").append(Util.size(size)).append('\n');
        if (dur > 0) sb.append("전체 재생 시간: ").append(Util.time(dur)).append('\n');
        new AlertDialog.Builder(this).setTitle("정보").setMessage(sb.toString().trim())
                .setPositiveButton("확인", null).show();
    }

    // ------------------------------------------------------------------ 표시 (mark as)

    private static final String[] MARKS = {"마지막 재생 파일", "새 파일", "완료된 파일", "없음"};
    /** For folders: all their videos at once (one of many cannot be "the last played one"). */
    private static final String[] FOLDER_MARKS = {"새 파일", "완료된 파일", "없음"};
    private static final int[] FOLDER_MARK_KINDS = {HistoryDb.MARK_NEW, HistoryDb.MARK_DONE, HistoryDb.MARK_NONE};

    private void showMarkDialog() {
        final List<VideoItem> items = selectedItems();
        if (items.isEmpty()) return;
        if (selectingFolders) {
            new AlertDialog.Builder(this)
                    .setTitle("동영상 " + items.size() + "개 표시")
                    .setSingleChoiceItems(FOLDER_MARKS, -1, (d, which) -> {
                        d.dismiss();
                        applyMark(items, FOLDER_MARK_KINDS[which]);
                    })
                    .setNegativeButton("취소", null)
                    .show();
            return;
        }
        int checked = items.size() == 1 ? currentMark(items.get(0)) : -1;
        new AlertDialog.Builder(this)
                .setTitle("표시")
                .setSingleChoiceItems(MARKS, checked, (d, which) -> {
                    d.dismiss();
                    applyMark(items, which);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    /** Which of {@link #MARKS} a video shows now (-1: partly watched, none of them). */
    private int currentMark(VideoItem v) {
        HistoryDb.Entry e = history.get(v.key());
        if (HistoryDb.isNew(e)) return HistoryDb.MARK_NEW;
        if (v.key().equals(videoAdapter.getLastKey())) return HistoryDb.MARK_LAST;
        if (e.finished()) return HistoryDb.MARK_DONE;
        if (e.position <= 3000) return HistoryDb.MARK_NONE;
        return -1;
    }

    private void applyMark(final List<VideoItem> items, final int kind) {
        exitSelection();
        final Context app = getApplicationContext();
        new Thread(() -> {
            HistoryDb db = HistoryDb.get(app);
            // only one file can be the last played one: the first of the selection
            List<VideoItem> targets = kind == HistoryDb.MARK_LAST ? items.subList(0, 1) : items;
            for (VideoItem v : targets) {
                db.mark(v.key(), uriString(v), v.title(), v.folderPath, v.duration, kind);
            }
            final Map<String, HistoryDb.Entry> h = db.all();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                history = h;
                videoAdapter.setHistory(h);
                onHistoryChanged();
                int n = targets.size();
                String what = n == 1 ? "" : n + "개를 ";
                switch (kind) {
                    case HistoryDb.MARK_LAST: Util.toast(this, "마지막 재생 파일로 표시했습니다: " + targets.get(0).title()); break;
                    case HistoryDb.MARK_NEW: Util.toast(this, what + "새 파일로 표시했습니다"); break;
                    case HistoryDb.MARK_DONE: Util.toast(this, what + "완료된 파일로 표시했습니다"); break;
                    default: Util.toast(this, n == 1 ? "표시를 지웠습니다" : n + "개의 표시를 지웠습니다"); break;
                }
            });
        }, "mark").start();
    }

    private static String uriString(VideoItem v) {
        if (v.uri != null) return v.uri.toString();
        return v.path != null ? Uri.fromFile(new File(v.path)).toString() : null;
    }

    // ------------------------------------------------------------------ rename / delete / move / copy (selection)

    private static boolean allHavePaths(List<VideoItem> items) {
        for (VideoItem v : items) if (v.path == null) return false;
        return true;
    }

    private void renameSelected() {
        if (selectingFolders) {
            List<FolderItem> folders = selectedFolders();
            if (folders.size() != 1) {
                Util.toast(this, "이름 변경은 폴더를 하나만 선택했을 때 할 수 있습니다");
                return;
            }
            exitSelection();
            askRenameFolder(folders.get(0));
            return;
        }
        List<VideoItem> items = selectedItems();
        if (items.size() != 1) {
            Util.toast(this, "이름 변경은 파일을 하나만 선택했을 때 할 수 있습니다");
            return;
        }
        exitSelection();
        askRename(items.get(0));
    }

    private void deleteSelected() {
        if (selectingFolders) {
            deleteSelectedFolders();
            return;
        }
        final List<VideoItem> items = selectedItems();
        if (items.isEmpty()) return;
        if (canManageFiles() && allHavePaths(items)) {
            String msg = items.size() == 1 ? "'" + items.get(0).name + "' 파일을 삭제할까요?"
                    : "선택한 동영상 " + items.size() + "개를 삭제할까요?";
            new AlertDialog.Builder(this)
                    .setTitle("삭제")
                    .setMessage(msg + "\n\n같은 이름의 자막 파일도 함께 지웁니다. 삭제한 파일은 되살릴 수 없습니다.")
                    .setPositiveButton("삭제", (d, w) -> deleteFiles(items))
                    .setNegativeButton("취소", null)
                    .show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            // no direct file access: Android deletes them and asks for confirmation itself
            List<Uri> uris = new ArrayList<>();
            for (VideoItem v : items) if (v.uri != null) uris.add(v.uri);
            if (uris.isEmpty()) {
                Util.toast(this, "삭제할 수 없습니다");
                return;
            }
            pendingDelete = items;
            try {
                PendingIntent pi = MediaStore.createDeleteRequest(getContentResolver(), uris);
                startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE, null, 0, 0, 0);
            } catch (Exception e) {
                pendingDelete = null;
                Util.toast(this, "삭제할 수 없습니다");
            }
            return;
        }
        Util.toast(this, "저장소 권한이 없어 삭제할 수 없습니다");
    }

    private void deleteFiles(final List<VideoItem> items) {
        exitSelection();
        progress.setVisibility(View.VISIBLE);
        final Context app = getApplicationContext();
        new Thread(() -> {
            final FileOps.DeleteResult r = FileOps.delete(items, app.getContentResolver());
            for (String k : r.keys) HistoryDb.get(app).remove(k);
            rescan(r.gone);
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                if (r.failed > 0) Util.toast(this, r.ok + "개를 삭제했습니다. " + r.failed + "개는 지우지 못했습니다");
                else Util.toast(this, r.ok == 1 ? "삭제했습니다" : r.ok + "개를 삭제했습니다");
                refreshAfterFolderChange();
            });
        }, "delete").start();
    }

    private void moveOrCopySelected(final boolean copy) {
        if (selectingFolders) return;   // not offered for folders
        final List<VideoItem> items = selectedItems();
        if (items.isEmpty()) return;
        if (!canManageFiles()) {
            askAllFilesAccess(copy ? "파일을 복사할" : "파일을 옮길");
            return;
        }
        if (!allHavePaths(items)) {
            Util.toast(this, "위치를 알 수 없는 파일이 있어 " + (copy ? "복사할" : "옮길") + " 수 없습니다");
            return;
        }
        String last = Prefs.str(this, Prefs.LAST_TARGET_DIR, "");
        File start = !last.isEmpty() && new File(last).isDirectory() ? new File(last) : new File(items.get(0).path).getParentFile();
        DirPicker.show(this, copy ? "복사할 위치" : "옮길 위치", copy ? "여기에 복사" : "여기로 이동", start,
                dir -> startTransfer(items, dir, copy));
    }

    private void startTransfer(final List<VideoItem> items, final File dest, final boolean copy) {
        Prefs.put(this, Prefs.LAST_TARGET_DIR, dest.getAbsolutePath());
        long need = FileOps.bytesToCopy(items, dest, copy);
        long free = dest.getUsableSpace();
        if (need > 0 && free < need + (32L << 20)) {
            new AlertDialog.Builder(this)
                    .setTitle("저장 공간 부족")
                    .setMessage("필요한 공간: " + Util.size(need) + "\n남은 공간: " + Util.size(free))
                    .setPositiveButton("확인", null)
                    .show();
            return;
        }
        exitSelection();
        final TransferDialog td = new TransferDialog(copy ? "복사하는 중" : "옮기는 중");
        final Context app = getApplicationContext();
        new Thread(() -> {
            final FileOps.Result r = FileOps.transfer(items, dest, copy, td, app.getContentResolver());
            rescan(r.scan);
            runOnUiThread(() -> {
                td.dismiss();
                reportTransfer(r, copy);
                if (r.ok > 0) refreshAfterFolderChange();
            });
        }, copy ? "copy" : "move").start();
    }

    private void reportTransfer(FileOps.Result r, boolean copy) {
        String verb = copy ? "복사" : "이동";
        List<String> parts = new ArrayList<>();
        if (r.ok > 0) parts.add(r.ok + "개를 " + verb + "했습니다");
        if (r.skipped > 0) parts.add(r.skipped + "개는 이미 그 폴더에 있습니다");
        if (r.failed > 0) parts.add(r.failed + "개는 " + verb + "하지 못했습니다");
        if (r.keptOriginal > 0) parts.add(r.keptOriginal + "개는 원본을 지우지 못했습니다");
        if (r.cancelled) parts.add("나머지는 취소했습니다");
        Util.toast(this, parts.isEmpty() ? verb + "할 파일이 없습니다" : TextUtils.join(" · ", parts));
    }

    /** Progress for a copy or move; "취소" stops after the current chunk (the partial copy is removed). */
    private final class TransferDialog implements FileOps.Progress {
        private final AlertDialog dialog;
        private final TextView text;
        private final ProgressBar bar;
        private volatile boolean cancel;
        private long lastPost;

        TransferDialog(String title) {
            LinearLayout box = new LinearLayout(BaseLibraryActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            int p = Util.dp(BaseLibraryActivity.this, 20);
            box.setPadding(p, Util.dp(BaseLibraryActivity.this, 8), p, 0);
            text = new TextView(BaseLibraryActivity.this);
            text.setTextColor(getColor(R.color.text));
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            bar = new ProgressBar(BaseLibraryActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgressTintList(ColorStateList.valueOf(getColor(R.color.accent)));
            box.addView(text);
            box.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            dialog = new AlertDialog.Builder(BaseLibraryActivity.this)
                    .setTitle(title)
                    .setView(box)
                    .setNegativeButton("취소", null)
                    .setCancelable(false)
                    .create();
            dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                cancel = true;
                text.setText("취소하는 중…");
            }));
            dialog.show();
        }

        @Override
        public void update(final int i, final int n, final long done, final long total, final String name) {
            long now = SystemClock.uptimeMillis();
            if (now - lastPost < 150) return;
            lastPost = now;
            final int permille = total > 0 ? (int) Math.min(1000, done * 1000 / total) : (n > 0 ? i * 1000 / n : 0);
            runOnUiThread(() -> {
                if (cancel) return;
                text.setText((i + 1) + " / " + n + "   " + name);
                bar.setProgress(permille);
            });
        }

        @Override
        public boolean cancelled() {
            return cancel;
        }

        /** The resume point and marks go along with each moved file, right away. */
        @Override
        public void moved(String from, String to) {
            File nf = new File(to);
            HistoryDb.get(getApplicationContext()).renameKey(from, to, Uri.fromFile(nf).toString(),
                    Util.stripExt(nf.getName()), nf.getParent());
        }

        void dismiss() {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ folders (open / rename / delete)

    protected void openFolder(FolderItem f) {
        Intent i = new Intent(this, VideoListActivity.class);
        i.putExtra(VideoListActivity.EXTRA_FOLDER, f.path);
        i.putExtra(VideoListActivity.EXTRA_NAME, f.name);
        startActivity(i);
    }

    /** The internal storage ("/storage/emulated/0"): it and the standard folders in it are never deleted. */
    private static File storageRoot() {
        return Environment.getExternalStorageDirectory();
    }

    /** Direct file access: Android 11+ needs "all files" access, older versions the storage permission. */
    private boolean canManageFiles() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void askAllFilesAccess(String what) {
        if (Build.VERSION.SDK_INT < 30) {
            Util.toast(this, "저장소 권한이 없어 " + what + " 수 없습니다");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("모든 파일 접근 권한 필요")
                .setMessage(what + " 수 있으려면 '모든 파일 접근' 권한이 필요합니다.\n\n허용한 뒤 다시 시도해 주세요.")
                .setPositiveButton("허용하러 가기", (d, w) -> openAllFilesAccessSettings())
                .setNegativeButton("취소", null)
                .show();
    }

    private void openAllFilesAccessSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
            catch (Exception ignored) { }
        }
    }

    private void askRenameFolder(final FolderItem f) {
        final File dir = FileOps.folderDir(f);
        if (dir == null) {
            Util.toast(this, "이 폴더는 이름을 바꿀 수 없습니다");
            return;
        }
        if (FileOps.isProtected(dir, storageRoot())) {
            Util.toast(this, "기본 폴더(DCIM·Download·Movies 등)는 이름을 바꿀 수 없습니다");
            return;
        }
        if (!canManageFiles()) {
            askAllFilesAccess("폴더 이름을 바꿀");
            return;
        }
        final EditText et = new EditText(this);
        et.setText(dir.getName());
        et.setSingleLine(true);
        et.setSelectAllOnFocus(true);
        LinearLayout box = new LinearLayout(this);
        int p = Util.dp(this, 20);
        box.setPadding(p, Util.dp(this, 8), p, 0);
        box.addView(et, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("폴더 이름 변경")
                .setView(box)
                .setPositiveButton("변경", (d, w) -> renameFolder(f, dir, et.getText().toString().trim()))
                .setNegativeButton("취소", null)
                .show();
    }

    private void renameFolder(FolderItem f, File dir, String name) {
        if (name.isEmpty() || name.equals(dir.getName())) return;
        if (name.matches(".*[\\\\/:*?\"<>|].*") || name.startsWith(".") || name.length() > 200) {
            Util.toast(this, "폴더 이름에 쓸 수 없는 글자가 있습니다");
            return;
        }
        final File target = new File(dir.getParentFile(), name);
        // shared storage ignores upper/lower case: "drama" -> "Drama" is the same folder there
        final boolean caseOnly = name.equalsIgnoreCase(dir.getName());
        if (target.exists() && !caseOnly) {
            Util.toast(this, "같은 이름의 폴더가 이미 있습니다");
            return;
        }
        final List<String> oldPaths = new ArrayList<>();
        for (VideoItem v : f.videos) if (v.path != null) oldPaths.add(v.path);
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            boolean ok;
            if (caseOnly) {
                File tmp = new File(dir.getParentFile(), dir.getName() + ".moa-rename");
                ok = false;
                if (dir.renameTo(tmp)) {
                    ok = tmp.renameTo(target);
                    //noinspection ResultOfMethodCallIgnored
                    if (!ok) tmp.renameTo(dir);   // put it back
                }
            } else {
                ok = dir.renameTo(target);
            }
            if (ok) {
                String from = dir.getAbsolutePath() + "/", to = target.getAbsolutePath() + "/";
                HistoryDb.get(this).renamePrefix(from, to, target.getName());
                List<String> scan = new ArrayList<>(oldPaths);
                for (String op : oldPaths) if (op.startsWith(from)) scan.add(to + op.substring(from.length()));
                rescan(scan);
            }
            final boolean done = ok;
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                Util.toast(this, done ? "폴더 이름을 바꿨습니다" : "폴더 이름을 바꾸지 못했습니다");
                if (done) refreshAfterFolderChange();
            });
        }).start();
    }

    /**
     * "삭제" with folders selected: each goes with everything in it, subfolders too. Standard folders
     * (Download, Movies…) and photo folders (in DCIM, Pictures) only lose their videos and subtitles.
     * What goes is counted first (off the UI thread) and shown in the question.
     */
    private void deleteSelectedFolders() {
        final List<FolderItem> folders = selectedFolders();
        if (folders.isEmpty()) return;
        if (folderDeleteBusy) {
            Util.toast(this, "앞의 삭제가 끝나면 다시 해 주세요");
            return;
        }
        if (!canManageFiles()) {
            askDeleteFolderVideos(folders);
            return;
        }
        folderDeleteBusy = true;
        progress.setVisibility(View.VISIBLE);
        final File root = storageRoot();
        new Thread(() -> {
            final FileOps.FolderPlan plan = FileOps.planFolderDelete(folders, root);
            runOnUiThread(() -> {
                folderDeleteBusy = false;
                if (isDestroyed()) return;
                progress.setVisibility(View.GONE);
                if (selecting) confirmFolderDelete(plan, folders);   // not when the selection was closed meanwhile
            });
        }, "folder-count").start();
    }

    private void confirmFolderDelete(final FileOps.FolderPlan p, List<FolderItem> folders) {
        boolean one = folders.size() == 1;
        String name = "'" + folders.get(0).name + "'";
        StringBuilder sb = new StringBuilder();
        String title;
        if (p.whole.isEmpty()) {
            // only standard / photo folders: their videos go, the folders stay
            title = "동영상 삭제";
            sb.append(one ? name + " 폴더의 동영상 " : "선택한 폴더의 동영상 ").append(p.videos).append("개를 삭제할까요?");
            if (p.bytes > 0) sb.append(" (").append(Util.size(p.bytes)).append(')');
        } else {
            title = "폴더 삭제";
            sb.append(one ? name + " 폴더를" : "선택한 폴더 " + folders.size() + "개를").append(" 안의 파일까지 모두 삭제할까요?\n\n");
            List<String> parts = new ArrayList<>();
            if (p.videos > 0) parts.add("동영상 " + p.videos + "개");
            if (p.others > 0) parts.add("다른 파일 " + p.others + "개");
            if (p.dirs > 0) parts.add("하위 폴더 " + p.dirs + "개");
            sb.append(parts.isEmpty() ? "폴더 안에 파일이 없습니다" : "함께 지워지는 것: " + TextUtils.join(", ", parts));
            if (p.bytes > 0) sb.append(" (").append(Util.size(p.bytes)).append(')');
        }
        if (!p.keptNames.isEmpty()) {
            String kind = p.standard && p.photo ? "기본 폴더·사진 폴더" : (p.photo ? "사진 폴더" : "기본 폴더");
            sb.append("\n\n").append(kind).append('(').append(names(p.keptNames))
                    .append(")는 동영상과 같은 이름의 자막만 지우고 폴더와 다른 파일은 남깁니다.");
        } else if (p.whole.isEmpty()) {
            sb.append("\n\n같은 이름의 자막 파일도 함께 지웁니다.");
        }
        sb.append("\n\n삭제한 파일은 되살릴 수 없습니다.");
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(sb.toString())
                .setPositiveButton("삭제", (d, w) -> deleteFolders(p))
                .setNegativeButton("취소", null)
                .show();
    }

    /** "A, B, C 외 2개". */
    private static String names(List<String> names) {
        int n = names.size();
        String s = TextUtils.join(", ", n > 3 ? names.subList(0, 3) : names);
        return n > 3 ? s + " 외 " + (n - 3) + "개" : s;
    }

    private void deleteFolders(final FileOps.FolderPlan p) {
        if (folderDeleteBusy) return;
        folderDeleteBusy = true;
        exitSelection();
        progress.setVisibility(View.VISIBLE);
        final Context app = getApplicationContext();
        final File root = storageRoot();
        // videos the file API cannot delete (SD card, Android 9 and older) go through MediaStore
        final Map<String, Uri> uris = new HashMap<>();
        List<VideoItem> known = MediaRepo.cached();
        if (known != null) for (VideoItem v : known) if (v.path != null && v.uri != null) uris.put(v.path, v.uri);
        new Thread(() -> {
            ContentResolver cr = app.getContentResolver();
            HistoryDb db = HistoryDb.get(app);
            List<String> scan = new ArrayList<>();
            int gone = 0, kept = 0, failed = 0;
            for (File dir : p.whole) {
                FileOps.TreeResult r = FileOps.deleteTree(dir, root, uris, cr);
                failed += r.failed;
                if (r.gone) {
                    gone++;
                    db.removePrefix(dir.getAbsolutePath() + "/");   // every file in it, also ones gone before
                } else {
                    db.removeAll(r.paths);
                }
                // Android 11+ hears of deleted files by itself; older versions are told about each one
                scan.addAll(Build.VERSION.SDK_INT >= 30 ? r.videos : r.paths);
            }
            for (FolderItem f : p.videosOnly) {
                File dir = FileOps.folderDir(f);
                FileOps.TreeResult r = FileOps.deleteVideosIn(dir, f.videos, cr, dir != null && !FileOps.isProtected(dir, root));
                failed += r.failed;
                db.removeAll(r.paths);
                if (r.gone) gone++;
                else kept++;
                scan.addAll(r.paths);
            }
            rescan(scan);
            final int g = gone, k = kept, bad = failed;
            runOnUiThread(() -> {
                folderDeleteBusy = false;
                progress.setVisibility(View.GONE);
                Util.toast(this, folderDeleteReport(g, k, bad));
                if (!isDestroyed()) refreshAfterFolderChange();
            });
        }, "delete-folders").start();
    }

    private static String folderDeleteReport(int gone, int kept, int failed) {
        if (failed > 0) return (gone > 0 ? "폴더 " + gone + "개를 삭제했습니다. " : "") + "지우지 못한 파일이 " + failed + "개 있습니다";
        if (kept == 0) return gone == 1 ? "폴더를 삭제했습니다" : "폴더 " + gone + "개를 삭제했습니다";
        if (gone == 0) return "동영상을 삭제했습니다 (기본·사진 폴더는 남겼습니다)";
        return "폴더 " + gone + "개를 삭제하고, 기본·사진 폴더 " + kept + "개는 동영상만 지웠습니다";
    }

    /** No direct file access: only the videos can go, through Android's own confirmation. */
    private void askDeleteFolderVideos(final List<FolderItem> folders) {
        if (Build.VERSION.SDK_INT < 30) {
            Util.toast(this, "저장소 권한이 없어 삭제할 수 없습니다");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("모든 파일 접근 권한 필요")
                .setMessage("폴더를 안의 파일까지 모두 지우려면 '모든 파일 접근' 권한이 필요합니다.\n\n권한 없이 폴더 안의 동영상만 지울 수도 있습니다.")
                .setPositiveButton("허용하러 가기", (d, w) -> openAllFilesAccessSettings())
                .setNeutralButton("동영상만 삭제", (d, w) -> requestFolderVideosDelete(folders))
                .setNegativeButton("취소", null)
                .show();
    }

    private void requestFolderVideosDelete(List<FolderItem> folders) {
        List<Uri> uris = new ArrayList<>();
        for (FolderItem f : folders) for (VideoItem v : f.videos) if (v.uri != null) uris.add(v.uri);
        if (uris.isEmpty()) {
            Util.toast(this, "삭제할 수 없습니다");
            return;
        }
        pendingFolderDelete = folders;
        try {
            PendingIntent pi = MediaStore.createDeleteRequest(getContentResolver(), uris);
            startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE_FOLDER, null, 0, 0, 0);
        } catch (Exception e) {
            pendingFolderDelete = null;
            Util.toast(this, "삭제할 수 없습니다");
        }
    }

    /** Tells MediaStore about moved / deleted files so the lists are right straight away. */
    private void rescan(List<String> paths) {
        if (paths.isEmpty()) return;
        MediaScannerConnection.scanFile(getApplicationContext(), paths.toArray(new String[0]), null, null);
    }

    private void refreshAfterFolderChange() {
        refreshHistory();
        // MediaStore needs a moment to apply the scan; reload now and once more shortly after
        reload();
        grid.postDelayed(this::reload, 1500);
    }

    private void showInfo(VideoItem v) {
        StringBuilder sb = new StringBuilder();
        sb.append("파일: ").append(v.name).append('\n');
        if (v.path != null) sb.append("위치: ").append(new File(v.path).getParent()).append('\n');
        else if (v.folderPath != null) sb.append("위치: ").append(v.folderPath).append('\n');
        sb.append("크기: ").append(Util.size(v.size)).append('\n');
        if (v.duration > 0) sb.append("재생 시간: ").append(Util.time(v.duration)).append('\n');
        if (v.width > 0) sb.append("해상도: ").append(v.width).append(" × ").append(v.height).append('\n');
        if (v.mime != null) sb.append("형식: ").append(v.mime).append('\n');
        long t = Math.max(v.dateModified, v.dateAdded);
        if (t > 0) sb.append("수정한 날짜: ").append(DateFormat.getDateTimeInstance().format(new Date(t * 1000))).append('\n');
        HistoryDb.Entry e = history.get(v.key());
        if (e != null) sb.append("마지막 재생 위치: ").append(Util.time(e.position)).append('\n');
        new AlertDialog.Builder(this).setTitle("정보").setMessage(sb.toString().trim())
                .setPositiveButton("확인", null).show();
    }

    private void share(List<VideoItem> items) {
        if (items.isEmpty()) return;
        Intent i;
        if (items.size() == 1) {
            VideoItem v = items.get(0);
            i = new Intent(Intent.ACTION_SEND);
            i.setType(v.mime != null ? v.mime : "video/*");
            i.putExtra(Intent.EXTRA_STREAM, v.uri);
        } else {
            ArrayList<Uri> uris = new ArrayList<>();
            for (VideoItem v : items) if (v.uri != null) uris.add(v.uri);
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.setType("video/*");
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "공유"));
        } catch (Exception e) {
            Util.toast(this, "공유할 수 있는 앱이 없습니다");
        }
    }

    private boolean canWriteFiles() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return true;
    }

    private void askRename(final VideoItem v) {
        final EditText et = new EditText(this);
        et.setText(Util.stripExt(v.name));
        et.setSingleLine(true);
        et.setSelectAllOnFocus(true);
        LinearLayout box = new LinearLayout(this);
        int p = Util.dp(this, 20);
        box.setPadding(p, Util.dp(this, 8), p, 0);
        box.addView(et, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("이름 변경")
                .setView(box)
                .setPositiveButton("변경", (d, w) -> {
                    String n = et.getText().toString().trim().replaceAll("[\\\\/:*?\"<>|]", "_");
                    if (n.isEmpty()) return;
                    String ext = Util.ext(v.name);
                    rename(v, ext.isEmpty() ? n : n + "." + ext);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void rename(final VideoItem v, final String newName) {
        if (v.path != null && canWriteFiles()) {
            File old = new File(v.path);
            if (newName.equals(old.getName())) return;
            File nf = new File(old.getParentFile(), newName);
            // shared storage ignores upper/lower case: "movie.mp4" -> "Movie.mp4" is the same name there
            boolean caseOnly = newName.equalsIgnoreCase(old.getName());
            if (nf.exists() && !caseOnly) {
                Util.toast(this, "같은 이름의 파일이 이미 있습니다");
                return;
            }
            FileOps.Sidecars subs = FileOps.sidecarsOf(old);
            if (caseOnly ? FileOps.renameCaseOnly(old, nf) : old.renameTo(nf)) {
                FileOps.renameSidecars(old, nf, subs);
                // the resume point and NEW state stay with the file
                HistoryDb.get(this).renameKey(v.key(), nf.getAbsolutePath(), Uri.fromFile(nf).toString(),
                        Util.stripExt(newName), nf.getParent());
                MediaScannerConnection.scanFile(getApplicationContext(),
                        new String[]{old.getAbsolutePath(), nf.getAbsolutePath()}, null, null);
                Util.toast(this, "이름을 변경했습니다");
                refreshAfterFolderChange();
                return;
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            // no direct file access: MediaStore renames the file once the user allows it
            pendingRename = v;
            pendingRenameName = newName;
            try {
                PendingIntent pi = MediaStore.createWriteRequest(getContentResolver(), Collections.singletonList(v.uri));
                startIntentSenderForResult(pi.getIntentSender(), REQ_WRITE, null, 0, 0, 0);
            } catch (Exception e) {
                Util.toast(this, "이름을 변경할 수 없습니다");
            }
            return;
        }
        // Android 10 and older: MediaStore would only change the name in its list, not the file
        Util.toast(this, "이름을 변경할 수 없습니다");
    }

    /** Where MediaStore says a file is now (null if unknown). */
    private String mediaStorePath(Uri uri) {
        if (uri == null) return null;
        try (Cursor c = getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * After MediaStore renamed a file: moves its history entry to where the file really is now
     * (MediaStore picks "B (1).mp4" when "B.mp4" exists). False if the file did not move.
     */
    private boolean renamedByMediaStore(VideoItem v) {
        String real = mediaStorePath(v.uri);
        if (real == null || real.equals(v.path) || !new File(real).exists()) return false;
        File nf = new File(real);
        HistoryDb.get(this).renameKey(v.key(), real, v.uri.toString(), Util.stripExt(nf.getName()), nf.getParent());
        return true;
    }

    private boolean updateDisplayName(VideoItem v, String newName) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Video.Media.DISPLAY_NAME, newName);
            return getContentResolver().update(v.uri, cv, null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DELETE) {
            List<VideoItem> items = pendingDelete;
            pendingDelete = null;
            if (items != null && resultCode == RESULT_OK) {
                exitSelection();
                for (VideoItem v : items) HistoryDb.get(this).remove(v.key());
                Util.toast(this, items.size() == 1 ? "삭제했습니다" : items.size() + "개를 삭제했습니다");
                refreshAfterFolderChange();
            }
        } else if (requestCode == REQ_DELETE_FOLDER) {
            List<FolderItem> folders = pendingFolderDelete;
            pendingFolderDelete = null;
            if (folders != null && resultCode == RESULT_OK) {
                exitSelection();
                List<String> keys = new ArrayList<>();
                for (FolderItem f : folders) for (VideoItem v : f.videos) keys.add(v.key());
                HistoryDb.get(this).removeAll(keys);
                Util.toast(this, "동영상을 삭제했습니다");
                refreshAfterFolderChange();
            }
        } else if (requestCode == REQ_WRITE) {
            VideoItem v = pendingRename;
            String n = pendingRenameName;
            pendingRename = null;
            if (v != null && resultCode == RESULT_OK && n != null) {
                if (updateDisplayName(v, n) && renamedByMediaStore(v)) {
                    Util.toast(this, "이름을 변경했습니다");
                } else {
                    Util.toast(this, "이름을 변경할 수 없습니다");
                }
                refreshAfterFolderChange();
            }
        }
    }

    protected void showEmpty(String msg, boolean button) {
        empty.setVisibility(View.VISIBLE);
        emptyText.setText(msg);
        emptyButton.setVisibility(button ? View.VISIBLE : View.GONE);
    }

    protected void hideEmpty() {
        empty.setVisibility(View.GONE);
    }
}
