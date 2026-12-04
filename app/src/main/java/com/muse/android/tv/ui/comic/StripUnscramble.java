package com.muse.android.tv.ui.comic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 推送漫画（2026-12-04 原型）：切条打乱图的还原变换（禁漫类）。探针从页面脚本变量 scramble_id 读到阈值后，
 * 在图地址尾部加标记 "|jmsc=<scramble_id>"；阅读器加载前用 {@link #clean} 去掉标记、{@link #strips} 算条数，
 * 条数 > 0 才挂本变换。没有标记的图完全不受影响。
 * 条数算法（站方 JS 同款，已用 1175335/00002.webp 实测验证）：aid < scramble_id 不切；aid < 268850 固定 10 条；
 * 否则 md5(aid + 文件名不含后缀) 末字符 ASCII % (aid < 421926 ? 10 : 8) × 2 + 2。还原：自底向上按条倒序拼回。
 */
public final class StripUnscramble extends BitmapTransformation {

    public static final String MARK = "|jmsc=";
    private static final String ID = "com.muse.android.tv.ui.comic.StripUnscramble.";
    private static final Pattern PATH = Pattern.compile("/(\\d+)/([^/?#]+?)\\.[A-Za-z0-9]+(?:[?#].*)?$");

    private final int strips;

    public StripUnscramble(int strips) {
        this.strips = strips;
    }

    /** 去掉标记后的真实图地址（无标记原样返回）。 */
    public static String clean(String url) {
        if (url == null) return null;
        int i = url.lastIndexOf(MARK);
        return i < 0 ? url : url.substring(0, i);
    }

    /** 带标记的图算条数；无标记/算不出返回 0（不挂变换）。 */
    public static int strips(String url) {
        if (url == null) return 0;
        int i = url.lastIndexOf(MARK);
        if (i < 0) return 0;
        try {
            long scramble = Long.parseLong(url.substring(i + MARK.length()).trim());
            Matcher m = PATH.matcher(url.substring(0, i));
            if (!m.find()) return 0;
            long aid = Long.parseLong(m.group(1));
            String name = m.group(2);
            if (aid < scramble) return 0;
            if (aid < 268850) return 10;
            int x = aid < 421926 ? 10 : 8;
            byte[] d = MessageDigest.getInstance("MD5").digest((aid + name).getBytes(StandardCharsets.UTF_8));
            char last = Character.forDigit(d[d.length - 1] & 0x0f, 16);
            return (last % x) * 2 + 2;
        } catch (Throwable e) {
            return 0;
        }
    }

    @Override
    protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap src, int outWidth, int outHeight) {
        int n = strips;
        int w = src.getWidth();
        int h = src.getHeight();
        if (n <= 1 || h < n) return src;
        Bitmap out = pool.get(w, h, src.getConfig() == null ? Bitmap.Config.ARGB_8888 : src.getConfig());
        Canvas canvas = new Canvas(out);
        int rem = h % n;
        for (int i = 0; i < n; i++) {
            int move = h / n;
            int ys = h - move * (i + 1) - rem;
            int yd = move * i;
            if (i == 0) move += rem;
            else yd += rem;
            canvas.drawBitmap(src, new Rect(0, ys, w, ys + move), new Rect(0, yd, w, yd + move), null);
        }
        return out;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StripUnscramble && ((StripUnscramble) o).strips == strips;
    }

    @Override
    public int hashCode() {
        return ID.hashCode() * 31 + strips;
    }

    @Override
    public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
        messageDigest.update((ID + strips).getBytes(StandardCharsets.UTF_8));
    }
}
