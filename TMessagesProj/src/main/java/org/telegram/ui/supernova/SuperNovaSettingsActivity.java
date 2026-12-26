package org.telegram.ui.supernova;

import android.content.Context;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.R;
import org.telegram.messenger.supernova.SuperNovaApiClient;
import org.telegram.messenger.supernova.SuperNovaConfig;
import org.telegram.messenger.supernova.SuperNovaDatabase;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

public class SuperNovaSettingsActivity extends UniversalFragment {

    private static final int ID_GHOST_MASTER = 1;
    private static final int ID_GHOST_DONT_READ = 2;
    private static final int ID_GHOST_DONT_TYPE = 3;
    private static final int ID_GHOST_OFFLINE = 4;
    private static final int ID_GHOST_STORIES = 5;
    private static final int ID_GHOST_READ_ON_REPLY = 6;
    private static final int ID_SAVE_DELETED = 10;
    private static final int ID_SAVE_EDITED = 11;
    private static final int ID_SAVE_DELETED_MEDIA = 12;
    private static final int ID_KEEP_ONETIME = 13;
    private static final int ID_BYPASS_RESTRICTIONS = 20;
    private static final int ID_DISABLE_ADS = 21;
    private static final int ID_TIME_SECONDS = 22;
    private static final int ID_CLEAR_VAULT = 30;

