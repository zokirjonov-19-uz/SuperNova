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
        public String slug;
        public int backdropIndex;
        public String modelDocId;
        public String modelName;
        public int modelRarityPermille;
        public String modelRarityType;
        public int backdropId;
        public String backdropName;
        public int backdropCenterColor;
        public int backdropEdgeColor;
        public int backdropPatternColor;
        public int backdropTextColor;
        public int backdropRarityPermille;
        public String patternDocId;
        public String patternName;
        public int patternRarityPermille;
        public boolean crafted;
        public int craftChancePermille;
        public long resellStars;
        public long resellListedAt;
        public boolean converted;
        public boolean burned;
        public boolean unsaved;
        public boolean pinnedToTop;
        public String message;
        public boolean isAnonymous;
        public long createdAt;
    }

    public static class GiftChatEvent {
        public String id;
        public String kind;
        public long fromId;
        public long toId;
        public boolean isAnonymous;
        public String message;
        public int date;
        public long createdAt;
        public String offerId;
        public long offerPriceStars;
        public int offerExpiresAt;
        public String offerStatus;
        public boolean fromOffer;
        public long resaleStars;
        public boolean expired;
        public ReceivedGift userGift;
    }

    public static class NativeGiftResult {
        public long superstarsBalance;
        public long superstarsSpent;
        public ReceivedGift gift;
        public GiftChatEvent chatEvent;
    }

    public static class TransferResult {
        public ReceivedGift gift;
        public GiftChatEvent chatEvent;
    }

    public static class ConvertResult {
        public long convertStars;
        public long superstarsBalance;
        public long superstarsSpent;
    }

    public static class SlugLookupResult {
        public ReceivedGift gift;
        public String ownerUsername;
        public String ownerFirstName;
        public boolean burned;
    }

    public static class CraftResult {
        public boolean success;
        public ReceivedGift gift;
        public List<String> burnedIds = new ArrayList<>();
    }

    public static class OfferResolveResult {
        public String status;
        public long superstarsBalance;
        public boolean hasBalance;
        public ReceivedGift gift;
        public GiftChatEvent updatedEvent;
        public GiftChatEvent secondaryEvent;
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
        rg.slug = optStr(g, "slug");
        rg.backdropIndex = (int) optLong(g, "backdropIndex");
        rg.modelDocId = optStr(g, "modelDocId");
        rg.modelName = optStr(g, "modelName");
        rg.modelRarityPermille = (int) optLong(g, "modelRarityPermille");
        rg.modelRarityType = optStr(g, "modelRarityType");
        rg.backdropId = (int) optLong(g, "backdropId");
        rg.backdropName = optStr(g, "backdropName");
        rg.backdropCenterColor = (int) optLong(g, "backdropCenterColor");
        rg.backdropEdgeColor = (int) optLong(g, "backdropEdgeColor");
        rg.backdropPatternColor = (int) optLong(g, "backdropPatternColor");
        rg.backdropTextColor = (int) optLong(g, "backdropTextColor");
        rg.backdropRarityPermille = (int) optLong(g, "backdropRarityPermille");
        rg.patternDocId = optStr(g, "patternDocId");
        rg.patternName = optStr(g, "patternName");
        rg.patternRarityPermille = (int) optLong(g, "patternRarityPermille");
        rg.crafted = g.has("crafted") && !g.get("crafted").isJsonNull() && g.get("crafted").getAsBoolean();
        rg.craftChancePermille = (int) optLong(g, "craftChancePermille");
        rg.resellStars = optLong(g, "resellStars");
        rg.resellListedAt = optLong(g, "resellListedAt");
        rg.converted = g.has("converted") && !g.get("converted").isJsonNull() && g.get("converted").getAsBoolean();
        rg.burned = g.has("burned") && !g.get("burned").isJsonNull() && g.get("burned").getAsBoolean();
        rg.unsaved = g.has("unsaved") && !g.get("unsaved").isJsonNull() && g.get("unsaved").getAsBoolean();
        rg.pinnedToTop = g.has("pinnedToTop") && !g.get("pinnedToTop").isJsonNull() && g.get("pinnedToTop").getAsBoolean();
        rg.message = optStr(g, "message");
        rg.isAnonymous = g.has("isAnonymous") && !g.get("isAnonymous").isJsonNull() && g.get("isAnonymous").getAsBoolean();
        rg.createdAt = optLong(g, "createdAt");
        return rg;
    }

    private static GiftChatEvent parseGiftChatEvent(JsonObject o) {
        if (o == null) return null;
        GiftChatEvent ev = new GiftChatEvent();
        ev.id = optStr(o, "id");
        ev.kind = optStr(o, "kind");
        try { ev.fromId = Long.parseLong(optStr(o, "fromId")); } catch (Exception ignore) { ev.fromId = optLong(o, "fromId"); }
        try { ev.toId = Long.parseLong(optStr(o, "toId")); } catch (Exception ignore) { ev.toId = optLong(o, "toId"); }
        ev.isAnonymous = o.has("isAnonymous") && !o.get("isAnonymous").isJsonNull() && o.get("isAnonymous").getAsBoolean();
        ev.message = optStr(o, "message");
        ev.date = (int) optLong(o, "date");
        ev.createdAt = optLong(o, "createdAt");
        ev.offerId = optStr(o, "offerId");
        ev.offerPriceStars = optLong(o, "offerPriceStars");
        ev.offerExpiresAt = (int) optLong(o, "offerExpiresAt");
        ev.offerStatus = optStr(o, "offerStatus");
        ev.fromOffer = o.has("fromOffer") && !o.get("fromOffer").isJsonNull() && o.get("fromOffer").getAsBoolean();
        ev.resaleStars = optLong(o, "resaleStars");
        ev.expired = o.has("expired") && !o.get("expired").isJsonNull() && o.get("expired").getAsBoolean();
        if (o.has("userGift") && o.get("userGift").isJsonObject()) {
            ev.userGift = parseReceivedGift(o.getAsJsonObject("userGift"));
        }
        return ev;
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

                List<SuperNovaConfig.ResaleSummaryItem> resaleSummary = new ArrayList<>();
                if (json.has("resaleSummary") && json.get("resaleSummary").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("resaleSummary")) {
                        try {
                            JsonObject ro = el.getAsJsonObject();
                            SuperNovaConfig.ResaleSummaryItem ri = new SuperNovaConfig.ResaleSummaryItem();
                            ri.tgGiftId = Long.parseLong(optStr(ro, "tgGiftId"));
                            ri.count = (int) optLong(ro, "count");
                            ri.minStars = optLong(ro, "minStars");
                            if (ri.tgGiftId != 0 && ri.count > 0) resaleSummary.add(ri);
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

                Map<Long, SuperNovaConfig.AnonymousNumberData> anonMap = new HashMap<>();
                if (json.has("userAnonymousNumbers") && json.get("userAnonymousNumbers").isJsonObject()) {
                    JsonObject obj = json.getAsJsonObject("userAnonymousNumbers");
                    for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                        try {
                            long uid = Long.parseLong(e.getKey());
                            if (uid > 0 && e.getValue().isJsonObject()) {
                                SuperNovaConfig.AnonymousNumberData nd = parseAnonymousNumber(e.getValue().getAsJsonObject());
                                if (nd != null && !TextUtils.isEmpty(nd.digits)) {
                                    nd.ownerId = String.valueOf(uid);
                                    nd.isActive = true;
                                    anonMap.put(uid, nd);
                                }
                            }
                        } catch (Exception ignore) {
                        }
                    }
                }

                final boolean finalPrem = isPrem;
                final long finalUntil = premUntil;
                final long finalStars = stars;
                final String finalBadge = badge;
                final String finalMode = accessMode;
                AndroidUtilities.runOnUIThread(() -> {
                    SuperNovaConfig.updateResaleSummary(resaleSummary);
                    SuperNovaConfig.updateUserAnonymousNumbers(anonMap);
                    SuperNovaConfig.updateBootstrapState(myId, finalPrem, finalUntil, finalStars, finalBadge, finalMode, premIds, badges, emojiStatuses, spentStars, limitedGifts);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.mainUserInfoChanged);
                    if (myId > 0) {
                        getGiftEvents(account, 0L, new Callback<List<GiftChatEvent>>() {
                            @Override
                            public void onSuccess(List<GiftChatEvent> events) {
                                if (events != null && !events.isEmpty()) {
                                    org.telegram.ui.Stars.StarsController.getInstance(account).applyGiftChatEvents(events, 0);
                                }
                            }
                            @Override
                            public void onError(String error) {}
                        });
                    }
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

    public static void transferNativeGift(int account, String userGiftId, long toDialogId, Callback<TransferResult> cb) {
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
                TransferResult out = new TransferResult();
                if (json != null && json.has("userGift") && json.get("userGift").isJsonObject()) {
                    out.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                if (json != null && json.has("chatEvent") && json.get("chatEvent").isJsonObject()) {
                    out.chatEvent = parseGiftChatEvent(json.getAsJsonObject("chatEvent"));
                }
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

    public static void getGiftEvents(int account, long peerId, Callback<List<GiftChatEvent>> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                if (myId <= 0) {
                    if (cb != null) AndroidUtilities.runOnUIThread(() -> cb.onSuccess(new ArrayList<>()));
                    return;
                }
                String path = "/api/v1/gift-events?my_id=" + myId + (peerId > 0 ? ("&peer_id=" + peerId) : "");
                String resp = httpRequest("GET", path, null, null);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                List<GiftChatEvent> out = new ArrayList<>();
                if (json != null && json.has("events") && json.get("events").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("events")) {
                        if (el.isJsonObject()) {
                            GiftChatEvent ev = parseGiftChatEvent(el.getAsJsonObject());
                            if (ev != null && !TextUtils.isEmpty(ev.id)) {
                                out.add(ev);
                            }
                        }
                    }
                }
                if (cb != null) {
                    AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
                }
            } catch (Exception e) {
                FileLog.e("SuperNova getGiftEvents failed", e);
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
        buyNativeGift(account, receiverId, tgGiftId, title, stars, upgradeStars, upgraded, anonymous, message, null, cb);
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
            JsonObject frozenAttrs,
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
                if (frozenAttrs != null) {
                    req.add("attributes", frozenAttrs);
                }

                String token = SuperNovaConfig.getDeviceToken(myId);
                String resp = httpRequest("POST", "/api/v1/native-gifts/buy", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                NativeGiftResult res = new NativeGiftResult();
                res.superstarsBalance = optLong(json, "superstarsBalance");
                res.superstarsSpent = optLong(json, "superstarsSpent");
                if (json.has("userGift") && json.get("userGift").isJsonObject()) {
                    res.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                if (json.has("chatEvent") && json.get("chatEvent").isJsonObject()) {
                    res.chatEvent = parseGiftChatEvent(json.getAsJsonObject("chatEvent"));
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
        upgradeNativeGift(account, userGiftId, null, cb);
    }

    public static void upgradeNativeGift(int account, String userGiftId, JsonObject frozenAttrs, Callback<NativeGiftResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("ownerId", String.valueOf(myId));
                req.addProperty("userGiftId", userGiftId);
                if (frozenAttrs != null) {
                    req.add("attributes", frozenAttrs);
                }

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

    public static void convertNativeGift(int account, String userGiftId, Callback<ConvertResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("ownerId", String.valueOf(myId));
                req.addProperty("userGiftId", userGiftId);
                String resp = httpRequest("POST", "/api/v1/native-gifts/convert", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                ConvertResult out = new ConvertResult();
                out.convertStars = optLong(json, "convertStars");
                out.superstarsBalance = optLong(json, "superstarsBalance");
                out.superstarsSpent = optLong(json, "superstarsSpent");
                SuperNovaConfig.setSuperStarsBalance(myId, out.superstarsBalance);
                SuperNovaConfig.setUserSpentStars(myId, out.superstarsSpent);
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void getGiftBySlug(String slug, Callback<SlugLookupResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                String enc = java.net.URLEncoder.encode(slug == null ? "" : slug.trim(), "UTF-8");
                String resp = httpRequest("GET", "/api/v1/native-gifts/by-slug/" + enc, null, null);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                SlugLookupResult out = new SlugLookupResult();
                if (json != null && json.has("userGift") && json.get("userGift").isJsonObject()) {
                    out.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                out.ownerUsername = optStr(json, "ownerUsername");
                out.ownerFirstName = optStr(json, "ownerFirstName");
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "STARGIFT_NOT_FOUND";
                if (msg.contains("HTTP 410") || msg.contains("STARGIFT_ALREADY_BURNED")) {
                    SlugLookupResult out = new SlugLookupResult();
                    out.burned = true;
                    AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
                } else {
                    AndroidUtilities.runOnUIThread(() -> cb.onError(msg));
                }
            }
        });
    }

    public static void resellNativeGift(int account, String userGiftId, long resellStars, Callback<ReceivedGift> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("ownerId", String.valueOf(myId));
                req.addProperty("userGiftId", userGiftId);
                req.addProperty("resellStars", Math.max(0L, resellStars));
                String resp = httpRequest("POST", "/api/v1/native-gifts/resell", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                ReceivedGift out = null;
                if (json != null && json.has("userGift") && json.get("userGift").isJsonObject()) {
                    out = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                final ReceivedGift finalOut = out;
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(finalOut));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void getMarketGifts(List<Long> tgGiftIds, String sort, boolean forCraft, Callback<List<ReceivedGift>> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                StringBuilder qs = new StringBuilder("/api/v1/native-gifts/market?sort=");
                qs.append(TextUtils.isEmpty(sort) ? "price" : sort);
                if (forCraft) qs.append("&forCraft=1");
                if (tgGiftIds != null && !tgGiftIds.isEmpty()) {
                    qs.append("&tgGiftId=");
                    for (int i = 0; i < tgGiftIds.size(); i++) {
                        if (i > 0) qs.append(",");
                        qs.append(tgGiftIds.get(i));
                    }
                }
                String resp = httpRequest("GET", qs.toString(), null, null);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                List<ReceivedGift> out = new ArrayList<>();
                if (json != null && json.has("gifts") && json.get("gifts").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("gifts")) {
                        if (el.isJsonObject()) {
                            out.add(parseReceivedGift(el.getAsJsonObject()));
                        }
                    }
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void buyMarketGift(int account, long receiverId, String userGiftId, String slug, String message, boolean hideMyName, Callback<NativeGiftResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("buyerId", String.valueOf(myId));
                req.addProperty("receiverId", String.valueOf(receiverId > 0 ? receiverId : myId));
                req.addProperty("userGiftId", userGiftId == null ? "" : userGiftId);
                req.addProperty("slug", slug == null ? "" : slug);
                req.addProperty("message", message == null ? "" : message);
                req.addProperty("hideMyName", hideMyName);
                String resp = httpRequest("POST", "/api/v1/native-gifts/market/buy", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                NativeGiftResult res = new NativeGiftResult();
                res.superstarsBalance = optLong(json, "superstarsBalance");
                res.superstarsSpent = optLong(json, "superstarsSpent");
                if (json.has("userGift") && json.get("userGift").isJsonObject()) {
                    res.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                if (json.has("chatEvent") && json.get("chatEvent").isJsonObject()) {
                    res.chatEvent = parseGiftChatEvent(json.getAsJsonObject("chatEvent"));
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

    public static void craftNativeGifts(int account, List<String> inputUserGiftIds, JsonObject craftedAttrs, Callback<CraftResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("ownerId", String.valueOf(myId));
                JsonArray arr = new JsonArray();
                if (inputUserGiftIds != null) {
                    for (String id : inputUserGiftIds) {
                        if (!TextUtils.isEmpty(id)) arr.add(id);
                    }
                }
                req.add("inputUserGiftIds", arr);
                if (craftedAttrs != null) {
                    req.add("craftedAttributes", craftedAttrs);
                }
                String resp = httpRequest("POST", "/api/v1/native-gifts/craft", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                CraftResult out = new CraftResult();
                out.success = json != null && json.has("success") && json.get("success").getAsBoolean();
                if (json != null && json.has("userGift") && json.get("userGift").isJsonObject()) {
                    out.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                if (json != null && json.has("burnedIds") && json.get("burnedIds").isJsonArray()) {
                    for (JsonElement el : json.getAsJsonArray("burnedIds")) {
                        out.burnedIds.add(el.getAsString());
                    }
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void createGiftOffer(int account, long ownerId, String userGiftId, String slug, long priceStars, int durationSec, Callback<GiftChatEvent> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("buyerId", String.valueOf(myId));
                req.addProperty("ownerId", String.valueOf(ownerId));
                req.addProperty("userGiftId", userGiftId == null ? "" : userGiftId);
                req.addProperty("slug", slug == null ? "" : slug);
                req.addProperty("priceStars", Math.max(25L, priceStars));
                req.addProperty("durationSec", Math.max(3600, durationSec));
                String resp = httpRequest("POST", "/api/v1/native-gifts/offers/create", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                GiftChatEvent ev = json != null && json.has("chatEvent") && json.get("chatEvent").isJsonObject()
                        ? parseGiftChatEvent(json.getAsJsonObject("chatEvent")) : null;
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(ev));
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void resolveGiftOffer(int account, String offerId, boolean decline, Callback<OfferResolveResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                JsonObject req = new JsonObject();
                req.addProperty("ownerId", String.valueOf(myId));
                req.addProperty("offerId", offerId == null ? "" : offerId);
                req.addProperty("decline", decline);
                String resp = httpRequest("POST", "/api/v1/native-gifts/offers/resolve", req.toString(), SuperNovaConfig.getDeviceToken(myId));
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                OfferResolveResult out = new OfferResolveResult();
                out.status = optStr(json, "status");
                if (json != null && json.has("superstarsBalance") && !json.get("superstarsBalance").isJsonNull()) {
                    out.hasBalance = true;
                    out.superstarsBalance = optLong(json, "superstarsBalance");
                    SuperNovaConfig.setSuperStarsBalance(myId, out.superstarsBalance);
                }
                if (json != null && json.has("userGift") && json.get("userGift").isJsonObject()) {
                    out.gift = parseReceivedGift(json.getAsJsonObject("userGift"));
                }
                if (json != null && json.has("updatedEvent") && json.get("updatedEvent").isJsonObject()) {
                    out.updatedEvent = parseGiftChatEvent(json.getAsJsonObject("updatedEvent"));
                }
                if (json != null && json.has("secondaryEvent") && json.get("secondaryEvent").isJsonObject()) {
                    out.secondaryEvent = parseGiftChatEvent(json.getAsJsonObject("secondaryEvent"));
                }
                AndroidUtilities.runOnUIThread(() -> cb.onSuccess(out));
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

    public static class AnonymousNumbersResponse {
        public long price = 100000L;
        public long superstarsBalance = 0L;
        public String activeNumber = "";
        public List<SuperNovaConfig.AnonymousNumberData> numbers = new ArrayList<>();
    }

    public static class BuyAnonymousNumberResult {
        public SuperNovaConfig.AnonymousNumberData number;
        public long superstarsBalance;
        public long superstarsSpent;
    }

    private static SuperNovaConfig.AnonymousNumberData parseAnonymousNumber(JsonObject o) {
        if (o == null) return null;
        SuperNovaConfig.AnonymousNumberData nd = new SuperNovaConfig.AnonymousNumberData();
        nd.digits = optStr(o, "digits");
        if (TextUtils.isEmpty(nd.digits)) nd.digits = optStr(o, "id");
        nd.formatted = optStr(o, "formatted");
        if (TextUtils.isEmpty(nd.formatted) && !TextUtils.isEmpty(nd.digits)) {
            nd.formatted = SuperNovaConfig.formatAnonymousNumber(nd.digits);
        }
        nd.prefix = optStr(o, "prefix");
        if (TextUtils.isEmpty(nd.prefix) && nd.digits.length() >= 3) {
            nd.prefix = nd.digits.substring(0, 3);
        }
        nd.ownerId = optStr(o, "ownerId");
        nd.pricePaid = optLong(o, "pricePaid");
        if (nd.pricePaid <= 0) nd.pricePaid = 100000L;
        nd.purchasedAt = optLong(o, "purchasedAt");
        nd.isActive = o.has("isActive") && !o.get("isActive").isJsonNull() && o.get("isActive").getAsBoolean();
        return nd;
    }

    public static void getMyAnonymousNumbers(int account, Callback<AnonymousNumbersResponse> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                String token = SuperNovaConfig.getDeviceToken(myId);
                String resp = httpRequest("GET", "/api/v1/anonymous-numbers?telegram_id=" + myId, null, token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                AnonymousNumbersResponse out = new AnonymousNumbersResponse();
                if (json != null) {
                    long price = optLong(json, "price");
                    if (price > 0) out.price = price;
                    out.superstarsBalance = optLong(json, "superstarsBalance");
                    out.activeNumber = optStr(json, "activeNumber");
                    if (json.has("numbers") && json.get("numbers").isJsonArray()) {
                        for (JsonElement el : json.getAsJsonArray("numbers")) {
                            if (el.isJsonObject()) {
                                SuperNovaConfig.AnonymousNumberData nd = parseAnonymousNumber(el.getAsJsonObject());
                                if (nd != null && !TextUtils.isEmpty(nd.digits)) {
                                    nd.isActive = nd.digits.equals(out.activeNumber);
                                    out.numbers.add(nd);
                                }
                            }
                        }
                    }
                }
                final SuperNovaConfig.AnonymousNumberData activeObj;
                SuperNovaConfig.AnonymousNumberData found = null;
                for (SuperNovaConfig.AnonymousNumberData nd : out.numbers) {
                    if (nd.isActive) {
                        found = nd;
                        break;
                    }
                }
                activeObj = found;
                AndroidUtilities.runOnUIThread(() -> {
                    SuperNovaConfig.setSuperStarsBalance(myId, out.superstarsBalance);
                    SuperNovaConfig.setUserAnonymousNumber(myId, activeObj);
                    cb.onSuccess(out);
                });
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void getAnonymousNumberInfo(String digits, Callback<SuperNovaConfig.AnonymousNumberData> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                String clean = digits == null ? "" : digits.replaceAll("[^0-9]", "");
                String resp = httpRequest("GET", "/api/v1/anonymous-numbers/info?number=" + clean, null, "");
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                SuperNovaConfig.AnonymousNumberData nd = (json != null && json.has("number") && json.get("number").isJsonObject())
                        ? parseAnonymousNumber(json.getAsJsonObject("number")) : null;
                AndroidUtilities.runOnUIThread(() -> {
                    if (nd != null && !TextUtils.isEmpty(nd.digits)) {
                        cb.onSuccess(nd);
                    } else {
                        cb.onError("not_found");
                    }
                });
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void buyAnonymousNumber(int account, String prefix, Callback<BuyAnonymousNumberResult> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                String token = SuperNovaConfig.getDeviceToken(myId);
                JsonObject req = new JsonObject();
                req.addProperty("telegramId", String.valueOf(myId));
                req.addProperty("prefix", prefix);
                String resp = httpRequest("POST", "/api/v1/anonymous-numbers/buy", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                BuyAnonymousNumberResult out = new BuyAnonymousNumberResult();
                out.superstarsBalance = optLong(json, "superstarsBalance");
                out.superstarsSpent = optLong(json, "superstarsSpent");
                if (json != null && json.has("number") && json.get("number").isJsonObject()) {
                    out.number = parseAnonymousNumber(json.getAsJsonObject("number"));
                }
                AndroidUtilities.runOnUIThread(() -> {
                    SuperNovaConfig.setSuperStarsBalance(myId, out.superstarsBalance);
                    if (out.superstarsSpent > 0) {
                        SuperNovaConfig.setUserSpentStars(myId, out.superstarsSpent);
                    }
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.starBalanceUpdated);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
                    cb.onSuccess(out);
                });
            } catch (Exception e) {
                AndroidUtilities.runOnUIThread(() -> cb.onError(e.getMessage()));
            }
        });
    }

    public static void selectAnonymousNumber(int account, String digits, Callback<SuperNovaConfig.AnonymousNumberData> cb) {
        Utilities.externalNetworkQueue.postRunnable(() -> {
            try {
                long myId = UserConfig.getInstance(account).getClientUserId();
                String token = SuperNovaConfig.getDeviceToken(myId);
                JsonObject req = new JsonObject();
                req.addProperty("telegramId", String.valueOf(myId));
                req.addProperty("digits", digits == null ? "" : digits);
                String resp = httpRequest("POST", "/api/v1/anonymous-numbers/select", req.toString(), token);
                JsonObject json = GSON.fromJson(resp, JsonObject.class);
                SuperNovaConfig.AnonymousNumberData meta = (json != null && json.has("meta") && json.get("meta").isJsonObject())
                        ? parseAnonymousNumber(json.getAsJsonObject("meta")) : null;
                if (meta != null) {
                    meta.ownerId = String.valueOf(myId);
                    meta.isActive = true;
                }
                AndroidUtilities.runOnUIThread(() -> {
                    SuperNovaConfig.setUserAnonymousNumber(myId, meta);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.mainUserInfoChanged);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
                    cb.onSuccess(meta);
                });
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
