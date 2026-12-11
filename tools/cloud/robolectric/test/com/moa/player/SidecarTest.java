package com.moa.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class SidecarTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static File mk(File dir, String name) throws Exception {
        File f = new File(dir, name);
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(1);
        }
        return f;
    }

    /** Deletes the videos, then their subtitle files the way the app does. */
    private static void deleteVideos(File... videos) {
        for (File v : videos) assertTrue(v.delete());
        FileOps.deleteSidecars(Arrays.asList(videos), new ArrayList<String>());
    }

    @Test public void sharedSubtitleGoesWhenAllSameNameVideosAreDeleted() throws Exception {
        File d = tmp.newFolder();
        File mp4 = mk(d, "Movie.mp4"), mkv = mk(d, "Movie.mkv"), smi = mk(d, "Movie.smi");
        deleteVideos(mp4, mkv);
        assertFalse(smi.exists());
    }

    @Test public void sharedSubtitleStaysWhileOneIsLeft() throws Exception {
        File d = tmp.newFolder();
        File mp4 = mk(d, "Movie.mp4");
        mk(d, "Movie.mkv");
        File smi = mk(d, "Movie.smi");
        deleteVideos(mp4);
        assertTrue(smi.exists());
    }

    @Test public void allNamedSubtitlesGoButAnotherVideosStay() throws Exception {
        File d = tmp.newFolder();
        File v = mk(d, "Movie.mp4");
        mk(d, "Movie 2.mp4");
        File ko = mk(d, "Movie.ko.srt"), eng = mk(d, "Movie_eng.srt"), sp = mk(d, "Movie spanish.ass");
        File other = mk(d, "Movie 2.srt"), poster = mk(d, "Movie.jpg");
        deleteVideos(v);
        assertFalse(ko.exists());
        assertFalse(eng.exists());
        assertFalse(sp.exists());
        assertTrue(other.exists());
        assertTrue(poster.exists());
    }

    @Test public void subtitleOfDeletedLongerNameGoesEvenWithShorterNameLeft() throws Exception {
        File d = tmp.newFolder();
        mk(d, "Movie.mp4");
        File v2 = mk(d, "Movie 2.mp4");
        File s2 = mk(d, "Movie 2.srt"), s1 = mk(d, "Movie.srt");
        deleteVideos(v2);
        assertFalse(s2.exists());
        assertTrue(s1.exists());
    }

    @Test public void findSidecarsSkipsAnotherVideosSubtitles() throws Exception {
        File d = tmp.newFolder();
        File v = mk(d, "Movie.mp4");
        mk(d, "Movie 2.mp4");
        File ko = mk(d, "Movie.ko.srt"), other = mk(d, "Movie 2.srt"), exact = mk(d, "Movie.srt"), smi = mk(d, "Movie.smi");
        List<File> others = new ArrayList<>();
        List<File> found = SubtitleParser.findSidecars(v.getPath(), others);
        assertEquals(Arrays.asList(smi, exact, ko), found);
        assertEquals(Arrays.asList(other), others);
    }

    @Test public void findSidecarsKeepsPartialWhenNoOtherVideo() throws Exception {
        File d = tmp.newFolder();
        File v = mk(d, "Show.S01E01.mkv");
        File ko = mk(d, "Show.S01E01.ko.srt"), en = mk(d, "Show.S01E01_en.srt");
        List<File> found = SubtitleParser.findSidecars(v.getPath(), new ArrayList<File>());
        assertEquals(2, found.size());
        assertTrue(found.contains(ko));
        assertTrue(found.contains(en));
    }
}
