package com.muse.android.tv.ui.dialog;

import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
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
    /** 页签行整屏翻：每屏固定 6 个等宽页签，rangeScreen = 当前屏序号。 */
    private static final int RANGES_PER_SCREEN = 6;
    private int rangeScreen;

    public static EpisodeDialog create() {
        return new EpisodeDialog();
    }

    public EpisodeDialog episodes(List<Episode> episodes) {
        // 快照拷贝（1.8.50 崩溃修复，回退版保留）：调用方传的常是适配器活引用，后台详情/切线路
        // 会原地 clear+重填同一列表；对话框开着时集表被换小，旧页数下标就会越界崩。
        // 拷贝后与后台解耦，显示打开时的集表，点选回传的仍是同一批 Episode 对象。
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
        // 审计 P2-22：去重守卫（照手机版 EpisodeGridDialog）——遥控连按选集不叠两层相同对话框。
        for (androidx.fragment.app.Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof EpisodeDialog) return;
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
        binding.ranges.setItemAnimator(null);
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
        binding.ranges.setSelectedPosition(page - rangeFirst());
        binding.grid.setSelectedPosition(currentIndex());
        binding.ranges.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int pos, int subposition) {
                // 与详情页分段行一致：页签获得焦点（遥控左右移动）即切到该页（pos 是本屏内序号）
                int target = rangeFirst() + pos;
                if (child != null && pos >= 0 && pos < rangeCount() && target != page) setPage(target);
            }
        });
        // 本屏最后一个页签按右 → 整屏翻到下一屏，焦点落在下一屏第一个；本屏第一个按左 → 翻到上一屏，焦点落在上一屏最后一个。
        // 整屏翻由这里接管，leanback 的「焦点居中、逐格平移」不会发生（每屏只装完整页签，行内永远放得下，不需要滚动）
        binding.ranges.setOnKeyInterceptListener(event -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            int sel = binding.ranges.getSelectedPosition();
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT && sel == rangeCount() - 1 && rangeFirst() + RANGES_PER_SCREEN < getPageCount()) {
                flipRanges(rangeScreen + 1, 0);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && sel == 0 && rangeScreen > 0) {
                flipRanges(rangeScreen - 1, Integer.MAX_VALUE);
                return true;
            }
            return false;
        });
        addRangeSwipe();
        addGridTouchGuard();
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
     * 触屏滑动翻屏（1.8.42）：分段行每屏只装 6 个页签、行内放得下没有可滚内容，
     * 触摸滑动原本无处可去、也触发不了只接遥控键的整屏翻。横向滑过阈值即整屏翻：
     * 左滑下一屏、右滑上一屏，落点与遥控翻屏一致（下一屏第一个 / 上一屏最后一个），
     * 底下格子同步切段。拦截后页签子项收到取消、不会误触点击；未过阈值的点按照常点击选段。
     * 一次手势只翻一屏，连滑需重新落指，不会错段；已在首/末屏时滑动只吞掉、不误触。
     */
    private void addRangeSwipe() {
        binding.ranges.addOnItemTouchListener(new RecyclerView.OnItemTouchListener() {
            private float downX;
            private float downY;
            private boolean swiped;

            @Override
            public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        swiped = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        if (swiped) return true;
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        if (Math.abs(dx) < ResUtil.dp2px(56) || Math.abs(dx) <= Math.abs(dy)) return false;
                        swiped = true;
                        if (dx < 0 && rangeFirst() + RANGES_PER_SCREEN < getPageCount()) flipRanges(rangeScreen + 1, 0);
                        else if (dx > 0 && rangeScreen > 0) flipRanges(rangeScreen - 1, Integer.MAX_VALUE);
                        return true;
                    default:
                        return swiped;
                }
            }

            @Override
            public void onTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent event) {
            }

            @Override
            public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            }
        });
    }


    /**
     * 格子横向拖动拦截（1.8.42）：格子是竖向 VerticalGridView，列数按屏宽定（5/4/3 列），
     * 每列等宽正好铺满行宽、横向没有可滚内容；但 leanback 网格触摸时仍能被横向拖走，
     * 露出大片空白、松手弹回，触屏上看着像「左右滑不到底、空位很大」。
     * 横向位移占主导时拦截并吞掉本次手势，格子不再横移；上下滑（纵向占主导）和点选不受影响，
     * 遥控焦点滚动也不走触摸路径、不受影响。
     */
    private void addGridTouchGuard() {
        binding.grid.addOnItemTouchListener(new RecyclerView.OnItemTouchListener() {
            private float downX;
            private float downY;
            private boolean blocked;

            @Override
            public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        blocked = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        if (blocked) return true;
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        if (Math.abs(dx) < ResUtil.dp2px(16) || Math.abs(dx) <= Math.abs(dy)) return false;
                        blocked = true;
                        return true;
                    default:
                        return blocked;
                }
            }

            @Override
            public void onTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent event) {
            }

            @Override
            public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            }
        });
    }

    private int rangeFirst() {
        return rangeScreen * RANGES_PER_SCREEN;
    }

    private int rangeCount() {
        return Math.max(0, Math.min(RANGES_PER_SCREEN, getPageCount() - rangeFirst()));
    }

    /** 整屏翻页签：换成新一屏的页签，焦点留在页签行的 local 位置，底下格子同步切到该段。 */
    private void flipRanges(int screen, int local) {
        int oldCount = rangeCount();
        rangeScreen = screen;
        int newCount = rangeCount();
        int target = Math.max(0, Math.min(local, newCount - 1));
        // 原地改绑（ItemAnimator 为 null，焦点所在的 ViewHolder 不被换掉），多出/少掉的尾巴单独增删
        int common = Math.min(oldCount, newCount);
        if (common > 0) rangeAdapter.notifyItemRangeChanged(0, common);
        if (newCount > oldCount) rangeAdapter.notifyItemRangeInserted(oldCount, newCount - oldCount);
        else if (newCount < oldCount) rangeAdapter.notifyItemRangeRemoved(newCount, oldCount - newCount);
        binding.ranges.setSelectedPosition(target);
        setPage(rangeFirst() + target);
        binding.ranges.post(() -> {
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
        // 先更新状态：随后进来的选中回调/点击看到已是新段，不重复切段。
        this.page = page;
        // 崩溃修复（1.8.50，回退版保留）：leanback 选中回调在 GridLayoutManager.onLayoutChildren
        // 内部派发，此时同步 notify 会撞 assertNotInLayoutOrScroll 崩（1.8.47 实机崩溃同因，
        // 1.8.46 原代码同有此风险）。正在 layout 时只记状态、刷新延后一帧，并加 80ms 补刷兜底；
        // 不在 layout 时立即刷新，手感不变。
        if (binding.ranges.isComputingLayout() || binding.grid.isComputingLayout()) {
            binding.ranges.post(this::refreshPage);
            binding.ranges.postDelayed(this::refreshPage, 80);
        } else {
            refreshPage();
        }
    }

    /** 切段后的界面刷新：本屏页签原地刷新选中态（不换 ViewHolder，焦点不丢）；格子换成该段的集。幂等，可重复调用。 */
    private void refreshPage() {
        if (binding.ranges.isComputingLayout() || binding.grid.isComputingLayout()) {
            binding.ranges.post(this::refreshPage);
            return;
        }
        if (rangeCount() > 0) rangeAdapter.notifyItemRangeChanged(0, rangeCount());
        gridAdapter.notifyDataSetChanged();
        binding.grid.setSelectedPosition(currentIndex());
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
            int global = rangeFirst() + pos;
            holder.binding.text.setText(rangeText(global));
            holder.binding.text.setSelected(global == page);
            holder.binding.getRoot().setOnClickListener(v -> {
                // 确定键：切到该页（焦点切页已在选中监听里做）并把焦点交给格子
                int p = holder.getAdapterPosition();
                if (p == RecyclerView.NO_POSITION) return;
                p += rangeFirst();
                if (page != p) setPage(p);
                binding.grid.requestFocus();
            });
        }

        @Override
        public int getItemCount() {
            return rangeCount();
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
            // 下标钳制（1.8.50 崩溃修复）：集表快照后正常不会越界，仍挡一层防预取/旧页绑定崩。
            int index = getPageFrom(page) + pos;
            if (episodes == null || index < 0 || index >= episodes.size()) return;
            Episode item = episodes.get(index);
            holder.binding.text.setText(item.getDesc().concat(item.getName()));
            holder.binding.text.setSelected(item.isSelected());
            holder.binding.getRoot().setOnClickListener(v -> {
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
