package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.supernova.SuperNovaApiClient;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.RLottieImageView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SuperNovaProfileGiftsSheet extends BottomSheet {

    public SuperNovaProfileGiftsSheet(Context context, int currentAccount, long targetUserId) {
        super(context, false);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        root.setPadding(dp(16), dp(14), dp(16), dp(16));

        TextView header = new TextView(context);
        header.setText("🎁 SuperNova Profil & Giftlar");
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        root.addView(header);

        TextView statusTv = new TextView(context);
        statusTv.setText("Yuklanmoqda...");
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        statusTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        root.addView(statusTv, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 12));

        ScrollView scroll = new ScrollView(context);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, dp(300), 0, 0, 0, 12));

        TextView sendBtn = new TextView(context);
        sendBtn.setText("🎁 SuperNova Gift yuborish");
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        sendBtn.setTypeface(AndroidUtilities.bold());
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0xFF7C3AED);
        btnBg.setCornerRadius(dp(10));
        sendBtn.setBackground(btnBg);
        sendBtn.setOnClickListener(v -> {
            dismiss();
            new SuperNovaStoreSheet(context, currentAccount, targetUserId).show();
        });
        root.addView(sendBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));

        setCustomView(root);

        SuperNovaApiClient.getUserProfile(targetUserId, new SuperNovaApiClient.Callback<SuperNovaApiClient.UserProfileData>() {
            @Override
            public void onSuccess(SuperNovaApiClient.UserProfileData p) {
                String badge = TextUtils.isEmpty(p.badgeEmoji) ? "💎" : p.badgeEmoji;
                statusTv.setText(
                        (p.isPremium ? badge + " App Premium: FAOL" : "Oddiy foydalanuvchi")
                                + "  ·  🎁 Giftlar: " + p.receivedGifts.size() + " ta"
                );
                statusTv.setTextColor(p.isPremium ? 0xFF7C3AED : Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));

                list.removeAllViews();
                if (p.receivedGifts.isEmpty()) {
                    TextView empty = new TextView(context);
                    empty.setText("Bu profilda hozircha SuperNova giftlari yo‘q.");
                    empty.setGravity(Gravity.CENTER);
                    empty.setPadding(dp(12), dp(24), dp(12), dp(24));
                    empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
                    list.addView(empty);
                    return;
                }
                SimpleDateFormat df = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
                for (SuperNovaApiClient.ReceivedGift g : p.receivedGifts) {
                    LinearLayout row = new LinearLayout(context);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(10), dp(8), dp(10), dp(8));
                    GradientDrawable rbg = new GradientDrawable();
                    rbg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
                    rbg.setCornerRadius(dp(12));
                    row.setBackground(rbg);

                    RLottieImageView img = new RLottieImageView(context);
                    img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    row.addView(img, LayoutHelper.createLinear(48, 48, 0, 0, 10, 0));

                    SuperNovaApiClient.getOrDownloadGiftFile(g.animationUrl, g.giftId, new SuperNovaApiClient.Callback<File>() {
                        @Override
                        public void onSuccess(File file) {
                            if (file.getName().endsWith(".tgs")) {
                                RLottieDrawable dr = new RLottieDrawable(file, null, dp(48), dp(48), null, false, null, 0, false);
                                dr.setAutoRepeat(1);
                                img.setAnimation(dr);
                                img.playAnimation();
                            } else {
                                Bitmap bm = BitmapFactory.decodeFile(file.getAbsolutePath());
                                if (bm != null) img.setImageBitmap(bm);
                            }
                        }

                        @Override
                        public void onError(String error) {
                        }
                    });

                    LinearLayout info = new LinearLayout(context);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView t = new TextView(context);
                    t.setText((TextUtils.isEmpty(g.giftEmoji) ? "🎁" : g.giftEmoji) + " " + g.giftName + " (" + g.pricePaid + " ⭐)");
                    t.setTypeface(AndroidUtilities.bold());
                    t.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                    t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                    info.addView(t);

                    TextView sub = new TextView(context);
                    String from = g.isAnonymous ? "Anonim" : (TextUtils.isEmpty(g.senderName) ? "SuperNova" : g.senderName);
                    sub.setText("Kimdan: " + from + " · " + df.format(new Date(g.createdAt)) + (TextUtils.isEmpty(g.message) ? "" : "\n«" + g.message + "»"));
                    sub.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
                    sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
                    info.addView(sub);

                    row.addView(info, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
                    list.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));
                }
            }

            @Override
            public void onError(String error) {
                statusTv.setText("Ma’lumotni yuklab bo‘lmadi: " + error);
            }
        });
    }
}
