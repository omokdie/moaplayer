package com.moa.player;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Stores resume positions, last played time and per-file subtitle delay. */
public final class HistoryDb extends SQLiteOpenHelper {
    private static HistoryDb inst;

    public static synchronized HistoryDb get(Context c) {
        if (inst == null) inst = new HistoryDb(c.getApplicationContext());
        return inst;
    }

    public static final class Entry {
        public String key, uri, title, folder;
        public long position, duration, lastPlayed, subDelay;

        public boolean finished() {
            return duration > 0 && position > 0 && position >= duration - Math.max(3000, duration / 50);
        }

        public float progress() {
            if (duration <= 0) return 0f;
            return Math.min(1f, position / (float) duration);
        }
    }

    /**
     * Shown with the NEW badge: never played, or marked "새 파일". A marked file keeps its row (with
     * last_played = -1) when it has a subtitle delay worth keeping; otherwise the row is removed.
     */
    public static boolean isNew(Entry e) {
        return e == null || e.lastPlayed < 0;
    }

    private HistoryDb(Context c) {
        super(c, "history.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE history (key TEXT PRIMARY KEY, uri TEXT, title TEXT, folder TEXT, "
                + "position INTEGER DEFAULT 0, duration INTEGER DEFAULT 0, last_played INTEGER DEFAULT 0, "
                + "sub_delay INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_last ON history(last_played)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        db.execSQL("DROP TABLE IF EXISTS history");
        onCreate(db);
    }

    private static Entry read(Cursor c) {
        Entry e = new Entry();
        e.key = c.getString(0);
        e.uri = c.getString(1);
        e.title = c.getString(2);
        e.folder = c.getString(3);
        e.position = c.getLong(4);
        e.duration = c.getLong(5);
        e.lastPlayed = c.getLong(6);
        e.subDelay = c.getLong(7);
        return e;
    }

    private static final String COLS = "key, uri, title, folder, position, duration, last_played, sub_delay";

    public synchronized Entry get(String key) {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM history WHERE key=?", new String[]{key});
            return c.moveToFirst() ? read(c) : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.close();
        }
    }

    public synchronized Map<String, Entry> all() {
        Map<String, Entry> m = new HashMap<>();
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM history", null);
            while (c.moveToNext()) {
                Entry e = read(c);
                m.put(e.key, e);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return m;
    }

    public synchronized Entry lastPlayed() {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM history WHERE last_played > 0 ORDER BY last_played DESC LIMIT 1", null);
            return c.moveToFirst() ? read(c) : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.close();
        }
    }

