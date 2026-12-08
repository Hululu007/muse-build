package com.muse.android.tv.ui.activity;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.muse.android.tv.App;
import com.muse.android.tv.R;
import com.muse.android.tv.api.SiteApi;
import com.muse.android.tv.bean.Result;
import com.muse.android.tv.databinding.ActivityImageBinding;
import com.muse.android.tv.ui.comic.ComicImageLoader;
import com.muse.android.tv.ui.comic.LocalComics;
import com.muse.android.tv.utils.Notify;
import com.muse.android.tv.utils.ResUtil;
import com.muse.android.tv.ui.base.BaseActivity;
import com.muse.android.tv.ui.dialog.NovelCatalogDialog;
import com.muse.android.tv.utils.Task;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Ported from the original MuseTV 5.6.3 TV build (Liu's reference APK, 2026-10-24):
// remote-first image viewer - single page mode (DPAD flips) and seamless vertical
// mode (MENU toggles). Viewing keys auto-hide top + bottom; OK shows only the top menu.
public class ImageActivity extends BaseActivity {

    public static final int REQUEST_IMAGE = 1003;

    private ActivityImageBinding mBinding;
    private final List<String> mImages = new ArrayList<>();
    private String mUserAgent = "";
    private String mReferer = "";
    private String mTitle = "";
    private int mPosition = 0;
    private boolean mVertical = true;
    private ArrayList<String> mEpisodeNames;
    private ArrayList<String> mEpisodeUrls;
    private String mSiteKey = "";
    private String mVodId = "";
    private String mFlag = "";
    private String mVodName = "";
    private String mVodPic = "";
    private boolean mResolving = false;
    private int mEpisodePosition = 0;
    /** 本地漫画（书架/功能区「漫画」打开）：作品路径与起始页；空串 = 在线漫画，行为与原来一致。 */
    private String mComicPath = "";
    private int mComicPage = 0;
    // 遥控器两态：false = 翻图模式（方向键翻图/滚动，OK 进入控件模式）；
    // true = 控件模式（方向键在上一话/目录/下一话间移动、OK 点按）。
    // 不能只看标题栏显隐——标题栏初始就是可见的，那时仍是翻图模式。
    private boolean mControlsMode = false;
    // 横翻单张缩放（Liu 2026-12-07，照手机版）：按钮 ±0.25 与双指捏合共用同一份
    // 状态，范围 0.5–3.0，每页独立保存；条漫模式无缩放行、不缩放。
    private float mZoom = 1.0f;
    private final Map<Integer, Float> mPageZooms = new HashMap<>();
    private float mPanX = 0f;
    private float mPanY = 0f;

    private class ImageListAdapter extends RecyclerView.Adapter<ImageListAdapter.Holder> {

        class Holder extends RecyclerView.ViewHolder {
            final ImageView imageView;

            Holder(ImageView view) {
                super(view);
                imageView = view;
            }
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            // 钉死布局批：条漫每格先按「屏宽 × 比例」占好高度（没见过的图按 1.4 竖图占位），
            // 图到了才按真实比例改一次并记住；不再 wrap_content 等图撑开，滚动不跳、不反复重排。
            ImageView imageView = new ImageView(parent.getContext());
            imageView.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stripHeight(-1)));
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            return new Holder(imageView);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            setStripHeight(holder.imageView, stripHeight(position));
            loadStripImage(holder.imageView, mImages.get(position), position);
        }

        @Override
        public int getItemCount() {
            return mImages.size();
        }
    }

    public static void start(Activity activity, String title, String picsUrl, Map<String, String> header) {
        Intent intent = new Intent(activity, ImageActivity.class);
        intent.putExtra("title", title);
        intent.putExtra("picsUrl", picsUrl);
        if (header != null) {
            intent.putExtra("userAgent", header.get("User-Agent"));
            intent.putExtra("referer", header.get("Referer"));
        }
        activity.startActivity(intent);
    }

    /** 打开一部本地漫画并续看（书架「本地漫画」栏与功能区「漫画」按钮共用这一个入口）：按进度记录的话 + 页定位。 */
    public static void openLocalComic(Activity activity, String path) {
        org.json.JSONObject record = LocalComics.progress(path);
        startLocalComic(activity, path, record == null ? 0 : record.optInt("chapter"), record == null ? 0 : record.optInt("page"), null);
    }

    /** 后台分话后起图片页；after 在起页之后执行（页内切话时用来关掉旧页）。 */
    public static void startLocalComic(Activity activity, String path, int chapter, int page, Runnable after) {
        org.json.JSONObject comic = LocalComics.find(path);
        String title = comic == null ? new File(path).getName() : comic.optString("title");
        Task.execute(() -> {
            java.util.List<LocalComics.Chapter> chapters = LocalComics.chapters(path);
            App.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (chapters.isEmpty()) {
                    Notify.show(R.string.comic_gone);
                    return;
                }
                int index = Math.max(0, Math.min(chapter, chapters.size() - 1));
                LocalComics.Chapter current = chapters.get(index);
                ArrayList<String> names = new ArrayList<>();
                for (LocalComics.Chapter item : chapters) names.add(item.name);
                Intent intent = new Intent(activity, ImageActivity.class);
                intent.putExtra("title", title);
                intent.putExtra("picsUrl", current.picsUrl());
                intent.putExtra("episodeNames", names);
                intent.putExtra("episodePosition", index);
                intent.putExtra("comicPath", path);
                intent.putExtra("comicPage", Math.max(0, Math.min(page, current.images.size() - 1)));
                activity.startActivity(intent);
                if (after != null) after.run();
            });
        });
    }

    // 电视版漫画阅读器内切话：与小说 startForResult 同模式——带全集话名与当前话序号进图片页，
    // 选话后回传 episode_position 给 VideoActivity，由它 selectEpisode 重新起播该话。
    public static void startForResult(Activity activity, String title, String picsUrl, Map<String, String> header, ArrayList<String> episodeNames, int episodePosition) {
        startForResult(activity, title, picsUrl, header, episodeNames, null, episodePosition);
    }

    /** 带全话 url 的重载（跨类型分发用）：页内切到图集话直接换内容续看，不回传中转。 */
    public static void startForResult(Activity activity, String title, String picsUrl, Map<String, String> header, ArrayList<String> episodeNames, ArrayList<String> episodeUrls, int episodePosition) {
        startForResult(activity, title, picsUrl, header, episodeNames, episodeUrls, episodePosition, "", "", "", "", "");
    }

    /** 带站点上下文的重载：切到未解析标识话时页内回源解析再分发，切到视频话按序号强播。 */
    public static void startForResult(Activity activity, String title, String picsUrl, Map<String, String> header, ArrayList<String> episodeNames, ArrayList<String> episodeUrls, int episodePosition, String siteKey, String vodId, String flag, String vodName, String vodPic) {
        Intent intent = new Intent(activity, ImageActivity.class);
        intent.putExtra("title", title);
        intent.putExtra("picsUrl", picsUrl);
        if (header != null) {
            intent.putExtra("userAgent", header.get("User-Agent"));
            intent.putExtra("referer", header.get("Referer"));
        }
        intent.putExtra("episodeNames", episodeNames);
        if (episodeUrls != null) intent.putExtra("episodeUrls", episodeUrls);
        intent.putExtra("episodePosition", episodePosition);
        intent.putExtra("siteKey", siteKey);
        intent.putExtra("vodId", vodId);
        intent.putExtra("flag", flag);
        intent.putExtra("vodName", vodName);
        intent.putExtra("vodPic", vodPic);
        activity.startActivityForResult(intent, REQUEST_IMAGE);
    }

    @Override
    protected ViewBinding getBinding() {
        mBinding = ActivityImageBinding.inflate(getLayoutInflater());
        return mBinding;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        String picsUrl = getIntent().getStringExtra("picsUrl");
        mTitle = getIntent().getStringExtra("title");
        mUserAgent = getIntent().getStringExtra("userAgent");
        mReferer = getIntent().getStringExtra("referer");
        if (mUserAgent == null) mUserAgent = "";
        if (mReferer == null) mReferer = "";
        if (mTitle == null) mTitle = "";
        mEpisodeNames = getIntent().getStringArrayListExtra("episodeNames");
        mEpisodeUrls = getIntent().getStringArrayListExtra("episodeUrls");
        if (mEpisodeUrls == null) mEpisodeUrls = new ArrayList<>();
        mEpisodePosition = getIntent().getIntExtra("episodePosition", 0);
        mSiteKey = getIntent().getStringExtra("siteKey");
        if (mSiteKey == null) mSiteKey = "";
        mVodId = getIntent().getStringExtra("vodId");
        if (mVodId == null) mVodId = "";
        mFlag = getIntent().getStringExtra("flag");
        if (mFlag == null) mFlag = "";
        mVodName = getIntent().getStringExtra("vodName");
        if (mVodName == null) mVodName = "";
        mVodPic = getIntent().getStringExtra("vodPic");
        if (mVodPic == null) mVodPic = "";
        if (mEpisodeNames == null) mEpisodeNames = new ArrayList<>();
        mComicPath = getIntent().getStringExtra("comicPath");
        if (mComicPath == null) mComicPath = "";
        mComicPage = getIntent().getIntExtra("comicPage", 0);
        if (picsUrl != null && picsUrl.startsWith("pics://")) {
            mImages.addAll(Arrays.asList(picsUrl.substring("pics://".length()).split("&&")));
        }
        mBinding.titleText.setText(mTitle);
        updateEpisodeButtons();
        updatePageInfo();
        updateModeText();
        mBinding.recyclerView.setLayoutManager(new LinearLayoutManager(this));
        mBinding.recyclerView.setAdapter(new ImageListAdapter());
        mBinding.recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                LinearLayoutManager manager = (LinearLayoutManager) recyclerView.getLayoutManager();
                if (manager == null) return;
                int first = manager.findFirstVisibleItemPosition();
                if (first < 0 || first == mPosition) return;
                mPosition = first;
                updatePageInfo();
            }
        });
        // 默认条漫（纵向）：按 toggleMode 的竖向一半在初始即应用（与手机版同批，Liu 2026-11-07 定）
        mBinding.imageView.setVisibility(View.GONE);
        mBinding.recyclerView.setVisibility(View.VISIBLE);
        updateModeText();
        // 本地漫画续看：跳到进度记录的页（条漫/横翻两个容器同步定位）
        if (!mComicPath.isEmpty() && mComicPage > 0 && mComicPage < mImages.size()) {
            mPosition = mComicPage;
            mBinding.recyclerView.scrollToPosition(mComicPage);
            if (mBinding.imageView.getVisibility() == View.VISIBLE) showImage();
            updatePageInfo();
        }
    }

    @Override
    protected void initEvent() {
        mBinding.getRoot().setFocusable(true);
        mBinding.getRoot().setFocusableInTouchMode(true);
        mBinding.getRoot().requestFocus();
        installTapToggle(mBinding.recyclerView);
        installSingleTouch(mBinding.imageView);
        // 缩放按钮触摸/鼠标可点，也进遥控焦点链（Liu 2026-12-07 补充：电视机上
        // 遥控聚焦 −/+/重置按确定缩放；缩放后不给遥控加平移，方向键行为原样）。
        mBinding.zoomOut.setOnClickListener(view -> setZoom(mZoom - 0.25f));
        mBinding.zoomIn.setOnClickListener(view -> setZoom(mZoom + 0.25f));
        mBinding.zoomReset.setOnClickListener(view -> setZoom(1.0f));
        // 条漫/横翻切换按钮（Liu 2026-12-07）：触摸/鼠标可点，遥控可聚焦；
        // 菜单键切换保留，两条路走同一个 toggleMode。
        mBinding.modeToggle.setOnClickListener(view -> toggleMode());
        mBinding.prevEpisode.setOnClickListener(view -> {
            if (hasEpisodes() && mEpisodePosition > 0) gotoEpisode(mEpisodePosition - 1);
        });
        mBinding.tocEpisode.setOnClickListener(view -> {
            if (hasEpisodes()) showEpisodeDialog();
        });
        mBinding.nextEpisode.setOnClickListener(view -> {
            if (hasEpisodes() && mEpisodePosition < mEpisodeNames.size() - 1) gotoEpisode(mEpisodePosition + 1);
        });
    }

    private boolean hasEpisodes() {
        return mEpisodeNames != null && mEpisodeNames.size() > 1;
    }

    private void gotoEpisode(int position) {
        if (!hasEpisodes() || position < 0 || position >= mEpisodeNames.size() || position == mEpisodePosition) return;
        // 本地漫画：页内切话 = 按新话从第 1 页起新开一页、关掉旧页（不回传调用页）
        if (!mComicPath.isEmpty()) {
            startLocalComic(this, mComicPath, position, 0, this::finish);
            return;
        }
        // 跨类型分发（与阅读器同构）：图集话页内换图续看；视频直链按序号强播；
        // 未解析标识先回源解析再按实际类型分发；正文或无上下文时回传序号给调用页分发
        String target = position < mEpisodeUrls.size() ? mEpisodeUrls.get(position) : "";
        if (target == null) target = "";
        if (target.startsWith("pics://")) {
            showPicsEpisode(position, target);
            return;
        }
        if (isDirectMedia(target) && !mSiteKey.isEmpty() && !mVodId.isEmpty()) {
            VideoActivity.startForceEpisode(this, mSiteKey, mVodId, mVodName, mVodPic, mEpisodeNames.get(position), position);
            finish();
            return;
        }
        if (mSiteKey.isEmpty() || target.startsWith("novel://")) {
            returnPosition(position);
            return;
        }
        resolveEpisode(position, target);
    }

    /** 图集话页内换图续看。 */
    private void showPicsEpisode(int position, String picsUrl) {
        mEpisodePosition = position;
        mImages.clear();
        mStripRatios.clear();
        mPageZooms.clear();
        mZoom = 1.0f;
        mPanX = 0f;
        mPanY = 0f;
        mImages.addAll(Arrays.asList(picsUrl.substring("pics://".length()).split("&&")));
        mPosition = 0;
        mBinding.titleText.setText(mEpisodeNames.get(position));
        updateEpisodeButtons();
        updatePageInfo();
        if (mVertical) {
            mBinding.recyclerView.getAdapter().notifyDataSetChanged();
            mBinding.recyclerView.scrollToPosition(0);
        } else {
            showImage();
        }
    }

    /** 回传调用页分发（旧路兜底）。 */
    private void returnPosition(int position) {
        Intent intent = new Intent();
        intent.putExtra("episode_position", position);
        setResult(RESULT_OK, intent);
        finish();
    }

    /** 目标标识是一整条无空白的 http(s) 直链即视频话（与手机版阅读器同口径）。 */
    private boolean isDirectMedia(String value) {
        if (value == null) return false;
        String v = value.trim();
        if (!v.startsWith("http://") && !v.startsWith("https://")) return false;
        for (int i = 0; i < v.length(); i++) if (Character.isWhitespace(v.charAt(i))) return false;
        return true;
    }

    /** 未解析标识回源：解析出图集→页内换图，视频→按序号强播，正文→回传调用页开阅读器。 */
    private void resolveEpisode(int position, String target) {
        if (mResolving) return;
        mResolving = true;
        // 审计 P1-11/12：解析开始即记当前章/话——回调回来时与此比对，用户已切走则丢弃迟到结果。
        mEpisodePosition = position;
        Task.execute(() -> {
            String raw = "";
            try {
                Result result = SiteApi.playerContent(mSiteKey, mFlag, target);
                if (result != null) raw = result.getUrl().v();
            } catch (Throwable ignored) {
            }
            String url = raw == null ? "" : raw;
            runOnUiThread(() -> {
                mResolving = false;
                if (isFinishing() || position != mEpisodePosition || position >= mEpisodeNames.size()) return;
                if (url.startsWith("pics://")) {
                    showPicsEpisode(position, url);
                } else if (!url.isEmpty() && !url.startsWith("novel://") && !mVodId.isEmpty()) {
                    VideoActivity.startForceEpisode(this, mSiteKey, mVodId, mVodName, mVodPic, mEpisodeNames.get(position), position);
                    finish();
                } else {
                    returnPosition(position);
                }
            });
        });
    }

    private void showEpisodeDialog() {
        // 复用刚做的小说目录对话框（选集次级页面同构：区间页签 + 多列自适应网格，遥控器可聚焦操作）。
        NovelCatalogDialog.create()
                .names(mEpisodeNames)
                .position(mEpisodePosition)
                .listener(this::gotoEpisode)
                .show(this);
    }

    private void updateEpisodeButtons() {
        boolean has = hasEpisodes();
        mBinding.prevEpisode.setVisibility(!has || mEpisodePosition <= 0 ? View.GONE : View.VISIBLE);
        mBinding.tocEpisode.setVisibility(has ? View.VISIBLE : View.GONE);
        mBinding.nextEpisode.setVisibility(!has || mEpisodePosition >= mEpisodeNames.size() - 1 ? View.GONE : View.VISIBLE);
        // 切话后聚焦的话按钮可能变 GONE（如到第一话「上一话」消失），焦点别丢：
        // 工具栏显示中就落回目录（无话落切换胶囊）。
        if (mControlsMode) {
            View focused = getCurrentFocus();
            if (focused != null && focused.getVisibility() != View.VISIBLE) {
                if (mBinding.tocEpisode.getVisibility() == View.VISIBLE) mBinding.tocEpisode.requestFocus();
                else mBinding.modeToggle.requestFocus();
            }
        }
    }

    /** 条漫占位比例（高/宽）：没见过的图按常见竖图 1.4 占位。 */
    private static final float STRIP_RATIO = 1.4f;
    /** 条漫解码高度上限（审计 P2-18）：整话一图流的超长图按屏宽等比解码可达
     *  1920×19200 ≈ 74MB/张（RGB_565），可见+预取多张并存易 OOM。高度封顶
     *  4096 后 Glide 按比例等比缩小（宽随之变窄、比例不变，占位高度与滚动
     *  行为不变，显示时由 FIT_CENTER 拉满屏宽）；正常分页漫画解码高远低于
     *  此值，不受影响。横翻单张不走此路，缩放/平移钳制不变。 */
    private static final int STRIP_MAX_HEIGHT = 4096;
    /** 已加载过的条漫图真实比例（按格位记），换话时清空。 */
    private final Map<Integer, Float> mStripRatios = new HashMap<>();

    private int stripWidth() {
        int width = mBinding == null ? 0 : mBinding.recyclerView.getWidth();
        return width > 0 ? width : ResUtil.getScreenWidth();
    }

    private int stripHeight(int position) {
        Float ratio = position < 0 ? null : mStripRatios.get(position);
        return Math.max(1, Math.round(stripWidth() * (ratio == null ? STRIP_RATIO : ratio)));
    }

    private static void setStripHeight(View view, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params == null || params.height == height) return;
        params.height = height;
        view.setLayoutParams(params);
    }

    /** 条漫图：限屏宽解码（大图按宽缩小、小图不放大）、优先 RGB_565 省一半内存（带透明的图 Glide 自动退回 ARGB）。 */
    private RequestBuilder<Drawable> stripRequest(ImageView view, Object model, int position) {
        return Glide.with(view).load(model)
                .format(DecodeFormat.PREFER_RGB_565)
                .downsample(DownsampleStrategy.FIT_CENTER)
                .override(stripWidth(), STRIP_MAX_HEIGHT)
                .dontTransform()
                .listener(new RequestListener<>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, Object m, @NonNull Target<Drawable> target, boolean isFirstResource) {
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object m, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                        int w = resource.getIntrinsicWidth();
                        int h = resource.getIntrinsicHeight();
                        if (w <= 0 || h <= 0) return false;
                        float ratio = (float) h / w;
                        Float old = mStripRatios.get(position);
                        mStripRatios.put(position, ratio);
                        float shown = old == null ? STRIP_RATIO : old;
                        if (Math.abs(ratio - shown) / shown > 0.02f) setStripHeight(view, stripHeight(position));
                        return false;
                    }
                });
    }

    private void loadStripImage(ImageView view, String url, int position) {
        if (LocalComics.isLocal(url)) {
            view.setTag(R.id.comic_image_uri, url);
            if (url.startsWith(LocalComics.FILE_PREFIX)) {
                stripRequest(view, new File(url.substring(LocalComics.FILE_PREFIX.length())), position).into(view);
                return;
            }
            // 压缩包条目：先在后台解到缓存文件（与 ComicImageLoader 同法），视图标记防复用错图
            Glide.with(view).clear(view);
            view.setImageDrawable(null);
            Task.execute(() -> {
                File file = LocalComics.resolve(url);
                App.post(() -> {
                    if (file == null || !url.equals(view.getTag(R.id.comic_image_uri))) return;
                    Context context = view.getContext();
                    if (context instanceof Activity activity && (activity.isFinishing() || activity.isDestroyed())) return;
                    stripRequest(view, file, position).into(view);
                });
            });
            return;
        }
        view.setTag(R.id.comic_image_uri, url);
        LazyHeaders.Builder builder = new LazyHeaders.Builder();
        if (!mUserAgent.isEmpty()) builder.addHeader("User-Agent", mUserAgent);
        if (!mReferer.isEmpty()) builder.addHeader("Referer", mReferer);
        stripRequest(view, new GlideUrl(url, builder.build()), position).into(view);
    }

    private void loadImage(ImageView view, String url) {
        // 本地漫画图（file:// 与压缩包条目）走本地加载；在线图照旧 GlideUrl + 请求头
        if (LocalComics.isLocal(url)) {
            ComicImageLoader.load(view, url);
            return;
        }
        LazyHeaders.Builder builder = new LazyHeaders.Builder();
        if (!mUserAgent.isEmpty()) builder.addHeader("User-Agent", mUserAgent);
        if (!mReferer.isEmpty()) builder.addHeader("Referer", mReferer);
        Glide.with(this).load(new GlideUrl(url, builder.build())).into(view);
    }

    private void showImage() {
        if (mImages.isEmpty()) return;
        loadImage(mBinding.imageView, mImages.get(mPosition));
        // 切页恢复该页保存的缩放，平移归零（与手机版每页保存同口径）。
        Float saved = mPageZooms.get(mPosition);
        mZoom = saved == null ? 1.0f : saved;
        mPanX = 0f;
        mPanY = 0f;
        applyZoom();
        updatePageInfo();
    }

    private void setZoom(float zoom) {
        mZoom = Math.max(0.5f, Math.min(3.0f, zoom));
        if (mZoom <= 1.0f) {
            mPanX = 0f;
            mPanY = 0f;
        }
        applyZoom();
    }

    private void applyZoom() {
        clampPan();
        mPageZooms.put(mPosition, mZoom);
        mBinding.zoomText.setText(Math.round(mZoom * 100.0f) + "%");
        mBinding.imageView.setScaleX(mZoom);
        mBinding.imageView.setScaleY(mZoom);
        mBinding.imageView.setTranslationX(mPanX);
        mBinding.imageView.setTranslationY(mPanY);
    }

    // 平移钳制按图实际显示尺寸算（照手机版口径，Liu 2026-12-07 审包指出）：
    // imageView 是全屏 fitCenter，竖长图在横屏电视上左右不满屏，若按视图
    // 尺寸算可平移范围，放大后横推会把图推出去留空边。先由 drawable 固有
    // 尺寸算 fitCenter 实际显示宽高，再按「显示尺寸 × 缩放 − 视图尺寸」/2
    // 钳制；缩放后仍比视图小的方向 max=0，不平移、保持居中。捏合锚点、
    // 双指移动、单指平移、按钮缩放都经 applyZoom 走这一套钳制。
    private void clampPan() {
        if (mZoom <= 1.0f) {
            mPanX = 0f;
            mPanY = 0f;
            return;
        }
        ImageView view = mBinding.imageView;
        int viewW = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
        int viewH = view.getHeight() - view.getPaddingTop() - view.getPaddingBottom();
        Drawable drawable = view.getDrawable();
        if (viewW <= 0 || viewH <= 0 || drawable == null
                || drawable.getIntrinsicWidth() <= 0 || drawable.getIntrinsicHeight() <= 0) {
            mPanX = 0f;
            mPanY = 0f;
            return;
        }
        float fit = Math.min((float) viewW / drawable.getIntrinsicWidth(),
                (float) viewH / drawable.getIntrinsicHeight());
        float shownW = drawable.getIntrinsicWidth() * fit;
        float shownH = drawable.getIntrinsicHeight() * fit;
        float maxX = Math.max(0f, (shownW * mZoom - viewW) / 2.0f);
        float maxY = Math.max(0f, (shownH * mZoom - viewH) / 2.0f);
        mPanX = Math.max(-maxX, Math.min(maxX, mPanX));
        mPanY = Math.max(-maxY, Math.min(maxY, mPanY));
    }

    private void nextImage() {
        if (mPosition < mImages.size() - 1) {
            mPosition++;
            showImage();
        }
    }

    private void prevImage() {
        if (mPosition > 0) {
            mPosition--;
            showImage();
        }
    }

    private void updatePageInfo() {
        mBinding.pageText.setText((mPosition + 1) + " / " + mImages.size());
        if (!mComicPath.isEmpty()) LocalComics.saveProgress(mComicPath, mTitle, mImages.isEmpty() ? "" : mImages.get(0), mEpisodePosition, mEpisodePosition < mEpisodeNames.size() ? mEpisodeNames.get(mEpisodePosition) : mTitle, mPosition, mImages.size());
    }

    private void updateModeText() {
        mBinding.modeText.setText(mVertical ? "纵向无缝（菜单键切换）" : "横向单张（菜单键切换）");
        // 切换按钮文案照手机版：显示当前模式（条漫/横翻）
        mBinding.modeToggle.setText(mVertical ? "条漫" : "横翻");
    }

    private void toggleMode() {
        mVertical = !mVertical;
        mBinding.imageView.setVisibility(mVertical ? View.GONE : View.VISIBLE);
        mBinding.recyclerView.setVisibility(mVertical ? View.VISIBLE : View.GONE);
        // 缩放行只在横翻单张显示（照手机版条漫隐藏）；它在 titleBar 内，
        // 随工具栏一起显隐，条漫时 GONE 不占高度。
        mBinding.zoomRow.setVisibility(mVertical ? View.GONE : View.VISIBLE);
        // 工具栏显示中切到条漫：缩放行 GONE，焦点若在缩放按钮上会丢，落回切换胶囊。
        if (mControlsMode && mVertical) {
            View focused = getCurrentFocus();
            if (focused == mBinding.zoomOut || focused == mBinding.zoomIn || focused == mBinding.zoomReset)
                mBinding.modeToggle.requestFocus();
        }
        if (mVertical) mBinding.recyclerView.scrollToPosition(mPosition);
        else showImage();
        updateModeText();
    }

    // 看图模式的唯一藏法（共用规则，独立方法，不内联到各处）：上方 titleBar 与下方
    // modeText 同时 GONE。旧逻辑是两者互换显隐，所以看图时总有一条挡着画面。
    private void hideAll() {
        mControlsMode = false;
        mBinding.titleBar.setVisibility(View.GONE);
        mBinding.modeText.setVisibility(View.GONE);
        mBinding.getRoot().requestFocus();
    }

    // 触屏/鼠标轻点切换工具栏（Liu 2026-12-07）：正文区轻点（<400ms、位移 <24dp、
    // 单指）显/隐工具栏，与遥控 OK 同一状态机（showControls/hideControls）。
    // 监听只挂正文容器、恒返回 false 不消费：滑动滚动、按钮点击（工具栏是上层
    // 兄弟视图，点按钮不落到正文）都不受影响；长按/拖动/多指不触发。
    private long mTapDownTime;
    private float mTapDownX;
    private float mTapDownY;

    private void installTapToggle(View view) {
        view.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mTapDownTime = System.currentTimeMillis();
                    mTapDownX = event.getX();
                    mTapDownY = event.getY();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    mTapDownTime = 0;
                    break;
                case MotionEvent.ACTION_UP:
                    float slop = 24 * getResources().getDisplayMetrics().density;
                    if (mTapDownTime > 0
                            && System.currentTimeMillis() - mTapDownTime < 400
                            && Math.abs(event.getX() - mTapDownX) < slop
                            && Math.abs(event.getY() - mTapDownY) < slop) {
                        toggleControlsByTap();
                    }
                    mTapDownTime = 0;
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    // 横翻单张触摸：轻点显隐工具栏（1.8.43 原逻辑）+ 双指捏合缩放 + 缩放后
    // 双指同向拖动平移（Liu 2026-12-07 补充：电视版主要平移方式；单指拖动
    // 平移保留为辅，移动过 12dp 才接管，不误触轻点）+ 未放大单指左右滑动
    // 坐标系（Liu 2026-12-07 实机：放大后双指拖动不跟手）：监听挂在图本身，
    // 图被 scale/translation 后事件坐标是图本地坐标，手指屏幕位移被除以倍数
    // （3 倍时拖 300px 画面只挪 100px，捏合也只剩半指数）。下面一律先把
    // 本地坐标换算回父容器（屏幕）坐标再算平移/捏合：父坐标 =
    // 中心 + 平移 + 倍数×(本地 − 中心)，手指往右下拖画面就往右下移、
    // 露出左上角内容，1:1 跟手。
    // 翻页（Liu 2026-12-07 追加：左滑下一张、右滑上一张，与方向键左右语义
    // 一致——右键 nextImage、左键 prevImage）。捏合/拖动都取消轻点判定，不误触
    // 工具栏；放大后拖动只平移不翻页。遥控方向键翻图不走触摸路径，
    // 遥控缩放后不触发移动（遥控不支持平移，预期行为）。
    private boolean mPinching = false;
    private float mPinchStartDist = 0f;
    private float mPinchStartZoom = 1.0f;
    private float mPinchLastFocusX = 0f;
    private float mPinchLastFocusY = 0f;
    private float mTouchLastX = 0f;
    private float mTouchLastY = 0f;
    private boolean mTouchMoved = false;

    /** 图本地 X → 父容器 X（图满屏、pivot 在中心、scale=mZoom、translation=mPanX）。 */
    private float toParentX(View v, float localX) {
        float cx = v.getWidth() / 2.0f;
        return cx + mPanX + mZoom * (localX - cx);
    }

    private float toParentY(View v, float localY) {
        float cy = v.getHeight() / 2.0f;
        return cy + mPanY + mZoom * (localY - cy);
    }

    private void installSingleTouch(View view) {
        view.setOnTouchListener((v, event) -> {
            float density = getResources().getDisplayMetrics().density;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                    mTapDownTime = System.currentTimeMillis();
                    mTapDownX = event.getX();
                    mTapDownY = event.getY();
                    mTouchLastX = event.getX();
                    mTouchLastY = event.getY();
                    mTouchMoved = false;
                    mPinching = false;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (event.getPointerCount() >= 2) {
                        mPinching = true;
                        mTapDownTime = 0;
                        // 基准一律父坐标/屏幕指距（本地指距×当前倍数）
                        mPinchStartDist = pointerDistance(event) * mZoom;
                        mPinchStartZoom = mZoom;
                        mPinchLastFocusX = toParentX(v, (event.getX(0) + event.getX(1)) / 2.0f);
                        mPinchLastFocusY = toParentY(v, (event.getY(0) + event.getY(1)) / 2.0f);
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (mPinching && event.getPointerCount() >= 2) {
                        float dist = pointerDistance(event) * mZoom;
                        if (mPinchStartDist > 0f && dist > 0f) {
                            float focusX = toParentX(v, (event.getX(0) + event.getX(1)) / 2.0f);
                            float focusY = toParentY(v, (event.getY(0) + event.getY(1)) / 2.0f);
                            float clamped = Math.max(0.5f, Math.min(3.0f, mPinchStartZoom * dist / mPinchStartDist));
                            float ratio = mZoom > 0f ? clamped / mZoom : 1.0f;
                            float cx = v.getWidth() / 2.0f;
                            float cy = v.getHeight() / 2.0f;
                            // 上一帧中心下的画面点跟随到当前中心（与手机版同公式）：
                            // 指距不变 ratio=1 时纯平移、位移=手指屏幕位移 1:1 跟手，
                            // 边捏边移不跳；手指右下拖→画面右下移→露出左上角。
                            mPanX = (focusX - cx) - ratio * ((mPinchLastFocusX - cx) - mPanX);
                            mPanY = (focusY - cy) - ratio * ((mPinchLastFocusY - cy) - mPanY);
                            mPinchLastFocusX = focusX;
                            mPinchLastFocusY = focusY;
                            mZoom = clamped;
                            if (mZoom <= 1.0f) {
                                mPanX = 0f;
                                mPanY = 0f;
                            }
                            applyZoom();
                        }
                    } else if (mZoom > 1.0f && event.getPointerCount() == 1) {
                        // 本地增量×倍数 = 手指屏幕增量，画面 1:1 跟手
                        float dx = (event.getX() - mTouchLastX) * mZoom;
                        float dy = (event.getY() - mTouchLastY) * mZoom;
                        if (!mTouchMoved
                                && Math.hypot(event.getX() - mTapDownX, event.getY() - mTapDownY) * mZoom > 12 * density) {
                            mTouchMoved = true;
                            mTapDownTime = 0;
                        }
                        if (mTouchMoved) {
                            mPanX += dx;
                            mPanY += dy;
                            applyZoom();
                        }
                        mTouchLastX = event.getX();
                        mTouchLastY = event.getY();
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    if (mPinching && event.getPointerCount() > 2) {
                        // 三指松一指仍双指：剩余两指重定基准不跳，继续捏合/拖动
                        int up = event.getActionIndex();
                        int a = up == 0 ? 1 : 0;
                        int b = up == 2 ? 1 : 2;
                        mPinchStartDist = (float) Math.hypot(event.getX(a) - event.getX(b),
                                event.getY(a) - event.getY(b)) * mZoom;
                        mPinchStartZoom = mZoom;
                        mPinchLastFocusX = toParentX(v, (event.getX(a) + event.getX(b)) / 2.0f);
                        mPinchLastFocusY = toParentY(v, (event.getY(a) + event.getY(b)) / 2.0f);
                        mTapDownTime = 0;
                        break;
                    }
                    mPinching = false;
                    mTapDownTime = 0;
                    // 剩余一指继续平移：以它当前位置为新起点，避免跳动。
                    int remaining = event.getActionIndex() == 0 ? 1 : 0;
                    if (remaining < event.getPointerCount()) {
                        mTouchLastX = event.getX(remaining);
                        mTouchLastY = event.getY(remaining);
                        mTapDownX = mTouchLastX;
                        mTapDownY = mTouchLastY;
                        mTouchMoved = mZoom > 1.0f;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    float slop = 24 * density;
                    if (mTapDownTime > 0 && !mTouchMoved
                            && System.currentTimeMillis() - mTapDownTime < 400
                            && Math.abs(event.getX() - mTapDownX) * mZoom < slop
                            && Math.abs(event.getY() - mTapDownY) * mZoom < slop) {
                        toggleControlsByTap();
                    } else if (mTapDownTime > 0 && !mTouchMoved && mZoom <= 1.0f) {
                        // 未放大单指左右滑动翻页：横向位移过 64dp 且横向占主导
                        // 才翻，一次手势只翻一张（松手判定）。mTapDownTime>0
                        // 保证本手势没进过捏合（第二指落下/抬起都会清零），
                        // 捏合后剩余单指滑动不翻页；放大时 mTouchMoved 已接管
                        // 平移且 mZoom>1，双重挡住误翻。左滑下一张、右滑上一张。
                        float dx = (event.getX() - mTapDownX) * mZoom;
                        float dy = (event.getY() - mTapDownY) * mZoom;
                        if (Math.abs(dx) > 64 * density && Math.abs(dx) > Math.abs(dy)) {
                            if (dx < 0) nextImage();
                            else prevImage();
                        }
                    }
                    mTapDownTime = 0;
                    mPinching = false;
                    break;
                case MotionEvent.ACTION_CANCEL:
                    mTapDownTime = 0;
                    mPinching = false;
                    break;
                default:
                    break;
            }
            return true;
        });
    }

    private static float pointerDistance(MotionEvent event) {
        float dx = event.getX(0) - event.getX(1);
        float dy = event.getY(0) - event.getY(1);
        return (float) Math.hypot(dx, dy);
    }

    private void toggleControlsByTap() {
        if (mBinding.titleBar.getVisibility() == View.VISIBLE) hideControls();
        else showControls();
    }

    private void showControls() {
        mControlsMode = true;
        mBinding.titleBar.setVisibility(View.VISIBLE);
        mBinding.modeText.setVisibility(View.GONE);
        // 遥控调出焦点必须到达工具栏（Liu 2026-12-07）：有话列表落「目录」，
        // 无话落条漫/横翻胶囊（旧版落根视图，左右键不一定进得来）；之后左右键
        // 在话按钮/胶囊/缩放按钮间自然移动，确定选定，返回隐藏。
        if (mBinding.tocEpisode.getVisibility() == View.VISIBLE) mBinding.tocEpisode.requestFocus();
        else mBinding.modeToggle.requestFocus();
    }

    private void hideControls() {
        hideAll();
    }

    @Override
    protected void onBackInvoked() {
        // 工具栏显示时返回先隐藏工具栏、回翻图模式，不直接退出图片页
        //（含刚进入时工具栏默认显示、还没进控件模式的情况，Liu 2026-12-07）；
        // 工具栏已隐藏再按返回才退出。
        if (mControlsMode || mBinding.titleBar.getVisibility() == View.VISIBLE) hideControls();
        else super.onBackInvoked();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // 遥控器两态（以 mControlsMode 为准，不以标题栏显隐为准——标题栏初始就是可见的）：
        // 控件模式下方向键走默认焦点导航（单行工具栏：上一话/目录/下一话/条漫横翻胶囊/
        // 横翻缩放 −/+/重置，左右自然移动，不写死 nextFocus），OK 点按聚焦的按钮；遥控缩放后方向键仍只是
        // 焦点导航，不触发画面平移（遥控不支持移动，Liu 2026-12-07 确认预期）。
        // 翻图模式下方向键翻图/滚动，OK 调出工具栏进控件模式、焦点落工具栏。
        if (mControlsMode) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                return super.onKeyDown(keyCode, event);
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                View focused = getCurrentFocus();
                if (focused == mBinding.prevEpisode || focused == mBinding.tocEpisode || focused == mBinding.nextEpisode
                        || focused == mBinding.modeToggle
                        || focused == mBinding.zoomOut || focused == mBinding.zoomIn || focused == mBinding.zoomReset) {
                    return super.onKeyDown(keyCode, event);
                }
                hideControls();
                return true;
            }
        }
        // 翻图模式：上下左右键一律先全藏（上方+下方同时 GONE），再翻图/滚动。
        // 已全藏时 hideAll 是幂等的，不影响后续翻页。菜单键不在此列：切换横/纵模式
        // 时不重显下方提示（审核点 3 允许不重显），翻页后仍是全藏。
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            hideAll();
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (mVertical) mBinding.recyclerView.smoothScrollBy(0, -400);
                else prevImage();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (mVertical) mBinding.recyclerView.smoothScrollBy(0, 400);
                else nextImage();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (!mVertical) prevImage();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (!mVertical) nextImage();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // 按 OK 调出工具栏（showControls 只显 titleBar、下方仍藏），焦点落
                // 目录按钮（无话落切换胶囊），左右键选择、OK 选定、返回隐藏。
                showControls();
                return true;
            case KeyEvent.KEYCODE_MENU:
                toggleMode();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }
}
