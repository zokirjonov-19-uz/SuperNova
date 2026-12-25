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
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.ContactsActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;

public class ReelsActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate {

    private FrameLayout rootLayout;
    private FrameLayout webContainer;
    private LinearLayout pill;
    private TextView loginBtn;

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
        // Use exact pixel FrameLayout.LayoutParams (NOT LayoutHelper.createFrame which multiplies by density!)
        FrameLayout.LayoutParams webLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        webLp.topMargin = AndroidUtilities.statusBarHeight;
        webLp.bottomMargin = AndroidUtilities.navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT + 8);
        rootLayout.addView(webContainer, webLp);

        // Compact floating top-right utility bar
        pill = new LinearLayout(context);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(8), dp(4), dp(8), dp(4));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(0xB8111322);
        pillBg.setCornerRadius(dp(18));
        pill.setBackground(pillBg);

        loginBtn = createPillButton(context, ReelsWebViewManager.getInstance().isLoggedIn() ? "IG ✓" : "Kirish");
        loginBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        loginBtn.setTypeface(AndroidUtilities.bold());
        loginBtn.setOnClickListener(v -> {
            ReelsWebViewManager.getInstance().openLogin();
            Toast.makeText(context, "Instagram akkauntiga kirish ochildi", Toast.LENGTH_SHORT).show();
        });
        pill.addView(loginBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 6, 0));

        TextView muteBtn = createPillButton(context, ReelsWebViewManager.getInstance().isMuted() ? "🔇" : "🔊");
        muteBtn.setOnClickListener(v -> {
            boolean m = ReelsWebViewManager.getInstance().toggleMute();
            muteBtn.setText(m ? "🔇" : "🔊");
        });
        pill.addView(muteBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 6, 0));

        TextView reloadBtn = createPillButton(context, "↻");
        reloadBtn.setOnClickListener(v -> ReelsWebViewManager.getInstance().reload());
        pill.addView(reloadBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 6, 0));

        TextView contactsBtn = createPillButton(context, "👤");
        contactsBtn.setOnClickListener(v -> {
            Bundle args = new Bundle();
            args.putBoolean("needPhonebook", true);
            args.putBoolean("needFinishFragment", false);
            presentFragment(new ContactsActivity(args));
        });
        pill.addView(contactsBtn, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT
        );
        pillLp.topMargin = AndroidUtilities.statusBarHeight + dp(8);
        pillLp.rightMargin = dp(10);
        rootLayout.addView(pill, pillLp);

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            int topPx = Math.max(sys.top, AndroidUtilities.statusBarHeight);
            int botPx = Math.max(sys.bottom, AndroidUtilities.navigationBarHeight) + dp(DialogsActivity.MAIN_TABS_HEIGHT + 8);
            FrameLayout.LayoutParams wlp = (FrameLayout.LayoutParams) webContainer.getLayoutParams();
            if (wlp.topMargin != topPx || wlp.bottomMargin != botPx) {
                wlp.topMargin = topPx;
                wlp.bottomMargin = botPx;
                webContainer.setLayoutParams(wlp);
            }
            FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) pill.getLayoutParams();
            int pillTop = topPx + dp(8);
            if (plp.topMargin != pillTop) {
                plp.topMargin = pillTop;
                pill.setLayoutParams(plp);
            }
            return insets;
        });

        attachWebView(context);

        fragmentView = rootLayout;
        return fragmentView;
    }

    private TextView createPillButton(Context context, String label) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        tv.setPadding(dp(4), dp(2), dp(4), dp(2));
        return tv;
    }

    private void attachWebView(Context context) {
        if (webContainer == null) return;
        ReelsWebViewManager.getInstance().detachFromParent();
        WebView wv = ReelsWebViewManager.getInstance().getOrCreateWebView(context);
        webContainer.addView(wv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));
        if (loginBtn != null) {
            loginBtn.setText(ReelsWebViewManager.getInstance().isLoggedIn() ? "IG ✓" : "Kirish");
        }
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
