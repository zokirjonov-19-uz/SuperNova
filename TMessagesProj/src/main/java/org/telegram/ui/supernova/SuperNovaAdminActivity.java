package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DocumentObject;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.R;
import org.telegram.messenger.SvgHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.supernova.SuperNovaApiClient;
import org.telegram.messenger.supernova.SuperNovaConfig;
import org.telegram.messenger.supernova.SuperNovaGiftsBridge;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.Stars.StarsController;

import java.util.ArrayList;
import java.util.List;

public class SuperNovaAdminActivity extends UniversalFragment {

    private static final int ID_ADD_LIMITED = 1;
    private static final int ID_ADD_PROMO = 2;
    private static final int ID_MANAGE_BALANCE = 3;
    private static final int ID_LINK_1M = 10;
    private static final int ID_LINK_3M = 11;
    private static final int ID_LINK_6M = 12;
    private static final int ID_LINK_12M = 13;
    private static final int ID_LIMITED_BASE = 1000;
    private static final int ID_PROMO_BASE = 2000;
    private static final int ID_LINK_BASE = 3000;

    private final List<SuperNovaConfig.LimitedGiftConfig> limitedList = new ArrayList<>();
    private final List<SuperNovaApiClient.PromoItem> promoList = new ArrayList<>();
    private final List<SuperNovaApiClient.GiftLinkItem> linkList = new ArrayList<>();

    @Override
    public boolean onFragmentCreate() {
        StarsController.getInstance(currentAccount).loadStarGifts();
        reloadData();
        return super.onFragmentCreate();
    }

    @Override
    protected CharSequence getTitle() {
        return "SuperNova Admin Panel";
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return view;
    }

    private void reloadData() {
        limitedList.clear();
        limitedList.addAll(SuperNovaConfig.getLimitedGifts());
        SuperNovaApiClient.forceSyncBootstrap(currentAccount);
        SuperNovaApiClient.adminGetPromos(currentAccount, new SuperNovaApiClient.Callback<List<SuperNovaApiClient.PromoItem>>() {
            @Override
            public void onSuccess(List<SuperNovaApiClient.PromoItem> data) {
                promoList.clear();
                if (data != null) promoList.addAll(data);
                if (listView != null && listView.adapter != null) listView.adapter.update(true);
            }

            @Override
            public void onError(String error) {}
        });
        SuperNovaApiClient.adminGetGiftLinks(currentAccount, new SuperNovaApiClient.Callback<List<SuperNovaApiClient.GiftLinkItem>>() {
            @Override
            public void onSuccess(List<SuperNovaApiClient.GiftLinkItem> data) {
                linkList.clear();
                if (data != null) linkList.addAll(data);
                if (listView != null && listView.adapter != null) listView.adapter.update(true);
            }

            @Override
            public void onError(String error) {}
        });
    }

    private TL_stars.StarGift findCatalogGiftById(long tgGiftId) {
        StarsController sc = StarsController.getInstance(currentAccount);
        if (sc != null && sc.gifts != null) {
            for (int i = 0; i < sc.gifts.size(); i++) {
                TL_stars.StarGift g = sc.gifts.get(i);
                if (g != null && g.id == tgGiftId) {
                    return g;
                }
            }
        }
        return null;
    }

