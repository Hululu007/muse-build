package com.muse.android.tv.api.config;

import android.text.TextUtils;

import com.muse.android.tv.App;
import com.muse.android.tv.api.Decoder;
import com.muse.android.tv.api.loader.BaseLoader;
import com.muse.android.tv.api.loader.LocalSourceHub;
import com.muse.android.tv.bean.Config;
import com.muse.android.tv.bean.Depot;
import com.muse.android.tv.bean.Parse;
import com.muse.android.tv.bean.Rule;
import com.muse.android.tv.bean.Site;
import com.muse.android.tv.event.ConfigEvent;
import com.muse.android.tv.event.RefreshEvent;
import com.muse.android.tv.impl.Callback;
import com.muse.android.tv.setting.Setting;
import com.muse.android.tv.utils.UrlUtil;
import com.github.catvod.bean.Doh;
import com.github.catvod.bean.Header;
import com.github.catvod.bean.Proxy;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.utils.Json;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public class VodConfig extends BaseConfig {

    private static final String TAG = VodConfig.class.getSimpleName();

    private Site home;
    private String wall;
    private Parse parse;
    private List<Doh> doh;
    private List<Rule> rules;
    private List<Site> sites;
    private List<String> ads;
    private List<String> flags;
    private List<Parse> parses;

    public static VodConfig get() {
        return Loader.INSTANCE;
    }

    public static int getCid() {
        return get().getConfig().getId();
    }

    public static String getUrl() {
        return get().getConfig().getUrl();
    }

    public static String getDesc() {
        return get().getConfig().getDesc();
    }

    public static int getHomeIndex() {
        return get().getSites().indexOf(get().getHome());
    }

    public static boolean hasParse() {
        return !get().getParses().isEmpty();
    }

    public static void load(Config config, Callback callback) {
        get().clear().config(config).load(callback);
    }

    public VodConfig init() {
        return config(Config.vod());
    }

    public VodConfig config(Config config) {
        this.config = config;
        return this;
    }

    public VodConfig clear() {
        ads = null;
        doh = null;
        home = null;
        wall = null;
        parse = null;
        sites = null;
        flags = null;
        rules = null;
        parses = null;
        SpiderDebug.clearSpiderOrigin();
        BaseLoader.get().clear();
        RuleConfig.get().invalidate();
        return this;
    }

    @Override
    protected String getTag() {
        return TAG;
    }

    @Override
    protected Config defaultConfig() {
        return Config.vod();
    }

    @Override
    protected void postEvent() {
        super.postEvent();
        ConfigEvent.vod();
    }

    @Override
    protected void load(Config config) throws Throwable {
        String json = Decoder.getJson(UrlUtil.convert(config.getUrl()), TAG);
        checkJson(config, Json.parse(json).getAsJsonObject());
    }

    @Override
    protected boolean isLoaded() {
        return !getSites().isEmpty();
    }

    private void checkJson(Config config, JsonObject object) throws Throwable {
        if (object.has("msg")) {
            throw new Exception(object.get("msg").getAsString());
        } else if (object.has("urls")) {
            parseDepot(config, object);
        } else {
            parseConfig(config, object);
        }
    }

    private void parseDepot(Config config, JsonObject object) throws Throwable {
        List<Depot> items = Depot.arrayFrom(object.getAsJsonArray("urls").toString());
        List<Config> configs = new ArrayList<>();
        for (Depot item : items) configs.add(Config.find(item, VOD));
        if (configs.isEmpty()) throw new Exception("Depot urls is empty");
        load(this.config = configs.get(0));
        Config.delete(config.getUrl());
    }

    private void parseConfig(Config config, JsonObject object) {
        LocalSourceHub.setCurrentConfigUrl(config.getUrl());
        LocalSourceHub.inject(object);
        LocalSourceHub.resolveRelative(object, config.getUrl());
        initList(object);
        initLive(config, object);
        initWall(config, object);
        initSite(config, object);
        initParse(config, object);
        config.setLogo(Json.safeString(object, "logo"));
        config.setAssrt(Json.safeString(object, "assrt"));
        config.setNotice(Json.safeString(object, "notice"));
        config.setDanmaku(Json.safeString(object, "danmaku"));
        LocalSourceHub.preheatAsync(getSites());
    }

    private void initList(JsonObject object) {
        setHeaders(Header.arrayFrom(fetchArray(object, "headers")));
        setProxy(Proxy.arrayFrom(fetchArray(object, "proxy")));
        setRules(Rule.arrayFrom(fetchArray(object, "rules")));
        setDoh(Doh.arrayFrom(fetchArray(object, "doh")));
        setFlags(Json.safeListString(object, "flags"));
        setHosts(Json.safeListString(object, "hosts"));
        setAds(Json.safeListString(object, "ads"));
    }

    private void initLive(Config config, JsonObject object) {
        if (Json.isEmpty(object, "lives")) return;
        Config temp = Config.find(config, LIVE).save();
        boolean sync = LiveConfig.get().needSync(config.getUrl());
        if (sync) LiveConfig.get().config(temp.update()).parse(object);
    }

    private void initWall(Config config, JsonObject object) {
        if (Json.isEmpty(object, "wallpaper")) return;
        this.wall = Json.safeString(object, "wallpaper");
        // 审计 P1-14+P2-23：先在换配置前判定地址是否与已存一致、本地文件是否就绪——
        // 地址与已存一致时 needSync 也为 true，但这不等于地址变了；无条件 putWall(0)
        // 会把用户选的内置壁纸 1/2/3 每次冷启动重置回 VOD 壁纸，地址没变也整张重下载。
        // 只有地址真的变了才切回 VOD 壁纸并下载；地址没变只在本地文件缺失时补下载。
        Config stored = WallConfig.get().getConfig();
        boolean sameUrl = wall.equals(stored.getUrl());
        boolean ready = sameUrl && WallConfig.get().isWallReady(wall);
        Config temp = Config.find(wall, config.getName(), WALL).save();
        // 审计 P2-24：手动挑选的壁纸靠独立来源标记保护（WallConfig.load 打标），
        // 不再靠名字相等区分——手动壁纸与 VOD 配置同名、之后 VOD 壁纸地址变化
        // 也不覆盖。旧数据无标记时退回旧判定（已存壁纸名与 VOD 配置名相等视为
        // 来自 VOD、地址变了跟随；名字不同视为手动、不覆盖），与标记上线前
        // 行为一致；本次同步落定或用户下次手动挑选后即有标记。
        boolean manual = WallConfig.isManualWall(stored.getUrl());
        // 地址没变（sameUrl）照第一批逻辑走：不重置内置壁纸、只在本地文件
        // 缺失时补下载，手动壁纸恰与 VOD 地址相同也不例外（标记仍保护它）。
        boolean sync = sameUrl || (!manual && (WallConfig.get().needSync(wall)
                || WallConfig.isVodWall()
                || (!WallConfig.hasWallSourceMark(stored.getUrl()) && isWallFromVod(stored, config))));
        if (sync) {
            WallConfig.get().config(temp.update());
            if (!sameUrl) {
                Setting.putWall(0);
                WallConfig.markVodWall();
            }
            if (!ready) WallConfig.get().load(new Callback());
        }
    }

    /** 旧数据兼容判定（P2-24）：无来源标记时，已存壁纸名与 VOD 配置名相等
     *  视为壁纸来自该 VOD 配置。有标记时不走这里（手动标记优先保护、
     *  VOD 标记直接跟随），同名手动壁纸不再被误覆盖。 */
    private boolean isWallFromVod(Config stored, Config config) {
        return stored != null && !TextUtils.isEmpty(stored.getName())
                && stored.getName().equals(config.getName());
    }

    private void initSite(Config config, JsonObject object) {
        LocalSourceHub.pruneForeignLocalSites(object, config.getUrl());
        LocalSourceHub.dedupSites(object);
        String spider = Json.safeString(object, "spider");
        BaseLoader.get().parseJar(spider, true);
        setSites(Json.safeListElement(object, "sites").stream().map(e -> Site.objectFrom(e, spider)).distinct().collect(Collectors.toCollection(ArrayList::new)));
        Map<String, Site> items = Site.findAll().stream().collect(Collectors.toMap(Site::getKey, Function.identity()));
        getSites().forEach(site -> site.sync(items.get(site.getKey())));
        // 2026-11-30 批 4-4：开了 cookieSync 的条目登记域名（没有任何条目开 = 表为空 = OkHttp 行为不变）
        com.github.catvod.net.interceptor.CookieSyncInterceptor.reset(getSites().stream().flatMap(site -> site.getCookieSyncHosts().stream()).collect(Collectors.toList()));
        setHome(config, getSites().isEmpty() ? new Site() : getSites().stream().filter(item -> item.getKey().equals(config.getHome())).findFirst().orElse(getSites().get(0)), false);
    }

    private void initParse(Config config, JsonObject object) {
        setParses(Json.safeListElement(object, "parses").stream().map(Parse::objectFrom).distinct().collect(Collectors.toCollection(ArrayList::new)));
        setParse(config, getParses().isEmpty() ? new Parse() : getParses().stream().filter(item -> item.getName().equals(config.getParse())).findFirst().orElse(getParses().get(0)), false);
    }

    public List<Site> getSites() {
        return sites == null ? Collections.emptyList() : sites;
    }

    private void setSites(List<Site> sites) {
        this.sites = sites;
        // 下一批：有源即记「本进程曾加载成功过」——ConfigGuard 只在加载成功过、后来又变空时才自动重载并提示。
        if (sites != null && !sites.isEmpty()) ConfigGuard.markLoaded();
    }

    public List<Parse> getParses() {
        return parses == null ? Collections.emptyList() : parses;
    }

    private void setParses(List<Parse> parses) {
        if (!parses.isEmpty()) parses.add(0, Parse.god());
        this.parses = parses;
    }

    public List<Doh> getDoh() {
        List<Doh> items = Doh.get(App.get());
        if (doh == null) return items;
        items.removeAll(doh);
        items.addAll(doh);
        return items;
    }

    private void setDoh(List<Doh> doh) {
        this.doh = doh;
    }

    public List<Rule> getRules() {
        return rules == null ? Collections.emptyList() : rules;
    }

    private void setRules(List<Rule> rules) {
        this.rules = rules;
        RuleConfig.get().invalidate();
    }

    public List<Parse> getParses(int type) {
        return getParses().stream().filter(item -> item.getType() == type).toList();
    }

    public List<Parse> getParses(int type, String flag) {
        List<Parse> items = getParses(type);
        List<Parse> filter = items.stream().filter(item -> item.getExt().getFlag().contains(flag)).toList();
        return filter.isEmpty() ? items : filter;
    }

    public List<String> getFlags() {
        return flags == null ? Collections.emptyList() : flags;
    }

    private void setFlags(List<String> flags) {
        this.flags = flags;
    }

    public List<String> getAds() {
        return ads == null ? Collections.emptyList() : ads;
    }

    private void setAds(List<String> ads) {
        this.ads = ads;
        RuleConfig.get().invalidate();
    }

    public Parse getParse() {
        return parse == null ? new Parse() : parse;
    }

    public void setParse(Parse parse) {
        setParse(getConfig(), parse, true);
    }

    public Site getHome() {
        return home == null ? new Site() : home;
    }

    public void setHome(Site site) {
        setHome(getConfig(), site, true);
        RefreshEvent.home();
    }

    public String getWall() {
        return TextUtils.isEmpty(wall) ? "" : wall;
    }

    public Parse getParse(String name) {
        return getParses().stream().filter(item -> item.getName().equals(name)).findFirst().orElse(new Parse());
    }

    public Site getSite(String key) {
        return getSites().stream().filter(item -> item.getKey().equals(key)).findFirst().orElse(new Site());
    }

    private void setParse(Config config, Parse parse, boolean save) {
        this.parse = parse;
        this.parse.setSelected(true);
        config.setParse(parse.getName());
        getParses().forEach(item -> item.setSelected(parse));
        if (save) config.save();
    }

    private void setHome(Config config, Site site, boolean save) {
        // v105：切源 = 全新浏览器（Liu 2026-11-14 定）——换站时清掉别的站蜘蛛记的域名（detailOrigin/lastSpiderOrigin），
        // 新站从零开始，不带上一个站的记录；但保留要进的站自己的记录（P站靠蜘蛛记的 cn 镜像进站，清掉只能走慢入口带遮罩）。
        if (home != null && site != null && !TextUtils.equals(home.getKey(), site.getKey())) {
            SpiderDebug.clearSpiderOriginExcept(site.getKey());
        }
        home = site;
        home.setSelected(true);
        config.setHome(home.getKey());
        if (save) config.save();
        getSites().forEach(item -> item.setSelected(home));
    }

    private static class Loader {
        static volatile VodConfig INSTANCE = new VodConfig();
    }
}
