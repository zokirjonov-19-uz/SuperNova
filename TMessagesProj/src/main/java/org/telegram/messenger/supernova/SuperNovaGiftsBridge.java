package org.telegram.messenger.supernova;

import android.text.TextUtils;

import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.Stars.StarsController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SuperNovaGiftsBridge {

    private static final Map<Long, SuperNovaApiClient.ReceivedGift> metadataBySavedId = new ConcurrentHashMap<>();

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

    public static boolean isSuperNovaGift(TL_stars.SavedStarGift s) {
        return s != null && s.saved_id < 0 && metadataBySavedId.containsKey(s.saved_id);
    }

    public static SuperNovaApiClient.ReceivedGift getMetadata(TL_stars.SavedStarGift s) {
        if (s == null || s.saved_id >= 0) return null;
        return metadataBySavedId.get(s.saved_id);
    }

    public static String getUserGiftDocId(TL_stars.SavedStarGift s) {
        SuperNovaApiClient.ReceivedGift rg = getMetadata(s);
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
     * Applies Admin-published Limited Gifts to Telegram's native Gift Store catalog,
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
            SuperNovaConfig.LimitedGiftConfig lim = byId.get(g.id);
            if (lim != null) {
                g.limited = true;
                g.sold_out = lim.remaining <= 0;
                g.availability_total = Math.max(1, lim.totalSupply);
                g.availability_remains = Math.max(0, lim.remaining);
                g.availability_resale = 0;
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
                g.availability_resale = 0;
                g.flags &= ~8;
            } else {
                // Non-admin Telegram limited/resell gifts stay in sc.gifts for Admin picker,
                // but hide resell badge
                g.availability_resale = 0;
            }
        }

        // Public store lists show ONLY Admin-published limited gifts + unlimited gifts
        ArrayList<TL_stars.StarGift> storeList = new ArrayList<>();
        for (int i = 0; i < gifts.size(); i++) {
            TL_stars.StarGift g = gifts.get(i);
            if (g == null) continue;
            if (byId.containsKey(g.id) || !g.limited) {
                storeList.add(g);
            }
        }

        if (sortedGifts != null) {
            sortedGifts.clear();
            sortedGifts.addAll(storeList);
            Collections.sort(sortedGifts, Comparator
                    .comparingInt((TL_stars.StarGift a) -> (byId.containsKey(a.id) && !a.sold_out ? 0 : 1))
                    .thenComparingInt((TL_stars.StarGift a) -> (a.sold_out ? 1 : 0)));
        }
        if (birthdaySortedGifts != null) {
            birthdaySortedGifts.clear();
            birthdaySortedGifts.addAll(storeList);
            Collections.sort(birthdaySortedGifts, Comparator
                    .comparingInt((TL_stars.StarGift a) -> (byId.containsKey(a.id) && !a.sold_out ? 0 : 1))
                    .thenComparingInt((TL_stars.StarGift a) -> (a.sold_out ? 1 : 0))
                    .thenComparingInt((TL_stars.StarGift a) -> (a.birthday ? -1 : 0)));
        }
    }

    private static TL_stars.StarGift resolveCatalogGift(int account, String tgGiftIdStr) {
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

    private static TL_stars.TL_starGiftAttributeRarity makeRarity(int permille) {
        TL_stars.TL_starGiftAttributeRarity r = new TL_stars.TL_starGiftAttributeRarity();
        r.permille = permille;
        return r;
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

    private static final Map<Long, TL_stars.starGiftUpgradePreview> previewCache = new ConcurrentHashMap<>();
    private static final java.util.Set<Long> previewRequested = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public static void prefetchUpgradePreview(int account, long tgGiftId, long ownerUidToRefresh) {
        if (tgGiftId == 0L || previewCache.containsKey(tgGiftId)) return;
        if (!previewRequested.add(tgGiftId)) return;
        StarsController.getInstance(account).getStarGiftPreview(tgGiftId, preview -> {
            if (preview != null && preview.sample_attributes != null && !preview.sample_attributes.isEmpty()) {
                previewCache.put(tgGiftId, preview);
                if (ownerUidToRefresh > 0) {
                    StarsController.getInstance(account).invalidateProfileGifts(ownerUidToRefresh);
                }
            } else {
                previewRequested.remove(tgGiftId);
            }
        });
    }

    public static TL_stars.SavedStarGift buildSavedStarGift(int account, SuperNovaApiClient.ReceivedGift rg, long profileOwnerId) {
        if (rg == null || TextUtils.isEmpty(rg.id) || TextUtils.isEmpty(rg.tgGiftId)) return null;
        TL_stars.StarGift catalogGift = resolveCatalogGift(account, rg.tgGiftId);
        if (catalogGift == null || catalogGift.sticker == null) {
            return null;
        }

        long rawNum = rg.numericId > 0 ? rg.numericId : Math.abs((long) rg.id.hashCode()) + 1L;
        long negSavedId = -rawNum;
        metadataBySavedId.put(negSavedId, rg);

        TL_stars.SavedStarGift saved = new TL_stars.SavedStarGift();
        saved.saved_id = negSavedId;
        saved.msg_id = -(int) Math.max(1L, rawNum % 1000000000L);
        saved.flags |= 2048; // has saved_id
        saved.date = rg.createdAt > 0 ? (int) (rg.createdAt / 1000L) : (int) (System.currentTimeMillis() / 1000L);
        saved.name_hidden = rg.isAnonymous;
        saved.unsaved = rg.unsaved;
        saved.pinned_to_top = rg.pinnedToTop;
        long exactStars = rg.pricePaid > 0 ? rg.pricePaid : Math.max(15L, catalogGift.stars);
        saved.convert_stars = Math.max(1L, (exactStars * 85L) / 100L);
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

        // Dynamic limited check: also consult current Admin limited config (in case Admin unlocked upgrade later!)
        SuperNovaConfig.LimitedGiftConfig liveLim = SuperNovaConfig.getLimitedGift(catalogGift.id);
        boolean isLim = rg.isLimited || liveLim != null;
        boolean allowUpgrade = isLim && !rg.isUpgraded && (rg.canUpgrade || (liveLim != null && liveLim.canUpgrade));

        if (rg.isUpgraded) {
            saved.can_upgrade = false;
            saved.upgrade_stars = 0;

            TL_stars.TL_starGiftUnique unique = new TL_stars.TL_starGiftUnique();
            unique.id = Math.abs(negSavedId);
            unique.gift_id = catalogGift.id;
            unique.title = title;
            unique.num = Math.max(1, rg.upgradeNum);
            unique.slug = "SuperNova-" + catalogGift.id + "-" + unique.num;
            unique.availability_issued = Math.max(unique.num, 1);
            unique.availability_total = Math.max(unique.num, rg.totalSupply > 0 ? rg.totalSupply : (liveLim != null ? liveLim.totalSupply : 100));
            unique.flags |= 1; // has owner_id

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
            }

            // Load REAL Telegram models, backdrops, and symbol patterns from getStarGiftUpgradePreview!
            TL_stars.starGiftUpgradePreview preview = previewCache.get(catalogGift.id);
            if (preview == null) {
                prefetchUpgradePreview(account, catalogGift.id, ownerUid);
            }

            TL_stars.starGiftAttributeModel chosenModel = null;
            TL_stars.starGiftAttributeBackdrop chosenBackdrop = null;
            TL_stars.starGiftAttributePattern chosenPattern = null;

            if (preview != null && preview.sample_attributes != null) {
                ArrayList<TL_stars.starGiftAttributeModel> models = new ArrayList<>();
                ArrayList<TL_stars.starGiftAttributeBackdrop> backdrops = new ArrayList<>();
                ArrayList<TL_stars.starGiftAttributePattern> patterns = new ArrayList<>();
                for (int i = 0; i < preview.sample_attributes.size(); i++) {
                    TL_stars.StarGiftAttribute attr = preview.sample_attributes.get(i);
                    if (attr instanceof TL_stars.starGiftAttributeModel) {
                        models.add((TL_stars.starGiftAttributeModel) attr);
                    } else if (attr instanceof TL_stars.starGiftAttributeBackdrop) {
                        backdrops.add((TL_stars.starGiftAttributeBackdrop) attr);
                    } else if (attr instanceof TL_stars.starGiftAttributePattern) {
                        patterns.add((TL_stars.starGiftAttributePattern) attr);
                    }
                }
                int seed = Math.abs((int) (rawNum ^ (rg.upgradeNum * 2654435761L)));
                if (!models.isEmpty()) {
                    chosenModel = models.get(seed % models.size());
                }
                if (!backdrops.isEmpty()) {
                    chosenBackdrop = backdrops.get(Math.abs(rg.backdropIndex + seed / 7) % backdrops.size());
                }
                if (!patterns.isEmpty()) {
                    chosenPattern = patterns.get(Math.abs(seed / 13 + rg.upgradeNum * 3) % patterns.size());
                }
            }

            if (chosenModel == null) {
                chosenModel = new TL_stars.starGiftAttributeModel();
                chosenModel.name = !TextUtils.isEmpty(rg.modelName) ? rg.modelName : "SuperNova Edition";
                chosenModel.document = catalogGift.sticker;
                chosenModel.rarity = makeRarity(15);
            }
            if (chosenBackdrop == null) {
                chosenBackdrop = makeBackdrop(rg.backdropIndex);
            }

            unique.attributes = new ArrayList<>();
            unique.attributes.add(chosenModel);
            unique.attributes.add(chosenBackdrop);
            if (chosenPattern != null) {
                unique.attributes.add(chosenPattern);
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
            TL_stars.starGiftUpgradePreview cached = previewCache.get(baseGift.id);
            if (cached != null && cached.sample_attributes != null && !cached.sample_attributes.isEmpty()) {
                return new ArrayList<>(cached.sample_attributes);
            }
            prefetchUpgradePreview(account, baseGift.id, 0);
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
}
