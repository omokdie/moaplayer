package com.moa.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/** Deleting folders with everything in them, and the folders that keep their other files. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class FolderDeleteTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final File SDROOT = new File("/storage/emulated/0");

    /** The database singleton must not outlive the test application it was opened for. */
    @Before @After
    public void freshHistory() throws Exception {
        Field f = HistoryDb.class.getDeclaredField("inst");
        f.setAccessible(true);
        HistoryDb old = (HistoryDb) f.get(null);
        if (old != null) old.close();
        f.set(null, null);
    }

    private static File mk(File dir, String name, int size) throws Exception {
        File f = new File(dir, name);
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(new byte[size]);
        }
        return f;
    }

    private static File mk(File dir, String name) throws Exception {
        return mk(dir, name, 1);
    }

    private static FolderItem folder(File dir, File... videos) {
        FolderItem f = new FolderItem();
        f.path = dir.getAbsolutePath();
        f.name = dir.getName();
        for (File v : videos) {
            VideoItem it = new VideoItem();
            it.path = v.getAbsolutePath();
            it.name = v.getName();
            it.folderPath = f.path;
            it.size = v.length();
            f.videos.add(it);
            f.totalSize += it.size;
        }
        return f;
    }

    /** A drama folder: videos, subtitles, poster, hidden file, info, a season folder, an empty folder. */
    private static File drama(File root) throws Exception {
        File d = new File(root, "Drama");
        mk(d, "E01.mp4", 10);
        mk(d, "E01.ko.srt");
        mk(d, "poster.jpg", 5);
        mk(d, ".nomedia", 0);
        mk(d, "info.nfo");
        mk(d, "S01/E02.mkv", 20);
        mk(d, "S01/sub/deep.txt");
        assertTrue(new File(d, "Extras").mkdirs());
        return d;
    }

    // ------------------------------------------------------------------ which folders are safe

    @Test public void storageRootsAndStandardFoldersAreProtected() {
        String[] yes = {"/storage/emulated/0", "/storage", "/storage/emulated", "/storage/emulated/10",
                "/storage/1234-5678", "/sdcard", "/storage/emulated/0/Movies", "/storage/emulated/0/download",
                "/storage/1234-5678/DCIM", "/storage/emulated/0/Android/data/com.app", "/storage/emulated/0/Android"};
        for (String p : yes) assertTrue(p, FileOps.isProtectedDir(new File(p), SDROOT));
        String[] no = {"/storage/emulated/0/Movies/Drama", "/storage/emulated/0/Drama", "/storage/1234-5678/Drama",
                "/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Download/Telegram"};
        for (String p : no) assertFalse(p, FileOps.isProtectedDir(new File(p), SDROOT));
    }

    @Test public void cameraAndPictureFoldersAreToldApart() {
        String[] yes = {"/storage/emulated/0/DCIM/Camera", "/storage/emulated/0/Pictures/Screenshots",
                "/storage/1234-5678/DCIM/Camera", "/storage/emulated/0/dcim", "/storage/emulated/0/DCIM/Camera/Trip"};
        for (String p : yes) assertTrue(p, FileOps.isPhotoDir(new File(p), SDROOT));
        String[] no = {"/storage/emulated/0/Download/Drama", "/storage/emulated/0/Movies/DCIM", "/storage/emulated/0",
                "/storage/1234-5678/Drama"};
        for (String p : no) assertFalse(p, FileOps.isPhotoDir(new File(p), SDROOT));
    }

    // ------------------------------------------------------------------ count and delete everything inside

    @Test public void countGoesAllTheWayDown() throws Exception {
        File root = tmp.newFolder("storage");
        FileOps.TreeCount c = FileOps.countTree(drama(root));
        assertEquals(2, c.videos);          // E01.mp4, S01/E02.mkv
        assertEquals(5, c.others);          // srt, jpg, .nomedia, nfo, deep.txt
        assertEquals(3, c.dirs);            // S01, S01/sub, Extras
        assertEquals(10 + 1 + 5 + 0 + 1 + 20 + 1, c.bytes);
    }

    @Test public void deleteTreeTakesEverythingInside() throws Exception {
        File root = tmp.newFolder("storage");
        File d = drama(root);
        File keep = mk(root, "Other/keep.mp4");
        FileOps.TreeResult r = FileOps.deleteTree(d, root, null, null);
        assertTrue(r.gone);
        assertFalse(d.exists());
        assertEquals(0, r.failed);
        assertEquals(7 + 4, r.paths.size());   // 7 files, 3 subfolders and the folder itself
        assertEquals(Arrays.asList(new File(d, "E01.mp4").getAbsolutePath(), new File(d, "S01/E02.mkv").getAbsolutePath()),
                sorted(r.videos));
        assertTrue(keep.exists());
        assertTrue(root.exists());
    }

    @Test public void linksAreRemovedButNeverFollowed() throws Exception {
        File root = tmp.newFolder("storage");
        File outside = new File(root, "Outside");
        File precious = mk(outside, "precious.txt");
        File movie = mk(outside, "movie.mp4");
        File d = new File(root, "Drama");
        mk(d, "E01.mp4");
        Files.createSymbolicLink(new File(d, "link").toPath(), outside.toPath());
        Files.createSymbolicLink(new File(d, "alias.mp4").toPath(), movie.toPath());
        assertTrue(FileOps.isLink(new File(d, "link")));
        assertTrue(FileOps.resolvesElsewhere(new File(d, "link")));   // the Android 7 way
        assertFalse(FileOps.isLink(outside));
        assertFalse(FileOps.resolvesElsewhere(outside));
        FileOps.TreeCount c = FileOps.countTree(d);
        assertEquals(0, c.dirs);   // the linked folder is not looked into
        FileOps.TreeResult r = FileOps.deleteTree(d, root, null, null);
        assertTrue(r.gone);
        assertTrue(precious.exists());
        assertTrue(movie.exists());
        assertTrue(outside.isDirectory());
    }

    @Test public void folderThatIsALinkIsNotDeleted() throws Exception {
        File root = tmp.newFolder("storage");
        File real = new File(root, "Real");
        File v = mk(real, "a.mp4");
        File link = new File(root, "Alias");
        Files.createSymbolicLink(link.toPath(), real.toPath());
        FileOps.TreeResult r = FileOps.deleteTree(link, root, null, null);
        assertFalse(r.gone);
        assertTrue(v.exists());
    }

    @Test public void storageRootAndStandardFoldersAreNeverDeletedWhole() throws Exception {
        File root = tmp.newFolder("storage");
        File v1 = mk(root, "loose.mp4");
        File v2 = mk(root, "Movies/film.mp4");
        File v3 = mk(root, "Download/doc.pdf");
        assertFalse(FileOps.deleteTree(root, root, null, null).gone);
        assertFalse(FileOps.deleteTree(new File(root, "Movies"), root, null, null).gone);
        assertFalse(FileOps.deleteTree(new File(root, "Download"), root, null, null).gone);
        assertTrue(v1.exists());
        assertTrue(v2.exists());
        assertTrue(v3.exists());
    }

    @Test public void shallowPathsAreRoots() {
        assertEquals(3, FileOps.segments("/storage/emulated/0"));
        assertEquals(2, FileOps.segments("/storage/1234-5678/"));
        assertTrue(FileOps.isStorageRoot(new File("/storage/1234-5678"), SDROOT));
        assertTrue(FileOps.isStorageRoot(new File("/mnt/sdcard"), SDROOT));
        assertFalse(FileOps.isStorageRoot(new File("/storage/1234-5678/Drama"), SDROOT));
    }

    // ------------------------------------------------------------------ standard / photo folders: videos only

    @Test public void videosOnlyKeepsTheOtherFiles() throws Exception {
        File root = tmp.newFolder("storage");
        File cam = new File(root, "DCIM/Camera");
        File v = mk(cam, "VID_1.mp4");
        File sub = mk(cam, "VID_1.srt");
        File photo = mk(cam, "IMG_1.jpg");
        FileOps.TreeResult r = FileOps.deleteVideosIn(cam, folder(cam, v).videos, null, true);
        assertFalse(v.exists());
        assertFalse(sub.exists());
        assertTrue(photo.exists());
        assertFalse(r.gone);
        assertEquals(Collections.singletonList(v.getAbsolutePath()), r.videos);
    }

    @Test public void folderLeftWithOnlyJunkGoesWhenAllowed() throws Exception {
        File root = tmp.newFolder("storage");
        File a = new File(root, "DCIM/Clips");
        File va = mk(a, "a.mp4");
        mk(a, ".nomedia", 0);
        assertTrue(FileOps.deleteVideosIn(a, folder(a, va).videos, null, true).gone);
        assertFalse(a.exists());

        File b = new File(root, "Movies");
        File vb = mk(b, "b.mp4");
        mk(b, ".nomedia", 0);
        assertFalse(FileOps.deleteVideosIn(b, folder(b, vb).videos, null, false).gone);
        assertTrue(b.isDirectory());
    }

    // ------------------------------------------------------------------ the plan shown before deleting

    @Test public void planCountsEverythingAndKeepsStandardAndPhotoFolders() throws Exception {
        File root = tmp.newFolder("storage");
        File d = drama(root);
        File s01 = new File(d, "S01");
        File movies = new File(root, "Movies");
        File m1 = mk(movies, "m1.mp4", 7);
        File cam = new File(root, "DCIM/Camera");
        File c1 = mk(cam, "VID_1.mp4", 3);
        mk(cam, "IMG_1.jpg");
        FileOps.FolderPlan p = FileOps.planFolderDelete(Arrays.asList(
                folder(s01, new File(s01, "E02.mkv")),   // inside Drama: goes along with it
                folder(d, new File(d, "E01.mp4")),
                folder(movies, m1),
                folder(cam, c1)), root);
        assertEquals(Collections.singletonList(d), p.whole);
        assertEquals(2, p.videosOnly.size());
        assertEquals(Arrays.asList("Movies", "Camera"), p.keptNames);
        assertTrue(p.standard);
        assertTrue(p.photo);
        assertEquals(2 + 1 + 1, p.videos);   // Drama's two, Movies' one, Camera's one
        assertEquals(5, p.others);           // only from Drama: the photo in Camera stays
        assertEquals(3, p.dirs);
        assertEquals(38 + 7 + 3, p.bytes);
    }

    @Test public void folderGoneMeanwhileOnlyLosesItsListEntries() throws Exception {
        File root = tmp.newFolder("storage");
        File gone = new File(root, "Gone");
        FolderItem f = folder(gone, new File(gone, "x.mp4"));
        FileOps.FolderPlan p = FileOps.planFolderDelete(Collections.singletonList(f), root);
        assertTrue(p.whole.isEmpty());
        assertEquals(1, p.videosOnly.size());
        assertTrue(p.keptNames.isEmpty());
        FileOps.TreeResult r = FileOps.deleteVideosIn(FileOps.folderDir(f), f.videos, null, true);
        assertTrue(r.gone);
        assertEquals(0, r.failed);
        assertEquals(1, r.paths.size());   // scanned, so MediaStore forgets it
        FileOps.TreeResult t = FileOps.deleteTree(gone, root, null, null);
        assertTrue(t.gone);
        assertEquals(0, t.failed);
    }

    // ------------------------------------------------------------------ history of deleted files

    @Test public void historyOfDeletedFilesGoes() {
        HistoryDb db = HistoryDb.get(RuntimeEnvironment.getApplication());
        String[] keys = {"/s/Drama/a.mp4", "/s/Drama/S01/b.mp4", "/s/Drama 2/c.mp4", "/s/Other/d.mp4",
                "/s/\uD83C\uDFAC Film/e.mp4", "/s/x/f.mp4"};
        for (String k : keys) db.mark(k, "file://" + k, "t", "f", 1000, HistoryDb.MARK_DONE);
        db.removePrefix("/s/Drama/");
        db.removePrefix("/s/\uD83C\uDFAC Film/");
        db.removeAll(Collections.singletonList("/s/x/f.mp4"));
        Map<String, HistoryDb.Entry> left = db.all();
        assertEquals(sorted(Arrays.asList("/s/Drama 2/c.mp4", "/s/Other/d.mp4")), sorted(left.keySet()));
    }

    @Test public void renamingAFolderWithEmojiMovesItsHistory() {
        HistoryDb db = HistoryDb.get(RuntimeEnvironment.getApplication());
        db.mark("/s/\uD83C\uDFAC Film/e.mp4", "u", "t", "f", 1000, HistoryDb.MARK_DONE);
        db.renamePrefix("/s/\uD83C\uDFAC Film/", "/s/Film/", "Film");
        assertEquals(Collections.singleton("/s/Film/e.mp4"), db.all().keySet());
    }

    private static java.util.List<String> sorted(java.util.Collection<String> c) {
        java.util.List<String> l = new java.util.ArrayList<>(c);
        Collections.sort(l);
        return l;
    }
}
