package com.muse.android.tv.ui.custom;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;

import com.muse.android.tv.utils.Notify;
import com.github.catvod.utils.Prefers;

import java.util.ArrayList;
import java.util.List;

/**
 * 电视网页播放页「遥控光标」（虚拟鼠标，Liu 2026-12-03 令试做，推送线电视 1.8.14）。
 * <p>
 * 一层透明覆盖视图铺满整个页面（含顶栏），只画箭头，不吃任何真实触摸/鼠标事件；遥控器按键由
 * WebPlayActivity.dispatchKeyEvent 先交给这里（按 Liu 定的规则）：
 * <ul>
 * <li>菜单键开/关光标（同一个键来回切，记住开关）。关掉后方向键回到原来的顶栏按钮焦点逻辑，跟以前完全一样。</li>
 * <li>光标开着：方向键只动光标，顶栏焦点框不动，一个键只做一件事。每按一下固定走 24dp；按住连发 8 次后步长翻倍（48dp），
 * 24 次后再翻倍（96dp）。</li>
 * <li>光标每动一下给网页发鼠标悬停（HOVER_MOVE，SOURCE_MOUSE），悬停才出的菜单（如清晰度）照样弹出。</li>
 * <li>确认键 = 点击：光标在顶栏按钮（返回/刷新/切源/推送/线路/选集，只认可见可点的）上直接 performClick；
 * 在网页上就在光标处发一次触摸点按（网页收到的是正常的可信点击）。</li>
 * <li>网页上沿按上：光标下的滚动区（或整页）还能往上滚就在光标处滚轮上滚；已到顶才进入顶栏——进顶栏永不滚页面。
 * 下沿按下、左右边沿按左右：在光标处滚轮滚一步（光标下是横向可滚的标签条就横滚，滚不动就停住）。频道/翻页键在光标处上下滚。</li>
 * <li>返回键一律不拦，原逻辑不变。网页全屏播放时光标隐藏、所有按键交给播放器。</li>
 * <li>真鼠标（飞鼠）一动光标就藏起来并跟到鼠标位置；再按方向键又出来。8 秒没操作光标自动隐藏，下一次按键只让它重新出现、不动不点。</li>
 * </ul>
 */
@SuppressLint("ViewConstructor")
public class CustomWebCursor extends View {

    public interface Host {
        boolean isFullscreen();
    }

    private static final String PREF = "web_vcursor";
    private static final long IDLE_HIDE_MS = 8000;
    private static final float STEP_DP = 24f;
    private static final String SCROLLABLE_JS = "(function(x,y,dx,dy){try{var vv=window.visualViewport;var s=vv?vv.scale:1;var d=window.devicePixelRatio||1;"
            + "var cx=(vv?vv.offsetLeft:0)+x/(d*s),cy=(vv?vv.offsetTop:0)+y/(d*s);var e=document.elementFromPoint(cx,cy);"
            + "for(;e&&e!==document.documentElement&&e!==document.body;e=e.parentElement){var cs=getComputedStyle(e);"
            + "if(dy){var oy=cs.overflowY;if((oy=='auto'||oy=='scroll'||oy=='overlay')&&e.scrollHeight>e.clientHeight+1&&(dy<0?e.scrollTop>0:e.scrollTop+e.clientHeight<e.scrollHeight-1))return 1;}"
            + "if(dx){var ox=cs.overflowX;if((ox=='auto'||ox=='scroll'||ox=='overlay')&&e.scrollWidth>e.clientWidth+1&&(dx<0?e.scrollLeft>0:e.scrollLeft+e.clientWidth<e.scrollWidth-1))return 1;}}"
            + "var se=document.scrollingElement||document.documentElement;"
            + "if(dy)return (dy<0?se.scrollTop>0:se.scrollTop+innerHeight<se.scrollHeight-1)?1:0;"
            + "if(dx)return (dx<0?se.scrollLeft>0:se.scrollLeft+innerWidth<se.scrollWidth-1)?1:0;}catch(err){}return 0;})(%d,%d,%d,%d)";

    private final View mBar;
    private final WebView mWeb;
    private final View mFull;
    private final Host mHost;
    private final List<View> mBarFocusables = new ArrayList<>();
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHi = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHiFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mArrow = new Path();
    private final Rect mHiRect = new Rect();
    private final RectF mHiRectF = new RectF();
    private final Rect mTmpRect = new Rect();
    private final int[] mLoc = new int[2];
    private final int[] mLoc2 = new int[2];
    private final Runnable mIdle = this::hideIdle;
    private final Runnable mUnflash = () -> {
        mFlash = false;
        invalidate();
    };

