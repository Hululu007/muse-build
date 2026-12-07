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

import androidx.appcompat.app.AlertDialog;

import com.muse.android.tv.R;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Prefers;
import com.github.catvod.utils.Trans;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
 * 接口照 Liu xHamster 源的 _to_zh：appworlds → 谷歌 dict-chrome-ex → 谷歌 gtx → 必应 Edge。
 * 多选时按这个固定顺序逐个试：同一条文本前一个成功就结束，后面的不请求（不并发竞速）；
 * 失败/超时/限流才轮到下一个；全失败显示原文。中文字符 ≥30% 不翻；结果按原文缓存。
 * 先显示原文，译文回来再替换，不阻塞任何加载。浏览器、字幕不做。
 */
public final class Translator {

    public static final String[] API_KEYS = {"appworlds", "g_dict", "g_gtx", "bing"};
    public static final String[] API_NAMES = {"appworlds（国内可直连）", "谷歌 词典接口（dict-chrome-ex）", "谷歌 gtx 接口", "必应 Edge 接口"};
    private static final String[] API_SHORT = {"appworlds", "谷歌词典", "谷歌gtx", "必应"};

    private static final String KEY_ON = "translate_on";
    private static final String KEY_APIS = "translate_apis";
    private static final int ALL = 0b1111;
    private static final int TIMEOUT = 4000;
    private static final int MAX_Q = 1500;
    private static final int SHORT_MAX = 200;
    private static final int BATCH_MAX = 40;
    private static final long BATCH_DELAY = 150;
    private static final int MAX_INFLIGHT = 2;
    private static final long BING_TOKEN_TTL = 5 * 60 * 1000L;
    private static final String UA = "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private static final LruCache<String, String> CACHE = new LruCache<>(800);
    private static final Set<String> DEAD = Collections.synchronizedSet(new HashSet<>());
    // 以下三个只在主线程读写
    private static final Map<String, List<Sink>> WAIT = new HashMap<>();
    private static final LinkedHashSet<String> QUEUE = new LinkedHashSet<>();
    private static final Map<TextView, String[]> SHOWN = new WeakHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(MAX_INFLIGHT + 1);

    private static Handler handler;
    private static OkHttpClient client;
    private static String bingToken;
    private static long bingTokenAt;
    private static boolean flushPosted;
    private static int inflight;

    private interface Sink {
        boolean alive();

        void done(String out);
    }

    private Translator() {
    }

    // ---------------- 设置 ----------------

    public static boolean isOn() {
        return Prefers.getBoolean(KEY_ON, false);
    }

    public static void setOn(boolean on) {
        Prefers.put(KEY_ON, on);
        DEAD.clear();
    }

    public static int getApis() {
        int mask = Prefers.getInt(KEY_APIS, ALL) & ALL;
        return mask == 0 ? ALL : mask;
    }

    public static void setApis(int mask) {
        if ((mask & ALL) == 0) return;
        Prefers.put(KEY_APIS, mask & ALL);
        DEAD.clear();
    }