    public synchronized void save(MediaRef r, long position, long duration) {
        if (r == null || r.stream) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("uri", r.uri.toString());
            v.put("title", r.title);
            v.put("folder", r.folder);
            v.put("position", Math.max(0, position));
            if (duration > 0) v.put("duration", duration);
            v.put("last_played", System.currentTimeMillis());
            int n = db.update("history", v, "key=?", new String[]{r.key()});
            if (n == 0) {
                v.put("key", r.key());
                db.insertWithOnConflict("history", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void saveSubDelay(MediaRef r, long delay) {
        if (r == null || r.stream) return;
        try {
            ContentValues v = new ContentValues();
            v.put("sub_delay", delay);
            int n = getWritableDatabase().update("history", v, "key=?", new String[]{r.key()});
            if (n == 0) {
                v.put("key", r.key());
                v.put("uri", r.uri.toString());
                v.put("title", r.title);
                v.put("folder", r.folder);
                getWritableDatabase().insertWithOnConflict("history", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void clear() {
        try {
            getWritableDatabase().delete("history", null, null);
        } catch (Exception ignored) {
        }
    }

    /** A folder was renamed: entries keyed by a path inside it move along. */
    public synchronized void renamePrefix(String fromDir, String toDir, String newFolderName) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            for (String k : keysUnder(db, fromDir)) {
                ContentValues v = new ContentValues();
                v.put("key", toDir + k.substring(fromDir.length()));
                if (newFolderName != null) v.put("folder", newFolderName);
                db.updateWithOnConflict("history", v, "key=?", new String[]{k}, SQLiteDatabase.CONFLICT_REPLACE);
            }
        } catch (Exception ignored) {
        }
    }

    /** A file was renamed or moved: its entry (resume point, subtitle delay, NEW state) follows it. */
    public synchronized void renameKey(String oldKey, String newKey, String newUri, String newTitle, String newFolder) {
        if (oldKey == null || newKey == null || oldKey.equals(newKey)) return;
        try {
            ContentValues v = new ContentValues();
            v.put("key", newKey);
            if (newUri != null) v.put("uri", newUri);
            if (newTitle != null) v.put("title", newTitle);
            if (newFolder != null) v.put("folder", newFolder);
            getWritableDatabase().updateWithOnConflict("history", v, "key=?", new String[]{oldKey}, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {
        }
    }

    /** "표시" in the library (same order as the dialog). */
    public static final int MARK_LAST = 0, MARK_NEW = 1, MARK_DONE = 2, MARK_NONE = 3;

    /**
     * Marks a file like MX Player: the last played file (resume button, highlighted name), a new file
     * (NEW badge: no entry at all), a finished file, or none of these (seen, nothing to resume).
     */
    public synchronized void mark(String key, String uri, String title, String folder, long durationHint, int kind) {
        if (key == null) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            Entry e = get(key);
            if (kind == MARK_NEW) {
                if (e != null && e.subDelay != 0) {
                    // keep the subtitle delay that was set for this file: only the playback state goes
                    ContentValues v = new ContentValues();
                    v.put("position", 0);
                    v.put("last_played", -1);
                    db.update("history", v, "key=?", new String[]{key});
                } else {
                    db.delete("history", "key=?", new String[]{key});
                }
                return;
            }
            long dur = e != null && e.duration > 0 ? e.duration : Math.max(0, durationHint);
            ContentValues v = new ContentValues();
            if (uri != null) v.put("uri", uri);
            if (title != null) v.put("title", title);
            if (folder != null) v.put("folder", folder);
            if (dur > 0) v.put("duration", dur);
            if (kind == MARK_LAST) {
                v.put("last_played", System.currentTimeMillis());
            } else if (kind == MARK_DONE) {
                if (dur <= 0) {
                    dur = 1;   // length unknown: still counts as finished
                    v.put("duration", dur);
                }
                v.put("position", dur);
                if (e != null && e.lastPlayed < 0) v.put("last_played", 0);   // no longer "새 파일"
            } else {
                v.put("position", 0);
                v.put("last_played", 0);
            }
            int n = e != null ? db.update("history", v, "key=?", new String[]{key}) : 0;
            if (n == 0) {
                v.put("key", key);
                db.insertWithOnConflict("history", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void remove(String key) {
        try {
            getWritableDatabase().delete("history", "key=?", new String[]{key});
        } catch (Exception ignored) {
        }
    }

    /** Files that were deleted: their entries go, all in one transaction. */
    public synchronized void removeAll(Collection<String> keys) {
        if (keys == null || keys.isEmpty()) return;
        SQLiteDatabase db;
        try {
            db = getWritableDatabase();
            db.beginTransaction();
        } catch (Exception e) {
            return;
        }
        try {
            for (String k : keys) db.delete("history", "key=?", new String[]{k});
            db.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            try {
                db.endTransaction();
            } catch (Exception ignored) {
            }
        }
    }

    /** A folder was deleted with everything in it: the entries of all files inside it go. */
    public synchronized void removePrefix(String dir) {
        if (dir == null || dir.isEmpty()) return;
        try {
            removeAll(keysUnder(getReadableDatabase(), dir));
        } catch (Exception ignored) {
        }
    }

    /**
     * Keys that start with {@code dir}. Compared in Java: SQLite's substr() counts characters, Java
     * strings count UTF-16 units, so names with emoji would not match there.
     */
    private static List<String> keysUnder(SQLiteDatabase db, String dir) {
        List<String> keys = new ArrayList<>();
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT key FROM history", null);
            while (c.moveToNext()) {
                String k = c.getString(0);
                if (k != null && k.startsWith(dir)) keys.add(k);
            }
        } finally {
            if (c != null) c.close();
        }
        return keys;
    }
}