    private final Runnable configListener = () -> {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    };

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
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    protected CharSequence getTitle() {
        return "SuperNova Privacy & Ghost";
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        View view = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return view;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        boolean canUse = SuperNovaConfig.canUsePrivacy(currentAccount);

        items.add(UItem.asHeader("Ghost Rejim (Yashirinlik)"));
        items.add(UItem.asCheck(ID_GHOST_MASTER, "Ghost Rejim (Asosiy kalit)").setChecked(SuperNovaConfig.isGhostMaster()));
        items.add(UItem.asCheck(ID_GHOST_DONT_READ, "Xabarlarni o‘qildi qilmaslik (✓✓)").setChecked(SuperNovaConfig.isGhostDontReadPref()));
        items.add(UItem.asCheck(ID_GHOST_DONT_TYPE, "«Yozmoqda...» holatini yashirish").setChecked(SuperNovaConfig.isGhostDontTypePref()));
        items.add(UItem.asCheck(ID_GHOST_OFFLINE, "«Onlayn» holatini yashirish").setChecked(SuperNovaConfig.isGhostOfflinePref()));
        items.add(UItem.asCheck(ID_GHOST_STORIES, "Story’larni yashirin ko‘rish").setChecked(SuperNovaConfig.isGhostStoriesPref()));
        items.add(UItem.asCheck(ID_GHOST_READ_ON_REPLY, "Javob yozganda o‘qildi qilish").setChecked(SuperNovaConfig.isGhostReadOnReplyPref()));
        items.add(UItem.asShadow(canUse
                ? "Ghost rejim yoqilganda suhbatdosh sizning xabarni o‘qiganingizni, yozayotganingizni yoki onlayn ekanligingizni ko‘rmaydi."
                : "Ghost va maxfiylik funksiyalari hozircha faqat SuperNova App Premium foydalanuvchilari uchun ochiq."));

        items.add(UItem.asHeader("Anti-Delete va Tarix"));
        items.add(UItem.asCheck(ID_SAVE_DELETED, "O‘chirilgan xabarlarni saqlash").setChecked(SuperNovaConfig.isSaveDeletedPref()));
        items.add(UItem.asCheck(ID_SAVE_EDITED, "Tahrirlash tarixini saqlash").setChecked(SuperNovaConfig.isSaveEditedPref()));
        items.add(UItem.asCheck(ID_SAVE_DELETED_MEDIA, "O‘chirilgan media fayllarni saqlash").setChecked(SuperNovaConfig.isSaveDeletedMediaPref()));
        items.add(UItem.asCheck(ID_KEEP_ONETIME, "1 martalik rasm/videolarni saqlash").setChecked(SuperNovaConfig.isKeepOneTimeMediaPref()));
        items.add(UItem.asShadow("Barcha o‘chirilgan xabarlar, tahrirlash tarixi va bir martalik medialar faqat telefoningizning lokal xotirasida saqlanadi."));

        items.add(UItem.asHeader("Cheklovlar va Qulayliklar"));
        items.add(UItem.asCheck(ID_BYPASS_RESTRICTIONS, "Skrinshot va saqlash cheklovini chetlab o‘tish").setChecked(SuperNovaConfig.isBypassRestrictionsPref()));
        items.add(UItem.asCheck(ID_DISABLE_ADS, "Homiy reklamalarni bloklash").setChecked(SuperNovaConfig.isDisableAdsPref()));
        items.add(UItem.asCheck(ID_TIME_SECONDS, "Vaqtni soniyalar bilan ko‘rsatish (14:32:08)").setChecked(SuperNovaConfig.isShowTimeWithSecondsPref()));
        items.add(UItem.asShadow("Qo‘shimcha qulaylik sozlamalari darhol kuchga kiradi."));

        items.add(UItem.asButton(ID_CLEAR_VAULT, R.drawable.msg_delete, "Lokal o‘chirilganlar xotirasini tozalash").red());
        items.add(UItem.asShadow(""));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        boolean canUse = SuperNovaConfig.canUsePrivacy(currentAccount);
        int id = item.id;

        if (id == ID_TIME_SECONDS) {
            SuperNovaConfig.setShowTimeWithSecondsPref(!SuperNovaConfig.isShowTimeWithSecondsPref());
            listView.adapter.update(true);
            return;
        }

        if (id == ID_CLEAR_VAULT) {
            SuperNovaDatabase.getInstance().clearAllDeleted(currentAccount);
            BulletinFactory.of(this).createSimpleBulletin(
                    ContextCompat.getDrawable(getContext(), R.drawable.msg_delete),
                    "Lokal xotira tozalandi"
            ).show();
            return;
        }

        if (!canUse) {
            BulletinFactory.of(this).createSimpleBulletin(
                    ContextCompat.getDrawable(getContext(), R.drawable.settings_premium),
                    "Bu funksiya faqat App Premium foydalanuvchilari uchun"
            ).show();
            return;
        }

        switch (id) {
            case ID_GHOST_MASTER:
                SuperNovaConfig.setGhostMaster(!SuperNovaConfig.isGhostMaster());
                break;
            case ID_GHOST_DONT_READ:
                SuperNovaConfig.setGhostDontReadPref(!SuperNovaConfig.isGhostDontReadPref());
                break;
            case ID_GHOST_DONT_TYPE:
                SuperNovaConfig.setGhostDontTypePref(!SuperNovaConfig.isGhostDontTypePref());
                break;
            case ID_GHOST_OFFLINE:
                SuperNovaConfig.setGhostOfflinePref(!SuperNovaConfig.isGhostOfflinePref());
                break;
            case ID_GHOST_STORIES:
                SuperNovaConfig.setGhostStoriesPref(!SuperNovaConfig.isGhostStoriesPref());
                break;
            case ID_GHOST_READ_ON_REPLY:
                SuperNovaConfig.setGhostReadOnReplyPref(!SuperNovaConfig.isGhostReadOnReplyPref());
                break;
            case ID_SAVE_DELETED:
                SuperNovaConfig.setSaveDeletedPref(!SuperNovaConfig.isSaveDeletedPref());
                break;
            case ID_SAVE_EDITED:
                SuperNovaConfig.setSaveEditedPref(!SuperNovaConfig.isSaveEditedPref());
                break;
            case ID_SAVE_DELETED_MEDIA:
                SuperNovaConfig.setSaveDeletedMediaPref(!SuperNovaConfig.isSaveDeletedMediaPref());
                break;
            case ID_KEEP_ONETIME:
                SuperNovaConfig.setKeepOneTimeMediaPref(!SuperNovaConfig.isKeepOneTimeMediaPref());
                break;
            case ID_BYPASS_RESTRICTIONS:
                SuperNovaConfig.setBypassRestrictionsPref(!SuperNovaConfig.isBypassRestrictionsPref());
                break;
            case ID_DISABLE_ADS:
                SuperNovaConfig.setDisableAdsPref(!SuperNovaConfig.isDisableAdsPref());
                break;
            default:
                return;
        }
        listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
