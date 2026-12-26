package org.telegram.ui.supernova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@OptIn(markerClass = UnstableApi.class)
public class NativeReelsView extends FrameLayout {

    public interface Callback {
        void onNeedMoreReels();
        void onLikeToggled(ReelItem item, boolean liked);
        void onOpenComments(ReelItem item);
        void onOpenProfile(ReelItem item);
        void onSwitchToWebMode();
    }

    private static final ExecutorService IMAGE_POOL = Executors.newFixedThreadPool(3);
    private static final LruCache<String, Bitmap> IMAGE_CACHE = new LruCache<String, Bitmap>(20 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value != null ? value.getByteCount() : 0;
        }
    };

    private final Callback callback;
    private final RecyclerView recyclerView;
    private final LinearLayoutManager layoutManager;
    private final PagerSnapHelper snapHelper;
    private final ReelsAdapter adapter;
    private final List<ReelItem> items = new ArrayList<>();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private ExoPlayer activePlayer;
    private ExoPlayer preloadPlayer;
    private DefaultHttpDataSource.Factory httpDataSourceFactory;

    private int currentPos = -1;
    private int preloadedPos = -1;
    private boolean userPaused = false;
    private boolean lifecyclePaused = false;
    private boolean requestMoreCooldown = false;

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            if (activePlayer != null && !lifecyclePaused && !userPaused && currentPos >= 0) {
                ReelViewHolder vh = findHolder(currentPos);
                if (vh != null) {
                    long dur = activePlayer.getDuration();
                    long pos = activePlayer.getCurrentPosition();
                    if (dur > 0) {
                        vh.setProgress(Math.max(0f, Math.min(1f, pos / (float) dur)));
                    }
                }
            }
            uiHandler.postDelayed(this, 60);
        }
    };

    private final Player.Listener activePlayerListener = new Player.Listener() {
        @Override
        public void onRenderedFirstFrame() {
            ReelViewHolder vh = findHolder(currentPos);
            if (vh != null) {
                vh.hideCoverSmoothly();
            }
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                ReelViewHolder vh = findHolder(currentPos);
                if (vh != null) {
                    vh.applyVideoAspect(videoSize.width, videoSize.height);
                }
            }
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            FileLog.e("SuperNova NativeReels ExoPlayer error", error);
        }
    };

    public NativeReelsView(@NonNull Context context, @NonNull Callback callback) {
        super(context);
        this.callback = callback;
        setBackgroundColor(Color.BLACK);

        recyclerView = new RecyclerView(context);
        recyclerView.setBackgroundColor(Color.BLACK);
        recyclerView.setOverScrollMode(OVER_SCROLL_NEVER);
        recyclerView.setItemAnimator(null);
        recyclerView.setHasFixedSize(true);
        recyclerView.setItemViewCacheSize(3);

        layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false);
        recyclerView.setLayoutManager(layoutManager);

        snapHelper = new PagerSnapHelper();
        snapHelper.attachToRecyclerView(recyclerView);

        adapter = new ReelsAdapter();
        recyclerView.setAdapter(adapter);

        recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    syncSnappedPosition(false);
                }
            }
        });

        addView(recyclerView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        initDataSourceFactory();
    }

    private void initDataSourceFactory() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", "https://www.instagram.com/");
        headers.put("Origin", "https://www.instagram.com");
        try {
            String cookies = CookieManager.getInstance().getCookie("https://www.instagram.com");
            if (!TextUtils.isEmpty(cookies)) {
                headers.put("Cookie", cookies);
            }
        } catch (Exception ignore) {
        }
        httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(ReelsWebViewManager.MOBILE_CHROME_UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(15000)
                .setDefaultRequestProperties(headers);
    }

    private ExoPlayer createExoPlayer() {
        Context appCtx = ApplicationLoader.applicationContext != null ? ApplicationLoader.applicationContext : getContext().getApplicationContext();
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setAllocator(new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
                .setBufferDurationsMs(1500, 10000, 400, 800)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();
        DefaultRenderersFactory rf = new DefaultRenderersFactory(appCtx);
        rf.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF);
        ExoPlayer player = new ExoPlayer.Builder(appCtx)
                .setRenderersFactory(rf)
                .setLoadControl(loadControl)
                .build();
        player.setRepeatMode(Player.REPEAT_MODE_ONE);
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), false);
        return player;
    }

    private void ensurePlayers() {
        if (activePlayer == null) {
            activePlayer = createExoPlayer();
            activePlayer.addListener(activePlayerListener);
        }
        if (preloadPlayer == null) {
            preloadPlayer = createExoPlayer();
        }
    }

    public void setReels(List<ReelItem> newItems) {
        if (newItems == null || newItems.isEmpty()) {
            if (!items.isEmpty()) {
                pausePlayback();
                items.clear();
                currentPos = -1;
                preloadedPos = -1;
                adapter.notifyDataSetChanged();
            }
            return;
        }
        int oldSize = items.size();
        if (newItems.size() > oldSize) {
            for (int i = oldSize; i < newItems.size(); i++) {
                items.add(newItems.get(i));
            }
            adapter.notifyItemRangeInserted(oldSize, items.size() - oldSize);
            requestMoreCooldown = false;
        } else if (oldSize == 0) {
            items.addAll(newItems);
            adapter.notifyDataSetChanged();
        }
        if (currentPos < 0 && !items.isEmpty()) {
            post(() -> syncSnappedPosition(true));
        } else if (preloadedPos != currentPos + 1 && currentPos + 1 < items.size()) {
            preloadPosition(currentPos + 1);
        }
    }

    public int getItemCount() {
        return items.size();
    }

    public void scrollToTop() {
        if (!items.isEmpty()) {
            recyclerView.scrollToPosition(0);
            post(() -> syncSnappedPosition(true));
        }
    }

    public void pausePlayback() {
        lifecyclePaused = true;
        uiHandler.removeCallbacks(progressTicker);
        if (activePlayer != null) {
            try {
                activePlayer.setPlayWhenReady(false);
            } catch (Exception ignore) {
            }
        }
    }

    public void resumePlayback() {
        lifecyclePaused = false;
        if (items.isEmpty()) return;
        ensurePlayers();
        if (currentPos < 0) {
            post(() -> syncSnappedPosition(true));
            return;
        }
        ReelViewHolder vh = findHolder(currentPos);
        if (vh != null && activePlayer != null) {
            activePlayer.setVideoTextureView(vh.textureView);
            activePlayer.setVolume(ReelsWebViewManager.getInstance().isMuted() ? 0f : 1f);
            activePlayer.setPlayWhenReady(!userPaused);
            vh.updatePauseOverlay(userPaused);
        }
        uiHandler.removeCallbacks(progressTicker);
        uiHandler.post(progressTicker);
    }

    public void releasePlayers() {
        uiHandler.removeCallbacks(progressTicker);
        if (activePlayer != null) {
            try {
                activePlayer.removeListener(activePlayerListener);
                activePlayer.clearVideoSurface();
                activePlayer.release();
            } catch (Exception ignore) {
            }
            activePlayer = null;
        }
        if (preloadPlayer != null) {
            try {
                preloadPlayer.clearVideoSurface();
                preloadPlayer.release();
            } catch (Exception ignore) {
            }
            preloadPlayer = null;
        }
        currentPos = -1;
        preloadedPos = -1;
    }

    private ReelViewHolder findHolder(int pos) {
        if (pos < 0) return null;
        RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(pos);
        return vh instanceof ReelViewHolder ? (ReelViewHolder) vh : null;
    }

    private void syncSnappedPosition(boolean force) {
        if (items.isEmpty()) return;
        View snapView = snapHelper.findSnapView(layoutManager);
        int pos = snapView != null ? layoutManager.getPosition(snapView) : layoutManager.findFirstCompletelyVisibleItemPosition();
        if (pos < 0) pos = layoutManager.findFirstVisibleItemPosition();
        if (pos < 0 || pos >= items.size()) return;
        if (!force && pos == currentPos) return;

        int prevPos = currentPos;
        currentPos = pos;
        userPaused = false;

        ReelViewHolder prevHolder = findHolder(prevPos);
        if (prevHolder != null) {
            prevHolder.showCoverImmediate();
            prevHolder.updatePauseOverlay(false);
            prevHolder.setProgress(0f);
        }

        playPosition(pos);

        // Preload next reel immediately for instant zero-delay swipe!
        if (pos + 1 < items.size()) {
            preloadPosition(pos + 1);
        }

        // Request more reels from background WebView when approaching the end
        if (pos >= items.size() - 3 && !requestMoreCooldown) {
            requestMoreCooldown = true;
            callback.onNeedMoreReels();
            uiHandler.postDelayed(() -> requestMoreCooldown = false, 3500);
        }
    }

    private void playPosition(int pos) {
        if (pos < 0 || pos >= items.size()) return;
        ReelItem item = items.get(pos);
        ensurePlayers();
        initDataSourceFactory();

        ReelViewHolder holder = findHolder(pos);
        if (holder == null) {
            post(() -> {
                if (currentPos == pos) playPosition(pos);
            });
            return;
        }

        boolean swappedFromPreload = false;
        if (preloadedPos == pos && preloadPlayer != null) {
            // Instant swap: pre-buffered ExoPlayer becomes activePlayer!
            activePlayer.removeListener(activePlayerListener);
            activePlayer.setPlayWhenReady(false);
            activePlayer.clearVideoSurface();

            ExoPlayer tmp = activePlayer;
            activePlayer = preloadPlayer;
            preloadPlayer = tmp;
            preloadedPos = -1;

            activePlayer.addListener(activePlayerListener);
            swappedFromPreload = true;
        }

        activePlayer.setVideoTextureView(holder.textureView);
        holder.applyVideoAspect(item.width, item.height);
        holder.updatePauseOverlay(false);
        holder.updateMuteIcon();

        if (!swappedFromPreload) {
            holder.showCoverImmediate();
            ProgressiveMediaSource source = new ProgressiveMediaSource.Factory(httpDataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(item.videoUrl)));
            activePlayer.setMediaSource(source);
            activePlayer.prepare();
        } else {
            if (activePlayer.getPlaybackState() == Player.STATE_READY) {
                holder.hideCoverSmoothly();
            }
        }

        activePlayer.setVolume(ReelsWebViewManager.getInstance().isMuted() ? 0f : 1f);
        activePlayer.setPlayWhenReady(!lifecyclePaused && !userPaused);

        uiHandler.removeCallbacks(progressTicker);
        if (!lifecyclePaused) {
            uiHandler.post(progressTicker);
        }
    }

    private void preloadPosition(int pos) {
        if (pos < 0 || pos >= items.size() || pos == preloadedPos) return;
        ensurePlayers();
        ReelItem next = items.get(pos);
        if (TextUtils.isEmpty(next.videoUrl)) return;
        try {
            preloadPlayer.setPlayWhenReady(false);
            preloadPlayer.setVolume(0f);
            preloadPlayer.clearVideoSurface();
            ProgressiveMediaSource source = new ProgressiveMediaSource.Factory(httpDataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(next.videoUrl)));
            preloadPlayer.setMediaSource(source);
            preloadPlayer.prepare();
            preloadedPos = pos;
        } catch (Exception ignore) {
        }
    }

    private void toggleMuteAll() {
        boolean m = ReelsWebViewManager.getInstance().toggleMute();
        if (activePlayer != null) {
            activePlayer.setVolume(m ? 0f : 1f);
        }
        ReelViewHolder vh = findHolder(currentPos);
        if (vh != null) {
            vh.updateMuteIcon();
        }
    }

    private static void loadImageAsync(String url, ImageView target) {
        if (target == null) return;
        target.setTag(url);
        if (TextUtils.isEmpty(url)) {
            target.setImageDrawable(null);
            return;
        }
        Bitmap cached = IMAGE_CACHE.get(url);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageDrawable(null);
        IMAGE_POOL.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL u = new URL(url);
                conn = (HttpURLConnection) u.openConnection();
                conn.setRequestProperty("User-Agent", ReelsWebViewManager.MOBILE_CHROME_UA);
                conn.setRequestProperty("Referer", "https://www.instagram.com/");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                try (InputStream is = conn.getInputStream()) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    if (bmp != null) {
                        IMAGE_CACHE.put(url, bmp);
                        AndroidUtilities.runOnUIThread(() -> {
                            if (url.equals(target.getTag())) {
                                target.setImageBitmap(bmp);
                            }
                        });
                    }
                }
            } catch (Exception ignore) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static String formatCount(long count) {
        if (count <= 0) return "";
        if (count < 1000) return String.valueOf(count);
        if (count < 1_000_000) {
            return String.format(Locale.US, count < 10_000 ? "%.1fK" : "%.0fK", count / 1000.0);
        }
        return String.format(Locale.US, "%.1fM", count / 1_000_000.0);
    }

    private class ReelsAdapter extends RecyclerView.Adapter<ReelViewHolder> {
        @NonNull
        @Override
        public ReelViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout root = new FrameLayout(parent.getContext());
            root.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            root.setBackgroundColor(Color.BLACK);
            return new ReelViewHolder(root);
        }

        @Override
        public void onBindViewHolder(@NonNull ReelViewHolder holder, int position) {
            holder.bind(items.get(position));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private class ReelViewHolder extends RecyclerView.ViewHolder {
        final FrameLayout root;
        final TextureView textureView;
        final ImageView coverView;
        final View progressFill;
        final View progressTrack;

        final ImageView avatarView;
        final TextView usernameView;
        final TextView captionView;
        boolean captionExpanded = false;

        final IconView likeIcon;
        final TextView likeCountText;
        final TextView commentCountText;
        final IconView railMuteIcon;

        final LinearLayout pauseOverlay;
        final IconView centerMuteIcon;
        final FrameLayout heartLayer;

        ReelItem boundItem;
        int videoW = 720, videoH = 1280;

        @SuppressLint("ClickableViewAccessibility")
        ReelViewHolder(@NonNull FrameLayout root) {
            super(root);
            this.root = root;
            Context ctx = root.getContext();

            // 1. Video TextureView (full-bleed)
            textureView = new TextureView(ctx);
            root.addView(textureView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
            ));
            textureView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
                    applyVideoAspect(videoW, videoH);
                }
            });

            // 2. Cover thumbnail (fades smoothly once first frame decodes)
            coverView = new ImageView(ctx);
            coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            coverView.setBackgroundColor(Color.BLACK);
            root.addView(coverView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            // 3. Bottom gradient scrim
            View scrim = new View(ctx);
            GradientDrawable scrimBg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x33000000, 0xB8000000}
            );
            scrim.setBackground(scrimBg);
            root.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(230),
                    Gravity.BOTTOM
            ));

            // 4. Touch gesture layer (single tap = pause/play + mute above play; double tap = heart + like)
            View touchOverlay = new View(ctx);
            GestureDetector gd = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(@NonNull MotionEvent e) {
                    return true;
                }

                @Override
                public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                    if (getAdapterPosition() != currentPos || activePlayer == null) return true;
                    userPaused = !userPaused;
                    activePlayer.setPlayWhenReady(!userPaused);
                    updatePauseOverlay(userPaused);
                    return true;
                }

                @Override
                public boolean onDoubleTap(@NonNull MotionEvent e) {
                    if (boundItem == null) return true;
                    spawnFloatingHeart(e.getX(), e.getY());
                    if (!boundItem.liked) {
                        boundItem.liked = true;
                        boundItem.likeCount++;
                        updateLikeUi(true);
                        callback.onLikeToggled(boundItem, true);
                    }
                    if (userPaused && activePlayer != null) {
                        userPaused = false;
                        activePlayer.setPlayWhenReady(true);
                        updatePauseOverlay(false);
                    }
                    return true;
                }
            });
            touchOverlay.setOnTouchListener((v, event) -> gd.onTouchEvent(event));
            root.addView(touchOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            // 5. Center Instagram Pause + Mute overlay (Mute button directly above Play button)
            pauseOverlay = new LinearLayout(ctx);
            pauseOverlay.setOrientation(LinearLayout.VERTICAL);
            pauseOverlay.setGravity(Gravity.CENTER);
            pauseOverlay.setVisibility(GONE);

            FrameLayout muteCircle = new FrameLayout(ctx);
            GradientDrawable muteBg = new GradientDrawable();
            muteBg.setShape(GradientDrawable.OVAL);
            muteBg.setColor(0xB8101218);
            muteBg.setStroke(dp(1), 0x38FFFFFF);
            muteCircle.setBackground(muteBg);
            centerMuteIcon = new IconView(ctx, IconView.TYPE_VOLUME_ON);
            muteCircle.addView(centerMuteIcon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            muteCircle.setOnClickListener(v -> toggleMuteAll());
            LinearLayout.LayoutParams muteLp = new LinearLayout.LayoutParams(dp(44), dp(44));
            muteLp.bottomMargin = dp(14);
            pauseOverlay.addView(muteCircle, muteLp);

            FrameLayout playCircle = new FrameLayout(ctx);
            GradientDrawable playBg = new GradientDrawable();
            playBg.setShape(GradientDrawable.OVAL);
            playBg.setColor(0xAA101218);
            playBg.setStroke(dp(1), 0x33FFFFFF);
            playCircle.setBackground(playBg);
            IconView playIcon = new IconView(ctx, IconView.TYPE_PLAY);
            playCircle.addView(playIcon, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
            playCircle.setOnClickListener(v -> {
                if (activePlayer != null) {
                    userPaused = false;
                    activePlayer.setPlayWhenReady(true);
                    updatePauseOverlay(false);
                }
            });
            pauseOverlay.addView(playCircle, new LinearLayout.LayoutParams(dp(70), dp(70)));

            root.addView(pauseOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
            ));

            // 6. Floating heart animation layer
            heartLayer = new FrameLayout(ctx);
            heartLayer.setClickable(false);
            heartLayer.setFocusable(false);
            root.addView(heartLayer, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            // 7. Right-side Instagram action rail
            LinearLayout rail = new LinearLayout(ctx);
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setGravity(Gravity.CENTER_HORIZONTAL);

            likeIcon = new IconView(ctx, IconView.TYPE_HEART_OUTLINE);
            likeCountText = createRailLabel(ctx);
            rail.addView(wrapRailButton(ctx, likeIcon, likeCountText, v -> {
                if (boundItem == null) return;
                boundItem.liked = !boundItem.liked;
                boundItem.likeCount = Math.max(0, boundItem.likeCount + (boundItem.liked ? 1 : -1));
                updateLikeUi(true);
                callback.onLikeToggled(boundItem, boundItem.liked);
            }));

            IconView commentIcon = new IconView(ctx, IconView.TYPE_COMMENT);
            commentCountText = createRailLabel(ctx);
            rail.addView(wrapRailButton(ctx, commentIcon, commentCountText, v -> {
                if (boundItem != null) callback.onOpenComments(boundItem);
            }));

            IconView shareIcon = new IconView(ctx, IconView.TYPE_SHARE);
            TextView shareLabel = createRailLabel(ctx);
            shareLabel.setText("Ulashish");
            rail.addView(wrapRailButton(ctx, shareIcon, shareLabel, v -> {
                if (boundItem == null) return;
                String shareUrl = !TextUtils.isEmpty(boundItem.code)
                        ? ("https://www.instagram.com/reel/" + boundItem.code + "/")
                        : boundItem.videoUrl;
                try {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, shareUrl);
                    ctx.startActivity(Intent.createChooser(send, "Reels ulashish"));
                } catch (Exception ignore) {
                }
            }));

            railMuteIcon = new IconView(ctx, IconView.TYPE_VOLUME_ON);
            rail.addView(wrapRailButton(ctx, railMuteIcon, null, v -> toggleMuteAll()));

            IconView webIcon = new IconView(ctx, IconView.TYPE_WEB);
            rail.addView(wrapRailButton(ctx, webIcon, null, v -> callback.onSwitchToWebMode()));

            FrameLayout.LayoutParams railLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.END
            );
            railLp.rightMargin = dp(10);
            railLp.bottomMargin = dp(22);
            root.addView(rail, railLp);

            // 8. Bottom-left author & caption info
            LinearLayout infoCol = new LinearLayout(ctx);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            LinearLayout userRow = new LinearLayout(ctx);
            userRow.setOrientation(LinearLayout.HORIZONTAL);
            userRow.setGravity(Gravity.CENTER_VERTICAL);
            userRow.setOnClickListener(v -> {
                if (boundItem != null && !TextUtils.isEmpty(boundItem.username)) {
                    callback.onOpenProfile(boundItem);
                }
            });

            avatarView = new ImageView(ctx);
            avatarView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatarView.setBackgroundColor(0xFF282830);
            avatarView.setClipToOutline(true);
            avatarView.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            avLp.rightMargin = dp(10);
            userRow.addView(avatarView, avLp);

            usernameView = new TextView(ctx);
            usernameView.setTextColor(Color.WHITE);
            usernameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            usernameView.setTypeface(Typeface.DEFAULT_BOLD);
            usernameView.setShadowLayer(4f, 0f, 1.5f, 0xCC000000);
            usernameView.setSingleLine(true);
            usernameView.setEllipsize(TextUtils.TruncateAt.END);
            userRow.addView(usernameView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            infoCol.addView(userRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            captionView = new TextView(ctx);
            captionView.setTextColor(0xF0FFFFFF);
            captionView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
            captionView.setShadowLayer(4f, 0f, 1.5f, 0xCC000000);
            captionView.setMaxLines(2);
            captionView.setEllipsize(TextUtils.TruncateAt.END);
            captionView.setOnClickListener(v -> {
                captionExpanded = !captionExpanded;
                captionView.setMaxLines(captionExpanded ? 8 : 2);
            });
            LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            capLp.topMargin = dp(8);
            infoCol.addView(captionView, capLp);

            FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START
            );
            infoLp.leftMargin = dp(14);
            infoLp.rightMargin = dp(82);
            infoLp.bottomMargin = dp(20);
            root.addView(infoCol, infoLp);

            // 9. Bottom thin progress bar
            progressTrack = new View(ctx);
            progressTrack.setBackgroundColor(0x33FFFFFF);
            root.addView(progressTrack, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(2),
                    Gravity.BOTTOM
            ));

            progressFill = new View(ctx);
            progressFill.setBackgroundColor(0xE6FFFFFF);
            root.addView(progressFill, new FrameLayout.LayoutParams(
                    0,
                    dp(2),
                    Gravity.BOTTOM | Gravity.START
            ));
        }

        private TextView createRailLabel(Context ctx) {
            TextView tv = new TextView(ctx);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setShadowLayer(4f, 0f, 1.5f, 0xCC000000);
            tv.setGravity(Gravity.CENTER);
            return tv;
        }

        private LinearLayout wrapRailButton(Context ctx, IconView icon, TextView label, OnClickListener click) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(dp(8), dp(7), dp(8), dp(7));
            box.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));
            if (label != null) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.topMargin = dp(3);
                box.addView(label, lp);
            }
            box.setOnClickListener(click);
            return box;
        }

        void bind(ReelItem item) {
            this.boundItem = item;
            this.videoW = item.width > 0 ? item.width : 720;
            this.videoH = item.height > 0 ? item.height : 1280;
            this.captionExpanded = false;
            captionView.setMaxLines(2);

            showCoverImmediate();
            loadImageAsync(item.coverUrl, coverView);
            loadImageAsync(item.userPicUrl, avatarView);

            String uname = TextUtils.isEmpty(item.username) ? "instagram" : item.username;
            usernameView.setText(item.verified ? (uname + " ✓") : uname);

            if (TextUtils.isEmpty(item.caption)) {
                captionView.setVisibility(GONE);
            } else {
                captionView.setVisibility(VISIBLE);
                captionView.setText(item.caption);
            }

            updateLikeUi(false);
            String cc = formatCount(item.commentCount);
            commentCountText.setText(TextUtils.isEmpty(cc) ? "Izoh" : cc);
            updateMuteIcon();
            updatePauseOverlay(false);
            setProgress(0f);
            applyVideoAspect(videoW, videoH);
        }

        void updateLikeUi(boolean animate) {
            if (boundItem == null) return;
            likeIcon.setIconType(boundItem.liked ? IconView.TYPE_HEART_FILLED : IconView.TYPE_HEART_OUTLINE);
            String lc = formatCount(boundItem.likeCount);
            likeCountText.setText(TextUtils.isEmpty(lc) ? "Like" : lc);
            if (animate) {
                likeIcon.setScaleX(0.7f);
                likeIcon.setScaleY(0.7f);
                likeIcon.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new OvershootInterpolator(2.2f)).start();
            }
        }

        void updateMuteIcon() {
            int type = ReelsWebViewManager.getInstance().isMuted() ? IconView.TYPE_VOLUME_OFF : IconView.TYPE_VOLUME_ON;
            centerMuteIcon.setIconType(type);
            railMuteIcon.setIconType(type);
        }

        void updatePauseOverlay(boolean show) {
            if (show) {
                updateMuteIcon();
                pauseOverlay.setVisibility(VISIBLE);
                pauseOverlay.setAlpha(0f);
                pauseOverlay.setScaleX(0.85f);
                pauseOverlay.setScaleY(0.85f);
                pauseOverlay.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140).start();
            } else {
                pauseOverlay.animate().cancel();
                pauseOverlay.setVisibility(GONE);
            }
        }

        void showCoverImmediate() {
            coverView.animate().cancel();
            coverView.setAlpha(1f);
            coverView.setVisibility(VISIBLE);
        }

        void hideCoverSmoothly() {
            if (coverView.getVisibility() != VISIBLE) return;
            coverView.animate().alpha(0f).setDuration(150).setListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    coverView.setVisibility(INVISIBLE);
                }
            }).start();
        }

        void setProgress(float fraction) {
            int w = root.getWidth();
            if (w <= 0) return;
            ViewGroup.LayoutParams lp = progressFill.getLayoutParams();
            int targetW = (int) (w * fraction);
            if (lp.width != targetW) {
                lp.width = targetW;
                progressFill.setLayoutParams(lp);
            }
        }

        void applyVideoAspect(int vw, int vh) {
            if (vw <= 0 || vh <= 0) return;
            this.videoW = vw;
            this.videoH = vh;
            int viewW = textureView.getWidth();
            int viewH = textureView.getHeight();
            if (viewW <= 0 || viewH <= 0) return;

            float viewRatio = viewW / (float) viewH;
            float videoRatio = vw / (float) vh;
            float scaleX = 1f;
            float scaleY = 1f;

            if (videoRatio < 1f) {
                // Vertical Reel: center-crop edge-to-edge just like the official Instagram app
                if (videoRatio > viewRatio) {
                    scaleX = videoRatio / viewRatio;
                } else {
                    scaleY = viewRatio / videoRatio;
                }
            } else {
                // Horizontal video: center-fit cleanly without cropping off the sides
                if (videoRatio > viewRatio) {
                    scaleY = viewRatio / videoRatio;
                } else {
                    scaleX = videoRatio / viewRatio;
                }
            }

            Matrix m = new Matrix();
            m.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f);
            textureView.setTransform(m);
        }

        void spawnFloatingHeart(float x, float y) {
            IconView heart = new IconView(root.getContext(), IconView.TYPE_HEART_FILLED);
            int size = dp(92);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
            lp.leftMargin = (int) (x - size / 2f);
            lp.topMargin = (int) (y - size / 2f);
            heart.setScaleX(0.3f);
            heart.setScaleY(0.3f);
            heart.setAlpha(0f);
            heartLayer.addView(heart, lp);

            heart.animate()
                    .alpha(1f)
                    .scaleX(1.15f)
                    .scaleY(1.15f)
                    .setDuration(240)
                    .setInterpolator(new OvershootInterpolator(1.8f))
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            heart.animate()
                                    .alpha(0f)
                                    .scaleX(1.45f)
                                    .scaleY(1.45f)
                                    .setStartDelay(220)
                                    .setDuration(260)
                                    .setListener(new AnimatorListenerAdapter() {
                                        @Override
                                        public void onAnimationEnd(Animator animation) {
                                            heartLayer.removeView(heart);
                                        }
                                    }).start();
                        }
                    }).start();
        }
    }

    // Crisp hardware-accelerated vector icons (no external XML resource needed)
    private static class IconView extends View {
        static final int TYPE_HEART_OUTLINE = 1;
        static final int TYPE_HEART_FILLED = 2;
        static final int TYPE_COMMENT = 3;
        static final int TYPE_SHARE = 4;
        static final int TYPE_VOLUME_ON = 5;
        static final int TYPE_VOLUME_OFF = 6;
        static final int TYPE_PLAY = 7;
        static final int TYPE_WEB = 8;

        private int type;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        IconView(Context context, int type) {
            super(context);
            this.type = type;
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setShadowLayer(4f, 0f, 1.5f, 0x99000000);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setColor(Color.WHITE);
            strokePaint.setShadowLayer(4f, 0f, 1.5f, 0x99000000);
        }

        void setIconType(int newType) {
            if (this.type != newType) {
                this.type = newType;
                invalidate();
            }
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h);
            float cx = w / 2f;
            float cy = h / 2f;
            strokePaint.setStrokeWidth(s * 0.085f);
            path.reset();

            switch (type) {
                case TYPE_HEART_OUTLINE:
                case TYPE_HEART_FILLED: {
                    buildHeartPath(path, cx, cy, s * 0.42f);
                    if (type == TYPE_HEART_FILLED) {
                        fillPaint.setColor(0xFFFF3040);
                        canvas.drawPath(path, fillPaint);
                    } else {
                        canvas.drawPath(path, strokePaint);
                    }
                    break;
                }
                case TYPE_COMMENT: {
                    float r = s * 0.36f;
                    path.addCircle(cx, cy - s * 0.02f, r, Path.Direction.CW);
                    canvas.drawCircle(cx, cy - s * 0.02f, r, strokePaint);
                    fillPaint.setColor(Color.WHITE);
                    canvas.drawCircle(cx - r * 0.35f, cy - s * 0.02f, s * 0.045f, fillPaint);
                    canvas.drawCircle(cx, cy - s * 0.02f, s * 0.045f, fillPaint);
                    canvas.drawCircle(cx + r * 0.35f, cy - s * 0.02f, s * 0.045f, fillPaint);
                    break;
                }
                case TYPE_SHARE: {
                    path.moveTo(cx - s * 0.36f, cy - s * 0.14f);
                    path.lineTo(cx + s * 0.36f, cy - s * 0.32f);
                    path.lineTo(cx + s * 0.08f, cy + s * 0.36f);
                    path.lineTo(cx - s * 0.04f, cy + s * 0.04f);
                    path.close();
                    canvas.drawPath(path, strokePaint);
                    canvas.drawLine(cx - s * 0.04f, cy + s * 0.04f, cx + s * 0.34f, cy - s * 0.30f, strokePaint);
                    break;
                }
                case TYPE_VOLUME_ON:
                case TYPE_VOLUME_OFF: {
                    fillPaint.setColor(Color.WHITE);
                    path.moveTo(cx - s * 0.36f, cy - s * 0.14f);
                    path.lineTo(cx - s * 0.16f, cy - s * 0.14f);
                    path.lineTo(cx + s * 0.06f, cy - s * 0.32f);
                    path.lineTo(cx + s * 0.06f, cy + s * 0.32f);
                    path.lineTo(cx - s * 0.16f, cy + s * 0.14f);
                    path.lineTo(cx - s * 0.36f, cy + s * 0.14f);
                    path.close();
                    canvas.drawPath(path, fillPaint);
                    if (type == TYPE_VOLUME_ON) {
                        canvas.drawArc(cx - s * 0.02f, cy - s * 0.18f, cx + s * 0.24f, cy + s * 0.18f, -55, 110, false, strokePaint);
                        canvas.drawArc(cx + s * 0.04f, cy - s * 0.30f, cx + s * 0.38f, cy + s * 0.30f, -55, 110, false, strokePaint);
                    } else {
                        canvas.drawLine(cx + s * 0.16f, cy - s * 0.14f, cx + s * 0.38f, cy + s * 0.14f, strokePaint);
                        canvas.drawLine(cx + s * 0.38f, cy - s * 0.14f, cx + s * 0.16f, cy + s * 0.14f, strokePaint);
                    }
                    break;
                }
                case TYPE_PLAY: {
                    fillPaint.setColor(Color.WHITE);
                    path.moveTo(cx - s * 0.22f, cy - s * 0.32f);
                    path.lineTo(cx + s * 0.34f, cy);
                    path.lineTo(cx - s * 0.22f, cy + s * 0.32f);
                    path.close();
                    canvas.drawPath(path, fillPaint);
                    break;
                }
                case TYPE_WEB: {
                    float r = s * 0.34f;
                    canvas.drawCircle(cx, cy, r, strokePaint);
                    canvas.drawLine(cx - r, cy, cx + r, cy, strokePaint);
                    canvas.drawOval(cx - r * 0.48f, cy - r, cx + r * 0.48f, cy + r, strokePaint);
                    break;
                }
            }
        }

        private void buildHeartPath(Path p, float cx, float cy, float r) {
            p.moveTo(cx, cy + r * 0.85f);
            p.cubicTo(cx - r * 1.2f, cy + r * 0.15f, cx - r * 1.1f, cy - r * 0.85f, cx, cy - r * 0.28f);
            p.cubicTo(cx + r * 1.1f, cy - r * 0.85f, cx + r * 1.2f, cy + r * 0.15f, cx, cy + r * 0.85f);
            p.close();
        }
    }
}