    private boolean mEnabled;
    private boolean mTopCheckPending;
    private boolean mShown;
    private boolean mMouseHidden;
    private boolean mPlaced;
    private boolean mHoverWeb;
    private View mHoverTarget;
    private boolean mHasHi;
    private boolean mFlash;
    private boolean mOkDown;
    private float mX;
    private float mY;

    public static CustomWebCursor attach(ViewGroup root, View bar, WebView web, View full, Host host) {
        CustomWebCursor cursor = new CustomWebCursor(root.getContext(), bar, web, full, host);
        root.addView(cursor, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cursor.applyFocusMode(false);
        return cursor;
    }

    private CustomWebCursor(Context context, View bar, WebView web, View full, Host host) {
        super(context);
        mBar = bar;
        mWeb = web;
        mFull = full;
        mHost = host;
        setWillNotDraw(false);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setLongClickable(false);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        collectFocusables(bar);
        mEnabled = Prefers.getBoolean(PREF, true);
        mFill.setColor(Color.WHITE);
        mFill.setStyle(Paint.Style.FILL);
        mStroke.setColor(Color.BLACK);
        mStroke.setStyle(Paint.Style.STROKE);
        mStroke.setStrokeWidth(dp(1.5f));
        mStroke.setStrokeJoin(Paint.Join.ROUND);
        mHi.setColor(0xFFFFD54F);
        mHi.setStyle(Paint.Style.STROKE);
        mHi.setStrokeWidth(dp(2f));
        mHiFill.setColor(0x55FFD54F);
        mHiFill.setStyle(Paint.Style.FILL);
        // 箭头：尖端在 (0,0)，约 13×21 dp
        float u = dp(1f);
        mArrow.moveTo(0, 0);
        mArrow.lineTo(0, 17 * u);
        mArrow.lineTo(4.2f * u, 13.2f * u);
        mArrow.lineTo(7.2f * u, 20 * u);
        mArrow.lineTo(10 * u, 18.8f * u);
        mArrow.lineTo(7.1f * u, 12.2f * u);
        mArrow.lineTo(12.6f * u, 12.2f * u);
        mArrow.close();
    }

    private void collectFocusables(View view) {
        if (view == null) return;
        if (view.isFocusable()) mBarFocusables.add(view);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectFocusables(group.getChildAt(i));
        }
    }

    private float dp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    // ---------------------------------------------------------------- 状态

    private boolean isActive() {
        return mEnabled && !mHost.isFullscreen();
    }

    /** 光标开着（非全屏）时顶栏按钮不可聚焦，方向键不会再走原生焦点；关掉时恢复布局里的可聚焦并把焦点落回第一个可见按钮（同进页时的返回键）。 */
    private void applyFocusMode(boolean requestFocus) {
        boolean cursor = mEnabled;
        for (View v : mBarFocusables) {
            v.setFocusable(!cursor);
            v.setFocusableInTouchMode(!cursor);
        }
        if (!cursor && requestFocus) {
            for (View v : mBarFocusables) {
                if (v.isShown() && v.requestFocus()) break;
            }
        }
    }

    private void toggle() {
        mEnabled = !mEnabled;
        Prefers.put(PREF, mEnabled);
        applyFocusMode(true);
        if (mEnabled) {
            reveal();
            Notify.show("遥控光标：开（方向键移动，确认键点击，菜单键关闭）");
        } else {
            hideNow();
            Notify.show("遥控光标：关（方向键回到顶栏按钮，菜单键开启）");
        }
    }

    /** 网页进/出全屏时调用：光标先藏起来（全屏期间不画、不拦键）。 */
    public void onFullscreen(boolean fullscreen) {
        mTopCheckPending = false;
        hideNow();
    }

    public void release() {
        removeCallbacks(mIdle);
        removeCallbacks(mUnflash);
    }

    private void hideIdle() {
        mShown = false;
        mHasHi = false;
        invalidate();
    }

    private void hideNow() {
        removeCallbacks(mIdle);
        hoverExit();
        mShown = false;
        mMouseHidden = false;
        mHasHi = false;
        invalidate();
    }

    private void reveal() {
        if (!mPlaced || getWidth() <= 0) placeCenter();
        mShown = true;
        mMouseHidden = false;
        clamp();
        hover();
        scheduleIdle();
        invalidate();
    }

    private void placeCenter() {
        Rect web = targetRect();
        if (web.width() > 0 && web.height() > 0) {
            mX = web.centerX();
            mY = web.centerY();
        } else {
            mX = getWidth() / 2f;
            mY = getHeight() / 2f;
        }
        mPlaced = true;
    }

