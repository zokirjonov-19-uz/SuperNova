package org.telegram.messenger.supernova;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class SuperNovaDatabase extends SQLiteOpenHelper {

    private static final String DB_NAME = "supernova_local_vault.db";
    private static final int DB_VERSION = 1;

    private static volatile SuperNovaDatabase instance;

    // Fast O(1) lookup cache for ChatMessageCell.onDraw: "account:dialogId:msgId"
    private static final Set<String> deletedKeysCache = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Set<String> editedKeysCache = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static volatile boolean cacheLoaded = false;

    public static class EditEntry {
        public final long editedAt;
        public final String oldText;

        public EditEntry(long editedAt, String oldText) {
            this.editedAt = editedAt;
            this.oldText = oldText;
        }
    }

    public static SuperNovaDatabase getInstance() {
        if (instance == null) {
            synchronized (SuperNovaDatabase.class) {
                if (instance == null) {
                    instance = new SuperNovaDatabase(ApplicationLoader.applicationContext);
                }
            }
        }
        return instance;
    }

    private SuperNovaDatabase(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        preloadCacheAsync();
    }

    private static String key(int account, long dialogId, int msgId) {
        return account + ":" + dialogId + ":" + msgId;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS deleted_messages (" +
                        "account INTEGER, dialog_id INTEGER, msg_id INTEGER, " +
                        "deleted_at INTEGER, media_backup_path TEXT, " +
                        "PRIMARY KEY(account, dialog_id, msg_id))"
        );
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS edited_messages (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, account INTEGER, " +
                        "dialog_id INTEGER, msg_id INTEGER, edited_at INTEGER, old_text TEXT)"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_edited_lookup ON edited_messages(account, dialog_id, msg_id)"
        );
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS ttl_media (" +
                        "account INTEGER, dialog_id INTEGER, msg_id INTEGER, " +
                        "backup_path TEXT, PRIMARY KEY(account, dialog_id, msg_id))"
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    private void preloadCacheAsync() {
        if (cacheLoaded) return;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                SQLiteDatabase db = getReadableDatabase();
                try (Cursor c = db.rawQuery("SELECT account, dialog_id, msg_id FROM deleted_messages", null)) {
                    while (c.moveToNext()) {
                        deletedKeysCache.add(key(c.getInt(0), c.getLong(1), c.getInt(2)));
                    }
                }
                try (Cursor c = db.rawQuery("SELECT DISTINCT account, dialog_id, msg_id FROM edited_messages", null)) {
                    while (c.moveToNext()) {
                        editedKeysCache.add(key(c.getInt(0), c.getLong(1), c.getInt(2)));
                    }
                }
                cacheLoaded = true;
            } catch (Exception e) {
                FileLog.e("SuperNovaDB preload failed", e);
            }
        });
    }

    public static boolean isDeleted(int account, long dialogId, int msgId) {
        if (msgId <= 0) return false;
        return deletedKeysCache.contains(key(account, dialogId, msgId));
    }

    public static boolean hasEditHistory(int account, long dialogId, int msgId) {
        if (msgId <= 0) return false;
        return editedKeysCache.contains(key(account, dialogId, msgId));
    }

    public void markDeleted(int account, long dialogId, int msgId, String mediaBackupPath) {
        if (msgId <= 0) return;
        deletedKeysCache.add(key(account, dialogId, msgId));
        Utilities.globalQueue.postRunnable(() -> {
            try {
                ContentValues cv = new ContentValues();
                cv.put("account", account);
                cv.put("dialog_id", dialogId);
                cv.put("msg_id", msgId);
                cv.put("deleted_at", System.currentTimeMillis());
                cv.put("media_backup_path", mediaBackupPath == null ? "" : mediaBackupPath);
                getWritableDatabase().insertWithOnConflict("deleted_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception e) {
                FileLog.e("SuperNovaDB markDeleted failed", e);
            }
        });
    }

    public void recordEdit(int account, long dialogId, int msgId, String oldText) {
        if (msgId <= 0 || oldText == null || oldText.isEmpty()) return;
        editedKeysCache.add(key(account, dialogId, msgId));
        Utilities.globalQueue.postRunnable(() -> {
            try {
                ContentValues cv = new ContentValues();
                cv.put("account", account);
                cv.put("dialog_id", dialogId);
                cv.put("msg_id", msgId);
                cv.put("edited_at", System.currentTimeMillis());
                cv.put("old_text", oldText);
                getWritableDatabase().insert("edited_messages", null, cv);
            } catch (Exception e) {
                FileLog.e("SuperNovaDB recordEdit failed", e);
            }
        });
    }

    public List<EditEntry> getEditHistory(int account, long dialogId, int msgId) {
        List<EditEntry> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT edited_at, old_text FROM edited_messages WHERE account = ? AND dialog_id = ? AND msg_id = ? ORDER BY id DESC LIMIT 50",
                new String[]{String.valueOf(account), String.valueOf(dialogId), String.valueOf(msgId)}
        )) {
            while (c.moveToNext()) {
                list.add(new EditEntry(c.getLong(0), c.getString(1)));
            }
        } catch (Exception e) {
            FileLog.e("SuperNovaDB getEditHistory failed", e);
        }
        return list;
    }

    public String backupMediaFile(File sourceFile, String keyName) {
        if (sourceFile == null || !sourceFile.exists() || !sourceFile.isFile()) {
            return "";
        }
        try {
            File vaultDir = new File(ApplicationLoader.getFilesDirFixed(), "supernova_vault_media");
            if (!vaultDir.exists()) vaultDir.mkdirs();
            String safeName = keyName.replaceAll("[^a-zA-Z0-9._-]", "_");
            File dest = new File(vaultDir, safeName);
            if (dest.exists() && dest.length() == sourceFile.length()) {
                return dest.getAbsolutePath();
            }
            try (FileInputStream in = new FileInputStream(sourceFile);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            return dest.getAbsolutePath();
        } catch (Exception e) {
            FileLog.e("SuperNovaDB backupMediaFile failed", e);
            return "";
        }
    }

    public void saveTtlBackup(int account, long dialogId, int msgId, File sourceFile) {
        if (sourceFile == null || !sourceFile.exists()) return;
        String path = backupMediaFile(sourceFile, "ttl_" + account + "_" + dialogId + "_" + msgId + "_" + sourceFile.getName());
        if (path.isEmpty()) return;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                ContentValues cv = new ContentValues();
                cv.put("account", account);
                cv.put("dialog_id", dialogId);
                cv.put("msg_id", msgId);
                cv.put("backup_path", path);
                getWritableDatabase().insertWithOnConflict("ttl_media", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception e) {
                FileLog.e("SuperNovaDB saveTtlBackup failed", e);
            }
        });
    }

    public List<Integer> getDeletedMessageIdsForDialog(int account, long dialogId) {
        List<Integer> ids = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT msg_id FROM deleted_messages WHERE account = ? AND dialog_id = ?",
                new String[]{String.valueOf(account), String.valueOf(dialogId)}
        )) {
            while (c.moveToNext()) {
                ids.add(c.getInt(0));
            }
        } catch (Exception e) {
            FileLog.e("SuperNovaDB getDeletedIds failed", e);
        }
        return ids;
    }

    public void clearDeletedForDialog(int account, long dialogId) {
        String prefix = account + ":" + dialogId + ":";
        deletedKeysCache.removeIf(k -> k.startsWith(prefix));
        Utilities.globalQueue.postRunnable(() -> {
            try {
                getWritableDatabase().delete(
                        "deleted_messages",
                        "account = ? AND dialog_id = ?",
                        new String[]{String.valueOf(account), String.valueOf(dialogId)}
                );
            } catch (Exception e) {
                FileLog.e("SuperNovaDB clearDeletedForDialog failed", e);
            }
        });
    }

    public void clearAllDeleted(int account) {
        String prefix = account + ":";
        deletedKeysCache.removeIf(k -> k.startsWith(prefix));
        editedKeysCache.removeIf(k -> k.startsWith(prefix));
        Utilities.globalQueue.postRunnable(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                db.delete("deleted_messages", "account = ?", new String[]{String.valueOf(account)});
                db.delete("edited_messages", "account = ?", new String[]{String.valueOf(account)});
                db.delete("ttl_media", "account = ?", new String[]{String.valueOf(account)});
            } catch (Exception e) {
                FileLog.e("SuperNovaDB clearAllDeleted failed", e);
            }
        });
    }
}
