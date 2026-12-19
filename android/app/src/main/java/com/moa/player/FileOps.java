package com.moa.player;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Moving, copying, renaming and deleting video files together with their subtitle files, and deleting whole folders. */
final class FileOps {
    private FileOps() {}

    /** Files that are surely not videos (posters, info files…): they never own subtitles. */
    private static final Set<String> NOT_VIDEO_EXT = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "tif", "tiff", "nfo", "txt", "xml",
            "json", "md5", "sha1", "sfv", "par2", "torrent", "url", "lnk", "ini", "db", "log", "htm", "html",
            "pdf", "zip", "rar", "7z", "nomedia"));

    /**
     * Whether another file next to a video may be a video that shares its subtitles. Anything that is
     * not clearly something else counts (".3gpp", ".qt", ".m2t"…): wrongly keeping a subtitle file is
     * harmless, wrongly deleting or moving another video's subtitles is not.
     */
    static boolean mayBeVideo(String name) {
        return !SubtitleParser.isSubtitleFile(name) && !NOT_VIDEO_EXT.contains(Util.ext(name))
                && !name.endsWith(PART);
    }

    /** Hidden name a copy is written under until it is complete: a killed copy never looks like the file. */
    private static final String PART = ".moa-part";

    private static File partFile(File dst) {
        return new File(dst.getParentFile(), "." + dst.getName() + PART);
    }

    /** Removes copies left half done (app killed during a copy) more than 10 minutes ago. */
    static void cleanParts(File dir) {
        File[] all = dir != null ? dir.listFiles() : null;
        if (all == null) return;
        long old = System.currentTimeMillis() - 10 * 60_000L;
        for (File f : all) {
            String n = f.getName();
            if (f.isFile() && n.startsWith(".") && n.endsWith(PART) && f.lastModified() < old) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    // ------------------------------------------------------------------ subtitle files of a video

    /** Subtitle files that go with a video: "Movie.smi", "Movie.ko.srt", "Movie_eng.srt" for "Movie.mp4". */
    static final class Sidecars {
        final List<File> files = new ArrayList<>();
        /** Another video in the folder has the same name ("Movie.mkv" next to "Movie.mp4"): they share them. */
        boolean shared;
    }

    private static String base(String name) {
        return Util.stripExt(name).toLowerCase(Locale.ROOT);
    }

    /** Whether a subtitle name (without extension, lower case) goes with a video name ("movie.ko" with "movie"). */
    static boolean belongs(String subBase, String videoBase) {
        return subBase.equals(videoBase) || subBase.startsWith(videoBase + ".")
                || subBase.startsWith(videoBase + "_") || subBase.startsWith(videoBase + " ");
    }

    static Sidecars sidecarsOf(File video) {
        Sidecars s = new Sidecars();
        File dir = video.getParentFile();
        File[] all = dir != null ? dir.listFiles() : null;
        if (all == null) return s;
        String name = video.getName();
        String vb = base(name);
        List<String> others = new ArrayList<>();
        for (File f : all) {
            String n = f.getName();
            if (n.equals(name) || !mayBeVideo(n) || !f.isFile()) continue;
            String b = base(n);
            if (b.equals(vb)) s.shared = true;
            else if (b.length() > vb.length()) others.add(b);
        }
        for (File f : all) {
            String n = f.getName();
            if (!SubtitleParser.isSubtitleFile(n) || !f.isFile()) continue;
            String sb = base(n);
            if (!belongs(sb, vb)) continue;
            // "Movie 2.srt" next to "Movie.mp4" and "Movie 2.mp4" belongs to the longer name
            boolean other = false;
            for (String b : others) {
                if (belongs(sb, b)) {
                    other = true;
                    break;
                }
            }
            if (!other) s.files.add(f);
        }
        return s;
    }

    /** Gives the subtitle files the new video name ("Old.ko.srt" -> "New.ko.srt"), in {@code dir}. */
    private static File sidecarTarget(File sub, File oldVideo, File newVideo, File dir) {
        int ob = Util.stripExt(oldVideo.getName()).length();
        String rest = sub.getName().length() >= ob ? sub.getName().substring(ob) : sub.getName();
        return new File(dir, Util.stripExt(newVideo.getName()) + rest);
    }

    static void renameSidecars(File oldVideo, File newVideo, Sidecars subs) {
        for (File s : subs.files) {
            File t = sidecarTarget(s, oldVideo, newVideo, s.getParentFile());
            if (t.exists()) continue;
            if (subs.shared) copyPlain(s, t, false);
            else //noinspection ResultOfMethodCallIgnored
                s.renameTo(t);
        }
    }

    /** "movie.mp4" -> "Movie.mp4": shared storage ignores case, so go through a temporary name. */
    static boolean renameCaseOnly(File from, File to) {
        File tmp = new File(from.getParentFile(), from.getName() + ".moa-rename");
        if (!from.renameTo(tmp)) return false;
        if (tmp.renameTo(to)) return true;
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(from);   // put it back
        return false;
    }

    /** A free name in {@code dir}: "Movie.mp4", else "Movie (1).mp4", "Movie (2).mp4"… */
    static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String b = dot > 0 ? name.substring(0, dot) : name;
        String e = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            f = new File(dir, b + " (" + i + ")" + e);
            if (!f.exists()) return f;
        }
        return new File(dir, b + " (" + System.currentTimeMillis() + ")" + e);
    }

    /** "/storage/emulated/0" or "/storage/1234-5678": a move inside one is a quick rename. */
    static String volumeOf(String path) {
        if (path == null) return "";
        String[] p = path.split("/");
        if (p.length > 3 && "storage".equals(p[1]) && "emulated".equals(p[2])) return "/storage/emulated/" + p[3];
        if (p.length > 2 && "storage".equals(p[1])) return "/storage/" + p[2];
        if (p.length > 1) return "/" + p[1];
        return "/";
    }

    // ------------------------------------------------------------------ delete

    static final class DeleteResult {
        int ok, failed;
        final List<String> gone = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
    }

    /**
     * Deletes a video file. Android 9 and older cannot write to SD cards through the file API, but
     * MediaStore (which deletes the file with its entry) can: tried when the file API fails.
     */
    static boolean deleteVideo(File f, Uri uri, ContentResolver cr) {
        if (!f.exists() || f.delete()) return true;
        if (cr == null || uri == null) return false;
        try {
            cr.delete(uri, null, null);
        } catch (RuntimeException ignored) {   // e.g. RecoverableSecurityException
        }
        return !f.exists();
    }

    static DeleteResult delete(List<VideoItem> items, ContentResolver cr) {
        DeleteResult r = new DeleteResult();
        List<File> deleted = new ArrayList<>();
        for (VideoItem v : items) {
            if (v.path == null) {
                r.failed++;
                continue;
            }
            File f = new File(v.path);
            if (deleteVideo(f, v.uri, cr)) {
                r.ok++;
                r.gone.add(f.getAbsolutePath());
                r.keys.add(v.key());
                deleted.add(f);
            } else {
                r.failed++;
            }
        }
        deleteSidecars(deleted, r.gone);
        return r;
    }

    /**
     * Deletes the subtitle files of videos that were just deleted (their paths go to {@code gone}).
     * Looked for once the videos are gone: a subtitle file that same-name videos share ("Movie.mkv"
     * and "Movie.mp4") goes when all of them were deleted and stays while one is left, and one that
     * belongs to a longer-named video still there ("Movie 2.srt" for "Movie 2.mp4") stays too.
     */
    static void deleteSidecars(List<File> deletedVideos, List<String> gone) {
        Map<File, List<String>> byDir = new LinkedHashMap<>();
        for (File v : deletedVideos) {
            File d = v.getParentFile();
            if (d == null) continue;
            List<String> bases = byDir.get(d);
            if (bases == null) {
                bases = new ArrayList<>();
                byDir.put(d, bases);
            }
            bases.add(base(v.getName()));
        }
        for (Map.Entry<File, List<String>> e : byDir.entrySet()) {
            File[] all = e.getKey().listFiles();
            if (all == null) continue;
            List<String> left = new ArrayList<>();   // videos still in the folder
            List<File> subs = new ArrayList<>();
            for (File f : all) {
                String n = f.getName();
                if (SubtitleParser.isSubtitleFile(n)) {
                    if (f.isFile()) subs.add(f);
                } else if (mayBeVideo(n) && f.isFile()) {
                    left.add(base(n));
                }
            }
            for (File s : subs) {
                String sb = base(s.getName());
                // the subtitle goes with the video whose name matches it the most closely
                int del = -1, keep = -1;
                for (String b : e.getValue()) if (b.length() > del && belongs(sb, b)) del = b.length();
                for (String b : left) if (b.length() > keep && belongs(sb, b)) keep = b.length();
                if (del >= 0 && del > keep && s.delete()) gone.add(s.getAbsolutePath());
            }
        }
    }

    // ------------------------------------------------------------------ folders: which ones are safe, delete with everything inside

    /** Standard folders right under a storage root: never renamed, never deleted as a whole. */
    private static final String[] STANDARD_DIRS = {"DCIM", "Download", "Downloads", "Movies", "Pictures", "Music",
            "Documents", "Podcasts", "Ringtones", "Alarms", "Notifications", "Audiobooks", "Recordings", "Android"};

    /** Number of names in a path: "/storage/emulated/0" has 3. */
    static int segments(String path) {
        int n = 0;
        for (String s : path.split("/")) if (!s.isEmpty()) n++;
        return n;
    }

    /**
     * A storage root or anything above one: the internal storage ({@code root}, "/storage/emulated/0"),
     * an SD card ("/storage/1234-5678"), "/storage", "/sdcard"…
     */
    static boolean isStorageRoot(File dir, File root) {
        String p = dir.getAbsolutePath();
        if (p.equals(root.getAbsolutePath())) return true;
        int n = segments(p);
        return n < 3 || (n == 3 && p.startsWith("/storage/emulated/"));
    }

    /** Storage roots, the standard folders right under them (DCIM, Download, Movies…) and Android/ are left alone. */
    static boolean isProtectedDir(File dir, File root) {
        if (isStorageRoot(dir, root)) return true;
        String p = dir.getAbsolutePath().toLowerCase(Locale.ROOT);
        if (p.contains("/android/data") || p.contains("/android/obb") || p.endsWith("/android")) return true;
        File parent = dir.getParentFile();
        if (parent == null) return true;
        if (!isStorageRoot(parent, root)) return false;
        for (String s : STANDARD_DIRS) if (s.equalsIgnoreCase(dir.getName())) return true;
        return false;
    }

    /** In DCIM or Pictures (camera, screenshots…): deleting such a folder never takes its photos. */
    static boolean isPhotoDir(File dir, File root) {
        for (File d = dir; d != null && !isStorageRoot(d, root); d = d.getParentFile()) {
            File parent = d.getParentFile();
            if (parent == null) return false;
            if (isStorageRoot(parent, root)) {
                return d.getName().equalsIgnoreCase("DCIM") || d.getName().equalsIgnoreCase("Pictures");
            }
        }
        return false;
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * {@link #isProtectedDir} for the path and for where it really leads ("/sdcard/Movies" is
     * "/storage/emulated/0/Movies"). When that cannot be told, the folder counts as protected.
     */
    static boolean isProtected(File dir, File root) {
        File c = canonical(dir);
        return c == null || isProtectedDir(dir, root) || isProtectedDir(c, root);
    }

    /** {@link #isPhotoDir} for the path and for where it really leads. */
    static boolean isPhoto(File dir, File root) {
        File c = canonical(dir);
        return isPhotoDir(dir, root) || (c != null && isPhotoDir(c, root));
    }

    /** A symbolic link: removed itself, never followed (it may point anywhere). */
    static boolean isLink(File f) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                return Files.isSymbolicLink(f.toPath());
            } catch (RuntimeException e) {
                return true;   // cannot tell: do not go in
            }
        }
        return resolvesElsewhere(f);
    }

    /** Android 7 (no java.nio.file): where a link really leads differs from its own path. */
    static boolean resolvesElsewhere(File f) {
        try {
            File parent = f.getParentFile();
            File c = parent == null ? f : new File(parent.getCanonicalFile(), f.getName());
            return !c.getCanonicalPath().equals(c.getAbsolutePath());
        } catch (IOException | RuntimeException e) {
            return true;   // cannot tell: do not go in
        }
    }

    /** ".nomedia" and "Thumbs.db": a folder holding only these counts as empty. */
    private static boolean isJunk(String name) {
        return name.equals(".nomedia") || name.equalsIgnoreCase("thumbs.db");
    }

    /** What a folder holds, all the way down. */
    static final class TreeCount {
        int videos, others, dirs;   // dirs: subfolders, not the folder itself
        long bytes;
    }

    static TreeCount countTree(File dir) {
        TreeCount c = new TreeCount();
        Deque<File> todo = new ArrayDeque<>();
        todo.push(dir);
        while (!todo.isEmpty()) {
            File[] kids = todo.pop().listFiles();
            if (kids == null) continue;
            for (File k : kids) {
                if (k.isDirectory() && !isLink(k)) {
                    c.dirs++;
                    todo.push(k);
                    continue;
                }
                if (MediaRepo.isVideoName(k.getName())) c.videos++;
                else c.others++;
                c.bytes += k.length();
            }
        }
        return c;
    }

    static final class TreeResult {
        /** Files and folders that could not be deleted. */
        int failed;
        /** The folder itself is gone. */
        boolean gone;
        /** Deleted files and folders (history entries go, the media scanner is told). */
        final List<String> paths = new ArrayList<>();
        /** The videos among them. */
        final List<String> videos = new ArrayList<>();
    }

    /**
     * Deletes a folder with everything in it: files (hidden ones too) and subfolders. A link is
     * removed itself, never followed. A video that the file API cannot delete (SD card, Android 9
     * and older) goes through MediaStore when {@code uris} knows it. Never a storage root or a
     * standard folder ({@link #isProtected}), never a folder that is itself a link. Not on the UI thread.
     */
    static TreeResult deleteTree(File dir, File root, Map<String, Uri> uris, ContentResolver cr) {
        TreeResult r = new TreeResult();
        if (!dir.exists() && !isLink(dir)) {
            r.gone = true;   // deleted meanwhile (another app, an earlier delete)
            return r;
        }
        if (segments(dir.getAbsolutePath()) < 3 || !dir.isDirectory() || isLink(dir) || isProtected(dir, root)) {
            r.failed++;
            return r;
        }
        List<File> dirs = new ArrayList<>();   // each one before the folders inside it
        Deque<File> todo = new ArrayDeque<>();
        todo.push(dir);
        while (!todo.isEmpty()) {
            File d = todo.pop();
            dirs.add(d);
            File[] kids = d.listFiles();
            if (kids == null) continue;   // unreadable: it stays (and is counted when it cannot go)
            for (File k : kids) {
                if (k.isDirectory() && !isLink(k)) {
                    todo.push(k);
                    continue;
                }
                String path = k.getAbsolutePath();
                boolean video = MediaRepo.isVideoName(k.getName());
                boolean ok = video ? deleteVideo(k, uris != null ? uris.get(path) : null, cr) : k.delete() || !k.exists();
                if (!ok) {
                    r.failed++;
                    continue;
                }
                r.paths.add(path);
                if (video) r.videos.add(path);
            }
        }
        // the deepest folders first: each is empty by the time it is deleted
        for (int i = dirs.size() - 1; i >= 0; i--) {
            File d = dirs.get(i);
            if (d.delete() || !d.exists()) r.paths.add(d.getAbsolutePath());
            else r.failed++;
        }
        r.gone = !dir.exists();
        return r;
    }

    /**
     * Deletes the given videos of a folder with their subtitle files; the other files stay. With
     * {@code removeEmpty} the folder goes too when nothing but ".nomedia" / "Thumbs.db" is left.
     * {@code dir} may be null (MediaStore gave no real folder): then only videos with a path go.
     */
    static TreeResult deleteVideosIn(File dir, List<VideoItem> videos, ContentResolver cr, boolean removeEmpty) {
        TreeResult r = new TreeResult();
        List<File> deleted = new ArrayList<>();
        for (VideoItem v : videos) {
            File f = v.path != null ? new File(v.path) : (dir != null && v.name != null ? new File(dir, v.name) : null);
            if (f != null && deleteVideo(f, v.uri, cr)) {
                deleted.add(f);
                r.paths.add(f.getAbsolutePath());
                r.videos.add(f.getAbsolutePath());
            } else {
                r.failed++;
            }
        }
        // all their subtitle files ("Movie.ko.srt", "Movie_eng.srt"…)
        deleteSidecars(deleted, r.paths);
        if (dir != null && removeEmpty && dir.isDirectory() && !isLink(dir)) {
            File[] left = dir.listFiles();
            boolean onlyJunk = left != null;
            if (left != null) {
                for (File x : left) {
                    if (!x.isFile() || !isJunk(x.getName())) {
                        onlyJunk = false;
                        break;
                    }
                }
            }
            if (onlyJunk) {
                for (File x : left) //noinspection ResultOfMethodCallIgnored
                    x.delete();
                if (dir.delete()) r.paths.add(dir.getAbsolutePath());
            }
        }
        r.gone = dir == null || !dir.exists();
        return r;
    }

    /** What "삭제" does with selected folders, worked out (and counted) before asking. */
    static final class FolderPlan {
        /** Deleted with everything in them (a folder inside another one that goes is left out: it goes along). */
        final List<File> whole = new ArrayList<>();
        /** Standard folders, photo folders and folders without a real directory: only their videos (and subtitles) go. */
        final List<FolderItem> videosOnly = new ArrayList<>();
        /** Names of the standard / photo folders among them, which stay. */
        final List<String> keptNames = new ArrayList<>();
        /** Kinds of the folders that stay: standard ones (Download, Movies…), photo ones (DCIM, Pictures). */
        boolean standard, photo;
        /** Everything that goes: videos, other files, subfolders, bytes. */
        int videos, others, dirs;
        long bytes;
    }

    /** Real directory behind a folder entry (null when MediaStore gave no path or it is gone). */
    static File folderDir(FolderItem f) {
        if (f.path == null || !f.path.startsWith("/")) return null;
        File d = new File(f.path);
        return d.isDirectory() ? d : null;
    }

    /** Not on the UI thread: counts everything inside the folders that go whole. */
    static FolderPlan planFolderDelete(List<FolderItem> folders, File root) {
        FolderPlan p = new FolderPlan();
        List<File> whole = new ArrayList<>();
        List<FolderItem> only = new ArrayList<>();
        for (FolderItem f : folders) {
            File dir = folderDir(f);
            if (dir != null && !isLink(dir) && !isProtected(dir, root) && !isPhoto(dir, root)) whole.add(dir);
            else only.add(f);
        }
        // shortest paths first: a folder inside one that goes whole is already covered
        Collections.sort(whole, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getAbsolutePath().length() - b.getAbsolutePath().length();
            }
        });
        for (File d : whole) if (!inside(d, p.whole)) p.whole.add(d);
        for (FolderItem f : only) {
            if (f.path != null && f.path.startsWith("/") && inside(new File(f.path), p.whole)) continue;
            p.videosOnly.add(f);
            p.videos += f.videos.size();
            p.bytes += Math.max(0, f.totalSize);
            File dir = folderDir(f);
            if (dir == null) continue;
            p.keptNames.add(f.name);
            if (isPhoto(dir, root)) p.photo = true;
            else p.standard = true;
        }
        for (File d : p.whole) {
            TreeCount c = countTree(d);
            p.videos += c.videos;
            p.others += c.others;
            p.dirs += c.dirs;
            p.bytes += c.bytes;
        }
        return p;
    }

    /** Whether {@code d} is one of {@code dirs} or inside one of them. */
    private static boolean inside(File d, List<File> dirs) {
        String p = d.getAbsolutePath() + "/";
        for (File x : dirs) if (p.startsWith(x.getAbsolutePath() + "/")) return true;
        return false;
    }

    // ------------------------------------------------------------------ move / copy

    interface Progress {
        /** File {@code i} of {@code n} ({@code name}); {@code done} of {@code total} bytes copied (total 0: count files). */
        void update(int i, int n, long done, long total, String name);

        boolean cancelled();

        /** A video was moved: its history should follow at once (a batch may be cut short). */
        void moved(String from, String to);
    }

    static final class Result {
        int ok, failed, skipped;
        /** Moves that had to copy (another storage) and could not delete the original afterwards. */
        int keptOriginal;
        boolean cancelled;
        final List<String> scan = new ArrayList<>();
        /** Moved videos: {old path, new path}. */
        final List<String[]> moved = new ArrayList<>();
    }

    /** Bytes that a transfer really copies (a move on the same storage is only a rename). */
    static long bytesToCopy(List<VideoItem> items, File dest, boolean copy) {
        String vol = volumeOf(dest.getAbsolutePath());
        long n = 0;
        for (VideoItem v : items) {
            if (v.path == null) continue;
            if (copy || !vol.equals(volumeOf(v.path))) n += new File(v.path).length();
        }
        return n;
    }

    static Result transfer(List<VideoItem> items, File dest, boolean copy, Progress p, ContentResolver cr) {
        Result r = new Result();
        int n = items.size();
        long total = bytesToCopy(items, dest, copy);
        long done = 0;
        String destPath = dest.getAbsolutePath();
        String destVol = volumeOf(destPath);
        cleanParts(dest);
        for (int i = 0; i < n; i++) {
            if (p.cancelled()) {
                r.cancelled = true;
                break;
            }
            VideoItem v = items.get(i);
            File src = v.path != null ? new File(v.path) : null;
            if (src == null || !src.isFile()) {
                r.failed++;
                continue;
            }
            p.update(i, n, done, total, src.getName());
            File parent = src.getParentFile();
            if (!copy && parent != null && parent.getAbsolutePath().equals(destPath)) {
                r.skipped++;   // already there
                continue;
            }
            boolean bytes = copy || !destVol.equals(volumeOf(src.getAbsolutePath()));
            long len = src.length();
            Sidecars subs = sidecarsOf(src);
            File dst = unique(dest, src.getName());
            boolean ok = false, original = false;
            if (!copy && src.renameTo(dst)) {
                ok = true;
            } else if (copyFile(src, dst, i, n, done, total, p)) {
                ok = true;
                if (!copy && !deleteVideo(src, v.uri, cr)) original = true;
            }
            if (bytes) done += len;
            if (!ok) {
                if (p.cancelled()) {
                    r.cancelled = true;
                    break;
                }
                r.failed++;
                continue;
            }
            r.ok++;
            r.scan.add(dst.getAbsolutePath());
            if (!copy && !original) {
                r.scan.add(src.getAbsolutePath());
                r.moved.add(new String[]{src.getAbsolutePath(), dst.getAbsolutePath()});
                p.moved(src.getAbsolutePath(), dst.getAbsolutePath());
            }
            if (original) r.keptOriginal++;
            // subtitles go along, renamed like the video when it needed a free name
            boolean moveSubs = !copy && !original && !subs.shared;
            for (File s : subs.files) {
                File t = sidecarTarget(s, src, dst, dest);
                if (t.exists()) continue;
                if (moveSubs) {
                    if (!s.renameTo(t) && copyPlain(s, t, true)) //noinspection ResultOfMethodCallIgnored
                        s.delete();
                } else {
                    copyPlain(s, t, false);
                }
            }
        }
        return r;
    }

    /**
     * Copies under a hidden temporary name and renames it to {@code dst} only when it is complete and
     * on the storage (fsync): if the app is killed meanwhile, no half file shows up as a video.
     */
    private static boolean copyFile(File src, File dst, int i, int n, long done, long total, Progress p) {
        File part = partFile(dst);
        byte[] buf = new byte[1 << 20];
        long pos = 0;
        boolean ok = false;
        try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(part)) {
            int r;
            while ((r = in.read(buf)) > 0) {
                if (p.cancelled()) return false;
                out.write(buf, 0, r);
                pos += r;
                p.update(i, n, done + pos, total, src.getName());
            }
            // a move deletes the original next: the copy must really be on the storage first
            out.getFD().sync();
            ok = true;
        } catch (IOException | RuntimeException e) {
            ok = false;
        } finally {
            if (!ok) //noinspection ResultOfMethodCallIgnored
                part.delete();
        }
        if (!ok) return false;
        if (dst.exists() || !part.renameTo(dst)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            return false;
        }
        //noinspection ResultOfMethodCallIgnored
        dst.setLastModified(src.lastModified());
        return true;
    }

    /** Small files (subtitles). {@code sync}: the original is deleted next. */
    static boolean copyPlain(File src, File dst, boolean sync) {
        boolean ok = false;
        try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            if (sync) out.getFD().sync();
            ok = true;
        } catch (IOException | RuntimeException e) {
            ok = false;
        } finally {
            if (!ok) //noinspection ResultOfMethodCallIgnored
                dst.delete();
        }
        return ok;
    }
}
