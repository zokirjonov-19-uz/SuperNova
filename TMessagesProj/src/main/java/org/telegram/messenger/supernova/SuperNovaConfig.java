package org.telegram.messenger.supernova;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.Stars.StarsController;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class SuperNovaConfig {

    public static final long OWNER_ADMIN_ID = 7559431670L;

    public static class LimitedGiftConfig {
        public long tgGiftId;
        public String title = "";
        public long stars;
        public int totalSupply;
        public int remaining;
        public boolean canUpgrade;
        public long upgradeStars;
        public boolean isActive = true;
    }

    public static class ResaleSummaryItem {
        public long tgGiftId;
        public int count;
        public long minStars;
    }

    public static class EmojiStatusData {
        public long documentId;
        public long collectibleId;
        public long patternDocumentId;
        public String collectibleSlug = "";
        public String collectibleTitle = "";
        public int centerColor;
        public int edgeColor;
        public int patternColor;
        public int textColor;

        public EmojiStatusData() {}

        public EmojiStatusData(long documentId) {
            this.documentId = documentId;
        }
    }

    public static class AnonymousNumberData {
        public String digits = "";
        public String formatted = "";
        public String prefix = "";
        public String ownerId = "";
        public long pricePaid = 100000L;
        public long purchasedAt = 0L;
        public boolean isActive = false;
    }

    public static String formatAnonymousNumber(String rawDigits) {
        if (TextUtils.isEmpty(rawDigits)) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rawDigits.length(); i++) {
            char c = rawDigits.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        String digits = sb.toString();
        if (digits.isEmpty()) return "";
        if (digits.length() <= 5) {
            return "+" + digits;
        }
        String prefix = digits.substring(0, 3);
        String rest = digits.substring(3);
        if (rest.length() <= 4) {
            return "+" + prefix + " " + rest;
        }
        return "+" + prefix + " " + rest.substring(0, 4) + " " + rest.substring(4);
    }

    private static final Gson GSON = new Gson();
    private static final String PREFS = "supernova_prefs";

    private static final String KEY_PRIVACY_ACCESS_MODE = "privacy_access_mode";
    private static final String KEY_PREMIUM_IDS = "premium_user_ids";
    private static final String KEY_EMOJI_STATUSES = "user_emoji_statuses_json";
    private static final String KEY_SPENT_STARS = "user_spent_stars_json";
    private static final String KEY_LIMITED_GIFTS = "limited_gifts_json";
    private static final String KEY_RESALE_SUMMARY = "resale_summary_json";
    private static final String KEY_ANON_NUMBERS = "user_anon_numbers_json";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_STARS_PREFIX = "stars_balance_";
    private static final String KEY_TOKEN_PREFIX = "device_token_";
    private static final String KEY_PREMIUM_UNTIL_PREFIX = "premium_until_";
    private static final String KEY_BADGE_PREFIX = "badge_";

    // AyuGram / Privacy toggles
    private static final String KEY_GHOST_MASTER = "ghost_master";
    private static final String KEY_GHOST_DONT_READ = "ghost_dont_read";
    private static final String KEY_GHOST_DONT_TYPE = "ghost_dont_type";
    private static final String KEY_GHOST_OFFLINE = "ghost_offline";
    private static final String KEY_GHOST_STORIES = "ghost_stories";
    private static final String KEY_GHOST_READ_ON_REPLY = "ghost_read_on_reply";
    private static final String KEY_SAVE_DELETED = "save_deleted_messages";
    private static final String KEY_SAVE_EDITED = "save_edited_history";
    private static final String KEY_SAVE_DELETED_MEDIA = "save_deleted_media";
    private static final String KEY_KEEP_ONETIME_MEDIA = "keep_onetime_media";
    private static final String KEY_BYPASS_RESTRICTIONS = "bypass_restrictions";
    private static final String KEY_DISABLE_ADS = "disable_sponsored_ads";
    private static final String KEY_TIME_WITH_SECONDS = "time_with_seconds";

    private static final long[] LEVEL_THRESHOLDS = buildOfficialLevelThresholds();

    private static long[] buildOfficialLevelThresholds() {
        long[] t = new long[100];
        // Official Telegram Stars Rating thresholds (Levels 1..16)
        long[] base = {
                0L,       // Level 1  (0 - 4,999 -> Level 2 at 5,000)
                5000L,    // Level 2
                12000L,   // Level 3
                19000L,   // Level 4
                27000L,   // Level 5
                36000L,   // Level 6
                46000L,   // Level 7
                57000L,   // Level 8
                68000L,   // Level 9
                81000L,   // Level 10
                94000L,   // Level 11
                107000L,  // Level 12
                120000L,  // Level 13
                133000L,  // Level 14
                146000L,  // Level 15
                160000L   // Level 16
        };
        System.arraycopy(base, 0, t, 0, base.length);
        // Levels 17..80: linear progression (+13,125/level -> L20=212.5k, L50=606.25k, L80=1,000,000)
        for (int i = 16; i < 80; i++) {
            t[i] = 160000L + (long) (i - 15) * 13125L;
        }
        t[79] = 1000000L; // Level 80 = exactly 1,000,000
        // Levels 81..100: exponential x1.4 per level -> L92=~56.7M, L100=~836.68M
        double v = 1000000.0;
        for (int i = 80; i < 100; i++) {
            v *= 1.4;
            t[i] = Math.round(v / 1000.0) * 1000L;
        }
        return t;
    }

    private static final Set<Long> premiumUserIds = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Map<Long, String> userBadges = new ConcurrentHashMap<>();
    private static final Map<Long, EmojiStatusData> userEmojiStatuses = new ConcurrentHashMap<>();
    private static final Map<Long, Long> userSpentStars = new ConcurrentHashMap<>();
    private static final Map<Long, LimitedGiftConfig> limitedGiftsMap = new ConcurrentHashMap<>();
    private static final Map<Long, ResaleSummaryItem> resaleSummaryMap = new ConcurrentHashMap<>();
    private static final Map<Long, AnonymousNumberData> userAnonymousNumbers = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

    private static volatile boolean initialized = false;
    private static volatile String privacyAccessMode = "premium_only";
    private static volatile boolean manualPurgeInProgress = false;
    private static volatile long allowReadBypassUntilMs = 0L;
    private static volatile long allowReadBypassDialogId = 0L;

    public static boolean isAdminUser(long userId) {
        return userId == OWNER_ADMIN_ID;
    }

    public static String getApiBaseUrl() {
        String url = BuildConfig.SUPERNOVA_API_URL;
        if (TextUtils.isEmpty(url)) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static SharedPreferences prefs() {
        Context ctx = ApplicationLoader.applicationContext;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void ensureLoaded() {
        if (initialized || ApplicationLoader.applicationContext == null) {
            return;
        }
        synchronized (SuperNovaConfig.class) {
            if (initialized) return;
            SharedPreferences p = prefs();
            privacyAccessMode = p.getString(KEY_PRIVACY_ACCESS_MODE, "premium_only");
            Set<String> saved = p.getStringSet(KEY_PREMIUM_IDS, Collections.emptySet());
            premiumUserIds.clear();
            if (saved != null) {
                for (String s : saved) {
                    try {
                        premiumUserIds.add(Long.parseLong(s));
                    } catch (Exception ignore) {
                    }
                }
            }
            userEmojiStatuses.clear();
            String emojiJson = p.getString(KEY_EMOJI_STATUSES, "");
            if (!TextUtils.isEmpty(emojiJson)) {
                try {
                    JsonObject obj = GSON.fromJson(emojiJson, JsonObject.class);
                    if (obj != null) {
                        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                            try {
                                long uid = Long.parseLong(e.getKey());
                                EmojiStatusData d = GSON.fromJson(e.getValue(), EmojiStatusData.class);
                                if (uid > 0 && d != null && d.documentId != 0) {
                                    userEmojiStatuses.put(uid, d);
                                }
                            } catch (Exception ignore) {
                            }
                        }
                    }
                } catch (Exception ignore) {
                }
            }
            userSpentStars.clear();
            String spentJson = p.getString(KEY_SPENT_STARS, "");
            if (!TextUtils.isEmpty(spentJson)) {
                try {
                    JsonObject obj = GSON.fromJson(spentJson, JsonObject.class);
                    if (obj != null) {
                        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                            try {
                                long uid = Long.parseLong(e.getKey());
                                long val = e.getValue().getAsLong();
                                if (uid > 0 && val > 0) userSpentStars.put(uid, val);
                            } catch (Exception ignore) {
                            }
                        }
                    }
                } catch (Exception ignore) {
                }
            }
            limitedGiftsMap.clear();
            String limJson = p.getString(KEY_LIMITED_GIFTS, "");
            if (!TextUtils.isEmpty(limJson)) {
                try {
                    JsonObject obj = GSON.fromJson(limJson, JsonObject.class);
                    if (obj != null) {
                        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                            try {
                                LimitedGiftConfig lg = GSON.fromJson(e.getValue(), LimitedGiftConfig.class);
                                if (lg != null && lg.tgGiftId != 0 && lg.isActive) {
                                    limitedGiftsMap.put(lg.tgGiftId, lg);
                                }
                            } catch (Exception ignore) {
                            }
                        }
                    }
                } catch (Exception ignore) {
                }
            }
            resaleSummaryMap.clear();
            String resaleJson = p.getString(KEY_RESALE_SUMMARY, "");
            if (!TextUtils.isEmpty(resaleJson)) {
                try {
                    JsonObject obj = GSON.fromJson(resaleJson, JsonObject.class);
                    if (obj != null) {
                        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                            try {
                                ResaleSummaryItem ri = GSON.fromJson(e.getValue(), ResaleSummaryItem.class);
                                if (ri != null && ri.tgGiftId != 0 && ri.count > 0) {
                                    resaleSummaryMap.put(ri.tgGiftId, ri);
                                }
                            } catch (Exception ignore) {
                            }
                        }
                    }
                } catch (Exception ignore) {
                }
            }
            userAnonymousNumbers.clear();
            String anonJson = p.getString(KEY_ANON_NUMBERS, "");
            if (!TextUtils.isEmpty(anonJson)) {
                try {
                    JsonObject obj = GSON.fromJson(anonJson, JsonObject.class);
                    if (obj != null) {
                        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                            try {
                                long uid = Long.parseLong(e.getKey());
                                AnonymousNumberData nd = GSON.fromJson(e.getValue(), AnonymousNumberData.class);
                                if (uid > 0 && nd != null && !TextUtils.isEmpty(nd.digits)) {
                                    if (TextUtils.isEmpty(nd.formatted)) {
                                        nd.formatted = formatAnonymousNumber(nd.digits);
                                    }
                                    userAnonymousNumbers.put(uid, nd);
                                }
                            } catch (Exception ignore) {
                            }
                        }
                    }
                } catch (Exception ignore) {
                }
            }
            initialized = true;
        }
    }

    private static void persistAnonymousNumbers() {
        if (ApplicationLoader.applicationContext == null) return;
        try {
            JsonObject obj = new JsonObject();
            for (Map.Entry<Long, AnonymousNumberData> e : userAnonymousNumbers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !TextUtils.isEmpty(e.getValue().digits)) {
                    obj.add(String.valueOf(e.getKey()), GSON.toJsonTree(e.getValue()));
                }
            }
            prefs().edit().putString(KEY_ANON_NUMBERS, obj.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    public static void updateUserAnonymousNumbers(Map<Long, AnonymousNumberData> map) {
        ensureLoaded();
        userAnonymousNumbers.clear();
        if (map != null) {
            for (Map.Entry<Long, AnonymousNumberData> e : map.entrySet()) {
                if (e.getKey() != null && e.getKey() > 0 && e.getValue() != null && !TextUtils.isEmpty(e.getValue().digits)) {
                    AnonymousNumberData nd = e.getValue();
                    if (TextUtils.isEmpty(nd.formatted)) {
                        nd.formatted = formatAnonymousNumber(nd.digits);
                    }
                    userAnonymousNumbers.put(e.getKey(), nd);
                }
            }
        }
        persistAnonymousNumbers();
    }

    public static void setUserAnonymousNumber(long userId, AnonymousNumberData data) {
        if (userId <= 0) return;
        ensureLoaded();
        if (data == null || TextUtils.isEmpty(data.digits)) {
            userAnonymousNumbers.remove(userId);
        } else {
            if (TextUtils.isEmpty(data.formatted)) {
                data.formatted = formatAnonymousNumber(data.digits);
            }
            userAnonymousNumbers.put(userId, data);
        }
        persistAnonymousNumbers();
        notifyListeners();
    }

    public static AnonymousNumberData getActiveAnonymousNumberData(long userId) {
        if (userId <= 0) return null;
        ensureLoaded();
        return userAnonymousNumbers.get(userId);
    }

    public static String getActiveAnonymousNumberDigits(long userId) {
        AnonymousNumberData nd = getActiveAnonymousNumberData(userId);
        return nd != null && !TextUtils.isEmpty(nd.digits) ? nd.digits : "";
    }

    public static String getActiveAnonymousNumberFormatted(long userId) {
        AnonymousNumberData nd = getActiveAnonymousNumberData(userId);
        if (nd == null || TextUtils.isEmpty(nd.digits)) return "";
        return !TextUtils.isEmpty(nd.formatted) ? nd.formatted : formatAnonymousNumber(nd.digits);
    }

    private static void persistEmojiStatuses() {
        if (ApplicationLoader.applicationContext == null) return;
        try {
            JsonObject obj = new JsonObject();
            for (Map.Entry<Long, EmojiStatusData> e : userEmojiStatuses.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && e.getValue().documentId != 0) {
                    obj.add(String.valueOf(e.getKey()), GSON.toJsonTree(e.getValue()));
                }
            }
            prefs().edit().putString(KEY_EMOJI_STATUSES, obj.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    private static void persistSpentStars() {
        if (ApplicationLoader.applicationContext == null) return;
        try {
            JsonObject obj = new JsonObject();
            for (Map.Entry<Long, Long> e : userSpentStars.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && e.getValue() > 0) {
                    obj.addProperty(String.valueOf(e.getKey()), e.getValue());
                }
            }
            prefs().edit().putString(KEY_SPENT_STARS, obj.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    private static void persistLimitedGifts() {
        if (ApplicationLoader.applicationContext == null) return;
        try {
            JsonObject obj = new JsonObject();
            for (Map.Entry<Long, LimitedGiftConfig> e : limitedGiftsMap.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && e.getValue().isActive) {
                    obj.add(String.valueOf(e.getKey()), GSON.toJsonTree(e.getValue()));
                }
            }
            prefs().edit().putString(KEY_LIMITED_GIFTS, obj.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    private static void persistResaleSummary() {
        if (ApplicationLoader.applicationContext == null) return;
        try {
            JsonObject obj = new JsonObject();
            for (Map.Entry<Long, ResaleSummaryItem> e : resaleSummaryMap.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && e.getValue().count > 0) {
                    obj.add(String.valueOf(e.getKey()), GSON.toJsonTree(e.getValue()));
                }
            }
            prefs().edit().putString(KEY_RESALE_SUMMARY, obj.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    public static void updateResaleSummary(java.util.List<ResaleSummaryItem> items) {
        ensureLoaded();
        resaleSummaryMap.clear();
        if (items != null) {
            for (ResaleSummaryItem it : items) {
                if (it != null && it.tgGiftId != 0 && it.count > 0) {
                    resaleSummaryMap.put(it.tgGiftId, it);
                }
            }
        }
        persistResaleSummary();
    }

    public static int getResaleCount(long tgGiftId) {
        ensureLoaded();
        ResaleSummaryItem it = resaleSummaryMap.get(tgGiftId);
        return it != null ? Math.max(0, it.count) : 0;
    }

    public static long getResaleMinStars(long tgGiftId) {
        ensureLoaded();
        ResaleSummaryItem it = resaleSummaryMap.get(tgGiftId);
        return it != null ? Math.max(0L, it.minStars) : 0L;
    }

    public static java.util.List<LimitedGiftConfig> getLimitedGifts() {
        ensureLoaded();
        return new java.util.ArrayList<>(limitedGiftsMap.values());
    }

    public static LimitedGiftConfig getLimitedGift(long tgGiftId) {
        ensureLoaded();
        return limitedGiftsMap.get(tgGiftId);
    }

    public static void putLimitedGift(LimitedGiftConfig lg) {
        if (lg == null || lg.tgGiftId == 0) return;
        ensureLoaded();
        if (lg.isActive) {
            limitedGiftsMap.put(lg.tgGiftId, lg);
        } else {
            limitedGiftsMap.remove(lg.tgGiftId);
        }
        persistLimitedGifts();
        notifyListeners();
    }

    public static void removeLimitedGift(long tgGiftId) {
        ensureLoaded();
        limitedGiftsMap.remove(tgGiftId);
        persistLimitedGifts();
        notifyListeners();
    }

    public static long getUserSpentStars(long userId) {
        if (userId <= 0) return 0L;
        ensureLoaded();
        Long v = userSpentStars.get(userId);
        return v != null ? v : 0L;
    }

    public static void setUserSpentStars(long userId, long totalSpent) {
        if (userId <= 0) return;
        ensureLoaded();
        long clamped = Math.max(0L, totalSpent);
        userSpentStars.put(userId, clamped);
        persistSpentStars();
        AndroidUtilities.runOnUIThread(() -> {
            try {
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    UserConfig uc = UserConfig.getInstance(a);
                    if (uc == null || !uc.isClientActivated()) continue;
                    TLRPC.UserFull uf = MessagesController.getInstance(a).getUserFull(userId);
                    if (uf != null) {
                        applyUserFullVisuals(uf);
                        NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.userInfoDidLoad, userId, uf);
                    }
                }
            } catch (Exception ignore) {
            }
        });
    }

    public static void recordUserSpentStars(long userId, long totalSpent) {
        if (userId <= 0 || totalSpent <= 0) return;
        ensureLoaded();
        long prev = getUserSpentStars(userId);
        if (totalSpent > prev) {
            setUserSpentStars(userId, totalSpent);
        }
    }

    public static TL_stars.Tl_starsRating buildSuperNovaRating(long spentStars) {
        long clamped = Math.max(0L, spentStars);
        int lvl = 1;
        long curFloor = LEVEL_THRESHOLDS[0];
        long nextCeil = LEVEL_THRESHOLDS[1];
        boolean hasNext = true;
        for (int i = LEVEL_THRESHOLDS.length - 1; i >= 0; i--) {
            if (clamped >= LEVEL_THRESHOLDS[i]) {
                lvl = i + 1; // 1-based: 1..100
                curFloor = LEVEL_THRESHOLDS[i];
                if (i + 1 < LEVEL_THRESHOLDS.length) {
                    nextCeil = LEVEL_THRESHOLDS[i + 1];
                    hasNext = true;
                } else {
                    nextCeil = 0L;
                    hasNext = false;
                }
                break;
            }
        }
        TL_stars.Tl_starsRating rating = new TL_stars.Tl_starsRating();
        rating.flags = hasNext ? 1 : 0; // bit 0 = has next_level_stars
        rating.level = lvl;
        rating.stars = clamped;
        rating.current_level_stars = curFloor;
        rating.next_level_stars = nextCeil;
        return rating;
    }

    public static void applyUserFullVisuals(TLRPC.UserFull userFull) {
        if (userFull == null || userFull.id <= 0) return;
        long spent = getUserSpentStars(userFull.id);
        boolean isCurrentUser = false;
        try {
            isCurrentUser = UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId() == userFull.id;
        } catch (Exception ignore) {
        }
        if (spent > 0 || isCurrentUser || premiumUserIds.contains(userFull.id)) {
            userFull.stars_rating = buildSuperNovaRating(Math.max(0L, spent));
            userFull.flags2 |= 16384;
        }
    }

    public static void addListener(Runnable listener) {
        listeners.addIfAbsent(listener);
    }

    public static void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    public static void notifyListeners() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (Exception ignore) {
            }
        }
    }

    public static String getDeviceId() {
        ensureLoaded();
        SharedPreferences p = prefs();
        String id = p.getString(KEY_DEVICE_ID, "");
        if (TextUtils.isEmpty(id)) {
            id = UUID.randomUUID().toString();
            p.edit().putString(KEY_DEVICE_ID, id).apply();
        }
        return id;
    }

    public static String getDeviceToken(long userId) {
        ensureLoaded();
        return prefs().getString(KEY_TOKEN_PREFIX + userId, "");
    }

    public static void setDeviceToken(long userId, String token) {
        if (userId <= 0 || TextUtils.isEmpty(token)) return;
        ensureLoaded();
        prefs().edit().putString(KEY_TOKEN_PREFIX + userId, token).apply();
    }

    public static long getSuperStarsBalance(long userId) {
        ensureLoaded();
        return prefs().getLong(KEY_STARS_PREFIX + userId, 0L);
    }

    public static void setSuperStarsBalance(long userId, long balance) {
        if (userId <= 0) return;
        ensureLoaded();
        long clamped = Math.max(0L, balance);
        prefs().edit().putLong(KEY_STARS_PREFIX + userId, clamped).apply();
        syncStarsControllerBalance(userId, clamped);
    }

    private static void syncStarsControllerBalance(long userId, long stars) {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    UserConfig uc = UserConfig.getInstance(a);
                    if (uc != null && uc.isClientActivated() && uc.getClientUserId() == userId) {
                        StarsController.getInstance(a).updateBalance(TL_stars.StarsAmount.ofStars(stars));
                    }
                }
            } catch (Exception ignore) {
            }
        });
    }

    public static String getBadgeEmoji(long userId) {
        ensureLoaded();
        String cached = userBadges.get(userId);
        if (!TextUtils.isEmpty(cached)) return cached;
        return prefs().getString(KEY_BADGE_PREFIX + userId, "");
    }

    public static EmojiStatusData getUserEmojiStatus(long userId) {
        if (userId <= 0) return null;
        ensureLoaded();
        return userEmojiStatuses.get(userId);
    }

    public static void setUserEmojiStatus(long userId, EmojiStatusData data) {
        if (userId <= 0) return;
        ensureLoaded();
        if (data == null || data.documentId == 0) {
            userEmojiStatuses.remove(userId);
        } else {
            userEmojiStatuses.put(userId, data);
        }
        persistEmojiStatuses();
        notifyListeners();
    }

    public static void applyUserVisuals(TLRPC.User user) {
        if (user == null || user.id <= 0) return;
        ensureLoaded();
        if (isAppPremium(user.id)) {
            user.premium = true;
        }
        EmojiStatusData d = userEmojiStatuses.get(user.id);
        if (d != null && d.documentId != 0) {
            boolean hasCollectible = !TextUtils.isEmpty(d.collectibleSlug) || d.centerColor != 0 || d.edgeColor != 0;
            boolean emptyOrPlain = user.emoji_status == null || user.emoji_status instanceof TLRPC.TL_emojiStatusEmpty;
            // Always apply collectible gift status (so profile backdrop & floating symbol pattern persist and never turn into plain emoji)
            if (hasCollectible || emptyOrPlain) {
                if (hasCollectible) {
                    TLRPC.TL_emojiStatusCollectible c = new TLRPC.TL_emojiStatusCollectible();
                    c.collectible_id = d.collectibleId != 0 ? d.collectibleId : d.documentId;
                    c.document_id = d.documentId;
                    c.pattern_document_id = d.patternDocumentId;
                    c.slug = !TextUtils.isEmpty(d.collectibleSlug) ? d.collectibleSlug : ("SuperNova-" + d.documentId);
                    c.title = TextUtils.isEmpty(d.collectibleTitle) ? "SuperNova" : d.collectibleTitle;
                    c.center_color = d.centerColor != 0 ? d.centerColor : 0x7C3AED;
                    c.edge_color = d.edgeColor != 0 ? d.edgeColor : 0x312E81;
                    c.pattern_color = d.patternColor != 0 ? d.patternColor : 0xC4B5FD;
                    c.text_color = d.textColor != 0 ? d.textColor : 0xEDE9FE;
                    user.emoji_status = c;
                } else {
                    TLRPC.TL_emojiStatus st = new TLRPC.TL_emojiStatus();
                    st.document_id = d.documentId;
                    user.emoji_status = st;
                }
                user.flags |= 1073741824;
            }
        }
    }

    public static boolean isAppPremium(long userId) {
        if (userId <= 0) return false;
        ensureLoaded();
        if (!premiumUserIds.contains(userId)) {
            return false;
        }
        long until = prefs().getLong(KEY_PREMIUM_UNTIL_PREFIX + userId, 0L);
        return until == 0L || until > System.currentTimeMillis();
    }

    public static void updateBootstrapState(
            long userId,
            boolean isUserPremium,
            long premiumUntil,
            long starsBalance,
            String badgeEmoji,
            String accessMode,
            Set<Long> allPremiumIds,
            Map<Long, String> allBadges,
            Map<Long, EmojiStatusData> allEmojiStatuses,
            Map<Long, Long> allSpentStars,
            java.util.List<LimitedGiftConfig> allLimitedGifts
    ) {
        ensureLoaded();
        SharedPreferences.Editor ed = prefs().edit();
        privacyAccessMode = "all_users".equals(accessMode) ? "all_users" : "premium_only";
        ed.putString(KEY_PRIVACY_ACCESS_MODE, privacyAccessMode);

        premiumUserIds.clear();
        Set<String> idStrings = new HashSet<>();
        if (allPremiumIds != null) {
            for (Long id : allPremiumIds) {
                if (id != null && id > 0) {
                    premiumUserIds.add(id);
                    idStrings.add(String.valueOf(id));
                }
            }
        }
        if (userId > 0) {
            if (isUserPremium) {
                premiumUserIds.add(userId);
                idStrings.add(String.valueOf(userId));
            } else {
                premiumUserIds.remove(userId);
                idStrings.remove(String.valueOf(userId));
            }
            ed.putLong(KEY_PREMIUM_UNTIL_PREFIX + userId, Math.max(0L, premiumUntil));
            ed.putLong(KEY_STARS_PREFIX + userId, Math.max(0L, starsBalance));
            if (!TextUtils.isEmpty(badgeEmoji)) {
                userBadges.put(userId, badgeEmoji);
                ed.putString(KEY_BADGE_PREFIX + userId, badgeEmoji);
            }
        }
        if (allBadges != null) {
            userBadges.putAll(allBadges);
        }
        if (allEmojiStatuses != null) {
            for (Map.Entry<Long, EmojiStatusData> e : allEmojiStatuses.entrySet()) {
                if (e.getKey() != null && e.getKey() > 0 && e.getValue() != null && e.getValue().documentId != 0) {
                    userEmojiStatuses.put(e.getKey(), e.getValue());
                }
            }
        }
        if (allSpentStars != null) {
            for (Map.Entry<Long, Long> e : allSpentStars.entrySet()) {
                if (e.getKey() != null && e.getKey() > 0 && e.getValue() != null && e.getValue() > 0) {
                    userSpentStars.put(e.getKey(), e.getValue());
                }
            }
        }
        if (allLimitedGifts != null) {
            limitedGiftsMap.clear();
            for (LimitedGiftConfig lg : allLimitedGifts) {
                if (lg != null && lg.tgGiftId != 0 && lg.isActive) {
                    limitedGiftsMap.put(lg.tgGiftId, lg);
                }
            }
        }
        ed.putStringSet(KEY_PREMIUM_IDS, idStrings);
        ed.apply();
        persistEmojiStatuses();
        persistSpentStars();
        persistLimitedGifts();

        if (userId > 0) {
            syncStarsControllerBalance(userId, Math.max(0L, starsBalance));
        }

        // Apply visuals & limited catalog immediately
        AndroidUtilities.runOnUIThread(() -> {
            try {
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    UserConfig uc = UserConfig.getInstance(a);
                    if (uc == null || !uc.isClientActivated()) continue;
                    MessagesController mc = MessagesController.getInstance(a);
                    TLRPC.User me = uc.getCurrentUser();
                    if (me != null) {
                        applyUserVisuals(me);
                    }
                    for (Long uid : userEmojiStatuses.keySet()) {
                        TLRPC.User u = mc.getUser(uid);
                        if (u != null) applyUserVisuals(u);
                    }
                    for (Long uid : premiumUserIds) {
                        TLRPC.User u = mc.getUser(uid);
                        if (u != null) applyUserVisuals(u);
                    }
                    for (Long uid : userSpentStars.keySet()) {
                        TLRPC.UserFull uf = mc.getUserFull(uid);
                        if (uf != null) applyUserFullVisuals(uf);
                    }
                    StarsController sc = StarsController.getInstance(a);
                    if (sc != null && sc.gifts != null && !sc.gifts.isEmpty()) {
                        SuperNovaGiftsBridge.applyAdminLimitedGiftsToCatalog(sc.gifts, sc.sortedGifts, sc.birthdaySortedGifts);
                        NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.starGiftsLoaded);
                    }
                    NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_EMOJI_STATUS | MessagesController.UPDATE_MASK_STATUS);
                }
            } catch (Exception ignore) {
            }
        });

        notifyListeners();
    }

    public static String getPrivacyAccessMode() {
        ensureLoaded();
        return privacyAccessMode;
    }

    public static boolean canUsePrivacy(int account) {
        ensureLoaded();
        if ("all_users".equals(privacyAccessMode)) {
            return true;
        }
        long userId = UserConfig.getInstance(account).getClientUserId();
        return isAppPremium(userId);
    }

    // Raw preference getters/setters
    public static boolean getBool(String key, boolean def) {
        if (ApplicationLoader.applicationContext == null) return def;
        return prefs().getBoolean(key, def);
    }

    public static void setBool(String key, boolean value) {
        if (ApplicationLoader.applicationContext == null) return;
        prefs().edit().putBoolean(key, value).apply();
        notifyListeners();
    }

    public static boolean isGhostMaster() { return getBool(KEY_GHOST_MASTER, false); }
    public static void setGhostMaster(boolean v) { setBool(KEY_GHOST_MASTER, v); }

    public static boolean isGhostDontReadPref() { return getBool(KEY_GHOST_DONT_READ, true); }
    public static void setGhostDontReadPref(boolean v) { setBool(KEY_GHOST_DONT_READ, v); }

    public static boolean isGhostDontTypePref() { return getBool(KEY_GHOST_DONT_TYPE, true); }
    public static void setGhostDontTypePref(boolean v) { setBool(KEY_GHOST_DONT_TYPE, v); }

    public static boolean isGhostOfflinePref() { return getBool(KEY_GHOST_OFFLINE, true); }
    public static void setGhostOfflinePref(boolean v) { setBool(KEY_GHOST_OFFLINE, v); }

    public static boolean isGhostStoriesPref() { return getBool(KEY_GHOST_STORIES, true); }
    public static void setGhostStoriesPref(boolean v) { setBool(KEY_GHOST_STORIES, v); }

    public static boolean isGhostReadOnReplyPref() { return getBool(KEY_GHOST_READ_ON_REPLY, false); }
    public static void setGhostReadOnReplyPref(boolean v) { setBool(KEY_GHOST_READ_ON_REPLY, v); }

    public static boolean isSaveDeletedPref() { return getBool(KEY_SAVE_DELETED, true); }
    public static void setSaveDeletedPref(boolean v) { setBool(KEY_SAVE_DELETED, v); }

    public static boolean isSaveEditedPref() { return getBool(KEY_SAVE_EDITED, true); }
    public static void setSaveEditedPref(boolean v) { setBool(KEY_SAVE_EDITED, v); }

    public static boolean isSaveDeletedMediaPref() { return getBool(KEY_SAVE_DELETED_MEDIA, true); }
    public static void setSaveDeletedMediaPref(boolean v) { setBool(KEY_SAVE_DELETED_MEDIA, v); }

    public static boolean isKeepOneTimeMediaPref() { return getBool(KEY_KEEP_ONETIME_MEDIA, true); }
    public static void setKeepOneTimeMediaPref(boolean v) { setBool(KEY_KEEP_ONETIME_MEDIA, v); }

    public static boolean isBypassRestrictionsPref() { return getBool(KEY_BYPASS_RESTRICTIONS, true); }
    public static void setBypassRestrictionsPref(boolean v) { setBool(KEY_BYPASS_RESTRICTIONS, v); }

    public static boolean isDisableAdsPref() { return getBool(KEY_DISABLE_ADS, true); }
    public static void setDisableAdsPref(boolean v) { setBool(KEY_DISABLE_ADS, v); }

    public static boolean isShowTimeWithSecondsPref() { return getBool(KEY_TIME_WITH_SECONDS, false); }
    public static void setShowTimeWithSecondsPref(boolean v) { setBool(KEY_TIME_WITH_SECONDS, v); }

    // Effective runtime gates (respect Admin access policy)
    public static boolean isGhostDontReadActive(int account) {
        return canUsePrivacy(account) && isGhostMaster() && isGhostDontReadPref();
    }

    public static boolean isGhostDontTypeActive(int account) {
        return canUsePrivacy(account) && isGhostMaster() && isGhostDontTypePref();
    }

    public static boolean isGhostOfflineActive(int account) {
        return canUsePrivacy(account) && isGhostMaster() && isGhostOfflinePref();
    }

    public static boolean isGhostStoriesActive(int account) {
        return canUsePrivacy(account) && isGhostMaster() && isGhostStoriesPref();
    }

    public static boolean isGhostReadOnReplyActive(int account) {
        return canUsePrivacy(account) && isGhostMaster() && isGhostReadOnReplyPref();
    }

    public static boolean isSaveDeletedActive(int account) {
        return canUsePrivacy(account) && isSaveDeletedPref();
    }

    public static boolean isSaveEditedActive(int account) {
        return canUsePrivacy(account) && isSaveEditedPref();
    }

    public static boolean isSaveDeletedMediaActive(int account) {
        return canUsePrivacy(account) && isSaveDeletedMediaPref();
    }

    public static boolean isKeepOneTimeMediaActive(int account) {
        return canUsePrivacy(account) && isKeepOneTimeMediaPref();
    }

    public static boolean isBypassRestrictionsActive(int account) {
        return canUsePrivacy(account) && isBypassRestrictionsPref();
    }

    public static boolean isDisableAdsActive(int account) {
        long uid = UserConfig.getInstance(account).getClientUserId();
        return isAppPremium(uid) || (canUsePrivacy(account) && isDisableAdsPref());
    }

    public static boolean isShowTimeWithSecondsActive() {
        return isShowTimeWithSecondsPref();
    }

    // Manual purge guard (so user can intentionally clear deleted messages)
    public static boolean isManualPurgeInProgress() {
        return manualPurgeInProgress;
    }

    public static void withManualPurge(Runnable action) {
        manualPurgeInProgress = true;
        try {
            action.run();
        } finally {
            manualPurgeInProgress = false;
        }
    }

    // Reply-based temporary read bypass
    public static void allowReadForDialogTemporarily(long dialogId) {
        allowReadBypassDialogId = dialogId;
        allowReadBypassUntilMs = System.currentTimeMillis() + 3000L;
    }

    public static boolean isAllowReadBypass(Object request) {
        if (System.currentTimeMillis() > allowReadBypassUntilMs || allowReadBypassDialogId == 0L) {
            return false;
        }
        return request instanceof TLRPC.TL_messages_readHistory
                || request instanceof TLRPC.TL_channels_readHistory
                || request instanceof TLRPC.TL_messages_readEncryptedHistory
                || request instanceof TLRPC.TL_messages_readDiscussion
                || request instanceof TL_stories.TL_stories_readStories;
    }

    public static boolean toggleGhostQuick(int account) {
        if (!canUsePrivacy(account)) {
            return false;
        }
        boolean next = !isGhostMaster();
        setGhostMaster(next);
        return next;
    }
}
