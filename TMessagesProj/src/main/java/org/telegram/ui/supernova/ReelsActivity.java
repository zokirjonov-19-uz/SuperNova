package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.ContactsActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;

public class ReelsActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate {

    private FrameLayout rootLayout;
    private FrameLayout webContainer;

    public ReelsActivity() {
        super();
    }

    public ReelsActivity(Bundle args) {
        super(args);
    }

    @Override
    public View createView(Context context) {
        actionBar.setAddToContainer(false);

        rootLayout = new FrameLayout(context);
        rootLayout.setBackgroundColor(Color.BLACK);

        webContainer = new FrameLayout(context);
        int topInset = AndroidUtilities.statusBarHeight;
        int bottomInset = dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);
        rootLayout.addView(webContainer, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL, 0, topInset, 0, bottomInset
        ));

        // Subtle floating top-right utility pill
        LinearLayout pill = new LinearLayout(context);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(0x99121426);
        pillBg.setCornerRadius(dp(20));
        pill.setBackground(pillBg);

        TextView muteBtn = createPillButton(context, ReelsWebViewManager.getInstance().isMuted() ? "🔇" : "🔊");
        muteBtn.setOnClickListener(v -> {
            boolean m = ReelsWebViewManager.getInstance().toggleMute();
            muteBtn.setText(m ? "🔇" : "🔊");
        });
        pill.addView(muteBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 8, 0));

        TextView reloadBtn = createPillButton(context, "↻");
        reloadBtn.setOnClickListener(v -> ReelsWebViewManager.getInstance().reload());
        pill.addView(reloadBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 8, 0));

        TextView contactsBtn = createPillButton(context, "👤");
        contactsBtn.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putBoolean("needPhonebook", true);
            args.putBoolean("needFinishFragment", false);
            presentFragment(new ContactsActivity(args));
        });
        pill.addView(contactsBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        rootLayout.addView(pill, LayoutHelper.createFrame(
                LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT, 0, topInset + dp(10), dp(12), 0
        ));

        attachWebView(context);

        fragmentView = rootLayout;
        return fragmentView;
    }

    private TextView createPillButton(Context context, String label) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        tv.setPadding(dp(4), dp(2), dp(4), dp(2));
        return tv;
    }

    private void attachWebView(Context context) {
        if (webContainer == null) return;
        ReelsWebViewManager.getInstance().detachFromParent();
        WebView wv = ReelsWebViewManager.getInstance().getOrCreateWebView(context);
        webContainer.addView(wv, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getContext() != null) {
            attachWebView(getContext());
        }
        ReelsWebViewManager.getInstance().resumeAudio();
    }

    @Override
    public void onPause() {
        super.onPause();
        ReelsWebViewManager.getInstance().pauseAudio();
    }

    @Override
    public void onFragmentDestroy() {
        // Keep the singleton WebView alive! Only detach from this fragment view.
        ReelsWebViewManager.getInstance().pauseAudio();
        ReelsWebViewManager.getInstance().detachFromParent();
        super.onFragmentDestroy();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (ReelsWebViewManager.getInstance().goBackIfPossible()) {
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public void onParentTabAppear() {
        if (getContext() != null) {
            attachWebView(getContext());
        }
        ReelsWebViewManager.getInstance().resumeAudio();
    }

    @Override
    public void onParentScrollToTop() {
        ReelsWebViewManager.getInstance().reload();
    }
}