    private View buildTelegramGiftRow(Context ctx, TL_stars.StarGift catalogGift, String title, String subtitle, String rightBadge, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.setBackground(Theme.getSelectorDrawable(false));
        row.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        BackupImageView stickerView = new BackupImageView(ctx);
        stickerView.setAspectFit(true);
        if (catalogGift != null && catalogGift.sticker != null) {
            TLRPC.Document doc = catalogGift.sticker;
            SvgHelper.SvgDrawable svgThumb = DocumentObject.getSvgThumb(doc, Theme.key_windowBackgroundGray, 0.25f);
            stickerView.setImage(ImageLocation.getForDocument(doc), "42_42", svgThumb, catalogGift);
        } else {
            stickerView.setImageResource(R.drawable.msg_gift_premium);
        }
        row.addView(stickerView, LayoutHelper.createLinear(40, 40, Gravity.CENTER_VERTICAL, 0, 0, 14, 0));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15.5f);
        tvTitle.setTypeface(AndroidUtilities.bold());
        tvTitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, getResourceProvider()));
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(tvTitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView tvSub = new TextView(ctx);
        tvSub.setText(subtitle);
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tvSub.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, getResourceProvider()));
        tvSub.setSingleLine(true);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(tvSub, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

        if (!TextUtils.isEmpty(rightBadge)) {
            TextView badge = new TextView(ctx);
            badge.setText(rightBadge);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
            badge.setTypeface(AndroidUtilities.bold());
            badge.setTextColor(0xFFFFFFFF);
            badge.setPadding(dp(10), dp(4), dp(10), dp(4));
            GradientDrawable pill = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xFF6366F1, 0xFF8B5CF6}
            );
            pill.setCornerRadius(dp(12));
            badge.setBackground(pill);
            row.addView(badge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 10, 0, 0, 0));
        }

        if (onClick != null) {
            row.setOnClickListener(onClick);
        }
        return row;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        limitedList.clear();
        limitedList.addAll(SuperNovaConfig.getLimitedGifts());
        Context ctx = getContext();

        // 1. Limited Gifts
        items.add(UItem.asHeader("Cheklangan (Limited) hadyalar"));
        items.add(UItem.asButton(ID_ADD_LIMITED, R.drawable.msg_gift_premium, "Cheklangan hadya sotuvga qo‘yish").accent());
        for (int i = 0; i < limitedList.size(); i++) {
            final SuperNovaConfig.LimitedGiftConfig lg = limitedList.get(i);
            String title = TextUtils.isEmpty(lg.title) ? ("Gift #" + lg.tgGiftId) : lg.title;
            String sub = "Qoldi: " + lg.remaining + "/" + lg.totalSupply + " · " + (lg.canUpgrade ? "Upgrade ochiq ✅" : "Oddiy (Upgrade yopiq)");
            String badge = lg.stars + " ⭐";
            if (ctx != null) {
                View row = buildTelegramGiftRow(ctx, findCatalogGiftById(lg.tgGiftId), title, sub, badge, v -> showEditLimitedGiftActions(lg));
                items.add(UItem.asCustom(ID_LIMITED_BASE + i, row));
            } else {
                items.add(UItem.asButton(ID_LIMITED_BASE + i, title, badge));
            }
        }
        items.add(UItem.asShadow("Cheklanmagan hadyalar doim sotuvda qoladi. Bu yerdan cheklangan hadyalarni soni va narxi bilan chiqarishingiz, darhol yoki keyinchalik Upgrade ochishingiz mumkin."));

        // 2. User Balance & Premium
        items.add(UItem.asHeader("Foydalanuvchilar balansi"));
        items.add(UItem.asButton(ID_MANAGE_BALANCE, R.drawable.settings_stars, "Balans va App Premium boshqaruvi").accent());
        items.add(UItem.asShadow("Telegram ID yoki @username orqali foydalanuvchiga SuperStars qo‘shing, ayiring yoki App Premium bering."));

        // 3. Promo Codes
        items.add(UItem.asHeader("Promo kodlar"));
        items.add(UItem.asButton(ID_ADD_PROMO, R.drawable.msg_add, "Yangi promo kod yaratish").accent());
        for (int i = 0; i < promoList.size() && i < 15; i++) {
            SuperNovaApiClient.PromoItem p = promoList.get(i);
            items.add(UItem.asButton(ID_PROMO_BASE + i, p.code, "+" + p.starsAmount + " ⭐ · " + p.usedCount + "/" + p.maxUses));
        }
        items.add(UItem.asShadow("Foydalanuvchilar SuperStars bo‘limidagi «Promo kod kiritish» tugmasi orqali promo kodni faollashtiradi."));

        // 4. Premium Gift Links
        items.add(UItem.asHeader("Premium hadya havolalari"));
        items.add(UItem.asButton(ID_LINK_1M, R.drawable.settings_premium, "1 oylik Premium havola yaratish"));
        items.add(UItem.asButton(ID_LINK_3M, R.drawable.settings_premium, "3 oylik Premium havola yaratish"));
        items.add(UItem.asButton(ID_LINK_6M, R.drawable.settings_premium, "6 oylik Premium havola yaratish"));
        items.add(UItem.asButton(ID_LINK_12M, R.drawable.settings_premium, "12 oylik Premium havola yaratish"));
        for (int i = 0; i < linkList.size() && i < 12; i++) {
            SuperNovaApiClient.GiftLinkItem l = linkList.get(i);
            items.add(UItem.asButton(ID_LINK_BASE + i, l.code + " (" + l.months + " oy)", l.claimed ? "Ishlatilgan" : "Faol · Nusxalash"));
        }
        items.add(UItem.asShadow("Yaratilgan t.me/giftcode/... havolasini istalgan chatga yuboring — SuperNova foydalanuvchisi bosganda App Premium faollashadi."));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (getContext() == null) return;
        int id = item.id;
        if (id == ID_ADD_LIMITED) {
            showPickLimitedGiftDialog();
        } else if (id == ID_ADD_PROMO) {
            showCreatePromoDialog();
        } else if (id == ID_MANAGE_BALANCE) {
            showManageBalanceDialog();
        } else if (id == ID_LINK_1M) {
            createGiftLink(1);
        } else if (id == ID_LINK_3M) {
            createGiftLink(3);
        } else if (id == ID_LINK_6M) {
            createGiftLink(6);
        } else if (id == ID_LINK_12M) {
            createGiftLink(12);
        } else if (id >= ID_LIMITED_BASE && id < ID_LIMITED_BASE + limitedList.size()) {
            showEditLimitedGiftActions(limitedList.get(id - ID_LIMITED_BASE));
        } else if (id >= ID_PROMO_BASE && id < ID_PROMO_BASE + promoList.size()) {
            SuperNovaApiClient.PromoItem p = promoList.get(id - ID_PROMO_BASE);
            copyToClipboard(p.code, "Promo kod nusxalandi: " + p.code);
        } else if (id >= ID_LINK_BASE && id < ID_LINK_BASE + linkList.size()) {
            SuperNovaApiClient.GiftLinkItem l = linkList.get(id - ID_LINK_BASE);
            copyToClipboard(l.url, "Havola nusxalandi: " + l.url);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void showPickLimitedGiftDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        StarsController sc = StarsController.getInstance(currentAccount);
        sc.loadStarGifts();
        final List<TL_stars.StarGift> candidates = new ArrayList<>();
        if (sc.gifts != null) {
            for (TL_stars.StarGift g : sc.gifts) {
                if (g != null && g.limited) {
                    candidates.add(g);
                }
            }
            if (candidates.isEmpty()) {
                candidates.addAll(sc.gifts);
            }
        }
        if (candidates.isEmpty()) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, "Gift katalogi hali yuklanmoqda, birozdan so‘ng qayta bosing").show();
            return;
        }

        BottomSheet sheet = new BottomSheet(ctx, false, getResourceProvider());
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, dp(12), 0, dp(16));

        TextView header = new TextView(ctx);
        header.setText("Cheklangan hadya tanlang");
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        header.setPadding(dp(20), dp(4), dp(20), dp(4));
        root.addView(header);

        TextView hint = new TextView(ctx);
        hint.setText("Hadya ustiga bosing — narxi, soni va Upgrade holatini belgilab sotuvga chiqarasiz:");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, getResourceProvider()));
        hint.setPadding(dp(20), 0, dp(20), dp(12));
        root.addView(hint);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        int count = Math.min(candidates.size(), 45);
        for (int i = 0; i < count; i++) {
            final TL_stars.StarGift g = candidates.get(i);
            String name = !TextUtils.isEmpty(g.title) ? g.title : ("Limited Gift #" + (i + 1));
            String sub = "ID: " + g.id + (g.limited ? " · Cheklangan" : " · Standart");
            View row = buildTelegramGiftRow(ctx, g, name, sub, g.stars + " ⭐", v -> {
                sheet.dismiss();
                showConfigureLimitedGiftDialog(g, null);
            });
            list.addView(row);
            if (i < count - 1) {
                View div = new View(ctx);
                div.setBackgroundColor(Theme.getColor(Theme.key_divider, getResourceProvider()));
                list.addView(div, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 70, 0, 16, 0));
            }
        }
        scroll.addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, dp(420)));

        sheet.setCustomView(root);
        showDialog(sheet);
    }

    private void showConfigureLimitedGiftDialog(TL_stars.StarGift catalogGift, SuperNovaConfig.LimitedGiftConfig existing) {
        Context ctx = getContext();
        if (ctx == null) return;
        final long tgGiftId = existing != null ? existing.tgGiftId : catalogGift.id;
        String defTitle = existing != null && !TextUtils.isEmpty(existing.title)
                ? existing.title
                : (catalogGift != null && !TextUtils.isEmpty(catalogGift.title) ? catalogGift.title : "Limited Gift");

        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(22), dp(8), dp(22), dp(8));

        EditTextBoldCursor etTitle = makeField(ctx, "Nomi", defTitle, InputType.TYPE_CLASS_TEXT);
        EditTextBoldCursor etStars = makeField(ctx, "Narxi (SuperStars)", String.valueOf(existing != null ? existing.stars : Math.max(50L, catalogGift != null ? catalogGift.stars : 100L)), InputType.TYPE_CLASS_NUMBER);
        EditTextBoldCursor etSupply = makeField(ctx, "Soni (Supply)", String.valueOf(existing != null ? existing.totalSupply : 100), InputType.TYPE_CLASS_NUMBER);
        EditTextBoldCursor etUpgStars = makeField(ctx, "Upgrade narxi (SuperStars)", String.valueOf(existing != null && existing.upgradeStars > 0 ? existing.upgradeStars : 25), InputType.TYPE_CLASS_NUMBER);

        CheckBox cbUpgrade = new CheckBox(ctx);
        cbUpgrade.setText("Darhol Upgrade (Kolleksiya) bilan chiqarish");
        cbUpgrade.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        cbUpgrade.setChecked(existing != null && existing.canUpgrade);

        form.addView(etTitle);
        form.addView(etStars);
        form.addView(etSupply);
        form.addView(etUpgStars);
        form.addView(cbUpgrade, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

        AlertDialog.Builder b = new AlertDialog.Builder(ctx, getResourceProvider());
        b.setTitle(existing != null ? "Cheklangan hadyani tahrirlash" : "Sotuvga qo‘yish");
        b.setView(form);
        b.setNegativeButton("Bekor qilish", null);
        b.setPositiveButton("Saqlash", (d, w) -> {
            String title = etTitle.getText() != null ? etTitle.getText().toString().trim() : defTitle;
            long stars = parseLongSafe(etStars, 100L);
            int supply = (int) Math.max(1L, parseLongSafe(etSupply, 100L));
            long upgStars = Math.max(25L, parseLongSafe(etUpgStars, 25L));
            boolean canUpg = cbUpgrade.isChecked();

            SuperNovaApiClient.adminSaveLimitedGift(currentAccount, tgGiftId, title, stars, supply, canUpg, upgStars, new SuperNovaApiClient.Callback<SuperNovaConfig.LimitedGiftConfig>() {
                @Override
                public void onSuccess(SuperNovaConfig.LimitedGiftConfig data) {
                    StarsController sc = StarsController.getInstance(currentAccount);
                    if (sc.gifts != null) {
                        SuperNovaGiftsBridge.applyAdminLimitedGiftsToCatalog(sc.gifts, sc.sortedGifts, sc.birthdaySortedGifts);
                    }
                    if (listView != null && listView.adapter != null) listView.adapter.update(true);
                    BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.star_premium_2, "Cheklangan hadya sotuvga qo‘yildi!").show();
                }

                @Override
                public void onError(String error) {
                    BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.error, "Xatolik: " + error).show();
                }
            });
        });
        showDialog(b.create());
    }

    private void showEditLimitedGiftActions(SuperNovaConfig.LimitedGiftConfig lg) {
        Context ctx = getContext();
        if (ctx == null || lg == null) return;
        CharSequence[] opts = new CharSequence[]{
                lg.canUpgrade ? "Upgrade’ni yopish (faqat oddiy)" : "Upgrade (Kolleksiya) ni ochish",
                "Narx va sonini tahrirlash",
                "Sotuvdan olib tashlash"
        };
        AlertDialog.Builder b = new AlertDialog.Builder(ctx, getResourceProvider());
        b.setTitle((TextUtils.isEmpty(lg.title) ? "Limited Gift" : lg.title) + " (" + lg.remaining + "/" + lg.totalSupply + ")");
        b.setItems(opts, (d, which) -> {
            if (which == 0) {
                boolean next = !lg.canUpgrade;
                SuperNovaApiClient.adminToggleLimitedUpgrade(currentAccount, lg.tgGiftId, next, lg.upgradeStars > 0 ? lg.upgradeStars : 25L, new SuperNovaApiClient.Callback<Boolean>() {
                    @Override
                    public void onSuccess(Boolean res) {
                        StarsController sc = StarsController.getInstance(currentAccount);
                        if (sc.gifts != null) {
                            SuperNovaGiftsBridge.applyAdminLimitedGiftsToCatalog(sc.gifts, sc.sortedGifts, sc.birthdaySortedGifts);
                        }
                        if (listView != null && listView.adapter != null) listView.adapter.update(true);
                        BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.star_premium_2, next ? "Upgrade ochildi! Barcha egalar endi yuksaltira oladi." : "Upgrade yopildi.").show();
                    }

                    @Override
                    public void onError(String error) {
                        BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.error, "Xatolik: " + error).show();
                    }
                });
            } else if (which == 1) {
                showConfigureLimitedGiftDialog(null, lg);
            } else if (which == 2) {
                SuperNovaApiClient.adminDeleteLimitedGift(currentAccount, lg.tgGiftId, new SuperNovaApiClient.Callback<Boolean>() {
                    @Override
                    public void onSuccess(Boolean res) {
                        if (listView != null && listView.adapter != null) listView.adapter.update(true);
                        BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.star_premium_2, "Hadya sotuvdan olib tashlandi").show();
                    }

                    @Override
                    public void onError(String error) {
                        BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.error, "Xatolik: " + error).show();
                    }
                });
            }
        });
        b.setNegativeButton("Yopish", null);
        showDialog(b.create());
    }

    private void showCreatePromoDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(22), dp(8), dp(22), dp(8));

        EditTextBoldCursor etCode = makeField(ctx, "Promo kod (masalan: NOVA500)", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        EditTextBoldCursor etStars = makeField(ctx, "SuperStars miqdori", "500", InputType.TYPE_CLASS_NUMBER);
        EditTextBoldCursor etUses = makeField(ctx, "Maksimal foydalanuvchilar soni", "10", InputType.TYPE_CLASS_NUMBER);

        form.addView(etCode);
        form.addView(etStars);
        form.addView(etUses);

        AlertDialog.Builder b = new AlertDialog.Builder(ctx, getResourceProvider());
        b.setTitle("Yangi promo kod yaratish");
        b.setView(form);
        b.setNegativeButton("Bekor qilish", null);
        b.setPositiveButton("Yaratish", (d, w) -> {
            String code = etCode.getText() != null ? etCode.getText().toString().trim() : "";
            long stars = parseLongSafe(etStars, 500L);
            int uses = (int) Math.max(1L, parseLongSafe(etUses, 10L));
            if (code.length() < 3) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.error, "Kod kamida 3 ta belgidan iborat bo‘lsin").show();
                return;
            }
            SuperNovaApiClient.adminCreatePromo(currentAccount, code, stars, uses, new SuperNovaApiClient.Callback<SuperNovaApiClient.PromoItem>() {
                @Override
                public void onSuccess(SuperNovaApiClient.PromoItem data) {
                    promoList.add(0, data);
                    if (listView != null && listView.adapter != null) listView.adapter.update(true);
                    copyToClipboard(data.code, "Promo kod yaratildi va nusxalandi: " + data.code);
                }

                @Override
                public void onError(String error) {
                    BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.error, "Xatolik: " + error).show();
                }
            });
        });
        showDialog(b.create());
    }

    private void showManageBalanceDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(22), dp(8), dp(22), dp(8));

        EditTextBoldCursor etTarget = makeField(ctx, "Telegram ID yoki @username", String.valueOf(UserConfig.getInstance(currentAccount).getClientUserId()), InputType.TYPE_CLASS_TEXT);
        EditTextBoldCursor etDelta = makeField(ctx, "Miqdor (+ qo‘shish, - ayirish)", "1000", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);

        CheckBox cbPrem = new CheckBox(ctx);
        cbPrem.setText("App Premium berish (belgilansa yoqiladi)");
        cbPrem.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));

        form.addView(etTarget);
        form.addView(etDelta);
        form.addView(cbPrem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

        AlertDialog.Builder b = new AlertDialog.Builder(ctx, getResourceProvider());
        b.setTitle("Foydalanuvchi balansini boshqarish");
        b.setView(form);
        b.setNegativeButton("Bekor qilish", null);
        b.setPositiveButton("Saqlash", (d, w) -> {
            String target = etTarget.getText() != null ? etTarget.getText().toString().trim() : "";
            long delta = parseLongSafe(etDelta, 0L);
            Boolean setPrem = cbPrem.isChecked() ? Boolean.TRUE : null;
            if (TextUtils.isEmpty(target)) return;
            SuperNovaApiClient.adminAdjustUserBalance(currentAccount, target, delta, setPrem, new SuperNovaApiClient.Callback<SuperNovaApiClient.AdminUserBalanceResult>() {
                @Override
                public void onSuccess(SuperNovaApiClient.AdminUserBalanceResult data) {
                    BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.star_premium_2, "ID " + data.telegramId + " · Yangi balans: " + data.superstarsBalance + " ⭐").show();
                }

                @Override
                public void onError(String error) {
                    BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.error, "Foydalanuvchi topilmadi yoki xato: " + error).show();
                }
            });
        });
        showDialog(b.create());
    }

    private void createGiftLink(int months) {
        SuperNovaApiClient.adminCreateGiftLink(currentAccount, months, new SuperNovaApiClient.Callback<SuperNovaApiClient.GiftLinkItem>() {
            @Override
            public void onSuccess(SuperNovaApiClient.GiftLinkItem data) {
                linkList.add(0, data);
                if (listView != null && listView.adapter != null) listView.adapter.update(true);
                copyToClipboard(data.url, months + " oylik Premium havolasi nusxalandi!");
            }

            @Override
            public void onError(String error) {
                BulletinFactory.of(SuperNovaAdminActivity.this).createSimpleBulletin(R.raw.error, "Xatolik: " + error).show();
            }
        });
    }

    private EditTextBoldCursor makeField(Context ctx, String hint, String defVal, int inputType) {
        EditTextBoldCursor et = new EditTextBoldCursor(ctx);
        et.setHint(hint);
        et.setText(defVal);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        et.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        et.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, getResourceProvider()));
        et.setLayoutParams(LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 6));
        return et;
    }

    private long parseLongSafe(EditTextBoldCursor et, long fallback) {
        try {
            String s = et.getText() != null ? et.getText().toString().trim() : "";
            return Long.parseLong(s);
        } catch (Exception e) {
            return fallback;
        }
    }

    private void copyToClipboard(String text, String toastMsg) {
        try {
            Context ctx = getContext();
            if (ctx != null) {
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("SuperNova", text));
                }
            }
            BulletinFactory.of(this).createSimpleBulletin(R.raw.star_premium_2, toastMsg).show();
        } catch (Exception ignore) {
        }
    }
}
