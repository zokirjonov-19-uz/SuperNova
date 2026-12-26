package org.telegram.messenger.supernova;

import android.text.TextUtils;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.GiftAuctionController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.Stars.StarsController;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class SuperNovaGiftsBridge {

    private static final Gson GSON = new Gson();
    private static final SecureRandom RNG = new SecureRandom();

    private static final Map<Long, SuperNovaApiClient.ReceivedGift> metadataBySavedId = new ConcurrentHashMap<>();
    private static final Map<String, SuperNovaApiClient.ReceivedGift> metadataBySlug = new ConcurrentHashMap<>();
    private static final Map<String, SuperNovaApiClient.ReceivedGift> metadataByDocId = new ConcurrentHashMap<>();
    private static final Map<Integer, SuperNovaApiClient.ReceivedGift> metadataByChatMsgId = new ConcurrentHashMap<>();

    private static final Map<Long, ArrayList<TL_stars.StarGiftAttribute>> upgradeAttributesCache = new ConcurrentHashMap<>();
    private static final Set<Long> upgradeAttributesInFlight = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Map<Long, List<Utilities.Callback<ArrayList<TL_stars.StarGiftAttribute>>>> upgradeAttributesWaiters = new ConcurrentHashMap<>();

    private static final String[] BACKDROP_NAMES = {
            "Cosmic Violet",
            "Nebula Cyan",
            "Aurora Gold",
            "Emerald Star",
            "Crimson Nova",
            "Midnight Blue",
            "Rose Quartz",
            "Cyber Onyx"
    };

    private static final int[] CENTER_COLORS = {
            0x7C3AED,
            0x06B6D4,
            0xF59E0B,
            0x10B981,
            0xEF4444,
            0x3B82F6,
            0xEC4899,
            0x475569
    };

    private static final int[] EDGE_COLORS = {
            0x312E81,
            0x164E63,
            0x92400E,
            0x064E3B,
            0x7F1D1D,
            0x1E3A8A,
            0x831843,
            0x0F172A
    };

    private static final int[] PATTERN_COLORS = {
            0xC4B5FD,
            0x67E8F9,
            0xFDE68A,
            0x6EE7B7,
            0xFCA5A5,
            0x93C5FD,
            0xF9A8D4,
            0x94A3B8
    };

    private static final int[] TEXT_COLORS = {
            0xEDE9FE,
            0xCFFAFE,
            0xFEF3C7,
            0xD1FAE5,
            0xFEE2E2,
            0xDBEAFE,
            0xFCE7F3,
            0xE2E8F0
    };

    public static boolean isSuperNovaSlug(String slug) {
        return !TextUtils.isEmpty(slug) && slug.startsWith("SuperNova-");
    }

    public static void registerMetadata(SuperNovaApiClient.ReceivedGift rg) {
        if (rg == null || TextUtils.isEmpty(rg.id)) return;
        metadataByDocId.put(rg.id, rg);
        long rawNum = rg.numericId > 0 ? rg.numericId : Math.abs((long) rg.id.hashCode()) + 1L;
        metadataBySavedId.put(-rawNum, rg);
        if (!TextUtils.isEmpty(rg.slug)) {
            metadataBySlug.put(rg.slug, rg);
        } else if (rg.isUpgraded && !TextUtils.isEmpty(rg.tgGiftId)) {
            String computed = "SuperNova-" + rg.tgGiftId + "-" + Math.max(1, rg.upgradeNum);
            metadataBySlug.put(computed, rg);
        }
    }

    public static void registerChatMsgMetadata(int msgId, SuperNovaApiClient.ReceivedGift rg) {
        if (msgId != 0 && rg != null) {
            metadataByChatMsgId.put(msgId, rg);
            registerMetadata(rg);
        }
    }

    public static boolean isSuperNovaGift(TL_stars.SavedStarGift s) {
        return s != null && s.saved_id < 0 && metadataBySavedId.containsKey(s.saved_id);
    }

    public static boolean isSuperNovaGift(TL_stars.SavedStarGift saved, MessageObject msg, TL_stars.TL_starGiftUnique unique, String slug) {
        if (isSuperNovaSlug(slug)) return true;
        if (unique != null && isSuperNovaSlug(unique.slug)) return true;
        if (saved != null && saved.saved_id < 0 && metadataBySavedId.containsKey(saved.saved_id)) return true;
        if (saved != null && saved.gift != null && isSuperNovaSlug(saved.gift.slug)) return true;
        if (msg != null && msg.messageOwner != null) {
            if (metadataByChatMsgId.containsKey(msg.getId())) return true;
            if (msg.getId() <= -1000000000) return true;
            if (msg.messageOwner.action instanceof TLRPC.TL_messageActionStarGift) {
                TLRPC.TL_messageActionStarGift a = (TLRPC.TL_messageActionStarGift) msg.messageOwner.action;
                if (a.saved_id < 0 && metadataBySavedId.containsKey(a.saved_id)) return true;
            } else if (msg.messageOwner.action instanceof TLRPC.TL_messageActionStarGiftUnique) {
                TLRPC.TL_messageActionStarGiftUnique a = (TLRPC.TL_messageActionStarGiftUnique) msg.messageOwner.action;
                if (a.gift != null && isSuperNovaSlug(a.gift.slug)) return true;
                if (a.saved_id < 0 && metadataBySavedId.containsKey(a.saved_id)) return true;
            }
        }
        return false;
    }

    public static SuperNovaApiClient.ReceivedGift getMetadata(TL_stars.SavedStarGift s) {
        if (s == null || s.saved_id >= 0) return null;
        return metadataBySavedId.get(s.saved_id);
    }

    public static SuperNovaApiClient.ReceivedGift getMetadataBySlug(String slug) {
        if (TextUtils.isEmpty(slug)) return null;
        return metadataBySlug.get(slug);
    }

    public static SuperNovaApiClient.ReceivedGift resolveMetadata(int account, TL_stars.SavedStarGift saved, MessageObject msg, TL_stars.TL_starGiftUnique unique, String slug) {
        if (saved != null && saved.saved_id < 0) {
            SuperNovaApiClient.ReceivedGift rg = metadataBySavedId.get(saved.saved_id);
            if (rg != null) return rg;
        }
        if (unique != null && !TextUtils.isEmpty(unique.slug)) {
            SuperNovaApiClient.ReceivedGift rg = metadataBySlug.get(unique.slug);
            if (rg != null) return rg;
        }
        if (!TextUtils.isEmpty(slug)) {
            SuperNovaApiClient.ReceivedGift rg = metadataBySlug.get(slug);
            if (rg != null) return rg;
        }
        if (msg != null && msg.messageOwner != null) {
            SuperNovaApiClient.ReceivedGift rg = metadataByChatMsgId.get(msg.getId());
            if (rg != null) return rg;
            if (msg.messageOwner.action instanceof TLRPC.TL_messageActionStarGift) {
                TLRPC.TL_messageActionStarGift a = (TLRPC.TL_messageActionStarGift) msg.messageOwner.action;
                if (a.saved_id < 0) {
                    rg = metadataBySavedId.get(a.saved_id);
                    if (rg != null) return rg;
                }
            } else if (msg.messageOwner.action instanceof TLRPC.TL_messageActionStarGiftUnique) {
                TLRPC.TL_messageActionStarGiftUnique a = (TLRPC.TL_messageActionStarGiftUnique) msg.messageOwner.action;
                if (a.gift != null && !TextUtils.isEmpty(a.gift.slug)) {
                    rg = metadataBySlug.get(a.gift.slug);
                    if (rg != null) return rg;
                }
                if (a.saved_id < 0) {
                    rg = metadataBySavedId.get(a.saved_id);
                    if (rg != null) return rg;
                }
            }
            // Fallback to persisted synced_gift_events record after app restart
            SuperNovaDatabase.SyncedGiftEventRecord rec = SuperNovaDatabase.getInstance().getSyncedGiftEventByMsgId(account, msg.getDialogId(), msg.getId());
            if (rec != null && !TextUtils.isEmpty(rec.userGiftJson)) {
                try {
                    SuperNovaApiClient.ReceivedGift parsed = GSON.fromJson(rec.userGiftJson, SuperNovaApiClient.ReceivedGift.class);
                    if (parsed != null && !TextUtils.isEmpty(parsed.id)) {
                        registerChatMsgMetadata(msg.getId(), parsed);
                        return parsed;
                    }
                } catch (Exception ignore) {
                }
            }
        }
        return null;
    }

    public static String getUserGiftDocId(TL_stars.SavedStarGift s) {
        SuperNovaApiClient.ReceivedGift rg = getMetadata(s);
        return rg != null ? rg.id : "";
    }

    public static String getUserGiftDocId(int account, TL_stars.SavedStarGift saved, MessageObject msg, TL_stars.TL_starGiftUnique unique, String slug) {
        SuperNovaApiClient.ReceivedGift rg = resolveMetadata(account, saved, msg, unique, slug);
        return rg != null ? rg.id : "";
    }

    public static long getUpgradeStarsCost(TL_stars.SavedStarGift s) {
        SuperNovaApiClient.ReceivedGift rg = getMetadata(s);
        if (rg != null && rg.upgradeStars > 0) {
            return rg.upgradeStars;
        }
        return 25L;
    }

    /**
     * Applies Admin-published Limited Gifts and active SuperNova resale counts to Telegram's native Gift Store catalog,
     * and enforces the rule that unlimited gifts NEVER show an Upgrade option.
     */
    public static void applyAdminLimitedGiftsToCatalog(
            ArrayList<TL_stars.StarGift> gifts,
            ArrayList<TL_stars.StarGift> sortedGifts,
            ArrayList<TL_stars.StarGift> birthdaySortedGifts
    ) {
        if (gifts == null || gifts.isEmpty()) return;
        List<SuperNovaConfig.LimitedGiftConfig> adminLimited = SuperNovaConfig.getLimitedGifts();
        Map<Long, SuperNovaConfig.LimitedGiftConfig> byId = new ConcurrentHashMap<>();
        for (SuperNovaConfig.LimitedGiftConfig lg : adminLimited) {
            if (lg != null && lg.isActive && lg.tgGiftId != 0) {
                byId.put(lg.tgGiftId, lg);
            }
        }

        for (int i = 0; i < gifts.size(); i++) {
            TL_stars.StarGift g = gifts.get(i);
            if (g == null) continue;
            int resaleCount = SuperNovaConfig.getResaleCount(g.id);
            long resaleMin = SuperNovaConfig.getResaleMinStars(g.id);
            SuperNovaConfig.LimitedGiftConfig lim = byId.get(g.id);
            if (lim != null) {
                g.limited = true;
                g.sold_out = lim.remaining <= 0;
                g.availability_total = Math.max(1, lim.totalSupply);
                g.availability_remains = Math.max(0, lim.remaining);
                g.stars = Math.max(1L, lim.stars);
                g.can_upgrade = lim.canUpgrade;
                g.upgrade_stars = lim.canUpgrade ? Math.max(25L, lim.upgradeStars) : 0L;
                g.flags |= 1; // limited
                if (g.sold_out) g.flags |= 2;
                else g.flags &= ~2;
                if (g.can_upgrade) g.flags |= 8;
                else g.flags &= ~8;
                if (!TextUtils.isEmpty(lim.title)) {
                    g.title = lim.title;
                }
            } else if (!g.limited) {
                // Unlimited gifts remain available for sale forever, without Upgrade
                g.can_upgrade = false;
                g.upgrade_stars = 0L;
                g.flags &= ~8;
            }

            if (resaleCount > 0) {
                g.availability_resale = resaleCount;
                g.resell_min_stars = resaleMin > 0 ? resaleMin : Math.max(1L, g.stars);
                g.flags |= 16;
            } else {
                g.availability_resale = 0;
                g.resell_min_stars = 0;
                g.flags &= ~16;
            }
        }

        // Public store lists show Admin-published limited gifts, unlimited gifts, AND any gift with active resale listings
        ArrayList<TL_stars.StarGift> storeList = new ArrayList<>();
        for (int i = 0; i < gifts.size(); i++) {
            TL_stars.StarGift g = gifts.get(i);
            if (g == null) continue;
            if (byId.containsKey(g.id) || !g.limited || g.availability_resale > 0) {
                storeList.add(g);
            }
        }

        if (sortedGifts != null) {
            sortedGifts.clear();
            sortedGifts.addAll(storeList);
            Collections.sort(sortedGifts, Comparator
                    .comparingInt((TL_stars.StarGift a) -> (byId.containsKey(a.id) && !a.sold_out ? 0 : (a.availability_resale > 0 ? 1 : 2)))
                    .thenComparingInt((TL_stars.StarGift a) -> (a.sold_out && a.availability_resale <= 0 ? 1 : 0)));
        }
        if (birthdaySortedGifts != null) {
            birthdaySortedGifts.clear();
            birthdaySortedGifts.addAll(storeList);
            Collections.sort(birthdaySortedGifts, Comparator
                    .comparingInt((TL_stars.StarGift a) -> (byId.containsKey(a.id) && !a.sold_out ? 0 : (a.availability_resale > 0 ? 1 : 2)))
                    .thenComparingInt((TL_stars.StarGift a) -> (a.sold_out && a.availability_resale <= 0 ? 1 : 0))
                    .thenComparingInt((TL_stars.StarGift a) -> (a.birthday ? -1 : 0)));
        }
    }

    public static TL_stars.StarGift resolveCatalogGift(int account, String tgGiftIdStr) {
        if (TextUtils.isEmpty(tgGiftIdStr)) return null;
        long tgId;
        try {
            tgId = Long.parseLong(tgGiftIdStr);
        } catch (Exception e) {
            return null;
        }
        if (tgId == 0L) return null;
        StarsController sc = StarsController.getInstance(account);
        TL_stars.StarGift found = sc.getStarGift(tgId);
        if (found != null && found.sticker != null) {
            return found;
        }
        return null;
    }

    private static TL_stars.StarGiftAttributeRarity makeRarity(int permille) {
        TL_stars.TL_starGiftAttributeRarity r = new TL_stars.TL_starGiftAttributeRarity();
        r.permille = Math.max(1, permille);
        return r;
    }

    private static TL_stars.StarGiftAttributeRarity makeRarityByType(String type, int permille) {
        String t = type != null ? type.toLowerCase(Locale.ROOT) : "";
        if ("uncommon".equals(t)) return new TL_stars.TL_starGiftAttributeRarityUncommon();
        if ("rare".equals(t)) return new TL_stars.TL_starGiftAttributeRarityRare();
        if ("epic".equals(t)) return new TL_stars.TL_starGiftAttributeRarityEpic();
        if ("legendary".equals(t)) return new TL_stars.TL_starGiftAttributeRarityLegendary();
        return makeRarity(permille > 0 ? permille : 15);
    }

    private static String rarityTypeOf(TL_stars.StarGiftAttributeRarity r) {
        if (r instanceof TL_stars.TL_starGiftAttributeRarityUncommon) return "uncommon";
        if (r instanceof TL_stars.TL_starGiftAttributeRarityRare) return "rare";
        if (r instanceof TL_stars.TL_starGiftAttributeRarityEpic) return "epic";
        if (r instanceof TL_stars.TL_starGiftAttributeRarityLegendary) return "legendary";
        return "";
    }

    public static TL_stars.starGiftAttributeBackdrop makeBackdrop(int index) {
        int idx = ((index % BACKDROP_NAMES.length) + BACKDROP_NAMES.length) % BACKDROP_NAMES.length;
        TL_stars.starGiftAttributeBackdrop b = new TL_stars.starGiftAttributeBackdrop();
        b.backdrop_id = idx + 1;
        b.name = BACKDROP_NAMES[idx];
        b.center_color = CENTER_COLORS[idx];
        b.edge_color = EDGE_COLORS[idx];
        b.pattern_color = PATTERN_COLORS[idx];
        b.text_color = TEXT_COLORS[idx];
        b.rarity = makeRarity(15 + idx * 5);
        return b;
    }

    public static boolean hasCachedUpgradeAttributes(long tgGiftId) {
        if (tgGiftId == 0L) return false;
        ArrayList<TL_stars.StarGiftAttribute> attrs = upgradeAttributesCache.get(tgGiftId);
        return attrs != null && !attrs.isEmpty();
    }

    public static boolean isCraftableGift(long tgGiftId) {
        if (tgGiftId == 0L) return false;
        ArrayList<TL_stars.StarGiftAttribute> attrs = upgradeAttributesCache.get(tgGiftId);
        if (attrs == null || attrs.isEmpty()) return false;
        for (int i = 0; i < attrs.size(); i++) {
            TL_stars.StarGiftAttribute a = attrs.get(i);
            if (a instanceof TL_stars.starGiftAttributeModel && !(a.rarity instanceof TL_stars.TL_starGiftAttributeRarity)) {
                return true;
            }
        }
        return false;
    }

    public static void prefetchUpgradeAttributes(int account, long tgGiftId, long ownerUidToRefresh) {
        if (tgGiftId == 0L || upgradeAttributesCache.containsKey(tgGiftId)) return;
        ensureAttributesAndRun(account, tgGiftId, attrs -> {
            if (attrs != null && !attrs.isEmpty() && ownerUidToRefresh > 0) {
                StarsController.getInstance(account).invalidateProfileGifts(ownerUidToRefresh);
            }
        });
    }

    public static void ensureAttributesAndRun(int account, long tgGiftId, Utilities.Callback<ArrayList<TL_stars.StarGiftAttribute>> cb) {
        if (tgGiftId == 0L) {
            if (cb != null) AndroidUtilities.runOnUIThread(() -> cb.run(new ArrayList<>()));
            return;
        }
        ArrayList<TL_stars.StarGiftAttribute> cached = upgradeAttributesCache.get(tgGiftId);
        if (cached != null && !cached.isEmpty()) {
            if (cb != null) AndroidUtilities.runOnUIThread(() -> cb.run(new ArrayList<>(cached)));
            return;
        }
        if (cb != null) {
            upgradeAttributesWaiters.computeIfAbsent(tgGiftId, k -> Collections.synchronizedList(new ArrayList<>())).add(cb);
        }
        if (!upgradeAttributesInFlight.add(tgGiftId)) {
            return;
        }
        GiftAuctionController.getInstance(account).requestAuctionUpgrades(tgGiftId, attrs -> {
            if (attrs != null && !attrs.isEmpty()) {
                upgradeAttributesCache.put(tgGiftId, new ArrayList<>(attrs));
                upgradeAttributesInFlight.remove(tgGiftId);
                notifyAttrWaiters(tgGiftId, attrs);
            } else {
                // Fallback to getStarGiftPreview only if getStarGiftUpgradeAttributes returned nothing
                StarsController.getInstance(account).getStarGiftPreview(tgGiftId, preview -> {
                    ArrayList<TL_stars.StarGiftAttribute> result = new ArrayList<>();
                    if (preview != null && preview.sample_attributes != null && !preview.sample_attributes.isEmpty()) {
                        result.addAll(preview.sample_attributes);
                        upgradeAttributesCache.put(tgGiftId, result);
                    }
                    upgradeAttributesInFlight.remove(tgGiftId);
                    notifyAttrWaiters(tgGiftId, result);
                });
            }
        });
    }

    private static void notifyAttrWaiters(long tgGiftId, ArrayList<TL_stars.StarGiftAttribute> attrs) {
        List<Utilities.Callback<ArrayList<TL_stars.StarGiftAttribute>>> waiters = upgradeAttributesWaiters.remove(tgGiftId);
        if (waiters == null) return;
        ArrayList<TL_stars.StarGiftAttribute> snapshot = attrs != null ? new ArrayList<>(attrs) : new ArrayList<>();
        AndroidUtilities.runOnUIThread(() -> {
            synchronized (waiters) {
                for (Utilities.Callback<ArrayList<TL_stars.StarGiftAttribute>> w : waiters) {
                    try {
                        w.run(new ArrayList<>(snapshot));
                    } catch (Exception ignore) {
                    }
                }
            }
        });
    }

    private static int getRarityPermille(TL_stars.StarGiftAttributeRarity r, int fallback) {
        if (r instanceof TL_stars.TL_starGiftAttributeRarity) {
            int p = ((TL_stars.TL_starGiftAttributeRarity) r).permille;
            if (p > 0) return p;
        }
        return fallback;
    }

    private static <T extends TL_stars.StarGiftAttribute> T pickWeighted(List<T> items) {
        if (items == null || items.isEmpty()) return null;
        int total = 0;
        for (T it : items) {
            total += getRarityPermille(it.rarity, 10);
        }
        if (total <= 0) return items.get(RNG.nextInt(items.size()));
        int r = RNG.nextInt(total);
        int acc = 0;
        for (T it : items) {
            acc += getRarityPermille(it.rarity, 10);
            if (r < acc) return it;
        }
        return items.get(items.size() - 1);
    }

    private static JsonObject encodeFrozenAttrs(
            TL_stars.starGiftAttributeModel m,
            TL_stars.starGiftAttributeBackdrop b,
            TL_stars.starGiftAttributePattern p,
            int craftChancePermille
    ) {
        JsonObject o = new JsonObject();
        if (m != null) {
            o.addProperty("modelName", m.name != null ? m.name : "SuperNova Edition");
            if (m.document != null && m.document.id != 0) {
                o.addProperty("modelDocId", String.valueOf(m.document.id));
            }
            o.addProperty("modelRarityPermille", getRarityPermille(m.rarity, 15));
            o.addProperty("modelRarityType", rarityTypeOf(m.rarity));
        }
        if (b != null) {
            o.addProperty("backdropId", b.backdrop_id);
            o.addProperty("backdropName", b.name != null ? b.name : "");
            o.addProperty("backdropCenterColor", b.center_color);
            o.addProperty("backdropEdgeColor", b.edge_color);
            o.addProperty("backdropPatternColor", b.pattern_color);
            o.addProperty("backdropTextColor", b.text_color);
            o.addProperty("backdropRarityPermille", getRarityPermille(b.rarity, 15));
        }
        if (p != null) {
            o.addProperty("patternName", p.name != null ? p.name : "");
            if (p.document != null && p.document.id != 0) {
                o.addProperty("patternDocId", String.valueOf(p.document.id));
            }
            o.addProperty("patternRarityPermille", getRarityPermille(p.rarity, 10));
        }
        o.addProperty("craftChancePermille", craftChancePermille);
        return o;
    }

    public static JsonObject rollUpgradeAttributes(ArrayList<TL_stars.StarGiftAttribute> attrs) {
        ArrayList<TL_stars.starGiftAttributeModel> models = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributeBackdrop> backdrops = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributePattern> patterns = new ArrayList<>();
        if (attrs != null) {
            ArrayList<TL_stars.StarGiftAttribute> regular = GiftAuctionController.filterAttributes(attrs, false);
            for (TL_stars.StarGiftAttribute a : regular) {
                if (a instanceof TL_stars.starGiftAttributeModel) models.add((TL_stars.starGiftAttributeModel) a);
                else if (a instanceof TL_stars.starGiftAttributeBackdrop) backdrops.add((TL_stars.starGiftAttributeBackdrop) a);
                else if (a instanceof TL_stars.starGiftAttributePattern) patterns.add((TL_stars.starGiftAttributePattern) a);
            }
        }
        TL_stars.starGiftAttributeModel chosenM = pickWeighted(models);
        TL_stars.starGiftAttributeBackdrop chosenB = pickWeighted(backdrops);
        TL_stars.starGiftAttributePattern chosenP = pickWeighted(patterns);
        if (chosenB == null) {
            chosenB = makeBackdrop(RNG.nextInt(BACKDROP_NAMES.length));
        }
        return encodeFrozenAttrs(chosenM, chosenB, chosenP, 250);
    }

    public static JsonObject rollCraftedAttributes(ArrayList<TL_stars.StarGiftAttribute> attrs, List<TL_stars.StarGift> inputs) {
        ArrayList<TL_stars.starGiftAttributeModel> uncommon = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributeModel> rare = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributeModel> epic = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributeModel> legendary = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributeModel> fallbackModels = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributeBackdrop> backdrops = new ArrayList<>();
        ArrayList<TL_stars.starGiftAttributePattern> patterns = new ArrayList<>();

        if (attrs != null) {
            for (TL_stars.StarGiftAttribute a : attrs) {
                if (a instanceof TL_stars.starGiftAttributeModel) {
                    TL_stars.starGiftAttributeModel m = (TL_stars.starGiftAttributeModel) a;
                    if (m.rarity instanceof TL_stars.TL_starGiftAttributeRarityUncommon) uncommon.add(m);
                    else if (m.rarity instanceof TL_stars.TL_starGiftAttributeRarityRare) rare.add(m);
                    else if (m.rarity instanceof TL_stars.TL_starGiftAttributeRarityEpic) epic.add(m);
                    else if (m.rarity instanceof TL_stars.TL_starGiftAttributeRarityLegendary) legendary.add(m);
                    else fallbackModels.add(m);
                } else if (a instanceof TL_stars.starGiftAttributeBackdrop) {
                    backdrops.add((TL_stars.starGiftAttributeBackdrop) a);
                } else if (a instanceof TL_stars.starGiftAttributePattern) {
                    patterns.add((TL_stars.starGiftAttributePattern) a);
                }
            }
        }

        int roll = RNG.nextInt(100);
        TL_stars.starGiftAttributeModel chosenM = null;
        if (roll < 5 && !legendary.isEmpty()) chosenM = legendary.get(RNG.nextInt(legendary.size()));
        else if (roll < 20 && !epic.isEmpty()) chosenM = epic.get(RNG.nextInt(epic.size()));
        else if (roll < 50 && !rare.isEmpty()) chosenM = rare.get(RNG.nextInt(rare.size()));
        else if (!uncommon.isEmpty()) chosenM = uncommon.get(RNG.nextInt(uncommon.size()));

        if (chosenM == null) {
            if (!rare.isEmpty()) chosenM = rare.get(RNG.nextInt(rare.size()));
            else if (!epic.isEmpty()) chosenM = epic.get(RNG.nextInt(epic.size()));
            else if (!legendary.isEmpty()) chosenM = legendary.get(RNG.nextInt(legendary.size()));
            else if (!fallbackModels.isEmpty()) chosenM = fallbackModels.get(RNG.nextInt(fallbackModels.size()));
        }

        // Inherit backdrop/pattern from a random input gift if available
        TL_stars.starGiftAttributeBackdrop chosenB = null;
        TL_stars.starGiftAttributePattern chosenP = null;
        if (inputs != null && !inputs.isEmpty()) {
            TL_stars.StarGift ref = inputs.get(RNG.nextInt(inputs.size()));
            if (ref != null && ref.attributes != null) {
                for (TL_stars.StarGiftAttribute a : ref.attributes) {
                    if (a instanceof TL_stars.starGiftAttributeBackdrop && chosenB == null) {
                        chosenB = (TL_stars.starGiftAttributeBackdrop) a;
                    } else if (a instanceof TL_stars.starGiftAttributePattern && chosenP == null) {
                        chosenP = (TL_stars.starGiftAttributePattern) a;
                    }
                }
            }
        }
        if (chosenB == null) chosenB = pickWeighted(backdrops);
        if (chosenB == null) chosenB = makeBackdrop(RNG.nextInt(BACKDROP_NAMES.length));
        if (chosenP == null) chosenP = pickWeighted(patterns);

        return encodeFrozenAttrs(chosenM, chosenB, chosenP, 0);
    }

    public static TL_stars.TL_starGiftUnique buildUniqueStarGift(int account, SuperNovaApiClient.ReceivedGift rg, long profileOwnerId, String ownerNameOverride) {
        if (rg == null || TextUtils.isEmpty(rg.id) || TextUtils.isEmpty(rg.tgGiftId)) return null;
        TL_stars.StarGift catalogGift = resolveCatalogGift(account, rg.tgGiftId);
        if (catalogGift == null || catalogGift.sticker == null) return null;

        registerMetadata(rg);
        long rawNum = rg.numericId > 0 ? rg.numericId : Math.abs((long) rg.id.hashCode()) + 1L;
        long negSavedId = -rawNum;

        SuperNovaConfig.LimitedGiftConfig liveLim = SuperNovaConfig.getLimitedGift(catalogGift.id);
        String title = !TextUtils.isEmpty(rg.giftName) ? rg.giftName : (!TextUtils.isEmpty(catalogGift.title) ? catalogGift.title : "SuperNova Gift");

        TL_stars.TL_starGiftUnique unique = new TL_stars.TL_starGiftUnique();
        unique.id = Math.abs(negSavedId);
        unique.gift_id = catalogGift.id;
        unique.title = title;
        unique.num = Math.max(1, rg.upgradeNum);
        unique.slug = !TextUtils.isEmpty(rg.slug) ? rg.slug : ("SuperNova-" + catalogGift.id + "-" + unique.num);
        unique.availability_issued = Math.max(unique.num, 1);
        unique.availability_total = Math.max(unique.num, rg.totalSupply > 0 ? rg.totalSupply : (liveLim != null ? liveLim.totalSupply : 100));

        long ownerUid = profileOwnerId;
        if (ownerUid <= 0 && !TextUtils.isEmpty(rg.receiverId)) {
            try {
                ownerUid = Long.parseLong(rg.receiverId);
            } catch (Exception ignore) {
            }
        }
        if (ownerUid > 0) {
            TLRPC.TL_peerUser ownerPeer = new TLRPC.TL_peerUser();
            ownerPeer.user_id = ownerUid;
            unique.owner_id = ownerPeer;
            unique.flags |= 1; // has owner_id
        }
        if (!TextUtils.isEmpty(ownerNameOverride)) {
            unique.owner_name = ownerNameOverride;
            unique.flags |= 2;
        }

        // Load full deterministic attribute list (cached once per tgGiftId)
        ArrayList<TL_stars.StarGiftAttribute> allAttrs = upgradeAttributesCache.get(catalogGift.id);
        if (allAttrs == null || allAttrs.isEmpty()) {
            prefetchUpgradeAttributes(account, catalogGift.id, ownerUid);
        }

        TL_stars.starGiftAttributeModel chosenModel = null;
        TL_stars.starGiftAttributeBackdrop chosenBackdrop = null;
        TL_stars.starGiftAttributePattern chosenPattern = null;

        long targetModelDocId = 0L;
        long targetPatternDocId = 0L;
        try { if (!TextUtils.isEmpty(rg.modelDocId)) targetModelDocId = Long.parseLong(rg.modelDocId); } catch (Exception ignore) {}
        try { if (!TextUtils.isEmpty(rg.patternDocId)) targetPatternDocId = Long.parseLong(rg.patternDocId); } catch (Exception ignore) {}

        if (allAttrs != null && !allAttrs.isEmpty()) {
            ArrayList<TL_stars.starGiftAttributeModel> regularModels = new ArrayList<>();
            ArrayList<TL_stars.starGiftAttributeBackdrop> allBackdrops = new ArrayList<>();
            ArrayList<TL_stars.starGiftAttributePattern> allPatterns = new ArrayList<>();

            for (int i = 0; i < allAttrs.size(); i++) {
                TL_stars.StarGiftAttribute a = allAttrs.get(i);
                if (a instanceof TL_stars.starGiftAttributeModel) {
                    TL_stars.starGiftAttributeModel m = (TL_stars.starGiftAttributeModel) a;
                    if (targetModelDocId != 0 && m.document != null && m.document.id == targetModelDocId) {
                        chosenModel = m;
                    }
                    if (m.rarity instanceof TL_stars.TL_starGiftAttributeRarity) {
                        regularModels.add(m);
                    }
                } else if (a instanceof TL_stars.starGiftAttributeBackdrop) {
                    TL_stars.starGiftAttributeBackdrop b = (TL_stars.starGiftAttributeBackdrop) a;
                    if (rg.backdropId > 0 && b.backdrop_id == rg.backdropId) {
                        chosenBackdrop = b;
                    }
                    allBackdrops.add(b);
                } else if (a instanceof TL_stars.starGiftAttributePattern) {
                    TL_stars.starGiftAttributePattern p = (TL_stars.starGiftAttributePattern) a;
                    if (targetPatternDocId != 0 && p.document != null && p.document.id == targetPatternDocId) {
                        chosenPattern = p;
                    }
                    allPatterns.add(p);
                }
            }

            // Deterministic legacy fallback ONLY when frozen IDs were never saved on older gifts
            int seed = Math.abs((int) (rawNum ^ (rg.upgradeNum * 2654435761L)));
            if (chosenModel == null && targetModelDocId == 0 && !regularModels.isEmpty()) {
                Collections.sort(regularModels, Comparator.comparingLong(m -> m.document != null ? m.document.id : 0L));
                chosenModel = regularModels.get(seed % regularModels.size());
            }
            if (chosenBackdrop == null && rg.backdropId <= 0 && rg.backdropCenterColor == 0 && !allBackdrops.isEmpty()) {
                Collections.sort(allBackdrops, Comparator.comparingInt(b -> b.backdrop_id));
                chosenBackdrop = allBackdrops.get(Math.abs(rg.backdropIndex + seed / 7) % allBackdrops.size());
            }
            if (chosenPattern == null && targetPatternDocId == 0 && !allPatterns.isEmpty()) {
                Collections.sort(allPatterns, Comparator.comparingLong(p -> p.document != null ? p.document.id : 0L));
                chosenPattern = allPatterns.get(Math.abs(seed / 13 + rg.upgradeNum * 3) % allPatterns.size());
            }
        }

        if (chosenModel == null) {
            chosenModel = new TL_stars.starGiftAttributeModel();
            chosenModel.name = !TextUtils.isEmpty(rg.modelName) ? rg.modelName : "SuperNova Edition";
            chosenModel.document = catalogGift.sticker;
            chosenModel.rarity = makeRarityByType(rg.modelRarityType, rg.modelRarityPermille);
        }
        if (chosenBackdrop == null) {
            if (rg.backdropCenterColor != 0) {
                chosenBackdrop = new TL_stars.starGiftAttributeBackdrop();
                chosenBackdrop.backdrop_id = rg.backdropId > 0 ? rg.backdropId : (rg.backdropIndex + 1);
                chosenBackdrop.name = !TextUtils.isEmpty(rg.backdropName) ? rg.backdropName : BACKDROP_NAMES[((rg.backdropIndex % BACKDROP_NAMES.length) + BACKDROP_NAMES.length) % BACKDROP_NAMES.length];
                chosenBackdrop.center_color = rg.backdropCenterColor;
                chosenBackdrop.edge_color = rg.backdropEdgeColor;
                chosenBackdrop.pattern_color = rg.backdropPatternColor;
                chosenBackdrop.text_color = rg.backdropTextColor != 0 ? rg.backdropTextColor : 0xFFFFFF;
                chosenBackdrop.rarity = makeRarity(rg.backdropRarityPermille > 0 ? rg.backdropRarityPermille : 15);
            } else {
                chosenBackdrop = makeBackdrop(rg.backdropIndex);
            }
        }

        unique.attributes = new ArrayList<>();
        unique.attributes.add(chosenModel);
        unique.attributes.add(chosenBackdrop);
        if (chosenPattern != null) {
            unique.attributes.add(chosenPattern);
        }

        // Resale listing state
        if (rg.resellStars > 0) {
            unique.resell_amount = new ArrayList<>();
            unique.resell_amount.add(TL_stars.StarsAmount.ofStars(rg.resellStars));
            unique.resale_ton_only = false;
            unique.flags |= TLObject.FLAG_4;
        }

        // Offer eligibility (other users' non-listed collectibles)
        long myUid = UserConfig.getInstance(account).getClientUserId();
        if (ownerUid > 0 && ownerUid != myUid && rg.resellStars <= 0) {
            unique.offer_min_stars = 25;
            unique.flags |= TLObject.FLAG_13;
        }

        // Crafting state
        if (rg.crafted) {
            unique.crafted = true;
            unique.flags |= TLObject.FLAG_15;
        } else if (isCraftableGift(catalogGift.id) && rg.resellStars <= 0) {
            unique.craft_chance_permille = rg.craftChancePermille > 0 ? rg.craftChancePermille : 250;
            unique.flags |= TLObject.FLAG_16;
        }

        return unique;
    }

    public static TL_stars.SavedStarGift buildSavedStarGift(int account, SuperNovaApiClient.ReceivedGift rg, long profileOwnerId) {
        if (rg == null || TextUtils.isEmpty(rg.id) || TextUtils.isEmpty(rg.tgGiftId)) return null;
        TL_stars.StarGift catalogGift = resolveCatalogGift(account, rg.tgGiftId);
        if (catalogGift == null || catalogGift.sticker == null) {
            return null;
        }

        long rawNum = rg.numericId > 0 ? rg.numericId : Math.abs((long) rg.id.hashCode()) + 1L;
        long negSavedId = -rawNum;
        registerMetadata(rg);

        TL_stars.SavedStarGift saved = new TL_stars.SavedStarGift();
        saved.saved_id = negSavedId;
        saved.msg_id = -(int) Math.max(1L, rawNum % 1000000000L);
        saved.flags |= 8 | 2048; // has msg_id + saved_id
        saved.date = rg.createdAt > 0 ? (int) (rg.createdAt / 1000L) : (int) (System.currentTimeMillis() / 1000L);
        saved.name_hidden = rg.isAnonymous;
        saved.unsaved = rg.unsaved;
        saved.pinned_to_top = rg.pinnedToTop;
        long exactStars = rg.pricePaid > 0 ? rg.pricePaid : Math.max(15L, catalogGift.stars);
        saved.convert_stars = Math.max(1L, (exactStars * 85L) / 100L);
        saved.flags |= 16; // has convert_stars
        saved.prepaid_upgrade_hash = null;

        if (!rg.isAnonymous && !TextUtils.isEmpty(rg.senderId)) {
            try {
                long sid = Long.parseLong(rg.senderId);
                if (sid > 0) {
                    TLRPC.TL_peerUser p = new TLRPC.TL_peerUser();
                    p.user_id = sid;
                    saved.from_id = p;
                    saved.flags |= 2;
                }
            } catch (Exception ignore) {
            }
        }
        if (!TextUtils.isEmpty(rg.message)) {
            TLRPC.TL_textWithEntities msg = new TLRPC.TL_textWithEntities();
            msg.text = rg.message;
            saved.message = msg;
            saved.flags |= 4;
        }

        String title = !TextUtils.isEmpty(rg.giftName) ? rg.giftName : (!TextUtils.isEmpty(catalogGift.title) ? catalogGift.title : "SuperNova Gift");
        SuperNovaConfig.LimitedGiftConfig liveLim = SuperNovaConfig.getLimitedGift(catalogGift.id);
        boolean isLim = rg.isLimited || liveLim != null;
        boolean allowUpgrade = isLim && !rg.isUpgraded && (rg.canUpgrade || (liveLim != null && liveLim.canUpgrade));

        if (rg.isUpgraded) {
            saved.can_upgrade = false;
            saved.upgrade_stars = 0;
            TL_stars.TL_starGiftUnique unique = buildUniqueStarGift(account, rg, profileOwnerId, null);
            if (unique == null) return null;
            if (!unique.crafted && isCraftableGift(catalogGift.id) && rg.resellStars <= 0) {
                saved.can_craft_at = 1;
                saved.flags |= TLObject.FLAG_20;
            }
            saved.gift = unique;
        } else {
            saved.can_upgrade = allowUpgrade;
            saved.upgrade_stars = 0;
            if (allowUpgrade) {
                saved.flags |= 1024; // can_upgrade
            }

            TL_stars.TL_starGift regular = new TL_stars.TL_starGift();
            regular.id = catalogGift.id;
            regular.sticker = catalogGift.sticker;
            regular.stars = exactStars;
            regular.convert_stars = saved.convert_stars;
            regular.limited = isLim;
            if (isLim) {
                regular.flags |= 1;
                regular.availability_total = Math.max(1, rg.totalSupply > 0 ? rg.totalSupply : (liveLim != null ? liveLim.totalSupply : 100));
                regular.availability_remains = liveLim != null ? Math.max(0, liveLim.remaining) : 0;
            }
            regular.can_upgrade = allowUpgrade;
            regular.upgrade_stars = allowUpgrade ? (rg.upgradeStars > 0 ? rg.upgradeStars : (liveLim != null ? liveLim.upgradeStars : 25L)) : 0L;
            if (allowUpgrade) {
                regular.flags |= 8;
            }
            regular.title = title;
            saved.gift = regular;
        }

        return saved;
    }

    public static ArrayList<TL_stars.StarGiftAttribute> buildSampleUpgradeAttributes(int account, TL_stars.StarGift baseGift) {
        if (baseGift != null) {
            ArrayList<TL_stars.StarGiftAttribute> cached = upgradeAttributesCache.get(baseGift.id);
            if (cached != null && !cached.isEmpty()) {
                return GiftAuctionController.filterAttributes(cached, false);
            }
            prefetchUpgradeAttributes(account, baseGift.id, 0);
        }
        ArrayList<TL_stars.StarGiftAttribute> list = new ArrayList<>();
        TLRPC.Document doc = baseGift != null ? baseGift.getDocument() : null;
        if (doc == null) {
            StarsController sc = StarsController.getInstance(account);
            if (sc.gifts != null && !sc.gifts.isEmpty() && sc.gifts.get(0) != null) {
                doc = sc.gifts.get(0).sticker;
            }
        }
        if (doc != null) {
            TL_stars.starGiftAttributeModel model = new TL_stars.starGiftAttributeModel();
            model.name = "SuperNova Edition";
            model.document = doc;
            model.rarity = makeRarity(15);
            list.add(model);
        }
        for (int i = 0; i < BACKDROP_NAMES.length; i++) {
            list.add(makeBackdrop(i));
        }
        return list;
    }

    public static TLRPC.TL_payments_paymentFormStarGift buildUpgradePaymentForm(long upgradeStars) {
        TLRPC.TL_payments_paymentFormStarGift form = new TLRPC.TL_payments_paymentFormStarGift();
        form.form_id = -System.currentTimeMillis();
        form.invoice = new TLRPC.TL_invoice();
        form.invoice.currency = "XTR";
        TLRPC.TL_labeledPrice lp = new TLRPC.TL_labeledPrice();
        lp.label = "SuperStars Upgrade";
        lp.amount = Math.max(25L, upgradeStars);
        form.invoice.prices.add(lp);
        return form;
    }

    public static TLRPC.TL_payments_paymentFormStarGift buildResalePaymentForm(long priceStars) {
        TLRPC.TL_payments_paymentFormStarGift form = new TLRPC.TL_payments_paymentFormStarGift();
        form.form_id = -System.currentTimeMillis();
        form.invoice = new TLRPC.TL_invoice();
        form.invoice.currency = "XTR";
        TLRPC.TL_labeledPrice lp = new TLRPC.TL_labeledPrice();
        lp.label = "SuperStars Market";
        lp.amount = Math.max(1L, priceStars);
        form.invoice.prices.add(lp);
        return form;
    }
}
