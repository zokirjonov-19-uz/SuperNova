package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;

import java.util.List;

public class ReelsActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate, ReelsWebViewManager.ReelsFeedListener {

    private FrameLayout rootLayout;
    private FrameLayout contentContainer;
    private FrameLayout webContainer;
    private NativeReelsView nativeReelsView;
    private TextView backToReelsPill;

    private boolean userForcedWebMode = false;
    private boolean showingNative = false;
    private boolean tabVisible = true;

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

        contentContainer = new FrameLayout(context);
        contentContainer.setBackgroundColor(Color.BLACK);
        FrameLayout.LayoutParams containerLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        containerLp.topMargin = AndroidUtilities.statusBarHeight;
        containerLp.bottomMargin = AndroidUtilities.navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT);
        rootLayout.addView(contentContainer, containerLp);

        // Layer 1: Background/Fallback WebView container
        webContainer = new FrameLayout(context);
        webContainer.setBackgroundColor(Color.BLACK);
        contentContainer.addView(webContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        // Layer 2: Native 120fps Media3 ExoPlayer Reels feed
        nativeReelsView = new NativeReelsView(context, new NativeReelsView.Callback() {
            @Override
            public void onNeedMoreReels() {
                ReelsWebViewManager.getInstance().requestMoreReels();
            }

            @Override
            public void onLikeToggled(ReelItem item, boolean liked) {
                ReelsWebViewManager.getInstance().toggleLikeRemote(item.id, liked);
            }

            @Override
            public void onOpenComments(ReelItem item) {
                ReelsWebViewManager.getInstance().openReelComments(item.code);
            }

            @Override
            public void onOpenProfile(ReelItem item) {
                ReelsWebViewManager.getInstance().openUserProfile(item.username);
            }

            @Override
            public void onSwitchToWebMode() {
                enterWebViewMode(true);
            }
        });
        nativeReelsView.setVisibility(View.GONE);
        contentContainer.addView(nativeReelsView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        // Layer 3: Floating "← Reels" pill when browsing Comments/Profile/Explore in WebView
        backToReelsPill = new TextView(context);
        backToReelsPill.setText("← Reels");
        backToReelsPill.setTextColor(Color.WHITE);
        backToReelsPill.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        backToReelsPill.setTypeface(Typeface.DEFAULT_BOLD);
        backToReelsPill.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(20));
        pillBg.setColor(0xCC12141C);
        pillBg.setStroke(dp(1), 0x38FFFFFF);
        backToReelsPill.setBackground(pillBg);
        backToReelsPill.setVisibility(View.GONE);
        backToReelsPill.setOnClickListener(v -> enterNativeModeIfReady());
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START
        );
        pillLp.leftMargin = dp(12);
        pillLp.topMargin = dp(12);
        contentContainer.addView(backToReelsPill, pillLp);

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            int topPx = Math.max(sys.top, AndroidUtilities.statusBarHeight);
            int botPx = Math.max(sys.bottom, AndroidUtilities.navigationBarHeight) + dp(DialogsActivity.MAIN_TABS_HEIGHT);
            FrameLayout.LayoutParams wlp = (FrameLayout.LayoutParams) contentContainer.getLayoutParams();
            if (wlp.topMargin != topPx || wlp.bottomMargin != botPx) {
                wlp.topMargin = topPx;
                wlp.bottomMargin = botPx;
                contentContainer.setLayoutParams(wlp);
            }
            return insets;
        });

        ReelsWebViewManager.getInstance().addListener(this);
        attachWebViewIfNeeded(context);

        List<ReelItem> existing = ReelsWebViewManager.getInstance().getCapturedReelsSnapshot();
        if (!existing.isEmpty()) {
            nativeReelsView.setReels(existing);
            enterNativeModeIfReady();
        }

        fragmentView = rootLayout;
        return fragmentView;
    }

    private void attachWebViewIfNeeded(Context context) {
        if (webContainer == null) return;
        WebView wv = ReelsWebViewManager.getInstance().getOrCreateWebView(context);
        // Never detach/re-attach when already hosted here — prevents Chromium GPU surface recreation!
        if (wv.getParent() == webContainer) {
            return;
        }
        ReelsWebViewManager.getInstance().detachFromParent();
        webContainer.addView(wv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));
    }

    private void enterNativeModeIfReady() {
        if (nativeReelsView == null) return;
        if (nativeReelsView.getItemCount() == 0) {
            List<ReelItem> snap = ReelsWebViewManager.getInstance().getCapturedReelsSnapshot();
            if (!snap.isEmpty()) {
                nativeReelsView.setReels(snap);
            }
        }
        if (nativeReelsView.getItemCount() == 0) {
            return;
        }
        userForcedWebMode = false;
        showingNative = true;
        ReelsWebViewManager.getInstance().setNativeModeActive(true);
        backToReelsPill.setVisibility(View.GONE);
        nativeReelsView.setVisibility(View.VISIBLE);
        if (tabVisible) {
            nativeReelsView.resumePlayback();
        }
    }

    private void enterWebViewMode(boolean showPill) {
        userForcedWebMode = true;
        showingNative = false;
        ReelsWebViewManager.getInstance().setNativeModeActive(false);
        if (nativeReelsView != null) {
            nativeReelsView.pausePlayback();
            nativeReelsView.setVisibility(View.GONE);
        }
        if (backToReelsPill != null) {
            boolean hasReels = ReelsWebViewManager.getInstance().getCapturedReelsCount() > 0;
            backToReelsPill.setVisibility((showPill && hasReels) ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public void onReelsUpdated(List<ReelItem> allReels, int addedCount) {
        if (nativeReelsView == null) return;
        nativeReelsView.setReels(allReels);
        if (!userForcedWebMode && !showingNative && !allReels.isEmpty()) {
            enterNativeModeIfReady();
        } else if (userForcedWebMode && backToReelsPill != null && !allReels.isEmpty()) {
            backToReelsPill.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onRequestWebViewMode(boolean showBackToReelsPill) {
        enterWebViewMode(showBackToReelsPill);
    }

    @Override
    public void onRequestNativeMode() {
        enterNativeModeIfReady();
    }

    @Override
    public void onAudioControlChanged(boolean paused) {
        tabVisible = !paused;
        if (nativeReelsView == null) return;
        if (paused) {
            nativeReelsView.pausePlayback();
        } else if (showingNative) {
            nativeReelsView.resumePlayback();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        tabVisible = true;
        if (getContext() != null) {
            attachWebViewIfNeeded(getContext());
        }
        ReelsWebViewManager.getInstance().resumeAudio();
        if (showingNative && nativeReelsView != null) {
            nativeReelsView.resumePlayback();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        tabVisible = false;
        if (nativeReelsView != null) {
            nativeReelsView.pausePlayback();
        }
        ReelsWebViewManager.getInstance().pauseAudio();
    }

    @Override
    public void onFragmentDestroy() {
        ReelsWebViewManager.getInstance().removeListener(this);
        if (nativeReelsView != null) {
            nativeReelsView.releasePlayers();
        }
        ReelsWebViewManager.getInstance().pauseAudio();
        ReelsWebViewManager.getInstance().detachFromParent();
        super.onFragmentDestroy();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (!showingNative) {
            if (ReelsWebViewManager.getInstance().goBackIfPossible()) {
                return false;
            }
            if (ReelsWebViewManager.getInstance().getCapturedReelsCount() > 0) {
                enterNativeModeIfReady();
                return false;
            }
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public void onParentTabAppear() {
        tabVisible = true;
        if (getContext() != null) {
            attachWebViewIfNeeded(getContext());
        }
        ReelsWebViewManager.getInstance().resumeAudio();
        if (showingNative && nativeReelsView != null) {
            nativeReelsView.resumePlayback();
        } else if (!userForcedWebMode && ReelsWebViewManager.getInstance().getCapturedReelsCount() > 0) {
            enterNativeModeIfReady();
        }
    }

    @Override
    public void onParentScrollToTop() {
        if (showingNative && nativeReelsView != null) {
            nativeReelsView.scrollToTop();
        } else {
            ReelsWebViewManager.getInstance().openReels();
        }
    }
}
