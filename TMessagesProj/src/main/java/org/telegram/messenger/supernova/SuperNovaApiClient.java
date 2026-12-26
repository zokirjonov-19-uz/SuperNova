package org.telegram.messenger.supernova;

import android.text.TextUtils;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SuperNovaApiClient {

    private static final Gson GSON = new Gson();
    private static volatile long lastBootstrapMs = 0L;

    public interface Callback<T> {
        void onSuccess(T data);
        void onError(String error);
    }

    public static class GiftItem {
        public String id;
        public String name;
        public String description;
        public long price;
        public String animationUrl;
        public String previewUrl;
        public String emoji;
        public boolean isPremiumOnly;
    }

    public static class ReceivedGift {
        public String id;
        public long numericId;
        public String senderId;
        public String senderName;
        public String receiverId;
        public String giftId;
        public String tgGiftId;
        public boolean isNativeTgGift;
        public boolean isLimited;
        public boolean canUpgrade;
        public int totalSupply;
        public String giftName;
        public String giftEmoji;
        public String animationUrl;
        public long pricePaid;
        public long upgradeStars;
        public boolean isUpgraded;
        public int upgradeNum;
        public int backdropIndex;
        public String modelName;
        public boolean unsaved;
        public boolean pinnedToTop;
        public String message;
        public boolean isAnonymous;
        public long createdAt;
    }

    public static class NativeGiftResult {
        public long superstarsBalance;
        public long superstarsSpent;
        public ReceivedGift gift;
    }

    public static class PromoItem {
        public String code;
        public long starsAmount;
        public int maxUses;
        public int usedCount;
    }

    public static class PromoRedeemResult {
        public long superstarsBalance;
        public long reward;
    }

    public static class GiftLinkItem {
        public String code;
        public String url;
        public int months;
        public boolean claimed;
        public String claimedBy;
        public long createdAt;
    }

    public static class AdminUserBalanceResult {
        public String telegramId;
        public long superstarsBalance;
        public boolean isPremium;
    }

    public static class UserProfileData {
        public long telegramId;
        public long superstarsBalance;
        public long superstarsSpent;
        public boolean isPremium;
        public long premiumUntil;
        public String badgeEmoji;
        public long emojiStatusDocumentId;
        public boolean canUsePrivacy;
        public List<ReceivedGift> receivedGifts = new ArrayList<>();
    }

    public static class TransactionItem {
        public String id;
        public String type;
        public long amount;
        public long balanceAfter;
        public String note;
        public long createdAt;
    }

    private static String httpRequest(String method, String path, String jsonBody, String token) throws Exception {
        String base = SuperNovaConfig.getApiBaseUrl();
        if (TextUtils.isEmpty(base)) {
            throw new IllegalStateException("API URL not configured");
        }
        URL url = new URL(base + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/json");
        if (!TextUtils.isEmpty(token)) {
            conn.setRequestProperty("X-SuperNova-Token", token);
        }
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
        }
        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
            }
        }
        conn.disconnect();
        if (code == 401 || code == 403) {
            // If a non-bootstrap call failed auth, refresh deviceToken once and retry
            if (!path.startsWith("/api/v1/bootstrap")) {
                try {
                    int acc = UserConfig.selectedAccount;
                    long uid = UserConfig.getInstance(acc).getClientUserId();
                    if (uid > 0) {
                        String refreshed = refreshDeviceTokenSync(acc, uid);
                        if (!TextUtils.isEmpty(refreshed) && !refreshed.equals(token)) {
                            return httpRequestNoRetry(method, path, jsonBody, refreshed);
                        }
                    }
                } catch (Exception ignore) {
                }
            }
        }
        if (code < 200 || code >= 300) {
            throw new RuntimeException("HTTP " + code + ": " + sb.toString());
        }
        return sb.toString();
    }

    private static String httpRequestNoRetry(String method, String path, String jsonBody, String token) throws Exception {
        String base = SuperNovaConfig.getApiBaseUrl();
        URL url = new URL(base + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/json");
        if (!TextUtils.isEmpty(token)) {
            conn.setRequestProperty("X-SuperNova-Token", token);
        }
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
        }
        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
            }
        }
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new RuntimeException("HTTP " + code + ": " + sb.toString());
        }
        return sb.toString();
    }

    private static String refreshDeviceTokenSync(int account, long myId) {
        try {
            JsonObject req = new JsonObject();
            req.addProperty("telegramId", String.valueOf(myId));
            req.addProperty("deviceId", SuperNovaConfig.getDeviceId());
            String resp = httpRequestNoRetry("POST", "/api/v1/bootstrap", req.toString(), "");
            JsonObject json = GSON.fromJson(resp, JsonObject.class);
            if (json != null && json.has("deviceToken") && !json.get("deviceToken").isJsonNull()) {
                String newToken = json.get("deviceToken").getAsString();
                if (!TextUtils.isEmpty(newToken)) {
                    SuperNovaConfig.setDeviceToken(myId, newToken);
                    return newToken;
                }
            }
        } catch (Exception ignore) {
        }
        return "";
    }

    private static ReceivedGift parseReceivedGift(JsonObject g) {
        ReceivedGift rg = new ReceivedGift();
        rg.id = optStr(g, "id");
        rg.numericId = optLong(g, "numericId");
        rg.senderId = optStr(g, "senderId");
        rg.senderName = optStr(g, "senderName");
        rg.receiverId = optStr(g, "receiverId");
        rg.giftId = optStr(g, "giftId");
        rg.tgGiftId = optStr(g, "tgGiftId");
        rg.isNativeTgGift = g.has("isNativeTgGift") && !g.get("isNativeTgGift").isJsonNull() && g.get("isNativeTgGift").getAsBoolean();
        rg.isLimited = g.has("isLimited") && !g.get("isLimited").isJsonNull() && g.get("isLimited").getAsBoolean();
        rg.canUpgrade = g.has("canUpgrade") && !g.get("canUpgrade").isJsonNull() && g.get("canUpgrade").getAsBoolean();
        rg.totalSupply = (int) optLong(g, "totalSupply");
        rg.giftName = optStr(g, "giftName");
        rg.giftEmoji = optStr(g, "giftEmoji");
        rg.animationUrl = optStr(g, "animationUrl");
        rg.pricePaid = optLong(g, "pricePaid");
        rg.upgradeStars = optLong(g, "upgradeStars");
        rg.isUpgraded = g.has("isUpgraded") && !g.get("isUpgraded").isJsonNull() && g.get("isUpgraded").getAsBoolean();
        rg.upgradeNum = (int) optLong(g, "upgradeNum");
        rg.backdropIndex = (int) optLong(g, "backdropIndex");
        rg.modelName = optStr(g, "modelName");
        rg.unsaved = g.has("unsaved") && !g.get("unsaved").isJsonNull() && g.get("unsaved").getAsBoolean();
        rg.pinnedToTop = g.has("pinnedToTop") && !g.get("pinnedToTop").isJsonNull() && g.get("pinnedToTop").getAsBoolean();
        rg.message = optStr(g, "message");
        rg.isAnonymous = g.has("isAnonymous") && !g.get("isAnonymous").isJsonNull() && g.get("isAnonymous").getAsBoolean();
        rg.createdAt = optLong(g, "createdAt");
        return rg;
    }

    private static SuperNovaConfig.LimitedGiftConfig parseLimitedGift(JsonObject o) {
        SuperNovaConfig.LimitedGiftConfig lg = new SuperNovaConfig.LimitedGiftConfig();
        try {
            lg.tgGiftId = Long.parseLong(optStr(o, "tgGiftId"));
        } catch (Exception ignore) {
            lg.tgGiftId = optLong(o, "tgGiftId");
        }
        lg.title = optStr(o, "title");
        lg.stars = optLong(o, "stars");
        lg.totalSupply = (int) optLong(o, "totalSupply");
        lg.remaining = (int) optLong(o, "remaining");
        lg.canUpgrade = o.has("canUpgrade") && !o.get("canUpgrade").isJsonNull() && o.get("canUpgrade").getAsBoolean();
        lg.upgradeStars = optLong(o, "upgradeStars");
        lg.isActive = !o.has("isActive") || o.get("isActive").isJsonNull() || o.get("isActive").getAsBoolean();
        return lg;
    }

    public static void syncBootstrap(int account) {
        long now = System.currentTimeMillis();
        if (now - lastBootstrapMs < 15000L) {
            return;
        }
        lastBootstrapMs = now;
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                UserConfig uc = UserConfig.getInstance(account);
                TLRPC.User me = uc.getCurrentUser();
                long myId = uc.getClientUserId();
                JsonObject req = new JsonObject();
                if (myId > 0) req.addProperty("telegramId", String.valueOf(myId));
                if (me != null) {
                    if (!TextUtils.isEmpty(me.username)) req.addProperty("username", me.username);
                    if (!TextUtils.isEmpty(me.first_name)) req.addProperty("firstName", me.first_name);
                }
                req.addProperty("deviceId", SuperNovaConfig.getDeviceId());
                String token = myId > 0 ? SuperNovaConfig.getDeviceToken(myId) : "";
                String resp = httpRequest("POST", "/api/v1/bootstrap", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                if (json == null || !json.has("ok") || !json.get("ok").getAsBoolean()) return;

                String newToken = json.has("deviceToken") && !json.get("deviceToken").isJsonNull()
                        ? json.get("deviceToken").getAsString() : "";
                if (myId > 0 && !TextUtils.isEmpty(newToken)) {
                    SuperNovaConfig.setDeviceToken(myId, newToken);
                }

                String accessMode = "premium_only";
                if (json.has("settings") && json.get("settings").isJsonObject()) {
                    JsonObject s = json.getAsJsonObject("settings");
                    if (s.has("privacyAccessMode")) accessMode = s.get("privacyAccessMode").getAsString();
                }

                Set<Long> premIds = new HashSet<>();
                if (json.has("premiumUserIds") && json.get("premiumUserIds").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("premiumUserIds")) {
                        try {
                            premIds.add(Long.parseLong(el.getAsString()));
                        } catch (Exception ignore) {
                        }
                    }
                }
                Map<Long, String> badges = new HashMap<>();
                if (json.has("userBadges") && json.get("userBadges").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("userBadges").entrySet()) {
                        try {
                            badges.put(Long.parseLong(e.getKey()), e.getValue().getAsString());
                        } catch (Exception ignore) {
                        }
                    }
                }

                Map<Long, SuperNovaConfig.EmojiStatusData> emojiStatuses = new HashMap<>();
                if (json.has("userEmojiStatuses") && json.get("userEmojiStatuses").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("userEmojiStatuses").entrySet()) {
                        try {
                            long uid = Long.parseLong(e.getKey());
                            JsonObject eo = e.getValue().getAsJsonObject();
                            SuperNovaConfig.EmojiStatusData d = new SuperNovaConfig.EmojiStatusData();
                            String docStr = optStr(eo, "documentId");
                            if (!TextUtils.isEmpty(docStr)) {
                                d.documentId = Long.parseLong(docStr);
                            }
                            String colStr = optStr(eo, "collectibleId");
                            if (!TextUtils.isEmpty(colStr)) {
                                d.collectibleId = Long.parseLong(colStr);
                            }
                            String patStr = optStr(eo, "patternDocumentId");
                            if (!TextUtils.isEmpty(patStr)) {
                                d.patternDocumentId = Long.parseLong(patStr);
                            }
                            d.collectibleSlug = optStr(eo, "collectibleSlug");
                            d.collectibleTitle = optStr(eo, "collectibleTitle");
                            d.centerColor = (int) optLong(eo, "centerColor");
                            d.edgeColor = (int) optLong(eo, "edgeColor");
                            d.patternColor = (int) optLong(eo, "patternColor");
                            d.textColor = (int) optLong(eo, "textColor");
                            if (uid > 0 && d.documentId != 0) {
                                emojiStatuses.put(uid, d);
                            }
                        } catch (Exception ignore) {
                        }
                    }
                }

                Map<Long, Long> spentStars = new HashMap<>();
                if (json.has("userSpentStars") && json.get("userSpentStars").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("userSpentStars").entrySet()) {
                        try {
                            long uid = Long.parseLong(e.getKey());
                            long v = e.getValue().getAsLong();
                            if (uid > 0 && v > 0) spentStars.put(uid, v);
                        } catch (Exception ignore) {
                        }
                    }
                }

                List<SuperNovaConfig.LimitedGiftConfig> limitedGifts = new ArrayList<>();
                if (json.has("limitedGifts") && json.get("limitedGifts").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("limitedGifts")) {
                        try {
                            SuperNovaConfig.LimitedGiftConfig lg = parseLimitedGift(el.getAsJsonObject());
                            if (lg.tgGiftId != 0 && lg.isActive) limitedGifts.add(lg);
                        } catch (Exception ignore) {
                        }
                    }
                }

                boolean isPrem = false;
                long premUntil = 0;
                long stars = 0;
                String badge = "";
                if (json.has("user") && json.get("user").isJsonObject()) {
                    JsonObject u = json.getAsJsonObject("user");
                    isPrem = u.has("isPremium") && u.get("isPremium").getAsBoolean();
                    premUntil = u.has("premiumUntil") ? u.get("premiumUntil").getAsLong() : 0L;
                    stars = u.has("superstarsBalance") ? u.get("superstarsBalance").getAsLong() : 0L;
                    badge = u.has("badgeEmoji") ? u.get("badgeEmoji").getAsString() : "";
                }

                final boolean finalPrem = isPrem;
                final long finalUntil = premUntil;
                final long finalStars = stars;
                final String finalBadge = badge;
                final String finalMode = accessMode;
                AndroidUtilities.runOnUIThread(() -> {
                    SuperNovaConfig.updateBootstrapState(myId, finalPrem, finalUntil, finalStars, finalBadge, finalMode, premIds, badges, emojiStatuses, spentStars, limitedGifts);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
                });
            } catch (Exception e) {
                FileLog.e("SuperNova bootstrap failed", e);
            }
        });
    }

    public static void forceSyncBootstrap(int account) {
        lastBootstrapMs = 0L;
        syncBootstrap(account);
    }

    public static void updateEmojiStatus(int account, SuperNovaConfig.EmojiStatusData data) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                if (myId <= 0) return;
                String token = SuperNovaConfig.getDeviceToken(myId);
                JsonObject req = new JsonObject();
                req.addProperty("telegramId", String.valueOf(myId));
                req.addProperty("documentId", data != null ? String.valueOf(data.documentId) : "0");
                req.addProperty("collectibleId", data != null ? String.valueOf(data.collectibleId != 0 ? data.collectibleId : data.documentId) : "0");
                req.addProperty("patternDocumentId", data != null ? String.valueOf(data.patternDocumentId) : "0");
                req.addProperty("collectibleSlug", data != null && data.collectibleSlug != null ? data.collectibleSlug : "");
                req.addProperty("collectibleTitle", data != null && data.collectibleTitle != null ? data.collectibleTitle : "");
                req.addProperty("centerColor", data != null ? data.centerColor : 0);
                req.addProperty("edgeColor", data != null ? data.edgeColor : 0);
                req.addProperty("patternColor", data != null ? data.patternColor : 0);
                req.addProperty("textColor", data != null ? data.textColor : 0);
                httpRequest("POST", "/api/v1/user/emoji-status", req.toString(), token);
            } catch (Exception e) {
                FileLog.e("SuperNova updateEmojiStatus failed", e);
            }
        });
    }

    public static void pinNativeGifts(int account, List<String> pinnedUserGiftIds, Callback<Boolean> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                if (myId <= 0) return;
                JsonObject req = new JsonObject();
                req.addProperty("ownerId", String.valueOf(myId));
                com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
                if (pinnedUserGiftIds != null) {
                    for (int i = 0; i < pinnedUserGiftIds.size(); i++) {
                        String id = pinnedUserGiftIds.get(i);
                        if (!TextUtils.isEmpty(id)) arr.add(id);
                    }
                }
                req.add("pinnedUserGiftIds", arr);
                httpRequest("POST", "/api/v1/native-gifts/pin", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                if (cb != null) {
                    AndroidUtilities.runOnUIThread(() -> cb.onSuccess(true));
                }
            } catch (Exception e) {
                FileLog.e("SuperNova pinNativeGifts failed", e);
                if (cb != null) {
                    AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
                }
            }
        });
    }

    public static void transferNativeGift(int account, String userGiftId, long toDialogId, Callback<ReceivedGift> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                if (myId <= 0 || toDialogId <= 0 || TextUtils.isEmpty(userGiftId)) {
                    if (cb != null) AndroidUtilities.runOnUIThread(() -> cb.onError("invalid_params"));
                    return;
                }
                JsonObject req = new JsonObject();
                req.addProperty("fromId", String.valueOf(myId));
                req.addProperty("toId", String.valueOf(toDialogId));
                req.addProperty("userGiftId", userGiftId);
                String resp = httpRequest("POST", "/api/v1/native-gifts/transfer", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                ReceivedGift transferred = null;
                if (json != null && json.has("userGift") && json.get("userGift").isJsonObject()) {
                    transferred = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                final ReceivedGift out = transferred;
                if (cb != null) {
                    AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
                }
            } catch (Exception e) {
                FileLog.e("SuperNova transferNativeGift failed", e);
                if (cb != null) {
                    AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
                }
            }
        });
    }

    public static void uploadCustomEmojis(int account, long peerId, int msgId, String textHash, int date, List<SuperNovaDatabase.CustomEmojiItem> items) {
        if (items == null || items.isEmpty() || msgId <= 0) return;
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                if (myId <= 0) return;
                String token = SuperNovaConfig.getDeviceToken(myId);
                if (TextUtils.isEmpty(token)) return;
                JsonObject req = new JsonObject();
                req.addProperty("senderId", String.valueOf(myId));
                req.addProperty("peerId", String.valueOf(peerId));
                req.addProperty("msgId", msgId);
                req.addProperty("textHash", textHash == null ? "" : textHash);
                req.addProperty("date", date);
                JsonArray arr = new JsonArray();
                for (SuperNovaDatabase.CustomEmojiItem it : items) {
                    JsonObject o = new JsonObject();
                    o.addProperty("documentId", String.valueOf(it.documentId));
                    o.addProperty("offset", it.offset);
                    o.addProperty("length", it.length);
                    arr.add(o);
                }
                req.add("entities", arr);
                httpRequest("POST", "/api/v1/custom-emojis", req.toString(), token);
            } catch (Exception e) {
                FileLog.e("SuperNova uploadCustomEmojis failed", e);
            }
        });
    }

    public static void syncChatCustomEmojis(int account, long peerId, Runnable onUpdated) {
        if (peerId == 0) return;
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                if (myId <= 0) return;
                String resp = httpRequest("GET", "/api/v1/custom-emojis?my_id=" + myId + "&peer_id=" + peerId, null, null);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                if (json == null || !json.has("items") || !json.get("items").isJsonArray()) return;
                int count = 0;
                for (JsonElement el : json.getAsJsonArray("items")) {
                    try {
                        JsonObject o = el.getAsJsonObject();
                        long sid = Long.parseLong(optStr(o, "senderId"));
                        int mid = (int) optLong(o, "msgId");
                        String th = optStr(o, "textHash");
                        int mdate = (int) optLong(o, "date");
                        List<SuperNovaDatabase.CustomEmojiItem> list = new ArrayList<>();
                        if (o.has("entities") && o.get("entities").isJsonArray()) {
                            for (JsonElement ee : o.getAsJsonArray("entities")) {
                                JsonObject eo = ee.getAsJsonObject();
                                long docId = Long.parseLong(optStr(eo, "documentId"));
                                int off = (int) optLong(eo, "offset");
                                int len = (int) optLong(eo, "length");
                                if (docId != 0 && len > 0) {
                                    list.add(new SuperNovaDatabase.CustomEmojiItem(docId, off, len));
                                }
                            }
                        }
                        if (!list.isEmpty()) {
                            SuperNovaDatabase.getInstance().saveRemoteCustomEmojis(account, peerId, mid, sid, th, mdate, list);
                            count++;
                        }
                    } catch (Exception ignore) {
                    }
                }
                if (count > 0 && onUpdated != null) {
                    AndroidUtilities.runOnUIThread(onUpdated);
                }
            } catch (Exception e) {
                FileLog.e("SuperNova syncChatCustomEmojis failed", e);
            }
        });
    }

    public static void buyNativeGift(
            int account,
            long receiverId,
            long tgGiftId,
            String title,
            long stars,
            long upgradeStars,
            boolean upgraded,
            boolean anonymous,
            String message,
            Callback<NativeGiftResult> cb
    ) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                UserConfig uc = UserConfig.getInstance(account);
                long myId = uc.getClientUserId();
                TLRPC.User me = uc.getCurrentUser();
                String myName = me != null ? ((me.first_name != null ? me.first_name : "") + (me.last_name != null ? " " + me.last_name : "")).trim() : "SuperNova";
                JsonObject req = new JsonObject();
                req.addProperty("senderId", String.valueOf(myId));
                req.addProperty("senderName", myName);
                req.addProperty("receiverId", String.valueOf(receiverId));
                req.addProperty("tgGiftId", String.valueOf(tgGiftId));
                req.addProperty("title", TextUtils.isEmpty(title) ? "SuperNova Gift" : title);
                req.addProperty("stars", Math.max(1L, stars));
                req.addProperty("upgradeStars", Math.max(25L, upgradeStars));
                req.addProperty("upgraded", upgraded);
                req.addProperty("isAnonymous", anonymous);
                req.addProperty("message", message == null ? "" : message);

                String token = SuperNovaConfig.getDeviceToken(myId);
                String resp = httpRequest("POST", "/api/v1/native-gifts/buy", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                NativeGiftResult res = new NativeGiftResult();
                res.superstarsBalance = optLong(json, "superstarsBalance");
                res.superstarsSpent = optLong(json, "superstarsSpent");
                if (json.has("userGift") && json.get("userGift").isJsonObject()) {
                    res.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                SuperNovaConfig.setSuperStarsBalance(myId, res.superstarsBalance);
                if (res.superstarsSpent > 0) {
                    SuperNovaConfig.recordUserSpentStars(myId, res.superstarsSpent);
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(res));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void upgradeNativeGift(int account, String userGiftId, Callback<NativeGiftResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("ownerId", String.valueOf(myId));
                req.addProperty("userGiftId", userGiftId);

                String token = SuperNovaConfig.getDeviceToken(myId);
                String resp = httpRequest("POST", "/api/v1/native-gifts/upgrade", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                NativeGiftResult res = new NativeGiftResult();
                res.superstarsBalance = optLong(json, "superstarsBalance");
                res.superstarsSpent = optLong(json, "superstarsSpent");
                if (json.has("userGift") && json.get("userGift").isJsonObject()) {
                    res.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                SuperNovaConfig.setSuperStarsBalance(myId, res.superstarsBalance);
                if (res.superstarsSpent > 0) {
                    SuperNovaConfig.recordUserSpentStars(myId, res.superstarsSpent);
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(res));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void redeemPromoCode(int account, String code, Callback<PromoRedeemResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("telegramId", String.valueOf(myId));
                req.addProperty("code", code == null ? "" : code.trim());
                String token = SuperNovaConfig.getDeviceToken(myId);
                String resp = httpRequest("POST", "/api/v1/promos/redeem", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                PromoRedeemResult out = new PromoRedeemResult();
                out.superstarsBalance = optLong(json, "superstarsBalance");
                out.reward = optLong(json, "reward");
                SuperNovaConfig.setSuperStarsBalance(myId, out.superstarsBalance);
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminSaveLimitedGift(
            int account,
            long tgGiftId,
            String title,
            long stars,
            int totalSupply,
            boolean canUpgrade,
            long upgradeStars,
            Callback<SuperNovaConfig.LimitedGiftConfig> cb
    ) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("adminId", String.valueOf(myId));
                req.addProperty("tgGiftId", String.valueOf(tgGiftId));
                req.addProperty("title", title == null ? "Limited Gift" : title);
                req.addProperty("stars", Math.max(1L, stars));
                req.addProperty("totalSupply", Math.max(1, totalSupply));
                req.addProperty("canUpgrade", canUpgrade);
                req.addProperty("upgradeStars", Math.max(25L, upgradeStars));
                String resp = httpRequest("POST", "/api/v1/app-admin/limited-gifts", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                SuperNovaConfig.LimitedGiftConfig lg = parseLimitedGift(json.getAsJsonObject("limitedGift"));
                SuperNovaConfig.putLimitedGift(lg);
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(lg));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminToggleLimitedUpgrade(int account, long tgGiftId, boolean canUpgrade, long upgradeStars, Callback<Boolean> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("adminId", String.valueOf(myId));
                req.addProperty("canUpgrade", canUpgrade);
                req.addProperty("upgradeStars", Math.max(25L, upgradeStars));
                httpRequest("POST", "/api/v1/app-admin/limited-gifts/" + tgGiftId + "/toggle-upgrade", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                SuperNovaConfig.LimitedGiftConfig existing = SuperNovaConfig.getLimitedGift(tgGiftId);
                if (existing != null) {
                    existing.canUpgrade = canUpgrade;
                    existing.upgradeStars = Math.max(25L, upgradeStars);
                    SuperNovaConfig.putLimitedGift(existing);
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(canUpgrade));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminDeleteLimitedGift(int account, long tgGiftId, Callback<Boolean> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("adminId", String.valueOf(myId));
                httpRequest("POST", "/api/v1/app-admin/limited-gifts/" + tgGiftId + "/delete", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                SuperNovaConfig.removeLimitedGift(tgGiftId);
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(true));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminGetPromos(int account, Callback<List<PromoItem>> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                String resp = httpRequest("GET", "/api/v1/app-admin/promos?adminId=" + myId, null, SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                List<PromoItem> out = new ArrayList<>();
                if (json != null && json.has("promos") && json.get("promos").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("promos")) {
                        JsonObject o = el.getAsJsonObject();
                        PromoItem p = new PromoItem();
                        p.code = optStr(o, "code");
                        p.starsAmount = optLong(o, "starsAmount");
                        p.maxUses = (int) optLong(o, "maxUses");
                        p.usedCount = (int) optLong(o, "usedCount");
                        out.add(p);
                    }
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminCreatePromo(int account, String code, long starsAmount, int maxUses, Callback<PromoItem> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("adminId", String.valueOf(myId));
                req.addProperty("code", code == null ? "" : code.trim());
                req.addProperty("starsAmount", Math.max(1L, starsAmount));
                req.addProperty("maxUses", Math.max(1, maxUses));
                String resp = httpRequest("POST", "/api/v1/app-admin/promos", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject o = GSON.fromJson(resp, JsonObject.class).getAsJsonObject("promo");
                PromoItem p = new PromoItem();
                p.code = optStr(o, "code");
                p.starsAmount = optLong(o, "starsAmount");
                p.maxUses = (int) optLong(o, "maxUses");
                p.usedCount = (int) optLong(o, "usedCount");
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(p));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminAdjustUserBalance(int account, String target, long delta, Boolean setPremium, Callback<AdminUserBalanceResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("adminId", String.valueOf(myId));
                req.addProperty("target", target == null ? "" : target.trim());
                req.addProperty("delta", delta);
                if (setPremium != null) req.addProperty("setPremium", setPremium);
                String resp = httpRequest("POST", "/api/v1/app-admin/users/balance", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject u = GSON.fromJson(resp, JsonObject.class).getAsJsonObject("user");
                AdminUserBalanceResult r = new AdminUserBalanceResult();
                r.telegramId = optStr(u, "telegramId");
                r.superstarsBalance = optLong(u, "superstarsBalance");
                r.isPremium = u.has("isPremium") && u.get("isPremium").getAsBoolean();
                if (String.valueOf(myId).equals(r.telegramId)) {
                    SuperNovaConfig.setSuperStarsBalance(myId, r.superstarsBalance);
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(r));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminGetGiftLinks(int account, Callback<List<GiftLinkItem>> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                String resp = httpRequest("GET", "/api/v1/app-admin/gift-links?adminId=" + myId, null, SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                List<GiftLinkItem> out = new ArrayList<>();
                if (json != null && json.has("links") && json.get("links").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("links")) {
                        out.add(parseGiftLink(el.getAsJsonObject()));
                    }
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void adminCreateGiftLink(int account, int months, Callback<GiftLinkItem> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("adminId", String.valueOf(myId));
                req.addProperty("months", months);
                String resp = httpRequest("POST", "/api/v1/app-admin/gift-links", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                GiftLinkItem item = parseGiftLink(GSON.fromJson(resp, JsonObject.class).getAsJsonObject("link"));
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(item));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void inspectGiftLink(String code, Callback<GiftLinkItem> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                String resp = httpRequest("GET", "/api/v1/gift-links/" + code.trim().toUpperCase(), null, null);
                GiftLinkItem item = parseGiftLink(GSON.fromJson(resp, JsonObject.class).getAsJsonObject("link"));
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(item));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void redeemGiftLink(int account, String code, Callback<Long> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("telegramId", String.valueOf(myId));
                req.addProperty("code", code.trim().toUpperCase());
                String resp = httpRequest("POST", "/api/v1/gift-links/redeem", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                long until = optLong(GSON.fromJson(resp, JsonObject.class), "premiumUntil");
                forceSyncBootstrap(account);
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(until));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    private static GiftLinkItem parseGiftLink(JsonObject o) {
        GiftLinkItem g = new GiftLinkItem();
        g.code = optStr(o, "code");
        g.url = optStr(o, "url");
        g.months = (int) optLong(o, "months");
        g.claimed = o.has("claimed") && !o.get("claimed").isJsonNull() && o.get("claimed").getAsBoolean();
        g.claimedBy = optStr(o, "claimedBy");
        g.createdAt = optLong(o, "createdAt");
        return g;
    }

    public static void getGifts(Callback<List<GiftItem>> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                String resp = httpRequest("GET", "/api/v1/gifts", null, null);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                List<GiftItem> list = new ArrayList<>();
                if (json != null && json.has("gifts") && json.get("gifts").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("gifts")) {
                        JsonObject g = el.getAsJsonObject();
                        GiftItem item = new GiftItem();
                        item.id = optStr(g, "id");
                        item.name = optStr(g, "name");
                        item.description = optStr(g, "description");
                        item.price = optLong(g, "price");
                        item.animationUrl = optStr(g, "animationUrl");
                        item.previewUrl = optStr(g, "previewUrl");
                        item.emoji = optStr(g, "emoji");
                        item.isPremiumOnly = g.has("isPremiumOnly") && g.get("isPremiumOnly").getAsBoolean();
                        list.add(item);
                    }
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(list));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void getUserProfile(long userId, Callback<UserProfileData> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                String resp = httpRequest("GET", "/api/v1/users/" + userId + "/profile", null, null);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                JsonObject p = json.getAsJsonObject("profile");
                UserProfileData out = new UserProfileData();
                out.telegramId = userId;
                out.superstarsBalance = optLong(p, "superstarsBalance");
                out.superstarsSpent = optLong(p, "superstarsSpent");
                if (out.superstarsSpent > 0) {
                    SuperNovaConfig.recordUserSpentStars(userId, out.superstarsSpent);
                }
                out.isPremium = p.has("isPremium") && p.get("isPremium").getAsBoolean();
                out.premiumUntil = optLong(p, "premiumUntil");
                out.badgeEmoji = optStr(p, "badgeEmoji");
                try {
                    String ed = optStr(p, "emojiStatusDocumentId");
                    out.emojiStatusDocumentId = TextUtils.isEmpty(ed) ? 0L : Long.parseLong(ed);
                } catch (Exception ignore) {
                    out.emojiStatusDocumentId = 0L;
                }
                out.canUsePrivacy = p.has("canUsePrivacy") && p.get("canUsePrivacy").getAsBoolean();
                if (p.has("receivedGifts") && p.get("receivedGifts").isJsonArray()) {
                    JsonArray arr = p.getAsJsonArray("receivedGifts");
                    for (JsonElement el : arr) {
                        out.receivedGifts.add(parseReceivedGift(el.getAsJsonObject()));
                    }
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void sendGift(int account, long receiverId, String giftId, String message, boolean isAnonymous, Callback<Long> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                UserConfig uc = UserConfig.getInstance(account);
                long myId = uc.getClientUserId();
                TLRPC.User me = uc.getCurrentUser();
                String myName = me != null ? ((me.first_name != null ? me.first_name : "") + (me.last_name != null ? " " + me.last_name : "")).trim() : "SuperNova";
                JsonObject req = new JsonObject();
                req.addProperty("senderId", String.valueOf(myId));
                req.addProperty("senderName", myName);
                req.addProperty("receiverId", String.valueOf(receiverId));
                req.addProperty("giftId", giftId);
                req.addProperty("message", message == null ? "" : message);
                req.addProperty("isAnonymous", isAnonymous);

                String token = SuperNovaConfig.getDeviceToken(myId);
                String resp = httpRequest("POST", "/api/v1/gifts/send", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                long newBalance = optLong(json, "superstarsBalance");
                SuperNovaConfig.setSuperStarsBalance(myId, newBalance);
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(newBalance));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void getTransactions(int account, Callback<List<TransactionItem>> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                String token = SuperNovaConfig.getDeviceToken(myId);
                String resp = httpRequest("GET", "/api/v1/transactions?telegram_id=" + myId, null, token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                List<TransactionItem> list = new ArrayList<>();
                if (json != null && json.has("transactions") && json.get("transactions").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("transactions")) {
                        JsonObject t = el.getAsJsonObject();
                        TransactionItem item = new TransactionItem();
                        item.id = optStr(t, "id");
                        item.type = optStr(t, "type");
                        item.amount = optLong(t, "amount");
                        item.balanceAfter = optLong(t, "balanceAfter");
                        item.note = optStr(t, "note");
                        item.createdAt = optLong(t, "createdAt");
                        list.add(item);
                    }
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(list));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void getOrDownloadGiftFile(String url, String giftId, Callback<File> cb) {
        if (TextUtils.isEmpty(url)) {
            AndroidUtilities.runOnUIThread(() -> cb.onError("empty_url"));
            return;
        }
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                File dir = new File(ApplicationLoader.getFilesDirFixed(), "supernova_gifts");
                if (!dir.exists()) dir.mkdirs();
                String ext = url.toLowerCase().contains(".webp") ? ".webp" : ".tgs";
                String safeId = giftId.replaceAll("[^a-zA-Z0-9_-]", "_");
                File out = new File(dir, safeId + ext);
                if (out.exists() && out.length() > 100) {
                    AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
                    return;
                }
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(20000);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new RuntimeException("HTTP " + code);
                }
                File tmp = new File(dir, safeId + ext + ".tmp");
                try (InputStream in = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                    }
                }
                conn.disconnect();
                if (tmp.exists()) {
                    tmp.renameTo(out);
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    private static String optStr(JsonObject o, String k) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static long optLong(JsonObject o, String k) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : 0L;
    }
}