    public static String getApiSummary() {
        int mask = getApis();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < API_KEYS.length; i++) if ((mask & (1 << i)) != 0) names.add(API_SHORT[i]);
        return TextUtils.join("、", names);
    }

    /** 设置页「翻译接口」：多选，至少保留一个；勾选即保存。 */
    public static void showApiDialog(Activity activity, Runnable onChange) {
        int mask = getApis();
        boolean[] checked = new boolean[API_KEYS.length];
        for (int i = 0; i < checked.length; i++) checked[i] = (mask & (1 << i)) != 0;
        new MaterialAlertDialogBuilder(activity).setTitle(R.string.translate_api_title).setMultiChoiceItems(API_NAMES, checked, (dialog, which, isChecked) -> {
            checked[which] = isChecked;
            int next = 0;
            for (int i = 0; i < checked.length; i++) if (checked[i]) next |= 1 << i;
            if (next == 0) {
                checked[which] = true;
                ((AlertDialog) dialog).getListView().setItemChecked(which, true);
                Notify.show(R.string.translate_api_keep_one);
                return;
            }
            setApis(next);
            if (onChange != null) onChange.run();
        }).setPositiveButton(R.string.dialog_positive, null).show();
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
            int mask = getApis();
            POOL.execute(() -> {
                String out = translateLong(key, mask);
                main().post(() -> deliver(key, out));
            });
        }
    }

    /** 列表短文本合批：发之前先把已经滑走（没有活着的显示位）的丢掉，同时最多 2 批在途，防滑动时请求风暴。 */
    private static void flush() {
        flushPosted = false;
        int mask = getApis();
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
                Map<String, String> res = translateBatch(batch, mask);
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
        if (out != null) CACHE.put(key, out);
        List<Sink> list = WAIT.remove(key);
        if (list == null || !isOn()) return;
        for (Sink sink : list) if (sink.alive()) sink.done(out);
    }

    // ---------------- 翻译（后台线程） ----------------

    /** 中文字符 ≥30% 不翻（同 Liu 源）；纯数字/符号不翻。 */
    public static boolean needs(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        int cjk = 0, letters = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') cjk++;
            else if (Character.isLetter(c)) letters++;
        }
        return letters >= 2 && cjk < t.length() * 0.3;
    }

    private static boolean hasCjk(String text) {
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

    /** 多条短文本用换行拼成一次请求、按行拆回；行数对不上就逐条翻。整批全失败就都不翻（不放大失败）。 */
    static Map<String, String> translateBatch(List<String> batch, int mask) {
        Map<String, String> res = new HashMap<>();
        if (batch.size() == 1) {
            res.put(batch.get(0), translate(batch.get(0), mask));
            return res;
        }
        String out = translate(TextUtils.join("\n", batch), mask);
        if (out == null) return res;
        List<String> lines = new ArrayList<>(Arrays.asList(out.replace("\r", "").split("\n", -1)));
        while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) lines.remove(lines.size() - 1);
        if (lines.size() == batch.size()) {
            for (int i = 0; i < batch.size(); i++) {
                String line = lines.get(i).trim();
                res.put(batch.get(i), !line.isEmpty() && hasCjk(line) ? line : null);
            }
        } else {
            for (String s : batch) res.put(s, translate(s, mask));
        }
        return res;
    }

    /** 长文本（简介）按行拼成 ≤1500 字的块逐块翻；某块失败保留原文；一块都没成功返回 null。 */
    static String translateLong(String text, int mask) {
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
        boolean any = false;
        for (int i = 0; i < chunks.size(); i++) {
            String c = chunks.get(i);
            String out = needs(c) ? translate(c, mask) : null;
            if (out != null) any = true;
            if (i > 0) sb.append('\n');
            sb.append(out != null ? out : c);
        }
        return any ? sb.toString() : null;
    }

    /** 按勾选的固定顺序逐个试；前一个成功（返回含中文）就结束，后面的不请求。 */
    static String translate(String q, int mask) {
        if (q.length() > MAX_Q) q = q.substring(0, MAX_Q);
        for (int i = 0; i < API_KEYS.length; i++) {
            if ((mask & (1 << i)) == 0 || DEAD.contains(API_KEYS[i])) continue;
            try {
                String out = call(i, q);
                if (out == null) continue;
                out = out.trim();
                if (!out.isEmpty() && hasCjk(out)) return Trans.s2t(out);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String call(int i, String q) throws Exception {
        switch (i) {
            case 0: {
                HttpUrl url = HttpUrl.parse("https://translate.appworlds.cn").newBuilder().addQueryParameter("text", q).addQueryParameter("from", "auto").addQueryParameter("to", "zh-CN").build();
                JSONObject j = new JSONObject(get(i, url));
                return j.optInt("code") == 200 ? j.optString("data", null) : null;
            }
            case 1: {
                HttpUrl url = HttpUrl.parse("https://clients5.google.com/translate_a/t").newBuilder().addQueryParameter("client", "dict-chrome-ex").addQueryParameter("sl", "auto").addQueryParameter("tl", "zh-CN").addQueryParameter("q", q).build();
                Object x = new JSONArray(get(i, url)).get(0);
                return x instanceof JSONArray ? ((JSONArray) x).optString(0, null) : String.valueOf(x);
            }
            case 2: {
                HttpUrl url = HttpUrl.parse("https://translate.googleapis.com/translate_a/single").newBuilder().addQueryParameter("client", "gtx").addQueryParameter("sl", "auto").addQueryParameter("tl", "zh-CN").addQueryParameter("dt", "t").addQueryParameter("q", q).build();
                JSONArray segs = new JSONArray(get(i, url)).getJSONArray(0);
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < segs.length(); k++) {
                    JSONArray seg = segs.optJSONArray(k);
                    if (seg != null && !seg.isNull(0)) sb.append(seg.optString(0));
                }
                return sb.toString();
            }
            case 3: {
                String body = new JSONArray().put(new JSONObject().put("Text", q)).toString();
                HttpUrl url = HttpUrl.parse("https://api-edge.cognitive.microsofttranslator.com/translate").newBuilder().addQueryParameter("api-version", "3.0").addQueryParameter("to", "zh-Hans").build();
                Request req = new Request.Builder().url(url).header("User-Agent", UA).header("Authorization", "Bearer " + bingToken()).post(RequestBody.create(body, MediaType.parse("application/json"))).build();
                try {
                    return new JSONArray(exec(i, req)).getJSONObject(0).getJSONArray("translations").getJSONObject(0).optString("text", null);
                } catch (IOException e) {
                    resetBingToken();
                    throw e;
                }
            }
            default:
                return null;
        }
    }

    private static synchronized String bingToken() throws IOException {
        long now = System.currentTimeMillis();
        if (bingToken != null && now - bingTokenAt < BING_TOKEN_TTL) return bingToken;
        Request req = new Request.Builder().url("https://edge.microsoft.com/translate/auth").header("User-Agent", UA).build();
        String token = exec(3, req).trim();
        if (token.isEmpty()) throw new IOException("empty token");
        bingToken = token;
        bingTokenAt = now;
        return token;
    }

    private static synchronized void resetBingToken() {
        bingToken = null;
    }

    private static String get(int i, HttpUrl url) throws IOException {
        return exec(i, new Request.Builder().url(url).header("User-Agent", UA).build());
    }

    private static String exec(int i, Request req) throws IOException {
        try (Response res = http().newCall(req).execute()) {
            if (res.code() == 429) {
                DEAD.add(API_KEYS[i]);
                throw new IOException("429");
            }
            // 必应 Edge 的 token 接口被微软下线后固定回 404：本次运行内不再请求它
            if (i == 3 && res.code() == 404) DEAD.add(API_KEYS[i]);
            if (!res.isSuccessful() || res.body() == null) throw new IOException("http " + res.code());
            return res.body().string();
        }
    }

    private static synchronized OkHttpClient http() {
        if (client == null) client = OkHttp.client(TIMEOUT);
        return client;
    }
}
