package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.PhoneFormat.PhoneFormat;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.supernova.SuperNovaApiClient;
import org.telegram.messenger.supernova.SuperNovaConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.FireworksOverlay;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Stars.StarsIntroActivity;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SuperNovaAnonymousNumbersActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final long PRICE_STARS = 100000L;
    private static final String[] PREFIXES = new String[]{"000", "999", "888"};

    private FrameLayout rootLayout;
    private ScrollView scrollView;
    private LinearLayout contentLayout;
    private LinearLayout ownedContainer;
    private TextView balancePillView;
    private FireworksOverlay fireworksOverlay;
    private RadialProgressView loadingProgress;

    private final List<SuperNovaConfig.AnonymousNumberData> ownedNumbers = new ArrayList<>();
    private String activeDigits = "";
    private boolean loading = false;
    private boolean selecting = false;

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.starBalanceUpdated);
        getNotificationCenter().addObserver(this, NotificationCenter.mainUserInfoChanged);
        long myId = UserConfig.getInstance(currentAccount).getClientUserId();
        activeDigits = SuperNovaConfig.getActiveAnonymousNumberDigits(myId);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.starBalanceUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.mainUserInfoChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.starBalanceUpdated) {
            updateBalancePill();
        } else if (id == NotificationCenter.mainUserInfoChanged) {
            long myId = UserConfig.getInstance(currentAccount).getClientUserId();
            activeDigits = SuperNovaConfig.getActiveAnonymousNumberDigits(myId);
            rebuildOwnedList();
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Anonim raqam");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        balancePillView = new TextView(context);
        balancePillView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        balancePillView.setTypeface(AndroidUtilities.bold());
        balancePillView.setTextColor(Theme.getColor(Theme.key_actionBarDefaultTitle));
        balancePillView.setGravity(Gravity.CENTER);
        balancePillView.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Theme.multAlpha(Theme.getColor(Theme.key_actionBarDefaultTitle), 0.14f));
        pillBg.setCornerRadius(dp(14));
        balancePillView.setBackground(pillBg);
        actionBar.addView(balancePillView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
        updateBalancePill();

        rootLayout = new FrameLayout(context);
        rootLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setClipToPadding(false);
        rootLayout.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        contentLayout = new LinearLayout(context);
        contentLayout.setOrientation(LinearLayout.VERTICAL);
        contentLayout.setPadding(dp(16), dp(16), dp(16), dp(32));
        scrollView.addView(contentLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        buildHeroHeader(context);
        buildPrefixShopSection(context);
        buildOwnedNumbersSection(context);

        fireworksOverlay = new FireworksOverlay(context);
        rootLayout.addView(fireworksOverlay, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        fragmentView = rootLayout;
        loadNumbersFromServer();
        return fragmentView;
    }

    private void updateBalancePill() {
        if (balancePillView == null) return;
        long myId = UserConfig.getInstance(currentAccount).getClientUserId();
        long bal = SuperNovaConfig.getSuperStarsBalance(myId);
        balancePillView.setText(StarsIntroActivity.replaceStars("XTR " + LocaleController.formatNumber(bal, ','), 0.85f));
    }

    private void buildHeroHeader(Context context) {
        LinearLayout hero = new LinearLayout(context);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(12), dp(8), dp(12), dp(18));

        FrameLayout circle = new FrameLayout(context);
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF39A0FF, 0xFF6B5BFF}
        );
        grad.setShape(GradientDrawable.OVAL);
        circle.setBackground(grad);
        ScaleStateListAnimator.apply(circle, 0.06f, 1.4f);

        RLottieImageView lottie = new RLottieImageView(context);
        lottie.setScaleType(ImageView.ScaleType.CENTER);
        lottie.setAnimation(R.raw.fragment, 78, 78);
        lottie.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
        lottie.setTranslationY(dp(2));
        lottie.playAnimation();
        circle.addView(lottie, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        circle.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            lottie.setProgress(0f);
            lottie.playAnimation();
        });
        hero.addView(circle, LayoutHelper.createLinear(84, 84, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 14));

        TextView title = new TextView(context);
        title.setText("Anonim raqamlar");
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        title.setGravity(Gravity.CENTER);
        hero.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

        TextView subtitle = new TextView(context);
        subtitle.setText("Noyob +000, +999 va +888 anonim raqamlarni SuperStars evaziga sotib oling. Har bir raqam 4 tadan 10 tagacha raqamdan iborat bo‘lib, tasodifiy tarzda beriladi va profilingizga joylanadi.");
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        subtitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setLineSpacing(dp(2), 1f);
        hero.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        contentLayout.addView(hero, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private void buildPrefixShopSection(Context context) {
        TextView header = makeSectionHeader(context, "SOTUVDAGI ANONIM RAQAMLAR");
        contentLayout.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 4, 4, 8));

        LinearLayout card = makeRoundedCard(context);
        for (int i = 0; i < PREFIXES.length; i++) {
            final String prefix = PREFIXES[i];
            View row = makePrefixOfferRow(context, prefix, i < PREFIXES.length - 1);
            card.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        contentLayout.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        TextView hint = new TextView(context);
        hint.setText("Prefiksni tanlang — tizim tasodifiy 4–10 xonali noyob raqam (masalan, +9990, +99901, +888 0421) ajratadi.");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        hint.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        hint.setPadding(dp(8), 0, dp(8), dp(18));
        contentLayout.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private View makePrefixOfferRow(Context context, String prefix, boolean showDivider) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(13), dp(14), dp(13));
        row.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL));
        ScaleStateListAnimator.apply(row, 0.02f, 1.2f);

        // Cosmic gradient badge with prefix text
        int[] colors = getPrefixColors(prefix);
        FrameLayout badge = new FrameLayout(context);
        GradientDrawable badgeBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        badgeBg.setCornerRadius(dp(14));
        badge.setBackground(badgeBg);

        TextView badgeText = new TextView(context);
        badgeText.setText("+" + prefix);
        badgeText.setTextColor(Color.WHITE);
        badgeText.setTypeface(AndroidUtilities.bold());
        badgeText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        badgeText.setGravity(Gravity.CENTER);
        badge.addView(badgeText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        row.addView(badge, LayoutHelper.createLinear(54, 44, Gravity.CENTER_VERTICAL, 0, 0, 14, 0));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView nameView = new TextView(context);
        nameView.setText("+" + prefix + " Anonim raqam");
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        nameView.setTypeface(AndroidUtilities.bold());
        nameView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        texts.addView(nameView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView descView = new TextView(context);
        descView.setText("4–10 raqamli random noyob raqam");
        descView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        descView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        texts.addView(descView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 0, 0, 10, 0));

        // Price pill
        TextView pricePill = new TextView(context);
        pricePill.setText(StarsIntroActivity.replaceStars("XTR " + LocaleController.formatNumber(PRICE_STARS, ','), 0.85f));
        pricePill.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        pricePill.setTypeface(AndroidUtilities.bold());
        pricePill.setTextColor(Color.WHITE);
        pricePill.setGravity(Gravity.CENTER);
        pricePill.setPadding(dp(11), dp(6), dp(11), dp(6));
        GradientDrawable priceBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        priceBg.setCornerRadius(dp(16));
        pricePill.setBackground(priceBg);
        row.addView(pricePill, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL));

        row.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            openConfirmBuySheet(prefix);
        });

        container.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (showDivider) {
            View div = new View(context);
            div.setBackgroundColor(Theme.getColor(Theme.key_divider));
            container.addView(div, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 82, 0, 0, 0));
        }

        return container;
    }

    private void buildOwnedNumbersSection(Context context) {
        TextView header = makeSectionHeader(context, "MENING ANONIM RAQAMLARIM");
        contentLayout.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 4, 4, 8));

        FrameLayout wrapper = new FrameLayout(context);
        ownedContainer = makeRoundedCard(context);
        wrapper.addView(ownedContainer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        loadingProgress = new RadialProgressView(context);
        loadingProgress.setSize(dp(26));
        loadingProgress.setVisibility(View.GONE);
        wrapper.addView(loadingProgress, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 0, 18, 0, 18));

        contentLayout.addView(wrapper, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        TextView foot = new TextView(context);
        foot.setText("Bir nechta anonim raqamingiz bo‘lsa, istalgan bittasini tanlab profilingizda ko‘rsatishingiz mumkin. Nusxa olish uchun raqam ustida bosib turing.");
        foot.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        foot.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        foot.setPadding(dp(8), 0, dp(8), dp(12));
        contentLayout.addView(foot, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        rebuildOwnedList();
    }

    private void loadNumbersFromServer() {
        if (loading) return;
        loading = true;
        if (loadingProgress != null && ownedNumbers.isEmpty()) {
            loadingProgress.setVisibility(View.VISIBLE);
        }
        SuperNovaApiClient.getMyAnonymousNumbers(currentAccount, new SuperNovaApiClient.Callback<SuperNovaApiClient.AnonymousNumbersResponse>() {
            @Override
            public void onSuccess(SuperNovaApiClient.AnonymousNumbersResponse res) {
                loading = false;
                if (loadingProgress != null) loadingProgress.setVisibility(View.GONE);
                ownedNumbers.clear();
                if (res != null) {
                    activeDigits = res.activeNumber != null ? res.activeNumber : "";
                    if (res.numbers != null) {
                        ownedNumbers.addAll(res.numbers);
                    }
                }
                updateBalancePill();
                rebuildOwnedList();
            }

            @Override
            public void onError(String error) {
                loading = false;
                if (loadingProgress != null) loadingProgress.setVisibility(View.GONE);
                rebuildOwnedList();
            }
        });
    }

    private void rebuildOwnedList() {
        if (ownedContainer == null || getContext() == null) return;
        Context context = getContext();
        ownedContainer.removeAllViews();

        TLRPC.User me = UserConfig.getInstance(currentAccount).getCurrentUser();
        String realPhone = (me != null && !TextUtils.isEmpty(me.phone))
                ? PhoneFormat.getInstance().format("+" + me.phone)
                : "Oddiy telefon raqam";

        // Option 0: Real phone number
        boolean realSelected = TextUtils.isEmpty(activeDigits);
        ownedContainer.addView(makeOwnedNumberRow(
                context,
                null,
                realPhone,
                realSelected ? "Profilda oddiy raqamingiz ko‘rinmoqda" : "Oddiy telefon raqamga qaytish",
                realSelected,
                !ownedNumbers.isEmpty()
        ), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (ownedNumbers.isEmpty() && !loading) {
            TextView empty = new TextView(context);
            empty.setText("Hozircha sotib olingan anonim raqamingiz yo‘q. Yuqoridan +000, +999 yoki +888 tanlab xarid qiling.");
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            empty.setPadding(dp(16), dp(12), dp(16), dp(16));
            ownedContainer.addView(empty, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            return;
        }

        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
        for (int i = 0; i < ownedNumbers.size(); i++) {
            SuperNovaConfig.AnonymousNumberData nd = ownedNumbers.get(i);
            boolean isActive = !TextUtils.isEmpty(activeDigits) && activeDigits.equals(nd.digits);
            String dateStr = nd.purchasedAt > 0 ? sdf.format(new Date(nd.purchasedAt)) : "";
            String sub = isActive
                    ? "Faol • Profilda ko‘rinmoqda" + (TextUtils.isEmpty(dateStr) ? "" : " • " + dateStr)
                    : "Profilga joylash uchun bosing" + (TextUtils.isEmpty(dateStr) ? "" : " • " + dateStr);
            String title = !TextUtils.isEmpty(nd.formatted) ? nd.formatted : SuperNovaConfig.formatAnonymousNumber(nd.digits);
            ownedContainer.addView(makeOwnedNumberRow(
                    context,
                    nd,
                    title,
                    sub,
                    isActive,
                    i < ownedNumbers.size() - 1
            ), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
    }

    private View makeOwnedNumberRow(Context context, SuperNovaConfig.AnonymousNumberData data, String title, String subtitle, boolean checked, boolean showDivider) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL));

        FrameLayout iconBox = new FrameLayout(context);
        if (data != null) {
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, getPrefixColors(data.prefix));
            bg.setCornerRadius(dp(12));
            iconBox.setBackground(bg);
            TextView tv = new TextView(context);
            tv.setText("+" + (TextUtils.isEmpty(data.prefix) ? "888" : data.prefix));
            tv.setTextColor(Color.WHITE);
            tv.setTypeface(AndroidUtilities.bold());
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
            tv.setGravity(Gravity.CENTER);
            iconBox.addView(tv, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        } else {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText), 0.16f));
            bg.setCornerRadius(dp(12));
            iconBox.setBackground(bg);
            ImageView iv = new ImageView(context);
            iv.setImageResource(R.drawable.msg_calls);
            iv.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText), PorterDuff.Mode.SRC_IN));
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iconBox.addView(iv, LayoutHelper.createFrame(22, 22, Gravity.CENTER));
        }
        row.addView(iconBox, LayoutHelper.createLinear(42, 42, Gravity.CENTER_VERTICAL, 0, 0, 12, 0));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15.5f);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        texts.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView subView = new TextView(context);
        subView.setText(subtitle);
        subView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        subView.setTextColor(checked
                ? Theme.getColor(Theme.key_windowBackgroundWhiteValueText)
                : Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        texts.addView(subView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 0, 0, 10, 0));

        CheckBox2 checkBox = new CheckBox2(context, 22, resourceProvider);
        checkBox.setColor(Theme.key_radioBackgroundChecked, Theme.key_windowBackgroundWhite, Theme.key_checkboxCheck);
        checkBox.setDrawUnchecked(true);
        checkBox.setDrawBackgroundAsArc(10);
        checkBox.setChecked(checked, false);
        row.addView(checkBox, LayoutHelper.createLinear(24, 24, Gravity.CENTER_VERTICAL));

        row.setOnClickListener(v -> {
            if (selecting) return;
            String targetDigits = data != null ? data.digits : "";
            if (TextUtils.equals(activeDigits, targetDigits)) {
                if (data != null) {
                    AndroidUtilities.addToClipboard(title);
                    BulletinFactory.of(this).createCopyBulletin(getString(R.string.PhoneCopied)).show();
                }
                return;
            }
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            selecting = true;
            SuperNovaApiClient.selectAnonymousNumber(currentAccount, targetDigits, new SuperNovaApiClient.Callback<SuperNovaConfig.AnonymousNumberData>() {
                @Override
                public void onSuccess(SuperNovaConfig.AnonymousNumberData meta) {
                    selecting = false;
                    activeDigits = targetDigits;
                    rebuildOwnedList();
                    if (TextUtils.isEmpty(targetDigits)) {
                        BulletinFactory.of(SuperNovaAnonymousNumbersActivity.this)
                                .createSimpleBulletin(R.raw.contact_check, "Oddiy telefon raqamingiz tiklandi")
                                .show();
                    } else {
                        BulletinFactory.of(SuperNovaAnonymousNumbersActivity.this)
                                .createSimpleBulletin(R.raw.contact_check, title + " profilga joylandi!")
                                .show();
                    }
                }

                @Override
                public void onError(String error) {
                    selecting = false;
                    BulletinFactory.of(SuperNovaAnonymousNumbersActivity.this)
                            .createErrorBulletin("Xatolik yuz berdi: " + error)
                            .show();
                }
            });
        });

        if (data != null) {
            row.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                AndroidUtilities.addToClipboard(title);
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.PhoneCopied)).show();
                return true;
            });
        }

        container.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        if (showDivider) {
            View div = new View(context);
            div.setBackgroundColor(Theme.getColor(Theme.key_divider));
            container.addView(div, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 68, 0, 0, 0));
        }
        return container;
    }

    private void openConfirmBuySheet(String prefix) {
        Context context = getContext();
        if (context == null) return;

        BottomSheet sheet = new BottomSheet(context, false, resourceProvider);
        sheet.fixNavigationBarKey(Theme.key_dialogBackground);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(12), dp(20), dp(16));
        layout.setGravity(Gravity.CENTER_HORIZONTAL);

        int[] colors = getPrefixColors(prefix);
        FrameLayout circle = new FrameLayout(context);
        GradientDrawable circleBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        circleBg.setShape(GradientDrawable.OVAL);
        circle.setBackground(circleBg);

        RLottieImageView lottie = new RLottieImageView(context);
        lottie.setScaleType(ImageView.ScaleType.CENTER);
        lottie.setAnimation(R.raw.fragment, 74, 74);
        lottie.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
        lottie.setTranslationY(dp(2));
        lottie.playAnimation();
        circle.addView(lottie, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        layout.addView(circle, LayoutHelper.createLinear(80, 80, Gravity.CENTER_HORIZONTAL, 0, 6, 0, 14));

        TextView title = new TextView(context);
        title.setText("+" + prefix + " Anonim raqam");
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        title.setGravity(Gravity.CENTER);
        layout.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        TextView sample = new TextView(context);
        sample.setText("+" + prefix + " ••••••");
        sample.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        sample.setTypeface(AndroidUtilities.bold());
        sample.setTextColor(colors[0]);
        sample.setGravity(Gravity.CENTER);
        sample.setPadding(dp(16), dp(6), dp(16), dp(6));
        GradientDrawable sampleBg = new GradientDrawable();
        sampleBg.setColor(Theme.multAlpha(colors[0], 0.12f));
        sampleBg.setCornerRadius(dp(12));
        sample.setBackground(sampleBg);
        layout.addView(sample, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 12));

        TextView desc = new TextView(context);
        desc.setText("Sotib olingandan so‘ng tizim 4 tadan 10 tagacha raqamdan iborat noyob random +" + prefix + " raqamni sizga biriktiradi. Keyin uni istalgan vaqtda profilingizga joylashingiz mumkin.");
        desc.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        desc.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourceProvider));
        desc.setGravity(Gravity.CENTER);
        desc.setLineSpacing(dp(2), 1f);
        layout.addView(desc, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 14));

        long myId = UserConfig.getInstance(currentAccount).getClientUserId();
        long curBal = SuperNovaConfig.getSuperStarsBalance(myId);
        TextView balText = new TextView(context);
        balText.setText(StarsIntroActivity.replaceStars("Balansingiz: XTR " + LocaleController.formatNumber(curBal, ','), 0.85f));
        balText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        balText.setTypeface(AndroidUtilities.bold());
        balText.setTextColor(curBal >= PRICE_STARS
                ? Theme.getColor(Theme.key_windowBackgroundWhiteValueText, resourceProvider)
                : Theme.getColor(Theme.key_text_RedBold, resourceProvider));
        balText.setGravity(Gravity.CENTER);
        layout.addView(balText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 16));

        ButtonWithCounterView buyBtn = new ButtonWithCounterView(context, resourceProvider).setRound();
        buyBtn.setText(StarsIntroActivity.replaceStars("Sotib olish — XTR " + LocaleController.formatNumber(PRICE_STARS, ','), 0.9f), false);
        buyBtn.setOnClickListener(v -> {
            if (buyBtn.isLoading()) return;
            long latestBal = SuperNovaConfig.getSuperStarsBalance(myId);
            if (latestBal < PRICE_STARS) {
                BulletinFactory.of(sheet.getContainer(), resourceProvider)
                        .createErrorBulletin("SuperStars yetarli emas (100,000 ⭐ kerak)")
                        .show();
                return;
            }
            buyBtn.setLoading(true);
            SuperNovaApiClient.buyAnonymousNumber(currentAccount, prefix, new SuperNovaApiClient.Callback<SuperNovaApiClient.BuyAnonymousNumberResult>() {
                @Override
                public void onSuccess(SuperNovaApiClient.BuyAnonymousNumberResult result) {
                    buyBtn.setLoading(false);
                    sheet.dismiss();
                    if (result != null && result.number != null) {
                        ownedNumbers.add(0, result.number);
                        updateBalancePill();
                        rebuildOwnedList();
                        if (fireworksOverlay != null) {
                            fireworksOverlay.start(true);
                        }
                        openRevealNumberSheet(result.number);
                    }
                }

                @Override
                public void onError(String error) {
                    buyBtn.setLoading(false);
                    String msg = (error != null && error.contains("insufficient_superstars"))
                            ? "SuperStars balansingiz yetarli emas"
                            : "Sotib olishda xatolik yuz berdi";
                    BulletinFactory.of(sheet.getContainer(), resourceProvider)
                            .createErrorBulletin(msg)
                            .show();
                }
            });
        });
        layout.addView(buyBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 0, 0, 8));

        ButtonWithCounterView cancelBtn = new ButtonWithCounterView(context, resourceProvider).setRound().setNeutral();
        cancelBtn.setText(getString(R.string.Cancel), false);
        cancelBtn.setOnClickListener(v -> sheet.dismiss());
        layout.addView(cancelBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        sheet.setCustomView(layout);
        sheet.show();
    }

    private void openRevealNumberSheet(SuperNovaConfig.AnonymousNumberData data) {
        Context context = getContext();
        if (context == null || data == null) return;

        BottomSheet sheet = new BottomSheet(context, false, resourceProvider);
        sheet.fixNavigationBarKey(Theme.key_dialogBackground);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(14), dp(20), dp(16));
        layout.setGravity(Gravity.CENTER_HORIZONTAL);

        int[] colors = getPrefixColors(data.prefix);
        FrameLayout circle = new FrameLayout(context);
        GradientDrawable circleBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        circleBg.setShape(GradientDrawable.OVAL);
        circle.setBackground(circleBg);

        RLottieImageView lottie = new RLottieImageView(context);
        lottie.setScaleType(ImageView.ScaleType.CENTER);
        lottie.setAnimation(R.raw.fragment, 78, 78);
        lottie.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
        lottie.setTranslationY(dp(2));
        lottie.playAnimation();
        circle.addView(lottie, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        layout.addView(circle, LayoutHelper.createLinear(84, 84, Gravity.CENTER_HORIZONTAL, 0, 4, 0, 14));

        TextView congrats = new TextView(context);
        congrats.setText("Tabriklaymiz!");
        congrats.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        congrats.setTypeface(AndroidUtilities.bold());
        congrats.setTextColor(colors[0]);
        congrats.setGravity(Gravity.CENTER);
        layout.addView(congrats, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 4));

        String formatted = !TextUtils.isEmpty(data.formatted) ? data.formatted : SuperNovaConfig.formatAnonymousNumber(data.digits);
        TextView numberView = new TextView(context);
        numberView.setText(formatted);
        numberView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 28);
        numberView.setTypeface(AndroidUtilities.bold());
        numberView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        numberView.setGravity(Gravity.CENTER);
        numberView.setScaleX(0.5f);
        numberView.setScaleY(0.5f);
        numberView.setAlpha(0f);
        numberView.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420).setInterpolator(new OvershootInterpolator(1.6f)).start();
        layout.addView(numberView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        TextView info = new TextView(context);
        info.setText("Ushbu noyob anonim raqam endi sizga tegishli! Uni hoziroq profilingizga joylashingiz mumkin.");
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        info.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourceProvider));
        info.setGravity(Gravity.CENTER);
        info.setLineSpacing(dp(2), 1f);
        layout.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 18));

        ButtonWithCounterView equipBtn = new ButtonWithCounterView(context, resourceProvider).setRound();
        equipBtn.setText("Profilga joylash", false);
        equipBtn.setOnClickListener(v -> {
            if (equipBtn.isLoading()) return;
            equipBtn.setLoading(true);
            SuperNovaApiClient.selectAnonymousNumber(currentAccount, data.digits, new SuperNovaApiClient.Callback<SuperNovaConfig.AnonymousNumberData>() {
                @Override
                public void onSuccess(SuperNovaConfig.AnonymousNumberData meta) {
                    equipBtn.setLoading(false);
                    activeDigits = data.digits;
                    rebuildOwnedList();
                    sheet.dismiss();
                    BulletinFactory.of(SuperNovaAnonymousNumbersActivity.this)
                            .createSimpleBulletin(R.raw.contact_check, formatted + " profilga joylandi!")
                            .show();
                }

                @Override
                public void onError(String error) {
                    equipBtn.setLoading(false);
                    BulletinFactory.of(sheet.getContainer(), resourceProvider)
                            .createErrorBulletin("Xatolik: " + error)
                            .show();
                }
            });
        });
        layout.addView(equipBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 0, 0, 8));

        ButtonWithCounterView copyBtn = new ButtonWithCounterView(context, resourceProvider).setRound().setNeutral();
        copyBtn.setText("Nusxa olish", false);
        copyBtn.setOnClickListener(v -> {
            AndroidUtilities.addToClipboard(formatted);
            BulletinFactory.of(sheet.getContainer(), resourceProvider)
                    .createCopyBulletin(getString(R.string.PhoneCopied))
                    .show();
        });
        layout.addView(copyBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        sheet.setCustomView(layout);
        sheet.show();
    }

    /**
     * Telegram Fragment-style info BottomSheet shown when tapping an anonymous number on any SuperNova profile.
     */
    public static void openInfoBottomSheet(Context context, TLRPC.User owner, SuperNovaConfig.AnonymousNumberData data, Theme.ResourcesProvider resourcesProvider) {
        if (context == null || data == null) return;
        BottomSheet sheet = new BottomSheet(context, false, resourcesProvider);
        sheet.fixNavigationBarKey(Theme.key_dialogBackground);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), 0, dp(18), dp(16));
        layout.setGravity(Gravity.CENTER_HORIZONTAL);

        int[] colors = getPrefixColors(data.prefix);
        FrameLayout imageContainer = new FrameLayout(context);
        GradientDrawable circleBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        circleBg.setShape(GradientDrawable.OVAL);
        imageContainer.setBackground(circleBg);
        layout.addView(imageContainer, LayoutHelper.createLinear(80, 80, Gravity.CENTER_HORIZONTAL, 0, 16, 0, 14));

        RLottieImageView lottie = new RLottieImageView(context);
        lottie.setScaleType(ImageView.ScaleType.CENTER);
        lottie.setAnimation(R.raw.fragment, 78, 78);
        lottie.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
        lottie.setTranslationY(dp(2));
        lottie.playAnimation();
        imageContainer.addView(lottie, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));

        String formatted = !TextUtils.isEmpty(data.formatted) ? data.formatted : SuperNovaConfig.formatAnonymousNumber(data.digits);
        TextView titleView = new TextView(context);
        titleView.setText(formatted);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        titleView.setGravity(Gravity.CENTER);
        layout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        if (owner != null) {
            LinearLayout ownerChip = new LinearLayout(context);
            ownerChip.setOrientation(LinearLayout.HORIZONTAL);
            ownerChip.setGravity(Gravity.CENTER_VERTICAL);
            ownerChip.setPadding(dp(4), dp(4), dp(12), dp(4));
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider), 0.14f));
            chipBg.setCornerRadius(dp(16));
            ownerChip.setBackground(chipBg);

            BackupImageView av = new BackupImageView(context);
            av.setRoundRadius(dp(12));
            AvatarDrawable ad = new AvatarDrawable();
            ad.setInfo(owner);
            av.setForUserOrChat(owner, ad);
            ownerChip.addView(av, LayoutHelper.createLinear(24, 24, 0, 0, 8, 0));

            TextView ownerName = new TextView(context);
            ownerName.setText(UserObject.getUserName(owner));
            ownerName.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
            ownerName.setTypeface(AndroidUtilities.bold());
            ownerName.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
            ownerChip.addView(ownerName, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

            layout.addView(ownerChip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 12));
        }

        String datePart = "";
        if (data.purchasedAt > 0) {
            datePart = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(new Date(data.purchasedAt)) + " sanasida ";
        }
        long price = data.pricePaid > 0 ? data.pricePaid : PRICE_STARS;
        SpannableStringBuilder msg = new SpannableStringBuilder(
                "Bu SuperNova anonim raqami " + datePart + "XTR " + LocaleController.formatNumber(price, ',') + " SuperStars evaziga sotib olingan. Anonim raqamlar faqat SuperNova ilovasida ko‘rinadi."
        );
        TextView msgView = new TextView(context);
        msgView.setText(StarsIntroActivity.replaceStars(msg, 0.85f));
        msgView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        msgView.setTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider));
        msgView.setGravity(Gravity.CENTER);
        msgView.setLineSpacing(dp(2), 1f);
        layout.addView(msgView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 18));

        ButtonWithCounterView copyBtn = new ButtonWithCounterView(context, resourcesProvider).setRound();
        copyBtn.setText("Nusxa olish", false);
        copyBtn.setOnClickListener(v -> {
            AndroidUtilities.addToClipboard(formatted);
            BulletinFactory.of(sheet.getContainer(), resourcesProvider)
                    .createCopyBulletin(getString(R.string.PhoneCopied))
                    .show();
        });
        layout.addView(copyBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 0, 0, 8));

        ButtonWithCounterView closeBtn = new ButtonWithCounterView(context, resourcesProvider).setRound().setNeutral();
        closeBtn.setText(getString(R.string.OK), false);
        closeBtn.setOnClickListener(v -> sheet.dismiss());
        layout.addView(closeBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        sheet.setCustomView(layout);
        sheet.show();
    }

    private TextView makeSectionHeader(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        return tv;
    }

    private LinearLayout makeRoundedCard(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);
        card.setClipToOutline(true);
        return card;
    }

    private static int[] getPrefixColors(String prefix) {
        if ("000".equals(prefix)) {
            return new int[]{0xFF00B4DB, 0xFF0083B0};
        } else if ("999".equals(prefix)) {
            return new int[]{0xFF8E2DE2, 0xFF4A00E0};
        } else {
            return new int[]{0xFF2F80ED, 0xFF56CCF2};
        }
    }
}