    private void scheduleIdle() {
        removeCallbacks(mIdle);
        postDelayed(mIdle, IDLE_HIDE_MS);
    }

    private void clamp() {
        int w = getWidth();
        int h = getHeight();
        if (w > 0) mX = Math.max(0, Math.min(w - 1, mX));
        if (h > 0) mY = Math.max(0, Math.min(h - 1, mY));
    }

    // ---------------------------------------------------------------- 几何

    private View target() {
        return mHost.isFullscreen() ? mFull : mWeb;
    }

    /** 某个视图在本覆盖层坐标里的矩形。 */
    private Rect rectOf(View v, Rect out) {
        getLocationInWindow(mLoc);
        v.getLocationInWindow(mLoc2);
        int l = mLoc2[0] - mLoc[0];
        int t = mLoc2[1] - mLoc[1];
        out.set(l, t, l + v.getWidth(), t + v.getHeight());
        return out;
    }

    private Rect targetRect() {
        return rectOf(target(), new Rect());
    }

    private boolean barShown() {
        return !mHost.isFullscreen() && mBar.isShown() && mBar.getHeight() > 0;
    }

    private boolean inBar(float y) {
        if (!barShown()) return false;
        Rect r = rectOf(mBar, mTmpRect);
        return y < r.bottom && y >= r.top;
    }

    /** 光标下最深一层可见、可点的顶栏按钮；没有返回 null。 */
    private View hitBar(float x, float y) {
        if (!barShown()) return null;
        return hit(mBar, x, y);
    }

