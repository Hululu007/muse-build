package com.muse.android.tv.utils;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ClickableSpan;
import android.util.LruCache;
import android.widget.TextView;

import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Prefers;
import com.github.catvod.utils.Trans;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLException;

import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 壳子翻译（Liu 2026-12-06）：分类标题、影片卡片标题、详情页导演/演员、播放页影片标题、简介。
 * <p>
 * 只改「显示文字」：搜索/快搜关键词、推送、历史、收藏、链接点击用的都还是原文（见 {@link #raw(TextView)}）。
 * v2：接口表 {@link #table()}——表的先后就是轮询顺序（内置：谷歌词典 → 微软必应网页翻译 → 谷歌 gtx → appworlds，
 * 之后是设置里添加的自定义接口）。勾选按接口 key 存（存的是「没勾的」，新加的接口默认勾上）。
 * 同一条文本按顺序逐个试，前一个翻出来就结束，后面的不请求（不并发竞速）；失败/超时/限流才轮到下一个；全失败显示原文。
 * 连不上（DNS 失败、连接被拒/超时、TLS 被掐）或 429 → 该接口跳过 10 分钟；连接超时约 2 秒，读超时约 4 秒。
 * 中文字符 ≥30% 不翻；含假名判定为日文（接口 sl/from 均为 auto 自动识别），不受汉字占比限制——日文汉字与中文同码位，
 * 只按汉字占比会把「進撃の巨人」这类误判成中文不翻。纯汉字（无假名）分不出中日，按中文不翻。结果按原文缓存；接口把原文原样退回（或只改空白/标点）视为没翻，
 * 拒收并轮到下一个接口，原文不进缓存——原文末尾带个汉字时只查「含中文」会误收（如长英文标题末尾的「色」）。
 * 先显示原文，译文回来再替换，不阻塞任何加载。浏览器、字幕不做。
 */
public final class Translator {

    // ---------------- 接口表 ----------------

    /** 一个翻译接口。 */
    public abstract static class Api {
        public final String key;
        public final String name;
        public final String shortName;
        /** 能否把多行用换行拼成一次请求（返回须保持行数）。 */
        public final boolean batch;

        Api(String key, String name, String shortName, boolean batch) {
            this.key = key;
            this.name = name;
            this.shortName = shortName;
            this.batch = batch;
        }

        /** 返回译文原样（不判中文）；接口没给出结果返回 null；网络/HTTP 失败抛异常。 */
        abstract String call(String q) throws Exception;

        public boolean isCustom() {
            return false;
        }
    }

    /** 谷歌 dict-chrome-ex（Liu xHamster 源 g_dict）。 */
    static final class GoogleDict extends Api {
        GoogleDict() {
            super("g_dict", "谷歌 词典接口（dict-chrome-ex）", "谷歌词典", true);
        }

        @Override
        String call(String q) throws Exception {
            HttpUrl url = HttpUrl.parse("https://clients5.google.com/translate_a/t").newBuilder().addQueryParameter("client", "dict-chrome-ex").addQueryParameter("sl", "auto").addQueryParameter("tl", "zh-CN").addQueryParameter("q", q).build();
            Resp r = send(this, new Request.Builder().url(url).header("User-Agent", UA).build());
            r.requireJson(this);
            Object x = new JSONArray(r.body).get(0);
            return x instanceof JSONArray ? ((JSONArray) x).optString(0, null) : String.valueOf(x);
        }
    }

    /** 谷歌 gtx（Liu xHamster 源 g_gtx）。 */
    static final class GoogleGtx extends Api {
        GoogleGtx() {
            super("g_gtx", "谷歌 gtx 接口", "谷歌gtx", true);
        }

        @Override
        String call(String q) throws Exception {
            HttpUrl url = HttpUrl.parse("https://translate.googleapis.com/translate_a/single").newBuilder().addQueryParameter("client", "gtx").addQueryParameter("sl", "auto").addQueryParameter("tl", "zh-CN").addQueryParameter("dt", "t").addQueryParameter("q", q).build();
            Resp r = send(this, new Request.Builder().url(url).header("User-Agent", UA).build());
            r.requireJson(this);
            return flatten(new JSONArray(r.body).getJSONArray(0));
        }
    }

    /** appworlds（国内可直连，Liu xHamster 源）。 */
    static final class Appworlds extends Api {
        Appworlds() {
            super("appworlds", "appworlds（国内可直连）", "appworlds", true);
        }

        @Override
        String call(String q) throws Exception {
            HttpUrl url = HttpUrl.parse("https://translate.appworlds.cn").newBuilder().addQueryParameter("text", q).addQueryParameter("from", "auto").addQueryParameter("to", "zh-CN").build();
            Resp r = send(this, new Request.Builder().url(url).header("User-Agent", UA).build());
            r.requireOk();
            JSONObject j = new JSONObject(r.body);
            return j.optInt("code") == 200 ? j.optString("data", null) : null;
        }
    }

    /**
     * 微软：必应网页翻译（www.bing.com/translator；国内可能被转到 cn.bing.com——取 token 和翻译都用最终的 host）。
     * 旧的 edge.microsoft.com/translate/auth 免费 token 接口已下线（固定 404），v2 不再用。
     * token 从翻译页取（IG、IID、params_AbusePreventionHelper = [key,"token",有效毫秒]），缓存到过期前 1 分钟（最长 1 小时）；
     * 翻译返回不是 JSON 数组（如 {"statusCode":205}）就清 token 重取一次。
     */
    static final class Bing extends Api {
        private static final Pattern P_IG = Pattern.compile("IG:\"([0-9A-Fa-f]+)\"");
        private static final Pattern P_IID = Pattern.compile("data-iid=\"([^\"]+)\"");
        private static final Pattern P_APH = Pattern.compile("params_AbusePreventionHelper\\s*=\\s*\\[\\s*(\\d+)\\s*,\\s*\"([^\"]+)\"\\s*,\\s*(\\d+)");
        private String host, ig, iid, tkey, token;
        private long until;

        Bing() {
            super("ms_bing", "微软 必应网页翻译（bing.com/translator）", "微软", true);
        }

        synchronized void reset() {
            token = null;
        }

        /** {host, IG, IID, key, token} */
        synchronized String[] auth() throws IOException {
            long now = System.currentTimeMillis();
            if (token != null && now < until) return new String[]{host, ig, iid, tkey, token};
            Request req = new Request.Builder().url("https://www.bing.com/translator").header("User-Agent", UA).header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8").build();
            Resp r = send(this, req);
            r.requireOk();
            String[] t = parseAuth(r.body);
            if (t == null) throw new Skip("bing 翻译页里没找到 token");
            host = TextUtils.isEmpty(r.host) ? "www.bing.com" : r.host;
            ig = t[0];
            iid = t[1];
            tkey = t[2];
            token = t[3];
            long ttl = Math.min(Long.parseLong(t[4]), 3600000L);
            until = now + Math.max(60000L, ttl - 60000L);
            return new String[]{host, ig, iid, tkey, token};
        }

        /** 从翻译页 html 取 {IG, IID, key, token, 有效毫秒}；取不全返回 null。 */
        static String[] parseAuth(String html) {
            if (html == null) return null;
            Matcher ig = P_IG.matcher(html), iid = P_IID.matcher(html), aph = P_APH.matcher(html);
            if (!ig.find() || !iid.find() || !aph.find()) return null;
            return new String[]{ig.group(1), iid.group(1), aph.group(1), aph.group(2), aph.group(3)};
        }

        @Override
        String call(String q) throws Exception {
            for (int round = 0; round < 2; round++) {
                String[] a = auth();
                HttpUrl url = HttpUrl.parse("https://" + a[0] + "/ttranslatev3").newBuilder().addQueryParameter("isVertical", "1").addQueryParameter("IG", a[1]).addQueryParameter("IID", a[2] + ".1").build();
                RequestBody body = new FormBody.Builder().add("fromLang", "auto-detect").add("to", "zh-Hans").add("text", q).add("token", a[4]).add("key", a[3]).build();
                Request req = new Request.Builder().url(url).header("User-Agent", UA).header("Referer", "https://" + a[0] + "/translator").post(body).build();
                Resp r = send(this, req);
                String b = r.body == null ? "" : r.body.trim();
                if (r.code == 200 && b.startsWith("[")) {
                    return new JSONArray(b).getJSONObject(0).getJSONArray("translations").getJSONObject(0).optString("text", null);
                }
                reset();
            }
            return null;
        }
    }

    /** 设置里添加的自定义接口：地址模板 {q}、GET/POST、请求体模板、Content-Type、请求头、结果路径。 */
    public static final class Custom extends Api {
        public final String url, method, body, ctype, headers, path;

        public Custom(String key, String name, String url, String method, String body, String ctype, String headers, String path, boolean batch) {
            super(key, name, name, batch);
            this.url = nz(url).trim();
            this.method = "POST".equalsIgnoreCase(nz(method).trim()) ? "POST" : "GET";
            this.body = nz(body);
            this.ctype = nz(ctype).trim();
            this.headers = nz(headers);
            this.path = nz(path).trim();
        }

        @Override
        public boolean isCustom() {
            return true;
        }

        boolean isPost() {
            return "POST".equals(method);
        }

        /** 填写检查：有问题返回提示，没问题返回 null。 */
        public String validate() {
            if (name.trim().isEmpty()) return "名称不能为空";
            String u = url.toLowerCase(Locale.ROOT);
            if (!u.startsWith("http://") && !u.startsWith("https://")) return "地址要以 http:// 或 https:// 开头";
            if (HttpUrl.parse(url.replace("{q}", "x")) == null) return "地址格式不对";
            if (!url.contains("{q}") && !(isPost() && body.contains("{q}"))) return "地址或请求体里要有 {q}（代表要翻的原文）";
            if (isPost() && body.trim().isEmpty()) return "POST 需要填请求体模板";
            return null;
        }

        String contentType() {
            if (!ctype.isEmpty()) return ctype;
            String b = body.trim();
            return b.startsWith("{") || b.startsWith("[") ? "application/json; charset=utf-8" : "application/x-www-form-urlencoded";
        }

        Request build(String q) throws IOException {
            String enc = urlEnc(q);
            HttpUrl u = HttpUrl.parse(url.replace("{q}", enc));
            if (u == null) throw new IOException("地址格式不对");
            Request.Builder b = new Request.Builder().url(u).header("User-Agent", UA);
            for (String line : headers.split("\n")) {
                int i = line.indexOf(':');
                if (i <= 0) continue;
                String k = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
                if (k.isEmpty()) continue;
                try {
                    b.header(k, v);
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (isPost()) {
                String ct = contentType();
                String filled = body.replace("{q}", ct.toLowerCase(Locale.ROOT).contains("json") ? jsonEsc(q) : enc);
                b.post(RequestBody.create(filled, MediaType.parse(ct)));
            }
            return b.build();
        }

        @Override
        String call(String q) throws Exception {
            Resp r = send(this, build(q));
            r.requireOk();
            String out = pick(r.body, path);
            if (out == null) throw new IOException("结果路径「" + path + "」没取到值，返回开头：" + snippet(r.body));
            return out;
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("key", key).put("name", name).put("url", url).put("method", method).put("body", body).put("ctype", ctype).put("headers", headers).put("path", path).put("batch", batch);
        }

        static Custom fromJson(JSONObject o) {
            return new Custom(o.optString("key"), o.optString("name"), o.optString("url"), o.optString("method"), o.optString("body"), o.optString("ctype"), o.optString("headers"), o.optString("path"), o.optBoolean("batch", false));
        }
    }

    /** 内置接口，顺序 = 轮询顺序（Liu 2026-12-06 11:16 定）。加内置接口：写一个 Api 子类，放进这张表。 */
    static final List<Api> BUILTIN = Collections.unmodifiableList(Arrays.asList(new GoogleDict(), new Bing(), new GoogleGtx(), new Appworlds()));

    // ---------------- 常量与状态 ----------------

    private static final String KEY_ON = "translate_on";
    private static final String KEY_OFF = "translate_api_off";
    private static final String KEY_CUSTOM = "translate_custom";
    private static final int CONNECT_TIMEOUT = 2000;
    private static final int READ_TIMEOUT = 4000;
    private static final int CALL_TIMEOUT = 8000;
    /** appworlds 服务器本身慢（2026-12-06 实测首字节约 3.5 s、总 4.0–4.6 s），读超时放宽到 7 s，连接超时仍 2 s。 */
    private static final int SLOW_READ_TIMEOUT = 7000;
    private static final int SLOW_CALL_TIMEOUT = 10000;
    static final long SKIP_MS = 10 * 60 * 1000L;
    private static final int MAX_Q = 1000;
    private static final int SHORT_MAX = 200;
    private static final int BATCH_MAX = 40;
    private static final long BATCH_DELAY = 150;
    private static final int MAX_INFLIGHT = 2;
    static final String TEST_TEXT = "Hello, how are you today?";
    static final String UA = "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private static final LruCache<String, String> CACHE = new LruCache<>(800);
    /** 接口 key → 跳过到这个时间点（连不上 / 429）。 */
    static final Map<String, Long> DEAD = new ConcurrentHashMap<>();
    /** 已确认连得上的接口（收到过 HTTP 响应）。没确认的接口同一时刻只让一个请求去探，其余直接轮到下一个。 */
    static final Set<String> REACHED = ConcurrentHashMap.newKeySet();
    private static final Set<String> PROBING = ConcurrentHashMap.newKeySet();
    /** 长文本只有部分块翻出来的原文 key：这次显示拼好的结果，但不缓存，免得没翻的那块原文被当译文定死。 */
    private static final Set<String> PARTIAL = ConcurrentHashMap.newKeySet();
    // 以下三个只在主线程读写
    private static final Map<String, List<Sink>> WAIT = new HashMap<>();
    private static final LinkedHashSet<String> QUEUE = new LinkedHashSet<>();
    private static final Map<TextView, String[]> SHOWN = new WeakHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(MAX_INFLIGHT + 1);

    private static Handler handler;
    private static OkHttpClient client;
    private static OkHttpClient slowClient;
    private static volatile List<Custom> customs;
    private static boolean flushPosted;
    private static int inflight;

    private interface Sink {
        boolean alive();

        void done(String out);
    }

    /** 自定义接口「测试」结果回调（主线程）。 */
    public interface TestCallback {
        void onResult(boolean ok, String message);
    }

    private Translator() {
    }

    // ---------------- 设置 ----------------

    public static boolean isOn() {
        return Prefers.getBoolean(KEY_ON, false);
    }

    public static void setOn(boolean on) {
        Prefers.put(KEY_ON, on);
        resetHealth();
    }

    /** 清掉「跳过 10 分钟」等记录（开关翻译、在接口弹窗点确定时调用——比如刚开/关了 VPN）。 */
    public static void resetHealth() {
        DEAD.clear();
        REACHED.clear();
    }

    /** 全部接口：内置在前（固定顺序），自定义在后（添加顺序）。 */
    public static List<Api> table() {
        List<Api> list = new ArrayList<>(BUILTIN);
        list.addAll(customs());
        return list;
    }

    private static Set<String> offKeys() {
        Set<String> set = new HashSet<>();
        try {
            JSONArray a = new JSONArray(Prefers.getString(KEY_OFF, "[]"));
            for (int i = 0; i < a.length(); i++) set.add(a.optString(i));
        } catch (Exception ignored) {
        }
        return set;
    }

    private static void saveOff(Set<String> off) {
        Prefers.put(KEY_OFF, new JSONArray(off).toString());
    }

    public static boolean isEnabled(Api api) {
        return !offKeys().contains(api.key);
    }

    /** 勾选/取消；取消后一个都不剩就拒绝并返回 false。 */
    public static boolean setEnabled(String key, boolean on) {
        Set<String> off = offKeys();
        if (on) off.remove(key);
        else {
            off.add(key);
            boolean any = false;
            for (Api a : table()) if (!off.contains(a.key)) any = true;
            if (!any) return false;
        }
        saveOff(off);
        return true;
    }

    /** 按表的顺序列出勾选了的接口；万一一个都没勾（比如删掉了唯一勾选的自定义接口），按全选处理。 */
    static List<Api> chosen() {
        Set<String> off = offKeys();
        List<Api> all = table(), list = new ArrayList<>();
        for (Api a : all) if (!off.contains(a.key)) list.add(a);
        return list.isEmpty() ? all : list;
    }

    public static String getApiSummary() {
        List<String> names = new ArrayList<>();
        for (Api a : chosen()) names.add(a.shortName);
        return TextUtils.join("、", names);
    }

    public static synchronized List<Custom> customs() {
        if (customs != null) return customs;
        List<Custom> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefers.getString(KEY_CUSTOM, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !o.optString("key").isEmpty()) list.add(Custom.fromJson(o));
            }
        } catch (Exception ignored) {
        }
        return customs = Collections.unmodifiableList(list);
    }

    public static String newCustomKey() {
        return "c_" + System.currentTimeMillis();
    }

    /** 新增或按 key 覆盖一个自定义接口（新增的默认勾选）。 */
    public static synchronized void saveCustom(Custom c) {
        List<Custom> list = new ArrayList<>(customs());
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).key.equals(c.key)) {
                list.set(i, c);
                replaced = true;
            }
        }
        if (!replaced) list.add(c);
        storeCustoms(list);
        DEAD.remove(c.key);
        REACHED.remove(c.key);
    }

    public static synchronized void deleteCustom(String key) {
        List<Custom> list = new ArrayList<>(customs());
        Iterator<Custom> it = list.iterator();
        while (it.hasNext()) if (it.next().key.equals(key)) it.remove();
        storeCustoms(list);
        Set<String> off = offKeys();
        if (off.remove(key)) saveOff(off);
        DEAD.remove(key);
    }

    private static void storeCustoms(List<Custom> list) {
        JSONArray a = new JSONArray();
        for (Custom c : list) {
            try {
                a.put(c.toJson());
            } catch (JSONException ignored) {
            }
        }
        Prefers.put(KEY_CUSTOM, a.toString());
        customs = Collections.unmodifiableList(list);
    }

    /** 设置页「翻译接口」：多选（至少保留一个），可添加/编辑/删除自定义接口。界面见 {@link TranslateApiDialog}。 */
    public static void showApiDialog(Activity activity, Runnable onChange) {
        TranslateApiDialog.show(activity, onChange);
    }

    /** 自定义接口「测试」：用一句英文直接调这个接口（不走轮询，不影响跳过记录），结果回主线程。 */
    public static void test(Custom c, TestCallback cb) {
        POOL.execute(() -> {
            long t0 = System.currentTimeMillis();
            boolean ok;
            String msg;
            try {
                String out = c.call(TEST_TEXT);
                out = out == null ? "" : out.trim();
                long ms = System.currentTimeMillis() - t0;
                ok = hasCjk(out);
                msg = (ok ? "成功（" : "返回了结果，但没有中文（") + ms + " ms）：" + snippet(out);
            } catch (Throwable e) {
                ok = false;
                msg = "失败：" + describe(e);
            }
            boolean fok = ok;
            String fmsg = msg;
            main().post(() -> cb.onResult(fok, fmsg));
        });
    }

    // ---------------- 显示钩子（主线程） ----------------

    /** 代替 view.setText(text)：先显示原文，译文回来且这个 view 仍显示同一条时再替换。 */
    public static void bind(TextView view, CharSequence text) {
        String raw = text == null ? "" : text.toString();
        view.setText(raw);
        SHOWN.put(view, new String[]{raw, raw});
        if (!isOn() || !needs(raw)) return;
        Sink sink = new Sink() {
            @Override
            public boolean alive() {
                String[] s = SHOWN.get(view);
                return s != null && raw.equals(s[0]) && s[1].equals(view.getText().toString());
            }

            @Override
            public void done(String out) {
                if (out == null) return;
                if (raw.indexOf('\n') < 0) out = out.replace('\n', ' ');
                String next = keepEdges(raw, out);
                view.setText(next);
                SHOWN.put(view, new String[]{raw, next});
            }
        };
        String hit = CACHE.get(raw.trim());
        if (hit != null) sink.done(hit);
        else request(raw, sink);
    }

    /** 代替 view.setText(full)：只翻 full 里的 part（播放页标题里的片名），其余（集名等）不动。 */
    public static void bindPart(TextView view, CharSequence full, CharSequence part) {
        String all = full == null ? "" : full.toString();
        String p = part == null ? "" : part.toString().trim();
        view.setText(full);
        SHOWN.put(view, new String[]{all, all});
        if (!isOn() || p.isEmpty() || !all.contains(p) || !needs(p)) return;
        Sink sink = new Sink() {
            @Override
            public boolean alive() {
                String[] s = SHOWN.get(view);
                return s != null && all.equals(s[0]) && s[1].equals(view.getText().toString());
            }

            @Override
            public void done(String out) {
                if (out == null) return;
                String next = all.replace(p, out.replace('\n', ' '));
                view.setText(next);
                SHOWN.put(view, new String[]{all, next});
            }
        };
        String hit = CACHE.get(p);
        if (hit != null) sink.done(hit);
        else request(p, sink);
    }

    /** 被翻译过的 view 取原文（片名搜索、历史/收藏记录等必须用原文）；没翻过就是当前文字。 */
    public static String raw(TextView view) {
        String now = view.getText().toString();
        String[] s = SHOWN.get(view);
        return s != null && now.equals(s[1]) ? s[0] : now;
    }

    /**
     * 在 view.setText(Sniffer.buildClickable(...), SPANNABLE) 之后调用：导演/演员/简介。
     * 只翻显示出来的文字段（链接文字和普通文字分段翻），链接对象原样挂回去——点击仍按原来的 Result 搜原名。
     */
    public static void spans(TextView view) {
        if (!isOn()) return;
        CharSequence cs = view.getText();
        if (cs == null || cs.length() == 0) return;
        String whole = cs.toString();
        List<int[]> segs = new ArrayList<>();
        List<Object> marks = new ArrayList<>();
        if (cs instanceof Spanned) {
            Spanned src = (Spanned) cs;
            ClickableSpan[] links = src.getSpans(0, src.length(), ClickableSpan.class);
            Arrays.sort(links, (a, b) -> Integer.compare(src.getSpanStart(a), src.getSpanStart(b)));
            int pos = 0;
            for (ClickableSpan link : links) {
                int s = src.getSpanStart(link), e = src.getSpanEnd(link);
                if (s < pos || e <= s) continue;
                if (s > pos) {
                    segs.add(new int[]{pos, s});
                    marks.add(null);
                }
                segs.add(new int[]{s, e});
                marks.add(link);
                pos = e;
            }
            if (pos < whole.length()) {
                segs.add(new int[]{pos, whole.length()});
                marks.add(null);
            }
        } else {
            segs.add(new int[]{0, whole.length()});
            marks.add(null);
        }
        int n = segs.size();
        String[] pieces = new String[n];
        String[] outs = new String[n];
        int[] left = {0};
        for (int i = 0; i < n; i++) {
            pieces[i] = whole.substring(segs.get(i)[0], segs.get(i)[1]);
            if (needs(pieces[i])) left[0]++;
        }
        if (left[0] == 0) return;
        Runnable apply = () -> {
            if (!isOn() || !whole.equals(view.getText().toString())) return;
            SpannableStringBuilder b = new SpannableStringBuilder();
            for (int i = 0; i < n; i++) {
                int st = b.length();
                b.append(outs[i] != null ? keepEdges(pieces[i], outs[i]) : pieces[i]);
                if (marks.get(i) != null) b.setSpan(marks.get(i), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            view.setText(b, TextView.BufferType.SPANNABLE);
        };
        for (int i = 0; i < n; i++) {
            if (!needs(pieces[i])) continue;
            final int idx = i;
            Sink sink = new Sink() {
                @Override
                public boolean alive() {
                    return isOn() && whole.equals(view.getText().toString());
                }

                @Override
                public void done(String out) {
                    outs[idx] = out;
                    if (--left[0] == 0) apply.run();
                }
            };
            String hit = CACHE.get(pieces[i].trim());
            if (hit != null) sink.done(hit);
            else request(pieces[i], sink);
        }
    }

    // ---------------- 调度（主线程） ----------------

    private static Handler main() {
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        return handler;
    }

    private static void request(String text, Sink sink) {
        String key = text.trim();
        List<Sink> list = WAIT.get(key);
        if (list != null) {
            list.add(sink);
            return;
        }
        list = new ArrayList<>();
        list.add(sink);
        WAIT.put(key, list);
        if (key.length() <= SHORT_MAX && key.indexOf('\n') < 0) {
            QUEUE.add(key);
            if (!flushPosted) {
                flushPosted = true;
                main().postDelayed(Translator::flush, BATCH_DELAY);
            }
        } else {
            List<Api> apis = chosen();
            POOL.execute(() -> {
                String out = translateLong(key, apis);
                main().post(() -> deliver(key, out));
            });
        }
    }

    /** 列表短文本合批：发之前先把已经滑走（没有活着的显示位）的丢掉，同时最多 2 批在途，防滑动时请求风暴。 */
    private static void flush() {
        flushPosted = false;
        List<Api> apis = chosen();
        while (inflight < MAX_INFLIGHT && !QUEUE.isEmpty()) {
            List<String> batch = new ArrayList<>();
            int chars = 0;
            Iterator<String> it = QUEUE.iterator();
            while (it.hasNext() && batch.size() < BATCH_MAX) {
                String key = it.next();
                if (!anyAlive(key)) {
                    it.remove();
                    WAIT.remove(key);
                    continue;
                }
                if (!batch.isEmpty() && chars + key.length() + 1 > MAX_Q) break;
                it.remove();
                batch.add(key);
                chars += key.length() + 1;
            }
            if (batch.isEmpty()) continue;
            inflight++;
            POOL.execute(() -> {
                Map<String, String> res = translateBatch(batch, apis);
                main().post(() -> {
                    inflight--;
                    for (String key : batch) deliver(key, res.get(key));
                    if (!QUEUE.isEmpty() && !flushPosted) flush();
                });
            });
        }
    }

    private static boolean anyAlive(String key) {
        List<Sink> list = WAIT.get(key);
        if (list == null) return false;
        for (Sink sink : list) if (sink.alive()) return true;
        return false;
    }

    private static void deliver(String key, String out) {
        // 原文（或部分原文）不当译文缓存：下次显示这条时还会重试，不会永远卡在原文。
        if (out != null && !PARTIAL.remove(key) && !sameText(out, key)) CACHE.put(key, out);
        else PARTIAL.remove(key);
        List<Sink> list = WAIT.remove(key);
        if (list == null || !isOn()) return;
        for (Sink sink : list) if (sink.alive()) sink.done(out);
    }

    // ---------------- 翻译（后台线程） ----------------

    /**
     * 中文字符 ≥30% 不翻（同 Liu 源）；纯数字/符号不翻。
     * 日文（2026-12-08）：含假名即按日文翻，不看汉字占比——日文标题/简介汉字常占三成以上，
     * 只按汉字占比会误判成中文。假名是日文独有（中文文本基本不出现），误判面小；
     * 纯汉字无假名（如「進撃巨人」）与中文分不开，仍按中文不翻。
     * 中点「・」(U+30FB) 不算假名（见 isKana）：中文名也带它（如「约翰・列侬」），
     * 单独出现不触发翻译；日文标题基本都有其他假名，不受影响。
     */
    public static boolean needs(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        int cjk = 0, letters = 0, kana = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (isKana(c)) kana++;
            else if (c >= '\u4e00' && c <= '\u9fff') cjk++;
            else if (Character.isLetter(c)) letters++;
        }
        if (kana > 0) return kana + letters + cjk >= 2;
        return letters >= 2 && cjk < t.length() * 0.3;
    }

    /**
     * 平假名/片假名/半角片假名（含长音符 ー），但不含中点「・」(U+30FB)：
     * 它中文名也常用，单独出现不能证明是日文；译文里留着它也只是标点，不算残留假名。
     * 判定门与译文验收共用此定义，两头一致。
     */
    static boolean isKana(char c) {
        return c != '\u30fb' && ((c >= '\u3040' && c <= '\u30ff') || (c >= '\uff66' && c <= '\uff9d'));
    }

    static boolean hasKana(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) if (isKana(text.charAt(i))) return true;
        return false;
    }

    /**
     * 译文是否可用：含中文，且不残留假名（中点「・」除外，译文留着它只是标点，可接受）。
     * 日文原文被接口原样退回时也含汉字，只查汉字会误收、还挡住后面接口回退；残留假名即视为没翻好，轮到下一个。
     */
    static boolean usableOut(String out) {
        return out != null && hasCjk(out) && !hasKana(out);
    }

    /**
     * 带原文的验收：除含中文/不残留假名外，还拒收与原文相同（或仅空白/标点差异）的返回。
     * 接口自动识别跑偏时会把原文原样退回；原文里只要带一个汉字（如长英文标题末尾的「色」），
     * 只查「含中文」就会误收、挡住后面接口回退，还把原文缓存成译文。拒收后轮到下一个接口。
     */
    static boolean usableOut(String out, String src) {
        return usableOut(out) && !sameText(out, src);
    }

    /** 去掉空白和标点/符号、字母转小写后是否相同（只剩字母/数字/汉字/假名比对）。 */
    static boolean sameText(String a, String b) {
        return a != null && b != null && norm(a).equals(norm(b));
    }

    private static String norm(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /** 谷歌词典等接口会把换行返回成字面的 \n 两字符，还原成真换行再验收/显示（合批时也能正常按行拆）。 */
    static String unescape(String out) {
        return out == null ? null : out.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n");
    }

    static boolean hasCjk(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') return true;
        }
        return false;
    }

    private static String keepEdges(String raw, String out) {
        int a = 0, b = raw.length();
        while (a < b && Character.isWhitespace(raw.charAt(a))) a++;
        while (b > a && Character.isWhitespace(raw.charAt(b - 1))) b--;
        return raw.substring(0, a) + out + raw.substring(b);
    }

    static boolean usable(Api a) {
        Long t = DEAD.get(a.key);
        if (t == null) return true;
        if (System.currentTimeMillis() >= t) {
            DEAD.remove(a.key);
            return true;
        }
        return false;
    }

    static void kill(Api a) {
        DEAD.put(a.key, System.currentTimeMillis() + SKIP_MS);
        REACHED.remove(a.key);
    }

    /**
     * 用一个接口翻一次：返回含中文的译文（已按系统简繁转换），否则 null。不抛异常。
     * 连不上 / 429 → 这个接口跳过 10 分钟。没确认连得上的接口同一时刻只放一个请求去探（别的请求直接轮到下一个接口）。
     */
    static String attempt(Api a, String q) {
        if (!usable(a)) return null;
        boolean probe = !REACHED.contains(a.key);
        if (probe && !PROBING.add(a.key)) return null;
        try {
            String out = a.call(q);
            if (out == null) return null;
            out = unescape(out).trim();
            return !out.isEmpty() && usableOut(out, q) ? Trans.s2t(out) : null;
        } catch (Throwable e) {
            if (unreachable(e)) kill(a);
            return null;
        } finally {
            if (probe) PROBING.remove(a.key);
        }
    }

    /** 连接层失败（不是「连上了但慢/出错」）：DNS、拒绝、连接超时、TLS 被掐；以及 429 等 Skip。 */
    static boolean unreachable(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof Skip || t instanceof UnknownHostException || t instanceof ConnectException || t instanceof NoRouteToHostException || t instanceof SSLException) return true;
            String m = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);
            if (t instanceof SocketTimeoutException && m.contains("connect")) return true;
            if (t instanceof SocketException && (m.contains("reset") || m.contains("refused") || m.contains("unreachable"))) return true;
            if (t == t.getCause()) break;
        }
        return false;
    }

    /** 按勾选的顺序逐个试；前一个成功（返回含中文）就结束，后面的不请求。 */
    static String translate(String q, List<Api> apis) {
        if (q.length() > MAX_Q) q = q.substring(0, MAX_Q);
        for (Api a : apis) {
            String out = attempt(a, q);
            if (out != null) return out;
        }
        return null;
    }

    /**
     * 列表短文本：按接口顺序，支持合批的接口把剩下的多条用换行拼成一次请求、按行拆回；
     * 行数对得上时翻好的行收下，某行验收不过（没中文/残留假名/原样退回）不直接定原文，
     * 留给下一个接口逐条翻；行数对不上、或接口不支持合批（自定义接口默认不合批），
     * 就用这个接口逐条翻。只问还没翻出来的那些，全失败才显示原文。
     */
    static Map<String, String> translateBatch(List<String> batch, List<Api> apis) {
        Map<String, String> res = new HashMap<>();
        List<String> pending = new ArrayList<>(batch);
        boolean batchFailed = false;
        for (Api a : apis) {
            if (pending.isEmpty()) break;
            if (!usable(a)) continue;
            if (a.batch && pending.size() > 1 && !batchFailed) {
                String out = attempt(a, TextUtils.join("\n", pending));
                if (out == null) continue;
                List<String> lines = new ArrayList<>(Arrays.asList(out.replace("\r", "").split("\n", -1)));
                while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) lines.remove(lines.size() - 1);
                if (lines.size() == pending.size()) {
                    // 某行验收不过（没中文/残留假名/原样退回）不直接定原文：
                    // 翻好的先收下，没翻好的留给下一个接口逐条翻。
                    List<String> left = new ArrayList<>();
                    for (int i = 0; i < pending.size(); i++) {
                        String line = lines.get(i).trim();
                        if (!line.isEmpty() && usableOut(line, pending.get(i))) res.put(pending.get(i), line);
                        else left.add(pending.get(i));
                    }
                    pending = left;
                    batchFailed = !pending.isEmpty();
                    continue;
                }
            }
            for (Iterator<String> it = pending.iterator(); it.hasNext(); ) {
                if (!usable(a)) break;
                String s = it.next();
                String out = attempt(a, s);
                if (out != null) {
                    res.put(s, out);
                    it.remove();
                }
            }
        }
        return res;
    }

    /** 长文本（简介）按行拼成 ≤1000 字的块逐块翻；某块失败保留原文；一块都没成功返回 null。 */
    static String translateLong(String text, List<Api> apis) {
        List<String> chunks = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            while (line.length() > MAX_Q) {
                if (cur.length() > 0) {
                    chunks.add(cur.toString());
                    cur.setLength(0);
                }
                chunks.add(line.substring(0, MAX_Q));
                line = line.substring(MAX_Q);
            }
            if (cur.length() > 0 && cur.length() + 1 + line.length() > MAX_Q) {
                chunks.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append('\n');
            cur.append(line);
        }
        if (cur.length() > 0) chunks.add(cur.toString());
        StringBuilder sb = new StringBuilder();
        boolean any = false, missed = false;
        for (int i = 0; i < chunks.size(); i++) {
            String c = chunks.get(i);
            String out = needs(c) ? translate(c, apis) : null;
            if (out != null) any = true;
            else if (needs(c)) missed = true;
            if (i > 0) sb.append('\n');
            sb.append(out != null ? out : c);
        }
        if (!any) return null;
        if (missed) PARTIAL.add(text);
        return sb.toString();
    }

    // ---------------- 网络 ----------------

    /** 429 / 被限流 / 接口失效：这个接口跳过 10 分钟。 */
    static final class Skip extends IOException {
        Skip(String msg) {
            super(msg);
        }
    }

    static final class Resp {
        int code;
        String body;
        String host;

        void requireOk() throws IOException {
            if (code != 200) throw new IOException("HTTP " + code);
        }

        /** 谷歌被限流时会跳到验证页（HTML），当成 429。 */
        void requireJson(Api a) throws IOException {
            requireOk();
            String b = body == null ? "" : body.trim();
            if (b.startsWith("<")) throw new Skip(a.shortName + " 返回网页（被限流）");
        }
    }

    static Resp send(Api a, Request req) throws IOException {
        try (Response res = (a instanceof Appworlds ? slowHttp() : http()).newCall(req).execute()) {
            REACHED.add(a.key);
            Resp r = new Resp();
            r.code = res.code();
            r.host = res.request().url().host();
            r.body = res.body() == null ? "" : res.body().string();
            if (r.code == 429) throw new Skip("HTTP 429");
            return r;
        }
    }

    private static synchronized OkHttpClient slowHttp() {
        if (slowClient == null) slowClient = http().newBuilder().readTimeout(SLOW_READ_TIMEOUT, TimeUnit.MILLISECONDS).callTimeout(SLOW_CALL_TIMEOUT, TimeUnit.MILLISECONDS).build();
        return slowClient;
    }

    private static synchronized OkHttpClient http() {
        if (client == null) client = OkHttp.client(READ_TIMEOUT).newBuilder().connectTimeout(CONNECT_TIMEOUT, TimeUnit.MILLISECONDS).readTimeout(READ_TIMEOUT, TimeUnit.MILLISECONDS).callTimeout(CALL_TIMEOUT, TimeUnit.MILLISECONDS).build();
        return client;
    }

    // ---------------- 工具 ----------------

    static String nz(String s) {
        return s == null ? "" : s;
    }

    static String urlEnc(String q) {
        try {
            return URLEncoder.encode(q, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return q;
        }
    }

    static String jsonEsc(String q) {
        String s = JSONObject.quote(q);
        return s.substring(1, s.length() - 1);
    }

    static String snippet(String s) {
        if (s == null) return "";
        s = s.replace('\n', ' ').trim();
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }

    static String describe(Throwable e) {
        String m = e.getMessage();
        if (e instanceof UnknownHostException) return "域名解析失败（" + nz(m) + "）";
        if (e instanceof ConnectException || (e instanceof SocketTimeoutException && nz(m).toLowerCase(Locale.ROOT).contains("connect"))) return "连不上（" + nz(m) + "）";
        if (e instanceof SocketTimeoutException) return "等待返回超时";
        if (e instanceof JSONException) return "返回不是 JSON，或结果路径对不上（" + nz(m) + "）";
        return TextUtils.isEmpty(m) ? e.getClass().getSimpleName() : m;
    }

    /**
     * 按结果路径从返回里取译文。路径写法：{@code data}、{@code [0][0]}、{@code translations.0.text}、{@code [0].translations[0].text}；
     * 留空 = 返回本身就是译文（纯文本）。取到的是数组时，把每一项（或每一项的第一个元素）拼起来——兼容谷歌 gtx 那种分段返回。
     */
    static String pick(String body, String path) throws JSONException {
        String b = body == null ? "" : body.trim();
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) return b.isEmpty() ? null : b;
        Object cur = new JSONTokener(b).nextValue();
        for (String tok : p.replace("[", ".").replace("]", "").split("\\.")) {
            tok = tok.trim();
            if (tok.isEmpty()) continue;
            if (cur instanceof JSONObject) cur = ((JSONObject) cur).opt(tok);
            else if (cur instanceof JSONArray && tok.matches("\\d+")) cur = ((JSONArray) cur).opt(Integer.parseInt(tok));
            else return null;
            if (cur == null || cur == JSONObject.NULL) return null;
        }
        if (cur instanceof JSONArray) return flatten((JSONArray) cur);
        if (cur instanceof JSONObject) return null;
        String s = String.valueOf(cur);
        return s.isEmpty() ? null : s;
    }

    static String flatten(JSONArray arr) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            Object item = arr.opt(i);
            if (item instanceof JSONArray) {
                Object first = ((JSONArray) item).opt(0);
                if (first instanceof String) sb.append((String) first);
            } else if (item instanceof String) {
                sb.append((String) item);
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}
