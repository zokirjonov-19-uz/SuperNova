package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.supernova.SuperNovaApiClient;
import org.telegram.messenger.supernova.SuperNovaConfig;
import org.telegram.messenger.supernova.SuperNovaDatabase;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

public class SuperNovaSettingsActivity extends BaseFragment {

    private LinearLayout content;
    private final Runnable configListener = this::rebuildContent;

    @Override
    public boolean onFragmentCreate() {
        SuperNovaConfig.addListener(configListener);
        SuperNovaApiClient.forceSyncBootstrap(currentAccount);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        SuperNovaConfig.removeListener(configListener);
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle("SuperNova Privacy & Ghost");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        ScrollView scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(content, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        rebuildContent();
        fragmentView = scrollView;
        return fragmentView;
    }

    private void rebuildContent() {
        if (content == null || getContext() == null) return;
        Context context = getContext();
        content.removeAllViews();

        long myId = UserConfig.getInstance(currentAccount).getClientUserId();
        boolean isPrem = SuperNovaConfig.isAppPremium(myId);
        long balance = SuperNovaConfig.getSuperStarsBalance(myId);
        boolean canUse = SuperNovaConfig.canUsePrivacy(currentAccount);
        String badge = SuperNovaConfig.getBadgeEmoji(myId);

        // Status hero card
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF4C1D95, 0xFF1E1B4B}
        );
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);

        TextView title = new TextView(context);
        title.setText((badge.isEmpty() ? "💎" : badge) + " SuperNova " + (isPrem ? "App Premium (Faol)" : "Oddiy rejim"));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        title.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
        card.addView(title);

        TextView sub = new TextView(context);
        sub.setText("⭐ SuperStars balansi: " + balance + "\nID: " + myId + " · Ruxsat: " + (canUse ? "Ochiq ✅" : "Faqat App Premium 🔒"));
        sub.setTextColor(0xFFE0E7FF);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        card.addView(sub, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 10));

        TextView storeBtn = new TextView(context);
        storeBtn.setText("🎁 SuperStars & Giftlar do‘koni");
        storeBtn.setTextColor(Color.WHITE);
        storeBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        storeBtn.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
        storeBtn.setGravity(Gravity.CENTER);
        storeBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0xFF7C3AED);
        btnBg.setCornerRadius(dp(10));
        storeBtn.setBackground(btnBg);
        storeBtn.setOnClickListener(v -> showDialog(new SuperNovaStoreSheet(context, currentAccount, 0L)));
        card.addView(storeBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        content.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 12, 12, 12, 8));

        if (!canUse) {
            TextInfoPrivacyCell lockCell = new TextInfoPrivacyCell(context);
            lockCell.setText("Bu funksiyalar hozirda faqat App Premium foydalanuvchilar uchun ochiq. Admin bot orqali App Premium oling yoki umumiy ruxsat yoqilishini kuting.");
            content.addView(lockCell);
        }

        // Ghost Mode Section
        addHeader(context, "👻 Ghost Rejim (Yashirinlik)");
        addToggle(context, "Ghost Rejim (Asosiy kalit)", SuperNovaConfig.isGhostMaster(), canUse, v -> SuperNovaConfig.setGhostMaster(v));
        addToggle(context, "Xabarlarni o‘qildi qilmaslik (✓✓)", SuperNovaConfig.isGhostDontReadPref(), canUse, v -> SuperNovaConfig.setGhostDontReadPref(v));
        addToggle(context, "«Yozmoqda...» holatini yashirish", SuperNovaConfig.isGhostDontTypePref(), canUse, v -> SuperNovaConfig.setGhostDontTypePref(v));
        addToggle(context, "«Onlayn» holatini yashirish", SuperNovaConfig.isGhostOfflinePref(), canUse, v -> SuperNovaConfig.setGhostOfflinePref(v));
        addToggle(context, "Story’larni yashirin ko‘rish", SuperNovaConfig.isGhostStoriesPref(), canUse, v -> SuperNovaConfig.setGhostStoriesPref(v));
        addToggle(context, "Javob yozganda o‘qildi qilish", SuperNovaConfig.isGhostReadOnReplyPref(), canUse, v -> SuperNovaConfig.setGhostReadOnReplyPref(v));

        // Anti-Delete & History Section
        addHeader(context, "🗑 Anti-Delete va Tarix (Faqat telefonda)");
        addToggle(context, "O‘chirilgan xabarlarni saqlash", SuperNovaConfig.isSaveDeletedPref(), canUse, v -> SuperNovaConfig.setSaveDeletedPref(v));
        addToggle(context, "Tahrirlash tarixini saqlash", SuperNovaConfig.isSaveEditedPref(), canUse, v -> SuperNovaConfig.setSaveEditedPref(v));
        addToggle(context, "O‘chirilgan mediani saqlab qolish", SuperNovaConfig.isSaveDeletedMediaPref(), canUse, v -> SuperNovaConfig.setSaveDeletedMediaPref(v));

        TextSettingsCell clearBtn = new TextSettingsCell(context);
        clearBtn.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        clearBtn.setText("🧹 Barcha o‘chirilgan xabarlar bazasini tozalash", false);
        clearBtn.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
        clearBtn.setOnClickListener(v -> {
            SuperNovaDatabase.getInstance().clearAllDeleted(currentAccount);
            BulletinFactory.of(this).createSimpleBulletin(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.msg_delete), "Lokal baza tozalandi").show();
        });
        content.addView(clearBtn);

        // One-Time Media & Restrictions Section
        addHeader(context, "🛡 Bir martalik media va Cheklovlar");
        addToggle(context, "Bir martalik rasm/video/ovozlarni o‘chirmaslik", SuperNovaConfig.isKeepOneTimeMediaPref(), canUse, v -> SuperNovaConfig.setKeepOneTimeMediaPref(v));
        addToggle(context, "Nusxalash / Forward / Skrinshotga ruxsat", SuperNovaConfig.isBypassRestrictionsPref(), canUse, v -> SuperNovaConfig.setBypassRestrictionsPref(v));

        // Extra Section
        addHeader(context, "✨ Qo‘shimcha imkoniyatlar");
        addToggle(context, "Sponsored reklamalarni o‘chirish", SuperNovaConfig.isDisableAdsPref(), canUse || isPrem, v -> SuperNovaConfig.setDisableAdsPref(v));
        addToggle(context, "Xabar vaqtini soniyalargacha ko‘rsatish", SuperNovaConfig.isShowTimeWithSecondsPref(), true, v -> SuperNovaConfig.setShowTimeWithSecondsPref(v));

        TextInfoPrivacyCell note = new TextInfoPrivacyCell(context);
        note.setText("O‘chirilgan xabarlar va tahrirlash tarixi faqat sizning telefoningizdagi lokal bazada saqlanadi, serverga yuborilmaydi.");
        content.addView(note);
    }

    private void addHeader(Context context, String title) {
        HeaderCell hc = new HeaderCell(context);
        hc.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        hc.setText(title);
        content.addView(hc, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 10, 0, 0));
    }

    private interface BoolSetter {
        void set(boolean val);
    }

    private void addToggle(Context context, String title, boolean checked, boolean enabled, BoolSetter setter) {
        TextCheckCell cell = new TextCheckCell(context);
        cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        cell.setTextAndCheck(title, checked, true);
        cell.setEnabled(enabled);
        cell.setAlpha(enabled ? 1f : 0.5f);
        cell.setOnClickListener(v -> {
            if (!enabled) {
                BulletinFactory.of(this).createSimpleBulletin(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.msg_info), "Faqat App Premium foydalanuvchilar uchun").show();
                return;
            }
            boolean next = !cell.isChecked();
            cell.setChecked(next);
            setter.set(next);
        });
        content.addView(cell);
    }
}
