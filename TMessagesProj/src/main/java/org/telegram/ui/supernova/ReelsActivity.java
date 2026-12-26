package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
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
        webContainer.setBackgroundColor(Color.BLACK);
        FrameLayout.LayoutParams webLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        webLp.topMargin = AndroidUtilities.statusBarHeight;
        webLp.bottomMargin = AndroidUtilities.navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT);
        rootLayout.addView(webContainer, webLp);

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            int topPx = Math.max(sys.top, AndroidUtilities.statusBarHeight);
            int botPx = Math.max(sys.bottom, AndroidUtilities.navigationBarHeight) + dp(DialogsActivity.MAIN_TABS_HEIGHT);
            FrameLayout.LayoutParams wlp = (FrameLayout.LayoutParams) webContainer.getLayoutParams();
            if (wlp.topMargin != topPx || wlp.bottomMargin != botPx) {
                wlp.topMargin = topPx;
                wlp.bottomMargin = botPx;
                webContainer.setLayoutParams(wlp);
            }
            return insets;
        });

        attachWebView(context);

        fragmentView = rootLayout;
        return fragmentView;
    }

    private void attachWebView(Context context) {
        if (webContainer == null) return;
        ReelsWebViewManager.getInstance().detachFromParent();
        WebView wv = ReelsWebViewManager.getInstance().getOrCreateWebView(context);
        webContainer.addView(wv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));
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
        ReelsWebViewManager.getInstance().openReels();
    }
}
