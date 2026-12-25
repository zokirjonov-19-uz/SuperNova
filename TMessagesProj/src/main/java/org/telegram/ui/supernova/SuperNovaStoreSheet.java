package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.supernova.SuperNovaApiClient;
import org.telegram.messenger.supernova.SuperNovaConfig;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.RLottieImageView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SuperNovaStoreSheet extends BottomSheet {

    private final int currentAccount;
    private final long prefilledReceiverId;
    private LinearLayout listContainer;
    private TextView balanceText;
    private boolean showingHistory = false;

    public SuperNovaStoreSheet(Context context, int account, long receiverId) {
        super(context, true);
        this.currentAccount = account;
        this.prefilledReceiverId = receiverId;

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        root.setPadding(dp(16), dp(14), dp(16), dp(16));

        TextView header = new TextView(context);
        header.setText("⭐ SuperStars & Giftlar Do‘koni");
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        root.addView(header);

        balanceText = new TextView(context);
        long myId = UserConfig.getInstance(account).getClientUserId();
        balanceText.setText("Balansingiz: " + SuperNovaConfig.getSuperStarsBalance(myId) + " ⭐");
        balanceText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        balanceText.setTextColor(0xFF7C3AED);
        balanceText.setTypeface(AndroidUtilities.bold());
        root.addView(balanceText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 10));

        LinearLayout tabs = new LinearLayout(context);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        TextView storeTab = makeTabBtn(context, "🎁 Giftlar");
        TextView histTab = makeTabBtn(context, "📜 Tarix");
        storeTab.setOnClickListener(v -> {
            showingHistory = false;
            loadGifts();
        });
        histTab.setOnClickListener(v -> {
            showingHistory = true;
            loadTransactions();
        });
        tabs.addView(storeTab, LayoutHelper.createLinear(0, 38, 1f, 0, 0, 6, 0));
        tabs.addView(histTab, LayoutHelper.createLinear(0, 38, 1f, 6, 0, 0, 0));
        root.addView(tabs, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 0, 0, 0, 10));

        ScrollView scroll = new ScrollView(context);
        listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, dp(390)));

        setCustomView(root);
        SuperNovaApiClient.forceSyncBootstrap(currentAccount);
        loadGifts();
    }

    private TextView makeTabBtn(Context context, String label) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tv.setTypeface(AndroidUtilities.bold());
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF6D28D9);
        bg.setCornerRadius(dp(10));
        tv.setBackground(bg);
        return tv;
    }

    private void loadGifts() {
        listContainer.removeAllViews();
        addLoading("Giftlar yuklanmoqda...");
        SuperNovaApiClient.getGifts(new SuperNovaApiClient.Callback<List<SuperNovaApiClient.GiftItem>>() {
            @Override
            public void onSuccess(List<SuperNovaApiClient.GiftItem> gifts) {
                if (showingHistory) return;
                listContainer.removeAllViews();
                if (gifts.isEmpty()) {
                    addLoading("Hozircha giftlar yo‘q.");
                    return;
                }
                for (SuperNovaApiClient.GiftItem g : gifts) {
                    addGiftRow(g);
                }
            }

            @Override
            public void onError(String error) {
                listContainer.removeAllViews();
                addLoading("Xatolik: " + error);
            }
        });
    }

    private void addGiftRow(SuperNovaApiClient.GiftItem g) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
        bg.setCornerRadius(dp(12));
        row.setBackground(bg);

        RLottieImageView lottie = new RLottieImageView(context);
        lottie.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(lottie, LayoutHelper.createLinear(56, 56, 0, 0, 12, 0));

        SuperNovaApiClient.getOrDownloadGiftFile(g.animationUrl, g.id, new SuperNovaApiClient.Callback<File>() {
            @Override
            public void onSuccess(File file) {
                if (file.getName().endsWith(".tgs")) {
                    RLottieDrawable dr = new RLottieDrawable(file, null, dp(56), dp(56), null, false, null, 0, false);
                    dr.setAutoRepeat(1);
                    lottie.setAnimation(dr);
                    lottie.playAnimation();
                } else {
                    Bitmap bm = BitmapFactory.decodeFile(file.getAbsolutePath());
                    if (bm != null) lottie.setImageBitmap(bm);
                }
            }

            @Override
            public void onError(String error) {
            }
        });

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setText((g.emoji != null ? g.emoji + " " : "") + g.name + (g.isPremiumOnly ? "  💎" : ""));
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        title.setTypeface(AndroidUtilities.bold());
        info.addView(title);

        TextView price = new TextView(context);
        price.setText(g.price + " ⭐" + (g.isPremiumOnly ? " · Faqat App Premium" : ""));
        price.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        price.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        info.addView(price);
        row.addView(info, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        TextView sendBtn = new TextView(context);
        sendBtn.setText("Yuborish");
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        sendBtn.setTypeface(AndroidUtilities.bold());
        sendBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0xFF7C3AED);
        btnBg.setCornerRadius(dp(8));
        sendBtn.setBackground(btnBg);
        sendBtn.setOnClickListener(v -> showSendForm(g));
        row.addView(sendBtn);

        listContainer.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));
    }

    private void showSendForm(SuperNovaApiClient.GiftItem g) {
        Context context = getContext();
        listContainer.removeAllViews();

        TextView title = new TextView(context);
        title.setText("🎁 " + g.name + " (" + g.price + " ⭐)");
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        listContainer.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 10));

        EditText receiverInput = new EditText(context);
        receiverInput.setHint("Qabul qiluvchi Telegram ID");
        receiverInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (prefilledReceiverId > 0) {
            receiverInput.setText(String.valueOf(prefilledReceiverId));
        } else {
            receiverInput.setText(String.valueOf(UserConfig.getInstance(currentAccount).getClientUserId()));
        }
        listContainer.addView(receiverInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        EditText msgInput = new EditText(context);
        msgInput.setHint("Tabrik izohi (ixtiyoriy)");
        listContainer.addView(msgInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        CheckBox anonBox = new CheckBox(context);
        anonBox.setText("Anonim yuborish");
        anonBox.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        listContainer.addView(anonBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 12));

        TextView confirm = makeTabBtn(context, "Yuborish (" + g.price + " ⭐)");
        confirm.setOnClickListener(v -> {
            String rawId = receiverInput.getText().toString().trim();
            long targetId;
            try {
                targetId = Long.parseLong(rawId);
            } catch (Exception e) {
                Toast.makeText(context, "Noto‘g‘ri ID", Toast.LENGTH_SHORT).show();
                return;
            }
            confirm.setEnabled(false);
            SuperNovaApiClient.sendGift(currentAccount, targetId, g.id, msgInput.getText().toString().trim(), anonBox.isChecked(),
                    new SuperNovaApiClient.Callback<Long>() {
                        @Override
                        public void onSuccess(Long newBal) {
                            balanceText.setText("Balansingiz: " + newBal + " ⭐");
                            Toast.makeText(context, "Gift yuborildi! 🎉", Toast.LENGTH_SHORT).show();
                            loadGifts();
                        }

                        @Override
                        public void onError(String error) {
                            confirm.setEnabled(true);
                            String msg = error != null && error.contains("premium_required")
                                    ? "Bu gift faqat App Premium foydalanuvchilar uchun!"
                                    : (error != null && error.contains("insufficient_stars")
                                    ? "SuperStars balansingiz yetarli emas!"
                                    : "Xatolik: " + error);
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show();
                        }
                    });
        });
        listContainer.addView(confirm, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 0, 0, 8));

        TextView back = new TextView(context);
        back.setText("← Ortga");
        back.setGravity(Gravity.CENTER);
        back.setPadding(0, dp(10), 0, dp(10));
        back.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        back.setOnClickListener(v -> loadGifts());
        listContainer.addView(back);
    }

    private void loadTransactions() {
        listContainer.removeAllViews();
        addLoading("Tarix yuklanmoqda...");
        SuperNovaApiClient.getTransactions(currentAccount, new SuperNovaApiClient.Callback<List<SuperNovaApiClient.TransactionItem>>() {
            @Override
            public void onSuccess(List<SuperNovaApiClient.TransactionItem> txs) {
                if (!showingHistory) return;
                listContainer.removeAllViews();
                if (txs.isEmpty()) {
                    addLoading("Hozircha operatsiyalar yo‘q.");
                    return;
                }
                SimpleDateFormat df = new SimpleDateFormat("dd.MM HH:mm", Locale.getDefault());
                for (SuperNovaApiClient.TransactionItem t : txs) {
                    TextView tv = new TextView(getContext());
                    String sign = t.amount >= 0 ? "+" : "";
                    tv.setText(sign + t.amount + " ⭐  ·  " + (TextUtils.isEmpty(t.note) ? t.type : t.note) + "\n" + df.format(new Date(t.createdAt)) + " · Balans: " + t.balanceAfter + " ⭐");
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                    tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                    tv.setPadding(dp(10), dp(8), dp(10), dp(8));
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
                    bg.setCornerRadius(dp(10));
                    tv.setBackground(bg);
                    listContainer.addView(tv, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));
                }
            }

            @Override
            public void onError(String error) {
                listContainer.removeAllViews();
                addLoading("Tarixni yuklab bo‘lmadi.");
            }
        });
    }

    private void addLoading(String text) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(24), dp(12), dp(24));
        tv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
        listContainer.addView(tv);
    }
}
