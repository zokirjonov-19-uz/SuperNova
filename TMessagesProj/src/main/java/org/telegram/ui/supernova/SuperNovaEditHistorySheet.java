package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.supernova.SuperNovaDatabase;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SuperNovaEditHistorySheet extends BottomSheet {

    public SuperNovaEditHistorySheet(Context context, int account, long dialogId, int msgId) {
        super(context, false);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        root.setPadding(dp(16), dp(14), dp(16), dp(16));

        TextView title = new TextView(context);
        title.setText("📜 Tahrirlash tarixi");
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        root.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        ScrollView scroll = new ScrollView(context);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        List<SuperNovaDatabase.EditEntry> entries = SuperNovaDatabase.getInstance().getEditHistory(account, dialogId, msgId);
        if (entries.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("Eski versiyalar topilmadi.");
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
            list.addView(empty);
        } else {
            SimpleDateFormat df = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault());
            for (SuperNovaDatabase.EditEntry e : entries) {
                LinearLayout card = new LinearLayout(context);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(12), dp(10), dp(12), dp(10));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
                bg.setCornerRadius(dp(10));
                card.setBackground(bg);

                TextView timeTv = new TextView(context);
                timeTv.setText(df.format(new Date(e.editedAt)));
                timeTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
                timeTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
                card.addView(timeTv);

                TextView textTv = new TextView(context);
                textTv.setText(e.oldText);
                textTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                textTv.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                textTv.setTextIsSelectable(true);
                card.addView(textTv, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

                list.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));
            }
        }

        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, dp(320)));
        setCustomView(root);
    }
}
