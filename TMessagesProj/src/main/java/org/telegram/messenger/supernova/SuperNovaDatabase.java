package org.telegram.messenger.supernova;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class SuperNovaDatabase extends SQLiteOpenHelper {

    private static final String DB_NAME = "supernova_local_vault.db";
    private static final int DB_VERSION = 4;
    private static final Gson GSON = new Gson();

    private static volatile SuperNovaDatabase instance;

    // Fast O(1) lookup cache for ChatMessageCell.onDraw: "account:dialogId:msgId"
    private static final Set<String> deletedKeysCache = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Set<String> editedKeysCache = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Map<String, List<CustomEmojiItem>> customEmojiByMsgCache = new ConcurrentHashMap<>();
    private static final Map<String, List<CustomEmojiBucket>> customEmojiByHashCache = new ConcurrentHashMap<>();
    private static final Map<Long, List<SuperNovaApiClient.ReceivedGift>> profileGiftsCache = new ConcurrentHashMap<>();
    private static final Map<String, SyncedGiftEventRecord> syncedGiftEventByIdCache = new ConcurrentHashMap<>();
    private static final Map<String, SyncedGiftEventRecord> syncedGiftEventByMsgCache = new ConcurrentHashMap<>();
    private static volatile boolean cacheLoaded = false;

    public static class SyncedGiftEventRecord {
        public String eventId = "";
        public long dialogId;
        public int msgId;
        public String status = "";
        public String offerId = "";
        public String userGiftId = "";
        public String userGiftJson = "";

        public SyncedGiftEventRecord() {}

        public SyncedGiftEventRecord(String eventId, long dialogId, int msgId, String status, String offerId, String userGiftId, String userGiftJson) {
            this.eventId = eventId != null ? eventId : "";
            this.dialogId = dialogId;
            this.msgId = msgId;
            this.status = status != null ? status : "";
            this.offerId = offerId != null ? offerId : "";
            this.userGiftId = userGiftId != null ? userGiftId : "";
            this.userGiftJson = userGiftJson != null ? userGiftJson : "";
        }
    }

    public static class CustomEmojiItem {
        public long documentId;
        public int offset;
        public int length;

        public CustomEmojiItem() {}

        public CustomEmojiItem(long documentId, int offset, int length) {
            this.documentId = documentId;
            this.offset = offset;
            this.length = length;
        }
    }

    public static class CustomEmojiBucket {
        public int msgDate;
        public List<CustomEmojiItem> items;

        public CustomEmojiBucket(int msgDate, List<CustomEmojiItem> items) {
            this.msgDate = msgDate;
            this.items = items;
        }
    }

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

    public static String computeTextHash(String text) {
        if (text == null) return "";
        String norm = text.trim();
        if (norm.isEmpty()) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(norm.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8 && i < dig.length; i++) {
                sb.append(String.format("%02x", dig[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(norm.hashCode());
        }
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
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS custom_emojis (" +
                        "account INTEGER, dialog_id INTEGER, msg_id INTEGER, " +
                        "sender_id INTEGER, text_hash TEXT, msg_date INTEGER, " +
                        "entities_json TEXT, PRIMARY KEY(account, dialog_id, msg_id))"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_ce_hash ON custom_emojis(sender_id, text_hash)"
        );
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS profile_gifts (" +
                        "owner_id INTEGER PRIMARY KEY, gifts_json TEXT, updated_at INTEGER)"
        );
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS synced_gift_events (" +
                        "account INTEGER, event_id TEXT, dialog_id INTEGER, msg_id INTEGER, " +
                        "status TEXT, offer_id TEXT, user_gift_id TEXT, user_gift_json TEXT, " +
                        "PRIMARY KEY(account, event_id))"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_sge_msg ON synced_gift_events(account, dialog_id, msg_id)"
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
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
                try (Cursor c = db.rawQuery("SELECT account, dialog_id, msg_id, sender_id, text_hash, msg_date, entities_json FROM custom_emojis", null)) {
                    while (c.moveToNext()) {
                        int acc = c.getInt(0);
                        long did = c.getLong(1);
                        int mid = c.getInt(2);
                        long sid = c.getLong(3);
                        String th = c.getString(4);
                        int mdate = c.getInt(5);
                        List<CustomEmojiItem> items = parseItemsJson(c.getString(6));
                        if (!items.isEmpty()) {
                            if (mid > 0) {
                                customEmojiByMsgCache.put(key(acc, did, mid), items);
                            }
                            putHashCache(sid, th, mdate, items);
                        }
                    }
                }
                try (Cursor c = db.rawQuery("SELECT owner_id, gifts_json FROM profile_gifts", null)) {
                    while (c.moveToNext()) {
                        long ownerId = c.getLong(0);
                        List<SuperNovaApiClient.ReceivedGift> list = parseGiftsJson(c.getString(1));
                        if (ownerId > 0 && !list.isEmpty()) {
                            profileGiftsCache.put(ownerId, list);
                        }
                    }
                }
                try (Cursor c = db.rawQuery("SELECT account, event_id, dialog_id, msg_id, status, offer_id, user_gift_id, user_gift_json FROM synced_gift_events", null)) {
                    while (c.moveToNext()) {
                        int acc = c.getInt(0);
                        SyncedGiftEventRecord rec = new SyncedGiftEventRecord(
                                c.getString(1),
                                c.getLong(2),
                                c.getInt(3),
                                c.getString(4),
                                c.getString(5),
                                c.getString(6),
                                c.getString(7)
                        );
                        if (!TextUtils.isEmpty(rec.eventId)) {
                            syncedGiftEventByIdCache.put(acc + ":" + rec.eventId, rec);
                            if (rec.msgId != 0) {
                                syncedGiftEventByMsgCache.put(key(acc, rec.dialogId, rec.msgId), rec);
                            }
                        }
                    }
                }
                cacheLoaded = true;
            } catch (Exception e) {
                FileLog.e("SuperNovaDB preload failed", e);
            }
        });
    }

    public SyncedGiftEventRecord getSyncedGiftEvent(int account, String eventId) {
        if (TextUtils.isEmpty(eventId)) return null;
        return syncedGiftEventByIdCache.get(account + ":" + eventId);
    }

    public SyncedGiftEventRecord getSyncedGiftEventByMsgId(int account, long dialogId, int msgId) {
        if (msgId == 0) return null;
        return syncedGiftEventByMsgCache.get(key(account, dialogId, msgId));
    }

    public String getOfferIdByMsgId(int account, long dialogId, int msgId) {
        SyncedGiftEventRecord rec = getSyncedGiftEventByMsgId(account, dialogId, msgId);
        return rec != null ? rec.offerId : "";
    }

    public void saveSyncedGiftEvent(int account, SyncedGiftEventRecord rec) {
        if (rec == null || TextUtils.isEmpty(rec.eventId)) return;
        syncedGiftEventByIdCache.put(account + ":" + rec.eventId, rec);
        if (rec.msgId != 0) {
            syncedGiftEventByMsgCache.put(key(account, rec.dialogId, rec.msgId), rec);
        }
        Utilities.globalQueue.postRunnable(() -> {
            try {
                ContentValues cv = new ContentValues();
                cv.put("account", account);
                cv.put("event_id", rec.eventId);
                cv.put("dialog_id", rec.dialogId);
                cv.put("msg_id", rec.msgId);
                cv.put("status", rec.status == null ? "" : rec.status);
                cv.put("offer_id", rec.offerId == null ? "" : rec.offerId);
                cv.put("user_gift_id", rec.userGiftId == null ? "" : rec.userGiftId);
                cv.put("user_gift_json", rec.userGiftJson == null ? "" : rec.userGiftJson);
                getWritableDatabase().insertWithOnConflict("synced_gift_events", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception e) {
                FileLog.e("SuperNovaDB saveSyncedGiftEvent failed", e);
            }
        });
    }

    private static List<SuperNovaApiClient.ReceivedGift> parseGiftsJson(String json) {
        List<SuperNovaApiClient.ReceivedGift> out = new ArrayList<>();
        if (TextUtils.isEmpty(json)) return out;
        try {
            JsonArray arr = GSON.fromJson(json, JsonArray.class);
            if (arr != null) {
                for (JsonElement el : arr) {
                    SuperNovaApiClient.ReceivedGift rg = GSON.fromJson(el, SuperNovaApiClient.ReceivedGift.class);
                    if (rg != null && !TextUtils.isEmpty(rg.id) && !TextUtils.isEmpty(rg.tgGiftId)) {
                        out.add(rg);
                    }
                }
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public List<SuperNovaApiClient.ReceivedGift> getCachedProfileGifts(long ownerId) {
        if (ownerId <= 0) return Collections.emptyList();
        List<SuperNovaApiClient.ReceivedGift> list = profileGiftsCache.get(ownerId);
        return list != null ? new ArrayList<>(list) : Collections.emptyList();
    }

    public void saveProfileGifts(long ownerId, List<SuperNovaApiClient.ReceivedGift> gifts) {
        if (ownerId <= 0 || gifts == null) return;
        List<SuperNovaApiClient.ReceivedGift> copy = new ArrayList<>(gifts);
        profileGiftsCache.put(ownerId, copy);
        String json = GSON.toJson(copy);
        Utilities.globalQueue.postRunnable(() -> {
            try {
                ContentValues cv = new ContentValues();
                cv.put("owner_id", ownerId);
                cv.put("gifts_json", json);
                cv.put("updated_at", System.currentTimeMillis());
                getWritableDatabase().insertWithOnConflict("profile_gifts", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception e) {
                FileLog.e("SuperNovaDB saveProfileGifts failed", e);
            }
        });
    }

    public void addSingleProfileGift(long ownerId, SuperNovaApiClient.ReceivedGift gift) {
        if (ownerId <= 0 || gift == null || TextUtils.isEmpty(gift.id)) return;
        List<SuperNovaApiClient.ReceivedGift> cur = getCachedProfileGifts(ownerId);
        cur.removeIf(g -> g != null && gift.id.equals(g.id));
        cur.add(0, gift);
        saveProfileGifts(ownerId, cur);
    }

    public void removeProfileGift(long ownerId, String giftDocId) {
        if (ownerId <= 0 || TextUtils.isEmpty(giftDocId)) return;
        List<SuperNovaApiClient.ReceivedGift> cur = getCachedProfileGifts(ownerId);
        cur.removeIf(g -> g != null && giftDocId.equals(g.id));
        saveProfileGifts(ownerId, cur);
    }

    public void updatePinnedProfileGifts(long ownerId, Set<String> pinnedIds) {
        if (ownerId <= 0) return;
        List<SuperNovaApiClient.ReceivedGift> cur = getCachedProfileGifts(ownerId);
        for (int i = 0; i < cur.size(); i++) {
            SuperNovaApiClient.ReceivedGift g = cur.get(i);
            if (g != null) {
                g.pinnedToTop = pinnedIds != null && pinnedIds.contains(g.id);
            }
        }
        saveProfileGifts(ownerId, cur);
    }

    private static List<CustomEmojiItem> parseItemsJson(String json) {
        List<CustomEmojiItem> out = new ArrayList<>();
        if (TextUtils.isEmpty(json)) return out;
        try {
            JsonArray arr = GSON.fromJson(json, JsonArray.class);
            if (arr != null) {
                for (JsonElement el : arr) {
                    JsonObject o = el.getAsJsonObject();
                    long docId = o.has("documentId") ? o.get("documentId").getAsLong() : 0L;
                    int offset = o.has("offset") ? o.get("offset").getAsInt() : 0;
                    int length = o.has("length") ? o.get("length").getAsInt() : 0;
                    if (docId != 0 && length > 0 && offset >= 0) {
                        out.add(new CustomEmojiItem(docId, offset, length));
                    }
                }
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    private static String serializeItemsJson(List<CustomEmojiItem> items) {
        JsonArray arr = new JsonArray();
        for (CustomEmojiItem it : items) {
            JsonObject o = new JsonObject();
            o.addProperty("documentId", it.documentId);
            o.addProperty("offset", it.offset);
            o.addProperty("length", it.length);
            arr.add(o);
        }
        return arr.toString();
    }

    private static void putHashCache(long senderId, String textHash, int msgDate, List<CustomEmojiItem> items) {
        if (senderId <= 0 || TextUtils.isEmpty(textHash) || items == null || items.isEmpty()) return;
        String hk = senderId + ":" + textHash;
        List<CustomEmojiBucket> buckets = customEmojiByHashCache.get(hk);
        if (buckets == null) {
            buckets = Collections.synchronizedList(new ArrayList<>());
            customEmojiByHashCache.put(hk, buckets);
        }
        synchronized (buckets) {
            for (CustomEmojiBucket b : buckets) {
                if (Math.abs(b.msgDate - msgDate) <= 3) {
                    b.items = items;
                    return;
                }
            }
            buckets.add(new CustomEmojiBucket(msgDate, items));
            if (buckets.size() > 16) {
                buckets.remove(0);
            }
        }
    }

    public void saveCustomEmojis(int account, long dialogId, int msgId, long senderId, String text, int msgDate, List<CustomEmojiItem> items) {
        if (items == null || items.isEmpty()) return;
        String th = computeTextHash(text);
        if (msgId > 0) {
            customEmojiByMsgCache.put(key(account, dialogId, msgId), new ArrayList<>(items));
        }
        putHashCache(senderId, th, msgDate, new ArrayList<>(items));
        String json = serializeItemsJson(items);
        Utilities.globalQueue.postRunnable(() -> {
            try {
                ContentValues cv = new ContentValues();
                cv.put("account", account);
                cv.put("dialog_id", dialogId);
                cv.put("msg_id", msgId);
                cv.put("sender_id", senderId);
                cv.put("text_hash", th);
                cv.put("msg_date", msgDate);
                cv.put("entities_json", json);
                getWritableDatabase().insertWithOnConflict("custom_emojis", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception e) {
                FileLog.e("SuperNovaDB saveCustomEmojis failed", e);
            }
        });
    }

    public void saveRemoteCustomEmojis(int account, long dialogId, int msgId, long senderId, String textHash, int msgDate, List<CustomEmojiItem> items) {
        if (items == null || items.isEmpty()) return;
        if (dialogId < 0 && msgId > 0) {
            // Groups/channels share the exact same msg_id for all users
            customEmojiByMsgCache.put(key(account, dialogId, msgId), new ArrayList<>(items));
        }
        putHashCache(senderId, textHash, msgDate, new ArrayList<>(items));
        String json = serializeItemsJson(items);
        Utilities.globalQueue.postRunnable(() -> {
            try {
                ContentValues cv = new ContentValues();
                cv.put("account", account);
                cv.put("dialog_id", dialogId);
                cv.put("msg_id", msgId);
                cv.put("sender_id", senderId);
                cv.put("text_hash", textHash == null ? "" : textHash);
                cv.put("msg_date", msgDate);
                cv.put("entities_json", json);
                getWritableDatabase().insertWithOnConflict("custom_emojis", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception e) {
                FileLog.e("SuperNovaDB saveRemoteCustomEmojis failed", e);
            }
        });
    }

    public boolean applyCustomEmojis(int account, TLRPC.Message msg) {
        if (msg == null || TextUtils.isEmpty(msg.message)) return false;
        long dialogId = MessageObject.getDialogId(msg);
        List<CustomEmojiItem> items = null;
        if (msg.id > 0) {
            items = customEmojiByMsgCache.get(key(account, dialogId, msg.id));
        }
        if (items == null) {
            long senderId = 0L;
            if (msg.from_id instanceof TLRPC.TL_peerUser) {
                senderId = msg.from_id.user_id;
            } else if (msg.out) {
                senderId = UserConfig.getInstance(account).getClientUserId();
            } else if (dialogId > 0) {
                senderId = dialogId;
            }
            if (senderId > 0) {
                String th = computeTextHash(msg.message);
                List<CustomEmojiBucket> buckets = customEmojiByHashCache.get(senderId + ":" + th);
                if (buckets != null) {
                    synchronized (buckets) {
                        for (CustomEmojiBucket b : buckets) {
                            if (b.msgDate == 0 || msg.date == 0 || Math.abs(b.msgDate - msg.date) <= 45) {
                                items = b.items;
                                break;
                            }
                        }
                    }
                }
            }
        }
        if (items == null || items.isEmpty()) return false;

        if (msg.entities == null) {
            msg.entities = new ArrayList<>();
        }
        boolean modified = false;
        int msgLen = msg.message.length();
        for (CustomEmojiItem it : items) {
            if (it.offset < 0 || it.length <= 0 || it.offset + it.length > msgLen) continue;
            boolean exists = false;
            for (int i = 0; i < msg.entities.size(); i++) {
                TLRPC.MessageEntity existing = msg.entities.get(i);
                if (existing instanceof TLRPC.TL_messageEntityCustomEmoji
                        && existing.offset == it.offset
                        && existing.length == it.length) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                TLRPC.TL_messageEntityCustomEmoji ce = new TLRPC.TL_messageEntityCustomEmoji();
                ce.offset = it.offset;
                ce.length = it.length;
                ce.document_id = it.documentId;
                msg.entities.add(ce);
                modified = true;
            }
        }
        if (modified) {
            msg.flags |= TLRPC.MESSAGE_FLAG_HAS_ENTITIES;
        }
        return modified;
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
