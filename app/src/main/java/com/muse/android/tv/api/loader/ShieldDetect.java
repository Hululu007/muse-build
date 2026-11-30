package com.muse.android.tv.api.loader;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 2026-11-30 批 4-1（借鉴 Hentai-Park 判盾思路，代码自写）：统一判盾。
 * 只认页面/响应头上的明确标志，不靠猜，分三态：
 *   NONE      正常页（含 Cloudflare 检测脚本 /cdn-cgi/challenge-platform/scripts/jsd/ 的正常页也算正常）；
 *   CHALLENGE 托管挑战页（Just a moment…、_cf_chl_opt、challenge-form、cf-challenge-running、cf-mitigated: challenge）——
 *             可以交给真浏览器跑验证、或等用户手点；
 *   BLOCKED   防火墙封禁页（you have been blocked / Error 1006·1009·1020 / Access denied）——
 *             换浏览器、重试都没用，不再重试，直接提示「当前网络被站点拒绝，请换节点」。
 * 封禁判定优先于挑战（封禁页标题同样是 Cloudflare 模板，例如「Attention Required! | Cloudflare」）。
 * 纯函数、无状态、不联网；蜘蛛请求出错、网页源全局搜索、浏览器页面、py 浏览器取数都调这里。
 */
public final class ShieldDetect {

    public static final int NONE = 0;
    public static final int CHALLENGE = 1;
    public static final int BLOCKED = 2;

    public static final String HINT_BLOCKED = "当前网络被站点拒绝，请换节点";
    public static final String HINT_CHALLENGE = "站点正在做人机验证";

    private static final Pattern TITLE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern BLOCK_TEXT = Pattern.compile("(?i)(sorry,\\s*)?you have been blocked|error\\s*(code\\s*:?\\s*)?10(06|09|20)\\b|cf-error-code[^>]*>\\s*10(06|09|20)\\b");
    private static final Pattern CHALLENGE_MARK = Pattern.compile("(?i)window\\._cf_chl_opt|id=[\"']challenge-form[\"']|cf-challenge-running|/cdn-cgi/challenge-platform/h/[bg]/orchestrate/");
    private static final Pattern WAIT_TITLE = Pattern.compile("(?i)^(just a moment|un instant|einen moment|un momento|um momento|請稍候|请稍候|しばらくお待ちください|잠시만 기다리십시오|подождите)");

    private ShieldDetect() {
    }

    /** 原生请求：只在 403/429/503 且是 Cloudflare 响应（server 含 cloudflare 或带 cf-mitigated）时才看正文。 */
    public static int classify(int code, String server, String cfMitigated, String body) {
        boolean cf = contains(server, "cloudflare") || !isEmpty(cfMitigated);
        if ("challenge".equalsIgnoreCase(trim(cfMitigated))) return CHALLENGE;
        if (!cf) return NONE;
        if (code != 403 && code != 429 && code != 503) return NONE;
        String b = body == null ? "" : (body.length() > 200000 ? body.substring(0, 200000) : body);
        int s = classifyPage(titleOf(b), b, true);
        if (s != NONE) return s;
        // Cloudflare 403 而正文看不出：保守按「挑战」处理（可交给浏览器试一次），不当封禁、不提示换节点。
        return code == 403 ? CHALLENGE : NONE;
    }

    /** 渲染后或原始 HTML：按标题与页面标志判。 */
    public static int classifyHtml(String html) {
        if (isEmpty(html)) return NONE;
        String head = html.length() > 200000 ? html.substring(0, 200000) : html;
        String title = titleOf(head);
        return classifyPage(title, head);
    }

    /** 标题 + 页面文本（DOM outerHTML 或 innerText 均可）。 */
    public static int classifyPage(String title, String html) {
        return classifyPage(title, html, false);
    }

    /** cfKnown：已从响应头确认是 Cloudflare 回的（纯文本「error code: 1020」页正文里没有 cloudflare 字样）。 */
    static int classifyPage(String title, String html, boolean cfKnown) {
        String t = trim(title);
        String h = html == null ? "" : html;
        boolean cfTpl = cfKnown || contains(h, "cloudflare") || contains(t, "cloudflare");
        if (cfTpl && BLOCK_TEXT.matcher(h).find()) return BLOCKED;
        if (t.toLowerCase(Locale.ROOT).startsWith("access denied") && cfTpl) return BLOCKED;
        if (CHALLENGE_MARK.matcher(h).find()) return CHALLENGE;
        if (t.toLowerCase(Locale.ROOT).startsWith("attention required") && cfTpl) return CHALLENGE;
        if (WAIT_TITLE.matcher(t).find() && cfTpl) return CHALLENGE;
        return NONE;
    }

    public static String hint(int state) {
        return state == BLOCKED ? HINT_BLOCKED : state == CHALLENGE ? HINT_CHALLENGE : "";
    }

    /** 浏览器页面里跑：返回 '0' 正常、'1' 挑战、'2' 封禁（规则与 classifyPage 一致）。 */
    public static final String PAGE_JS = "(function(){try{var t=(document.title||'').trim();var h=document.documentElement?document.documentElement.outerHTML:'';if(h.length>200000)h=h.slice(0,200000);"
            + "var cf=/cloudflare/i.test(h)||/cloudflare/i.test(t);"
            + "if(cf&&/(sorry,\\s*)?you have been blocked|error\\s*(code\\s*:?\\s*)?10(06|09|20)\\b|cf-error-code[^>]*>\\s*10(06|09|20)\\b/i.test(h))return '2';"
            + "if(cf&&/^access denied/i.test(t))return '2';"
            + "if(/window\\._cf_chl_opt|id=[\"']challenge-form[\"']|cf-challenge-running|\\/cdn-cgi\\/challenge-platform\\/h\\/[bg]\\/orchestrate\\//i.test(h))return '1';"
            + "if(cf&&/^attention required/i.test(t))return '1';"
            + "if(cf&&/^(just a moment|un instant|einen moment|un momento|um momento|請稍候|请稍候|しばらくお待ちください|잠시만 기다리십시오|подождите)/i.test(t))return '1';"
            + "return '0';}catch(e){return '0';}})()";

    static String titleOf(String html) {
        java.util.regex.Matcher m = TITLE.matcher(html == null ? "" : html);
        if (!m.find()) return "";
        return m.group(1).replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
    }

    private static boolean contains(String s, String sub) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(sub);
    }

    private static boolean isEmpty(String s) {
        return s == null || s.isEmpty();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
