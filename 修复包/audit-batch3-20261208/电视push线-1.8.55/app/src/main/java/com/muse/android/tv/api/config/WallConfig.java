package com.muse.android.tv.api.config;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.muse.android.tv.App;
import com.muse.android.tv.bean.Config;
import com.muse.android.tv.event.ConfigEvent;
import com.muse.android.tv.impl.Callback;
import com.muse.android.tv.setting.Setting;
import com.muse.android.tv.utils.Download;
import com.muse.android.tv.utils.FileUtil;
import com.muse.android.tv.utils.ResUtil;
import com.muse.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Prefers;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;

public class WallConfig extends BaseConfig {

    private static final String TAG = WallConfig.class.getSimpleName();

    private String loadedUrl;

    public static WallConfig get() {
        return Loader.INSTANCE;
    }

    public static String getUrl() {
        return get().getConfig().getUrl();
    }

    public static String getDesc() {
        return get().getConfig().getDesc();
    }

    // 审计 P2-24：壁纸来源独立标记（Prefers，不动 Room 表结构）。
    // 值："manual:<url>"=用户在设置页手动挑选的壁纸；"vod"=跟随 VOD 配置
    // wallpaper 字段；无此键=旧数据（标记机制上线前），initWall 退回旧的
    // 名字相等判定兼容，用户下次手动挑选或 VOD 壁纸真变同步后即写入标记。
    private static final String KEY_WALL_SOURCE = "wall_source";
    private static final String SOURCE_VOD = "vod";
    private static final String SOURCE_MANUAL_PREFIX = "manual:";

    /** 设置页手动挑选壁纸的唯一入口（手机 SettingFragment / 电视 SettingActivity
     *  的壁纸行与壁纸历史都经此）：打手动标记，之后 VOD 壁纸地址变化不再覆盖，
     *  哪怕手动壁纸与 VOD 配置同名（P2-24 原靠名字相等区分，同名即误覆盖）。 */
    public static void load(Config config, Callback callback) {
        Prefers.put(KEY_WALL_SOURCE, SOURCE_MANUAL_PREFIX + config.getUrl());
        get().config(config).load(callback);
    }

    /** 当前已存壁纸是否用户手动挑选（标记里的地址与已存地址一致才算；
     *  不一致说明已存壁纸已被别处换掉，如恢复备份，标记作废走旧判定）。 */
    public static boolean isManualWall(String storedUrl) {
        String source = Prefers.getString(KEY_WALL_SOURCE, "");
        return storedUrl != null && source.equals(SOURCE_MANUAL_PREFIX + storedUrl);
    }

    /** 当前壁纸来源是否为 VOD 配置（上次同步落定时打标）。 */
    public static boolean isVodWall() {
        return SOURCE_VOD.equals(Prefers.getString(KEY_WALL_SOURCE, ""));
    }

    /** 是否已有来源标记（手动或 VOD）；无标记=旧数据。手动标记与已存地址
     *  不匹配时（恢复备份换了壁纸）标记作废，initWall 按旧判定处理。 */
    public static boolean hasWallSourceMark(String storedUrl) {
        return isVodWall() || isManualWall(storedUrl);
    }

    /** VOD 壁纸同步落定后打标记：当前壁纸来源为 VOD 配置，后续地址变化继续跟随。 */
    public static void markVodWall() {
        Prefers.put(KEY_WALL_SOURCE, SOURCE_VOD);
    }

    public WallConfig init() {
        return config(Config.wall());
    }

    public WallConfig config(Config config) {
        this.config = config;
        if (config.isEmpty()) return this;
        this.sync = config.getUrl().equals(VodConfig.get().getWall());
        return this;
    }

    public void load() {
        if (sync) return;
        load(new Callback());
    }

    public boolean isWallReady(String url) {
        if (url == null || !Path.wallCache().exists()) return false;
        if (url.equals(loadedUrl)) return true;
        // 审计 P2-23：loadedUrl 只是内存字段，冷启动恒为 null，地址没变也整张重下载。
        // 本地壁纸文件与快照都在、且已存配置地址与目标一致，即视为就绪，不再重下载。
        return url.equals(getConfig().getUrl()) && Path.wall(0).exists();
    }

    @Override
    protected String getTag() {
        return TAG;
    }

    @Override
    protected Config defaultConfig() {
        return Config.wall();
    }

    @Override
    protected void postEvent() {
        super.postEvent();
        ConfigEvent.wall();
    }

    @Override
    protected void load(Config config) throws Throwable {
        File file = Path.wall(0);
        checkUrl(config.getUrl(), file);
        setWallType(file);
        setSnapshot(file);
        loadedUrl = config.getUrl();
    }

    @Override
    protected boolean isLoaded() {
        return false;
    }

    private void checkUrl(String url, File file) throws Throwable {
        if (url.startsWith("file")) FileUtil.copyAtomically(Path.local(url), file);
        else Download.create(UrlUtil.convert(url), file).tag(TAG).get();
        if (!Path.exists(file)) throw new FileNotFoundException();
    }

    private void setWallType(File file) {
        Setting.putWallType(0);
        if (isGif(file)) Setting.putWallType(1);
        else if (isVideo(file)) Setting.putWallType(2);
    }

    private void setSnapshot(File file) throws Throwable {
        Bitmap bitmap = Glide.with(App.get()).asBitmap().frame(0).load(file).override(ResUtil.getScreenWidth(), ResUtil.getScreenHeight()).skipMemoryCache(true).diskCacheStrategy(DiskCacheStrategy.NONE).submit().get();
        try (FileOutputStream fos = new FileOutputStream(Path.wallCache())) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 100, fos);
        } finally {
            bitmap.recycle();
        }
    }

    private boolean isVideo(File file) {
        try (MediaMetadataRetriever retriever = new MediaMetadataRetriever()) {
            retriever.setDataSource(file.getAbsolutePath());
            return "yes".equalsIgnoreCase(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isGif(File file) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            return "image/gif".equals(options.outMimeType);
        } catch (Exception e) {
            return false;
        }
    }

    private static class Loader {
        static volatile WallConfig INSTANCE = new WallConfig();
    }
}
