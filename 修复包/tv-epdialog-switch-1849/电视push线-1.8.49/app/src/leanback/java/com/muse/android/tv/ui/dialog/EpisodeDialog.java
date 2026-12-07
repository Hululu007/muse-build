package com.muse.android.tv.ui.dialog;

import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.leanback.widget.BaseGridView;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.muse.android.tv.bean.Episode;
import com.muse.android.tv.databinding.AdapterEpisodeDialogBinding;
import com.muse.android.tv.databinding.AdapterEpisodeRangeBinding;
import com.muse.android.tv.databinding.DialogEpisodeBinding;
import com.muse.android.tv.ui.adapter.EpisodeAdapter;
import com.muse.android.tv.ui.custom.FixedLayout;
import com.muse.android.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * 播放中（全屏）选集弹窗。
 * 遥控适配：页签行、集格子改用 leanback HorizontalGridView / VerticalGridView（与详情页线路/集/分段行同一套控件），
 * 遥控移动焦点时焦点项自动滚进可视区；页签获得焦点即切页（与详情页分段行一致，不必再按确定）；
 * 倒序时页签写集号区间（与详情页分段行同算法），不再写位置序号；格子区高度不超出屏幕，放不下时格子随焦点滚动。
 */
public class EpisodeDialog extends BaseAlertDialog {

    private DialogEpisodeBinding binding;
    private EpisodeAdapter.OnClickListener listener;
    private List<Episode> episodes;
    private RangeAdapter rangeAdapter;
    private GridAdapter gridAdapter;
    private boolean reverse;
    private int position;
    private int page;
    private int spanCount;
    private int itemCount;
    /** 页签行整屏翻：每屏固定 6 个等宽页签，rangeScreen = 当前屏序号（遥控路径）。 */
    private static final int RANGES_PER_SCREEN = 6;
    private int rangeScreen;
    /** 触屏拖动页签行（位移过阈值）期间为 true：拖动只浏览页签，不因落指聚焦就切段。
     *  1.8.49：落指（DOWN）不能就置位——leanback 点段标签靠落指聚焦触发选中回调切段，
     *  点击监听不保证送达；1.8.48 在 DOWN 置位把选中回调吞了，抬指清标记后选中位置
     *  没再变、回调不再派发，于是点哪段都不切段（实机点 26-50/51-75 格子停在 1-20）。 */
    private boolean rangesDragging;
    private float rangesDownX;
    private float rangesDownY;
    /** 格子左右滑翻段的时刻：滑后抬指的点击要吞掉，免得误选集关闭弹窗。 */
    private long gridSwipeAt;
    /** 遥控整屏翻进行中：页签行已对齐屏首，setPage 不再平滑滚动定位，免得和对齐打架。 */
    private boolean flippingRanges;
    /** 切段刷新延后中（1.8.48）：选中回调在 layout 期间触发时，notify 必须等 layout 结束。 */
    private boolean pageRefreshPending;
    /** 页签高亮上次已刷新的段号，延后刷新时只刷旧/新两格。 */
    private int notifiedPage;
    /** 延后刷新时是否跳过页签行平滑定位（遥控整屏翻已对齐屏首）。 */
    private boolean pendingSkipSync;

    public static EpisodeDialog create() {
        return new EpisodeDialog();
    }

    public EpisodeDialog episodes(List<Episode> episodes) {
        // 快照拷贝（1.8.47）：调用方传的常是适配器活引用，后台详情/切线路会原地 clear+重填同一列表；
        // 对话框开着时集表被换小，旧页数切片/下标就会越界崩（手机版全屏选集同类崩溃）。
        // 拷贝后对话框与后台解耦，显示打开时的集表，点选回传的仍是同一批 Episode 对象。
        this.episodes = episodes == null ? null : new ArrayList<>(episodes);
        return this;
    }

    public EpisodeDialog position(int position) {
        this.position = position;
        return this;
    }

    /** 集列表是否为倒序（详情页「倒序」开着）；只影响页签文字。 */
    public EpisodeDialog reverse(boolean reverse) {
        this.reverse = reverse;
        return this;
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
        if (activity instanceof EpisodeAdapter.OnClickListener) listener = (EpisodeAdapter.OnClickListener) activity;
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogEpisodeBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        // 1.8.40：Material 弹窗在屏高 ≥480dp 时默认上下各留 80dp 透明边（values-h480dp），
        // 电视 540dp 高只剩 380dp 给内容，5 行格子被弹窗底边截掉。上下边改为与左右相同的 24dp。
        return builder().setView(getBinding().getRoot())
                .setBackgroundInsetTop(ResUtil.dp2px(24))
                .setBackgroundInsetBottom(ResUtil.dp2px(24));
    }

