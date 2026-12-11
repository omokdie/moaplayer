package com.moa.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import android.media.MediaScannerConnection;
import java.util.Collections;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = MediaRepoSyncTest.Scanner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MediaRepoSyncTest {
    /** Like the real scanner: reports each path as done. */
    @Implements(MediaScannerConnection.class)
    public static class Scanner {
        static final List<String> paths = new ArrayList<>();

        @Implementation
        protected static void scanFile(Context c, String[] p, String[] m, MediaScannerConnection.OnScanCompletedListener cb) {
            Collections.addAll(paths, p);
            if (cb != null) for (String x : p) cb.onScanCompleted(x, null);
        }
    }

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context ctx;

    @Before public void setUp() {
        ctx = RuntimeEnvironment.getApplication();
        Scanner.paths.clear();
    }

    private static File file(File dir, String name, long ageMs) throws Exception {
        File f = new File(dir, name);
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(new byte[]{1, 2, 3});
        }
        assertTrue(f.setLastModified(System.currentTimeMillis() - ageMs));
        return f;
    }

    private static VideoItem item(File f) {
        VideoItem v = new VideoItem();
        v.path = f.getAbsolutePath();
        v.name = f.getName();
        v.folderPath = f.getParent();
        return v;
    }

    private static Set<String> scanned() {
        return new HashSet<>(Scanner.paths);
    }

    @Test public void nothingDifferentMeansNoScanAndSameList() throws Exception {
        File dir = tmp.newFolder("Movies");
        List<VideoItem> known = new ArrayList<>();
        known.add(item(file(dir, "A.mp4", 60_000)));
        file(dir, "A.smi", 60_000);
        file(dir, "poster.jpg", 60_000);
        assertSame(known, MediaRepo.syncWithStorage(ctx, known, null));
        assertTrue(scanned().isEmpty());
    }

    @Test public void findsNewAndGoneFiles() throws Exception {
        File dir = tmp.newFolder("Movies");
        List<VideoItem> known = new ArrayList<>();
        known.add(item(file(dir, "Keep.mp4", 60_000)));
        File gone = new File(dir, "Gone.mkv");
        known.add(item(gone));                          // MediaStore lists it, the disk does not
        File added = file(dir, "New.MKV", 60_000);       // on disk, MediaStore does not know it
        file(dir, ".hidden.mp4", 60_000);                // hidden: left alone
        file(dir, "notes.txt", 60_000);                  // not a video
        file(dir, "writing.mp4", 0);                     // still being written
        MediaRepo.syncWithStorage(ctx, known, null);
        Set<String> s = scanned();
        assertTrue(s.toString(), s.contains(gone.getAbsolutePath()));
        assertTrue(s.toString(), s.contains(added.getAbsolutePath()));
        assertEquals(s.toString(), 2, s.size());
    }

    @Test public void nameCaseDoesNotCount() throws Exception {
        File dir = tmp.newFolder("Movies");
        file(dir, "Film.mp4", 60_000);
        List<VideoItem> known = new ArrayList<>();
        VideoItem v = item(new File(dir, "Film.mp4"));
        v.path = dir.getAbsolutePath() + "/film.MP4";   // MediaStore spelled it differently
        known.add(v);
        // the file system here is case sensitive, so "film.MP4" itself is missing: only the case
        // compare keeps "Film.mp4" from looking new
        MediaRepo.syncWithStorage(ctx, known, null);
        assertFalse(scanned().contains(dir.getAbsolutePath() + "/Film.mp4"));
    }

    @Test public void onlyFolderLooksInThatFolderOnly() throws Exception {
        File a = tmp.newFolder("A"), b = tmp.newFolder("B");
        List<VideoItem> known = new ArrayList<>();
        known.add(item(file(a, "a1.mp4", 60_000)));
        known.add(item(file(b, "b1.mp4", 60_000)));
        File newA = file(a, "a2.mp4", 60_000);
        file(b, "b2.mp4", 60_000);
        MediaRepo.syncWithStorage(ctx, known, a.getAbsolutePath());
        Set<String> s = scanned();
        assertEquals(s.toString(), 1, s.size());
        assertTrue(s.contains(newA.getAbsolutePath()));
    }

    @Test public void emptyOnlyFolderStillLooked() throws Exception {
        File a = tmp.newFolder("A");
        File n = file(a, "first.webm", 60_000);
        MediaRepo.syncWithStorage(ctx, new ArrayList<VideoItem>(), a.getAbsolutePath());
        assertTrue(scanned().contains(n.getAbsolutePath()));
    }

    @Test public void deletedFolderMakesAllItsVideosGone() throws Exception {
        File root = tmp.newFolder("root");
        File dir = new File(root, "Old");
        List<VideoItem> known = new ArrayList<>();
        known.add(item(new File(dir, "x.mp4")));
        known.add(item(new File(dir, "y.mp4")));
        MediaRepo.syncWithStorage(ctx, known, null);
        assertEquals(2, scanned().size());
    }

    @Test public void unreadableParentIsNotTakenAsGone() throws Exception {
        List<VideoItem> known = new ArrayList<>();
        known.add(item(new File("/no/such/volume/Movies/x.mp4")));
        MediaRepo.syncWithStorage(ctx, known, null);
        assertTrue(scanned().isEmpty());
    }

    @Test public void notVideoIsNotScannedTwice() throws Exception {
        File dir = tmp.newFolder("Movies");
        file(dir, "broken.avi", 60_000);
        List<VideoItem> known = new ArrayList<>();
        known.add(item(file(dir, "ok.mp4", 60_000)));
        MediaRepo.syncWithStorage(ctx, known, null);   // scanned; MediaStore (empty here) still has no row
        assertEquals(1, scanned().size());
        Scanner.paths.clear();
        MediaRepo.syncWithStorage(ctx, known, null);
        assertTrue(scanned().isEmpty());
    }
}
