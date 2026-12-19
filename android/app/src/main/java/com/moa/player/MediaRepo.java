package com.moa.player;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Reads videos from MediaStore and groups them by folder. */
public final class MediaRepo {
    private static final String TAG = "MediaRepo";
    private static volatile List<VideoItem> cache;

    private MediaRepo() {}

    public static List<VideoItem> cached() {
        return cache;
    }

    public static List<VideoItem> load(Context ctx) {
        List<VideoItem> out = new ArrayList<>();
        ContentResolver cr = ctx.getContentResolver();
        Uri coll = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        List<String> proj = new ArrayList<>();
        proj.add(MediaStore.Video.Media._ID);
        proj.add(MediaStore.Video.Media.DISPLAY_NAME);
        proj.add(MediaStore.Video.Media.DATA);
        proj.add(MediaStore.Video.Media.SIZE);
        proj.add(MediaStore.Video.Media.DURATION);
        proj.add(MediaStore.Video.Media.DATE_ADDED);
        proj.add(MediaStore.Video.Media.DATE_MODIFIED);
        proj.add(MediaStore.Video.Media.WIDTH);
        proj.add(MediaStore.Video.Media.HEIGHT);
        proj.add(MediaStore.Video.Media.MIME_TYPE);
        proj.add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);
        if (Build.VERSION.SDK_INT >= 29) proj.add(MediaStore.Video.Media.RELATIVE_PATH);
        Cursor c = null;
        try {
            c = cr.query(coll, proj.toArray(new String[0]), null, null, null);
            if (c != null) {
                int iId = c.getColumnIndex(MediaStore.Video.Media._ID);
                int iName = c.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME);
                int iData = c.getColumnIndex(MediaStore.Video.Media.DATA);
                int iSize = c.getColumnIndex(MediaStore.Video.Media.SIZE);
                int iDur = c.getColumnIndex(MediaStore.Video.Media.DURATION);
                int iAdded = c.getColumnIndex(MediaStore.Video.Media.DATE_ADDED);
                int iMod = c.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED);
                int iW = c.getColumnIndex(MediaStore.Video.Media.WIDTH);
                int iH = c.getColumnIndex(MediaStore.Video.Media.HEIGHT);
                int iMime = c.getColumnIndex(MediaStore.Video.Media.MIME_TYPE);
                int iBucket = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);
                int iRel = Build.VERSION.SDK_INT >= 29 ? c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) : -1;
                while (c.moveToNext()) {
                    VideoItem v = new VideoItem();
                    v.id = c.getLong(iId);
                    v.uri = ContentUris.withAppendedId(coll, v.id);
                    v.name = iName >= 0 ? c.getString(iName) : null;
                    v.path = iData >= 0 ? c.getString(iData) : null;
                    v.size = iSize >= 0 ? c.getLong(iSize) : 0;
                    v.duration = iDur >= 0 ? c.getLong(iDur) : 0;
                    v.dateAdded = iAdded >= 0 ? c.getLong(iAdded) : 0;
                    v.dateModified = iMod >= 0 ? c.getLong(iMod) : 0;
                    v.width = iW >= 0 ? c.getInt(iW) : 0;
                    v.height = iH >= 0 ? c.getInt(iH) : 0;
                    v.mime = iMime >= 0 ? c.getString(iMime) : null;
                    String bucket = iBucket >= 0 ? c.getString(iBucket) : null;
                    if (v.path != null && v.path.startsWith("/")) {
                        File f = new File(v.path);
                        if (v.name == null) v.name = f.getName();
                        v.folderPath = f.getParent();
                        File parent = f.getParentFile();
                        v.folderName = parent != null ? parent.getName() : bucket;
                    } else {
                        v.path = null;
                        String rel = iRel >= 0 ? c.getString(iRel) : null;
                        v.folderPath = rel != null ? rel : (bucket != null ? bucket : "?");
                        v.folderName = bucket != null ? bucket : v.folderPath;
                    }
                    if (v.name == null) v.name = "video_" + v.id;
                    if (v.folderName == null || v.folderName.isEmpty()) v.folderName = "/";
                    out.add(v);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "query failed", e);
        } finally {
            if (c != null) c.close();
        }
        cache = out;
        return out;
    }

    public static List<FolderItem> folders(List<VideoItem> all, Map<String, HistoryDb.Entry> history) {
        Map<String, FolderItem> map = new LinkedHashMap<>();
        for (VideoItem v : all) {
            String key = v.folderPath == null ? "?" : v.folderPath;
            FolderItem f = map.get(key);
            if (f == null) {
                f = new FolderItem();
                f.path = key;
                f.name = v.folderName;
                map.put(key, f);
            }
            f.videos.add(v);
            f.totalSize += v.size;
            f.totalDuration += Math.max(0, v.duration);
            f.lastModified = Math.max(f.lastModified, Math.max(v.dateModified, v.dateAdded));
            if (history != null && HistoryDb.isNew(history.get(v.key()))) f.newCount++;
        }
        return new ArrayList<>(map.values());
    }

    public static List<VideoItem> inFolder(List<VideoItem> all, String folderPath) {
        List<VideoItem> out = new ArrayList<>();
        if (all == null) return out;
        for (VideoItem v : all) {
            if (folderPath.equals(v.folderPath)) out.add(v);
        }
        return out;
    }

    public static List<VideoItem> search(List<VideoItem> all, String q) {
        List<VideoItem> out = new ArrayList<>();
        if (all == null) return out;
        String lq = q.toLowerCase();
        for (VideoItem v : all) {
            if (v.name != null && v.name.toLowerCase().contains(lq)) out.add(v);
        }
        return out;
    }

    public static void sortVideos(List<VideoItem> list, String by, final boolean desc) {
        Comparator<VideoItem> cmp;
        if ("date".equals(by)) {
            cmp = new Comparator<VideoItem>() {
                @Override public int compare(VideoItem a, VideoItem b) {
                    return Long.compare(Math.max(a.dateModified, a.dateAdded), Math.max(b.dateModified, b.dateAdded));
                }
            };
        } else if ("size".equals(by)) {
            cmp = new Comparator<VideoItem>() {
                @Override public int compare(VideoItem a, VideoItem b) { return Long.compare(a.size, b.size); }
            };
        } else if ("duration".equals(by)) {
            cmp = new Comparator<VideoItem>() {
                @Override public int compare(VideoItem a, VideoItem b) { return Long.compare(a.duration, b.duration); }
            };
        } else {
            cmp = new Comparator<VideoItem>() {
                @Override public int compare(VideoItem a, VideoItem b) { return Util.natural(a.name, b.name); }
            };
        }
        final Comparator<VideoItem> base = cmp;
        Collections.sort(list, new Comparator<VideoItem>() {
            @Override public int compare(VideoItem a, VideoItem b) {
                int r = base.compare(a, b);
                if (r == 0) r = Util.natural(a.name, b.name);
                return desc ? -r : r;
            }
        });
    }

    public static void sortFolders(List<FolderItem> list, String by, final boolean desc) {
        Comparator<FolderItem> cmp;
        if ("date".equals(by)) {
            cmp = new Comparator<FolderItem>() {
                @Override public int compare(FolderItem a, FolderItem b) { return Long.compare(a.lastModified, b.lastModified); }
            };
        } else if ("size".equals(by)) {
            cmp = new Comparator<FolderItem>() {
                @Override public int compare(FolderItem a, FolderItem b) { return Long.compare(a.totalSize, b.totalSize); }
            };
        } else if ("duration".equals(by)) {
            cmp = new Comparator<FolderItem>() {
                @Override public int compare(FolderItem a, FolderItem b) { return Long.compare(a.totalDuration, b.totalDuration); }
            };
        } else {
            cmp = new Comparator<FolderItem>() {
                @Override public int compare(FolderItem a, FolderItem b) { return Util.natural(a.name, b.name); }
            };
        }
        final Comparator<FolderItem> base = cmp;
        Collections.sort(list, new Comparator<FolderItem>() {
            @Override public int compare(FolderItem a, FolderItem b) {
                int r = base.compare(a, b);
                if (r == 0) r = Util.natural(a.name, b.name);
                return desc ? -r : r;
            }
        });
    }

    // ------------------------------------------------------------------ refresh: catch up with the storage

    /** File extensions the media scanner may take for video. */
    private static final Set<String> VIDEO_EXT = new HashSet<>(Arrays.asList(
            "mp4", "m4v", "mkv", "webm", "avi", "mov", "qt", "wmv", "asf", "flv", "f4v", "3gp", "3g2", "3gpp",
            "ts", "m2ts", "mts", "m2t", "tp", "trp", "mpg", "mpeg", "mpe", "m2v", "vob", "ogv", "ogm", "divx",
            "rm", "rmvb", "mxf", "dv"));

    /** Whether a file name looks like a video (by its extension). */
    static boolean isVideoName(String name) {
        return VIDEO_EXT.contains(Util.ext(name));
    }

    /** Files scanned once that did not become videos ("path|size|time"): left alone until they change. */
    private static final Set<String> notVideo = Collections.synchronizedSet(new HashSet<String>());

    private static final int MAX_SCAN = 300;

    /**
     * For a refresh the user asked for. MediaStore only hears of files that apps copy in or delete
     * with plain file access when it is told (Android 10 and older, some apps). This looks in the
     * folders that hold videos ({@code onlyFolder}: in that one only) for video files it does not
     * list and for listed ones that are gone, has those scanned, and returns the list read again, or
     * {@code known} when nothing was different. Not on the UI thread.
     */
    public static List<VideoItem> syncWithStorage(Context ctx, List<VideoItem> known, String onlyFolder) {
        // folder -> (lower-case file name -> path) of what MediaStore lists
        Map<String, Map<String, String>> dirs = new LinkedHashMap<>();
        if (onlyFolder != null) {
            if (!onlyFolder.startsWith("/")) return known;
            dirs.put(onlyFolder, new HashMap<String, String>());
        }
        for (VideoItem v : known) {
            if (v.path == null) continue;
            File f = new File(v.path);
            String d = f.getParent();
            if (d == null || (onlyFolder != null && !onlyFolder.equals(d))) continue;
            Map<String, String> names = dirs.get(d);
            if (names == null) {
                names = new HashMap<>();
                dirs.put(d, names);
            }
            names.put(f.getName().toLowerCase(Locale.ROOT), v.path);
        }
        List<String> gone = new ArrayList<>();
        Map<String, String> added = new LinkedHashMap<>();   // path -> "path|size|time"
        long start = SystemClock.uptimeMillis(), now = System.currentTimeMillis();
        for (Map.Entry<String, Map<String, String>> e : dirs.entrySet()) {
            if (gone.size() + added.size() >= MAX_SCAN || SystemClock.uptimeMillis() - start > 3000) break;
            File dir = new File(e.getKey());
            String[] names = dir.list();
            if (names == null) {
                // the folder itself was deleted or renamed; not when its parent cannot be read either
                // (an SD card taken out)
                File parent = dir.getParentFile();
                if (!dir.exists() && parent != null && parent.list() != null) gone.addAll(e.getValue().values());
                continue;
            }
            Set<String> onDisk = new HashSet<>();
            for (String n : names) {
                String lower = n.toLowerCase(Locale.ROOT);
                onDisk.add(lower);
                if (n.startsWith(".") || !VIDEO_EXT.contains(Util.ext(n)) || e.getValue().containsKey(lower)) continue;
                File f = new File(dir, n);
                if (!f.isFile()) continue;
                long mod = f.lastModified();
                if (Math.abs(now - mod) < 3000) continue;   // still being written
                String key = f.getPath() + "|" + f.length() + "|" + mod;
                if (!notVideo.contains(key)) added.put(f.getPath(), key);
            }
            for (Map.Entry<String, String> k : e.getValue().entrySet()) {
                if (!onDisk.contains(k.getKey()) && !new File(k.getValue()).exists()) gone.add(k.getValue());
            }
        }
        if (gone.isEmpty() && added.isEmpty()) return known;
        List<String> paths = new ArrayList<>(gone);
        paths.addAll(added.keySet());
        if (paths.size() > MAX_SCAN) paths = new ArrayList<>(paths.subList(0, MAX_SCAN));
        // scanning a file that is gone takes it out of MediaStore
        final CountDownLatch latch = new CountDownLatch(paths.size());
        boolean finished = false;
        try {
            MediaScannerConnection.scanFile(ctx.getApplicationContext(), paths.toArray(new String[0]), null,
                    (path, uri) -> latch.countDown());
            finished = latch.await(Math.min(12000, 3000 + 300L * paths.size()), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ex) {
            Log.w(TAG, "scan failed", ex);
        }
        Log.i(TAG, "refresh: " + gone.size() + " gone, " + added.size() + " new, scanned " + (finished ? "all" : "some"));
        List<VideoItem> fresh = load(ctx);
        if (finished) {
            // scanned and still not a video (not one really, or under .nomedia): not again next time
            Set<String> have = new HashSet<>();
            for (VideoItem v : fresh) if (v.path != null) have.add(v.path.toLowerCase(Locale.ROOT));
            for (String p : paths) {
                String key = added.get(p);
                if (key != null && !have.contains(p.toLowerCase(Locale.ROOT))) notVideo.add(key);
            }
        }
        return fresh;
    }

    /** Videos in the same folder as the given file path, sorted by the user's preference. */
    public static List<VideoItem> siblings(Context c, String path) {
        if (path == null) return new ArrayList<>();
        List<VideoItem> all = cache;
        if (all == null) all = load(c);
        String folder = new File(path).getParent();
        if (folder == null) return new ArrayList<>();
        List<VideoItem> list = inFolder(all, folder);
        sortVideos(list, Prefs.str(c, Prefs.SORT, "name"), Prefs.bool(c, Prefs.SORT_DESC, false));
        return list;
    }
}