    @Override
    protected void initView() {
        setSpanCount();
        page = episodes == null || episodes.isEmpty() ? 0 : Math.min(position / itemCount, getPageCount() - 1);
        rangeAdapter = new RangeAdapter();
        gridAdapter = new GridAdapter();
        rangeScreen = page / RANGES_PER_SCREEN;
        notifiedPage = page;
        binding.ranges.setItemAnimator(null);
        // 触屏联动（1.8.47）：页签行装全部段、每签固定 1/6 行宽，触屏可连续滑动浏览（照手机版）；
        // 焦点滚动用最小滚动：遥控在屏内移焦点时行不漂移，整屏翻仍由按键拦截接管对齐到屏首。
        binding.ranges.setFocusScrollStrategy(BaseGridView.FOCUS_SCROLL_ITEM);
        binding.ranges.setAdapter(rangeAdapter);
        binding.grid.setItemAnimator(null);
        binding.grid.setNumColumns(spanCount);
        binding.grid.setHorizontalSpacing(ResUtil.dp2px(12));
        binding.grid.setVerticalSpacing(ResUtil.dp2px(12));
        binding.grid.setAdapter(gridAdapter);
        // 钉死布局批：格子区 5 行、页签行高度打开前定死（原版格子/页签尺寸不变）
        FixedLayout.pinPagedGrid(binding.grid, binding.ranges, 5, 12);
        capGridHeight();
        fitGridToWindow();
        binding.ranges.scrollToPosition(rangeFirst());
        binding.ranges.setSelectedPosition(page);
        // 打开时页签行对齐到当前段所在屏的屏首（6 个一屏，当前段在屏内原位）
        binding.ranges.post(() -> binding.ranges.scrollToPosition(rangeFirst()));
        binding.grid.setSelectedPosition(currentIndex());
        binding.ranges.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int pos, int subposition) {
                // 与详情页分段行一致：页签获得焦点（遥控左右移动）即切到该页（pos 是全局段序号）。
                // 触屏拖动页签行时落指会聚焦页签，但拖动只是浏览、不切段，点按由点击监听切段。
                if (!rangesDragging && child != null && pos >= 0 && pos < getPageCount() && pos != page) setPage(pos);
            }
        });
        // 本屏最后一个页签按右 → 整屏翻到下一屏，焦点落在下一屏第一个；本屏第一个按左 → 翻到上一屏，焦点落在上一屏最后一个。
        // 整屏翻由这里接管，leanback 的「焦点居中、逐格平移」不会发生（每屏只装完整页签，行内永远放得下，不需要滚动）
        binding.ranges.setOnKeyInterceptListener(event -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            int sel = binding.ranges.getSelectedPosition();
            int code = event.getKeyCode();
            // 遥控照旧：本屏最后一个按右整屏翻到下一屏第一个，本屏第一个按左翻到上一屏最后一个
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT && sel % RANGES_PER_SCREEN == RANGES_PER_SCREEN - 1 && sel + 1 < getPageCount()) {
                flipRanges(sel / RANGES_PER_SCREEN + 1, 0);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && sel % RANGES_PER_SCREEN == 0 && sel > 0) {
                flipRanges(sel / RANGES_PER_SCREEN - 1, Integer.MAX_VALUE);
                return true;
            }
            return false;
        });
        addRangeTouchMark();
        addGridSwipe();
        binding.grid.post(() -> binding.grid.requestFocus());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (episodes == null || episodes.isEmpty()) dismiss();
        else setWidth(0.9f);
    }

    private void setSpanCount() {
        android.util.DisplayMetrics metrics = requireContext().getResources().getDisplayMetrics();
        float widthDp = metrics.widthPixels / metrics.density;
        // Fixed 5 rows per page; the page size follows the screen width:
        // 25 episodes per page (5 columns), 20 (4 columns) or 15 (3 columns).
        spanCount = widthDp >= 880 ? 5 : widthDp >= 560 ? 4 : 3;
        itemCount = spanCount * 5;
    }

    /** 格子区不超过屏幕：屏高减去标题、页签行、边距与弹窗外框后的剩余高度；放不下 5 行时格子随焦点滚动。 */
    private void capGridHeight() {
        ViewGroup.LayoutParams params = binding.grid.getLayoutParams();
        ViewGroup.LayoutParams rp = binding.ranges.getLayoutParams();
        if (params == null || params.height <= 0) return;
        int ranges = rp != null && rp.height > 0 ? rp.height : 0;
        // 标题 18sp + 根布局上下 padding 24dp×2 + 两处 marginTop 16dp×2 + 标题行高余量 16dp + 弹窗外框/窗口边距 48dp
        int reserved = ranges + ResUtil.sp2px(18) + ResUtil.dp2px(24 * 2 + 16 * 2 + 16) + ResUtil.dp2px(48);
        int max = ResUtil.getScreenHeight() - reserved;
        if (max > 0 && params.height > max) FixedLayout.setHeight(binding.grid, max);
    }

    /**
     * 兜底：首帧绘制前按弹窗实际给的高度再核一次。格子底边超出弹窗内容区时把格子压到放得下，
     * 让格子自己随焦点滚动（否则格子以为 5 行都可见、不滚，最后一行被弹窗截掉）。只看窗口，不看条目数。
     */
    private void fitGridToWindow() {
        final android.view.View root = binding.getRoot();
        root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                ViewGroup.LayoutParams params = binding.grid.getLayoutParams();
                if (params == null || params.height <= 0 || root.getHeight() <= 0) return true;
                int over = binding.grid.getBottom() + root.getPaddingBottom() - root.getHeight();
                if (over <= 0) return true;
                FixedLayout.setHeight(binding.grid, Math.max(params.height - over, ResUtil.dp2px(48)));
                return false;
            }
        });
    }

    /**
     * 触屏页签行（1.8.47 联动，1.8.49 修点选失效）：用 BaseGridView 的 dispatch 级
     * OnTouchInterceptListener 观察全部触摸（不消费事件，焦点/点击/滚动走原生路径）。
     * 点按（位移未过阈值）：不抑制选中回调，落指聚焦即切段；抬指再按落点段号兜底
     * setPage 一次（点击监听不保证送达、已聚焦段再点选中回调也不再派发）。
     * 拖动（位移过阈值）：只浏览不切段，抑制选中回调到页签行滚动停稳为止，
     * 免得惯性滚动中焦点段变化误切段；停稳后清标记，之后点哪段切哪段。
     * 遥控不走触摸路径、不受影响。
     */
    private void addRangeTouchMark() {
        binding.ranges.setOnTouchInterceptListener(event -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    rangesDownX = event.getX();
                    rangesDownY = event.getY();
                    rangesDragging = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(event.getX() - rangesDownX) > ResUtil.dp2px(16)) rangesDragging = true;
                    break;
                case MotionEvent.ACTION_UP:
                    if (!rangesDragging) {
                        View child = binding.ranges.findChildViewUnder(event.getX(), event.getY());
                        int pos = child == null ? RecyclerView.NO_POSITION
                                : binding.ranges.getChildAdapterPosition(child);
                        if (pos >= 0 && pos < getPageCount()) {
                            setPage(pos);
                            binding.ranges.post(() -> binding.grid.requestFocus());
                        }
                    } else if (binding.ranges.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) {
                        binding.ranges.post(() -> rangesDragging = false);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (binding.ranges.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) {
                        binding.ranges.post(() -> rangesDragging = false);
                    }
                    break;
                default:
                    break;
            }
            return false;
        });
        binding.ranges.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE && rangesDragging) {
                    recyclerView.post(() -> rangesDragging = false);
                }
            }
        });
    }


    /**
     * 集数格子左右滑翻段（1.8.47 联动，1.8.49 改 dispatch 级观察）：横向位移占主导时
     * 格子跟手横移（钳制 ±120dp）；松手滑过 56dp 翻相邻段（左滑下一段、右滑上一段），
     * 新段同侧滑入，页签行同步定位高亮（见 setPage）。未过阈值弹回，一次手势一段，
     * 首/末段只弹回。1.8.48 用 RecyclerView.OnItemTouchListener 拦截，实机滑不动——
     * leanback BaseGridView 的触摸分发不保证咨询 item touch listener；改用它自己的
     * OnTouchInterceptListener 在 dispatch 层观察（不消费事件），抬指点击用时间戳吞掉，
     * 免得滑完误选集。上下滑、点选集、遥控焦点滚动不受影响。
     */
    private void addGridSwipe() {
        binding.grid.setOnTouchInterceptListener(new BaseGridView.OnTouchInterceptListener() {
            private float downX;
            private float downY;
            private boolean swiping;

            @Override
            public boolean onInterceptTouchEvent(MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        swiping = false;
                        break;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        if (!swiping && Math.abs(dx) >= ResUtil.dp2px(16) && Math.abs(dx) > Math.abs(dy)) {
                            swiping = true;
                        }
                        if (swiping) {
                            float max = ResUtil.dp2px(120);
                            binding.grid.setTranslationX(Math.max(-max, Math.min(max, dx)));
                        }
                        break;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (!swiping) break;
                        swiping = false;
                        gridSwipeAt = System.currentTimeMillis();
                        float dx = event.getX() - downX;
                        int target = page;
                        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            if (dx < -ResUtil.dp2px(56) && page + 1 < getPageCount()) target = page + 1;
                            else if (dx > ResUtil.dp2px(56) && page > 0) target = page - 1;
                        }
                        if (target != page) {
                            setPage(target);
                            binding.grid.setTranslationX(dx < 0 ? ResUtil.dp2px(120) : -ResUtil.dp2px(120));
                        }
                        binding.grid.animate().translationX(0).setDuration(180).start();
                        break;
                    }
                    default:
                        break;
                }
                return false;
            }
        });
    }

    private int rangeFirst() {
        return rangeScreen * RANGES_PER_SCREEN;
    }

    private int rangeCount() {
        return Math.max(0, Math.min(RANGES_PER_SCREEN, getPageCount() - rangeFirst()));
    }

    /** 整屏翻页签（遥控）：页签行对齐到新屏屏首，焦点落在屏内 local 位置，底下格子同步切到该段。 */
    private void flipRanges(int screen, int local) {
        rangeScreen = screen;
        int target = rangeFirst() + Math.max(0, Math.min(local, rangeCount() - 1));
        binding.ranges.scrollToPosition(rangeFirst());
        binding.ranges.setSelectedPosition(target);
        flippingRanges = true;
        setPage(target);
        flippingRanges = false;
        binding.ranges.post(() -> {
            binding.ranges.scrollToPosition(rangeFirst());
            if (!binding.ranges.hasFocus()) binding.ranges.requestFocus();
        });
    }

    private int getPageCount() {
        if (episodes == null) return 0;
        return (episodes.size() + itemCount - 1) / itemCount;
    }

    private int getPageFrom(int page) {
        return page * itemCount;
    }

    private int getPageTo(int page) {
        return Math.min(getPageFrom(page) + itemCount, episodes.size());
    }

    private int currentIndex() {
        int index = position - getPageFrom(page);
        return index < 0 || index >= gridAdapter.getItemCount() ? 0 : index;
    }

    private String rangeText(int pos) {
        int from = getPageFrom(pos) + 1;
        int to = getPageTo(pos);
        if (!reverse) return from + " - " + to;
        // 倒序：与详情页分段行同算法，写集号区间（大→小）
        int size = episodes.size();
        return (size - from + 1) + " - " + (size - to + 1);
    }

    private void setPage(int page) {
        if (page == this.page) return;
        // 状态先更新：选中回调/点击随后进来时看到的已是新段，不会重复切段
        this.page = page;
        rangeScreen = page / RANGES_PER_SCREEN;
        // 1.8.48：leanback 的 onChildViewHolderSelected 是在 onLayoutChildren 里派发的
        // （dispatchChildSelected），此刻直接 notifyItemChanged 会撞 RecyclerView 的
        // assertNotInLayoutOrScroll 崩溃（实机点段标签 26-50/51-75 即崩）。
        // layout 期间只记状态，刷新延后到下一帧；不在 layout 时照旧立即刷新，手感不变。
        pendingSkipSync = flippingRanges;
        pageRefreshPending = true;
        if (binding.ranges.isComputingLayout() || binding.grid.isComputingLayout()) {
            binding.ranges.post(this::refreshPage);
            // 兜底：post 若被吞/延误，80ms 后再刷一次；refreshPage 幂等，已刷过直接返回
            binding.ranges.postDelayed(this::refreshPage, 80);
        } else {
            refreshPage();
        }
    }

    /** 切段后的界面刷新：页签只刷旧段、新段两格（不换 ViewHolder，焦点不丢）；格子换成该段的集。 */
    private void refreshPage() {
        if (!pageRefreshPending) return;
        // post 到下一帧后若仍在 layout（连续切段），再延一帧，绝不在 layout 中 notify
        if (binding.ranges.isComputingLayout() || binding.grid.isComputingLayout()) {
            binding.ranges.postOnAnimation(this::refreshPage);
            return;
        }
        pageRefreshPending = false;
        if (notifiedPage != page) {
            rangeAdapter.notifyItemChanged(notifiedPage);
            rangeAdapter.notifyItemChanged(page);
            notifiedPage = page;
        }
        gridAdapter.notifyDataSetChanged();
        binding.grid.setSelectedPosition(currentIndex());
        if (pendingSkipSync) pendingSkipSync = false;
        else syncRangesToPage();
    }

    /** 页签行同步定位到当前段：当前段不在可视区时平滑滚过去（触屏滑格子翻段/点远段后高亮跟上）。
     *  注意页签行是 leanback HorizontalGridView，装的是 leanback 的 GridLayoutManager，
     *  与 recyclerview 的 GridLayoutManager 无继承关系，不能用 instanceof 后者判可见区
     *  （真机恒 false，页签行永不滚动定位）。改按子项适配器位置与左右边界判，
     *  与 LayoutManager 类型无关；当前段完整在行宽内就不滚，遥控屏内移焦点行不漂移。 */
    private void syncRangesToPage() {
        if (flippingRanges) return;
        int width = binding.ranges.getMeasuredWidth();
        for (int i = 0; i < binding.ranges.getChildCount(); i++) {
            View child = binding.ranges.getChildAt(i);
            if (binding.ranges.getChildAdapterPosition(child) != page) continue;
            if (width > 0 && child.getLeft() >= 0 && child.getRight() <= width) return;
            break;
        }
        binding.ranges.smoothScrollToPosition(page);
    }

    class RangeAdapter extends RecyclerView.Adapter<RangeAdapter.ViewHolder> {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new ViewHolder(AdapterEpisodeRangeBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int pos) {
            // 6 个等宽：页签宽 = (行宽 − 6 个 marginEnd 8dp) / 6，样式/字号/内边距不变
            int width = binding.ranges.getMeasuredWidth();
            ViewGroup.LayoutParams lp = holder.binding.getRoot().getLayoutParams();
            if (width > 0 && lp != null) lp.width = width / RANGES_PER_SCREEN - ResUtil.dp2px(8);
            holder.binding.text.setText(rangeText(pos));
            holder.binding.text.setSelected(pos == page);
            holder.binding.getRoot().setOnClickListener(v -> {
                // 点按/确定键：切到该段（触屏点段集数页随之切换）并把焦点交给格子
                int p = holder.getAdapterPosition();
                if (p == RecyclerView.NO_POSITION) return;
                if (page != p) setPage(p);
                binding.grid.requestFocus();
            });
        }

        @Override
        public int getItemCount() {
            // 全部段都在行里（触屏连续滑动浏览）；每签固定 1/6 行宽，遥控仍 6 个一屏整屏翻
            return getPageCount();
        }

        class ViewHolder extends RecyclerView.ViewHolder {

            private final AdapterEpisodeRangeBinding binding;

            ViewHolder(@NonNull AdapterEpisodeRangeBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }

    class GridAdapter extends RecyclerView.Adapter<GridAdapter.ViewHolder> {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new ViewHolder(AdapterEpisodeDialogBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int pos) {
            int index = Math.max(0, Math.min(getPageFrom(page) + pos, episodes.size() - 1));
            Episode item = episodes.get(index);
            holder.binding.text.setText(item.getDesc().concat(item.getName()));
            holder.binding.text.setSelected(item.isSelected());
            holder.binding.getRoot().setOnClickListener(v -> {
                if (System.currentTimeMillis() - gridSwipeAt < 300) return;
                if (listener != null) listener.onItemClick(item);
                dismiss();
            });
        }

        @Override
        public int getItemCount() {
            if (episodes == null) return 0;
            return Math.max(getPageTo(page) - getPageFrom(page), 0);
        }

        class ViewHolder extends RecyclerView.ViewHolder {

            private final AdapterEpisodeDialogBinding binding;

            ViewHolder(@NonNull AdapterEpisodeDialogBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