    private View hit(View v, float x, float y) {
        if (v.getVisibility() != View.VISIBLE || !v.isShown()) return null;
        Rect r = rectOf(v, new Rect());
        if (!r.contains((int) x, (int) y)) return null;
        if (v instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View found = hit(group.getChildAt(i), x, y);
                if (found != null) return found;
            }
        }
        return v.isClickable() && v.isEnabled() ? v : null;
    }

    // ---------------------------------------------------------------- 按键

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private boolean focusIsEditable() {
        Context c = getContext();
        if (!(c instanceof Activity activity)) return false;
        View f = activity.getCurrentFocus();
        return f instanceof EditText;
    }

    /** 返回 true = 这个按键光标用掉了，Activity 不再往下分发。 */
    public boolean onKey(KeyEvent e) {
        int code = e.getKeyCode();
        int action = e.getAction();
        // 返回键不拦；网页全屏播放时一律交给播放器（菜单键也不拦）。
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return false;
        if (mHost.isFullscreen()) return false;
        if (code == KeyEvent.KEYCODE_MENU) {
            if (action == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) toggle();
            return true;
        }
        if (!mEnabled) return false;
        if (focusIsEditable()) return false;
        if (isOk(code)) {
            if (action == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() == 0) mOkDown = true;
                return true;
            }
            if (action == KeyEvent.ACTION_UP && mOkDown) {
                mOkDown = false;
                if (!mShown && !mMouseHidden) reveal();
                else {
                    if (!mShown) reveal();
                    click();
                }
            }
            return true;
        }
        int dx = 0;
        int dy = 0;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
                dy = -1;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                dy = 1;
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                dx = -1;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                dx = 1;
                break;
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
                if (action == KeyEvent.ACTION_DOWN) {
                    if (!mShown) reveal();
                    wheel(0, 3f);
                    scheduleIdle();
                }
                return true;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                if (action == KeyEvent.ACTION_DOWN) {
                    if (!mShown) reveal();
                    wheel(0, -3f);
                    scheduleIdle();
                }
                return true;
            default:
                return false;
        }
        if (action != KeyEvent.ACTION_DOWN) return true;
        if (!mShown && !mMouseHidden) {
            reveal();
            return true;
        }
        if (!mShown) reveal();
        move(dx, dy, e.getRepeatCount());
        return true;
    }

    private void move(int dx, int dy, int repeat) {
        // 固定步长 24dp；按住连发 8 次后 ×2，24 次后 ×4。
        int tier = repeat >= 24 ? 4 : repeat >= 8 ? 2 : 1;
        float step = dp(STEP_DP) * tier;
        float wheelAmount = tier;
        Rect web = targetRect();
        boolean wasInBar = inBar(mY);
        if (dy < 0) {
            if (wasInBar || mY - step >= web.top) {
                mY -= step; // 顶栏里或网页中间：照常上移（顶栏里永不滚页面）
            } else if (mY > web.top) {
                mY = web.top; // 先停在网页上沿
            } else if (!barShown()) {
                wheel(0, wheelAmount);
            } else if (mWeb.canScrollVertically(-1)) {
                wheel(0, wheelAmount); // 整页还能往上滚：滚页面，光标不动
            } else {
                // 整页已到顶：再问光标下的内层滚动区（很多手机站滚的是内层容器），还能上滚就滚，否则进顶栏。
                if (!mTopCheckPending) {
                    mTopCheckPending = true;
                    final float amount = wheelAmount;
                    final float stepFinal = step;
                    canScrollAt(0, -1, can -> {
                        mTopCheckPending = false;
                        if (mHost.isFullscreen() || !mEnabled) return;
                        if (can) wheel(0, amount);
                        else mY -= stepFinal;
                        clamp();
                        hover();
                        invalidate();
                    });
                }
            }
        } else if (dy > 0) {
            float ny = mY + step;
            if (ny > web.bottom - 1) {
                ny = web.bottom - 1;
                // 已在网页下沿：在光标处滚轮下滚（光标下的内层滚动区优先，滚不动就停住）
                if (!wasInBar && mY >= web.bottom - 1) wheel(0, -wheelAmount);
            }
            mY = ny;
        } else if (dx != 0) {
            float nx = mX + dx * step;
            int w = getWidth();
            if (nx < 0 || nx > w - 1) {
                boolean atEdge = dx < 0 ? mX <= 0 : mX >= w - 1;
                nx = dx < 0 ? 0 : w - 1;
                // 已在左右边沿且在网页上：光标下是横向可滚的（如 P 站标签条）就横滚一步，否则停住
                if (atEdge && !wasInBar) {
                    final float amount = dx * wheelAmount;
                    canScrollAt(dx, 0, can -> {
                        if (can && mEnabled && !mHost.isFullscreen()) wheel(amount, 0);
                    });
                }
            }
            mX = nx;
        }
        clamp();
        hover();
        scheduleIdle();
        invalidate();
    }

    private interface BoolCallback {
        void on(boolean value);
    }

    /** 光标处的元素（或其最近的滚动祖先，最后是整页）在该方向还能不能滚；dx/dy 取 -1/0/1。 */
    private void canScrollAt(int dx, int dy, BoolCallback cb) {
        Rect r = rectOf(mWeb, mTmpRect);
        int lx = (int) Math.max(0, Math.min(r.width() - 1, mX - r.left));
        int ly = (int) Math.max(0, Math.min(r.height() - 1, mY - r.top));
        try {
            mWeb.evaluateJavascript(String.format(java.util.Locale.US, SCROLLABLE_JS, lx, ly, dx, dy), value -> cb.on("1".equals(value)));
        } catch (Exception e) {
            cb.on(false);
        }
    }

    private void click() {
        scheduleIdle();
        if (inBar(mY)) {
            View v = hitBar(mX, mY);
            if (v != null) {
                rectOf(v, mHiRect);
                mHasHi = true;
                mFlash = true;
                invalidate();
                removeCallbacks(mUnflash);
                postDelayed(mUnflash, 180);
                v.performClick();
            }
            return;
        }
        View t = target();
        Rect r = rectOf(t, mTmpRect);
        if (!r.contains((int) mX, (int) mY)) return;
        tap(t, mX - r.left, mY - r.top);
    }

    // ---------------------------------------------------------------- 给网页发事件

    private static MotionEvent event(long downTime, int action, float x, float y, int source, int toolType, int buttonState, float hScroll, float vScroll) {
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = 0;
        props[0].toolType = toolType;
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1f;
        coords[0].size = 1f;
        if (hScroll != 0) coords[0].setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll);
        if (vScroll != 0) coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll);
        return MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, props, coords, 0, buttonState, 1f, 1f, 0, 0, source, 0);
    }

    private void sendHover(View t, int action, float lx, float ly) {
        long now = SystemClock.uptimeMillis();
        MotionEvent ev = event(now, action, lx, ly, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE, 0, 0, 0);
        try {
            t.dispatchGenericMotionEvent(ev);
        } catch (Exception ignored) {
        } finally {
            ev.recycle();
        }
    }

    /** 光标每动一下：在网页上就发鼠标悬停（第一次先 ENTER），离开网页（进顶栏）发 EXIT；顶栏里高亮光标下的按钮。 */
    private void hover() {
        boolean bar = inBar(mY);
        if (bar) {
            hoverExit();
            View v = hitBar(mX, mY);
            mHasHi = v != null;
            if (v != null) rectOf(v, mHiRect);
            return;
        }
        mHasHi = false;
        View t = target();
        Rect r = rectOf(t, mTmpRect);
        if (!r.contains((int) mX, (int) mY)) {
            hoverExit();
            return;
        }
        float lx = mX - r.left;
        float ly = mY - r.top;
        if (!mHoverWeb || mHoverTarget != t) {
            hoverExit();
            sendHover(t, MotionEvent.ACTION_HOVER_ENTER, lx, ly);
            mHoverWeb = true;
            mHoverTarget = t;
        }
        sendHover(t, MotionEvent.ACTION_HOVER_MOVE, lx, ly);
    }

    private void hoverExit() {
        if (!mHoverWeb || mHoverTarget == null) {
            mHoverWeb = false;
            return;
        }
        View t = mHoverTarget;
        Rect r = rectOf(t, new Rect());
        sendHover(t, MotionEvent.ACTION_HOVER_EXIT, Math.max(0, Math.min(r.width() - 1, mX - r.left)), Math.max(0, Math.min(r.height() - 1, mY - r.top)));
        mHoverWeb = false;
        mHoverTarget = null;
    }

    /** 在光标处滚轮：h>0 向右、v>0 向上（Android 轴向约定）；网页没接就退回整页 scrollBy。 */
    private void wheel(float h, float v) {
        View t = target();
        Rect r = rectOf(t, mTmpRect);
        float lx = Math.max(0, Math.min(r.width() - 1, mX - r.left));
        float ly = Math.max(0, Math.min(r.height() - 1, mY - r.top));
        long now = SystemClock.uptimeMillis();
        MotionEvent ev = event(now, MotionEvent.ACTION_SCROLL, lx, ly, InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE, 0, h, v);
        boolean handled = false;
        try {
            handled = t.dispatchGenericMotionEvent(ev);
        } catch (Exception ignored) {
        } finally {
            ev.recycle();
        }
        if (!handled && t == mWeb) mWeb.scrollBy((int) (h * dp(64)), (int) (-v * dp(64)));
    }

    /** 光标处一次触摸点按（按下 40ms 后抬起），网页按正常可信点击处理。 */
    private void tap(View t, float lx, float ly) {
        long down = SystemClock.uptimeMillis();
        MotionEvent d = event(down, MotionEvent.ACTION_DOWN, lx, ly, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER, 0, 0, 0);
        try {
            t.dispatchTouchEvent(d);
        } catch (Exception ignored) {
        } finally {
            d.recycle();
        }
        postDelayed(() -> {
            MotionEvent u = event(down, MotionEvent.ACTION_UP, lx, ly, InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER, 0, 0, 0);
            try {
                t.dispatchTouchEvent(u);
            } catch (Exception ignored) {
            } finally {
                u.recycle();
            }
            // 点按后补一次悬停，页面的 hover 状态回到光标处
            if (mShown) hover();
        }, 40);
    }

    // ---------------------------------------------------------------- 真鼠标 / 触摸

    /** Activity 在分发真实指针事件前调用：真鼠标（飞鼠）或触摸一动，光标藏起来并跟到指针位置。 */
    public void onRealPointer(MotionEvent ev) {
        if (ev == null || ev.getPointerCount() < 1) return;
        boolean mouse = ev.isFromSource(InputDevice.SOURCE_MOUSE) || ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE;
        boolean touch = ev.isFromSource(InputDevice.SOURCE_TOUCHSCREEN);
        if (!mouse && !touch) return;
        int a = ev.getActionMasked();
        if (a == MotionEvent.ACTION_SCROLL) return;
        getLocationInWindow(mLoc);
        mX = ev.getX() - mLoc[0];
        mY = ev.getY() - mLoc[1];
        mPlaced = true;
        clamp();
        if (mShown || mHasHi) {
            removeCallbacks(mIdle);
            mShown = false;
            mHasHi = false;
            invalidate();
        }
        mHoverWeb = false;
        mHoverTarget = null;
        mMouseHidden = isActive();
    }

    // ---------------------------------------------------------------- 绘制 / 不吃事件

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!mShown || !isActive()) return;
        if (mHasHi && inBar(mY)) {
            mHiRectF.set(mHiRect);
            float rr = dp(6f);
            if (mFlash) canvas.drawRoundRect(mHiRectF, rr, rr, mHiFill);
            canvas.drawRoundRect(mHiRectF, rr, rr, mHi);
        }
        canvas.save();
        canvas.translate(mX, mY);
        canvas.drawPath(mArrow, mFill);
        canvas.drawPath(mArrow, mStroke);
        canvas.restore();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clamp();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    @Override
    public boolean dispatchHoverEvent(MotionEvent event) {
        return false;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return false;
    }
}
