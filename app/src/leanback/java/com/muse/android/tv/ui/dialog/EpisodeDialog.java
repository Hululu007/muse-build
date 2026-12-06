package com.muse.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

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

    public static EpisodeDialog create() {
        return new EpisodeDialog();
    }

    public EpisodeDialog episodes(List<Episode> episodes) {
        this.episodes = episodes;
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
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        setSpanCount();
        page = episodes == null || episodes.isEmpty() ? 0 : Math.min(position / itemCount, getPageCount() - 1);
        rangeAdapter = new RangeAdapter();
        gridAdapter = new GridAdapter();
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
        binding.ranges.setSelectedPosition(page);
        binding.grid.setSelectedPosition(currentIndex());
        binding.ranges.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(@NonNull RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int pos, int subposition) {
                // 与详情页分段行一致：页签获得焦点（遥控左右移动）即切到该页
                if (child != null && pos != page && pos >= 0 && pos < getPageCount()) setPage(pos);
            }
        });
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
        // 钉死布局批：页签只刷旧页、新页两格
        int old = this.page;
        this.page = page;
        rangeAdapter.notifyItemChanged(old);
        rangeAdapter.notifyItemChanged(page);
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
            holder.binding.text.setText(rangeText(pos));
            holder.binding.text.setSelected(pos == page);
            holder.binding.getRoot().setOnClickListener(v -> {
                // 确定键：切到该页（焦点切页已在选中监听里做）并把焦点交给格子
                int p = holder.getAdapterPosition();
                if (p == RecyclerView.NO_POSITION) return;
                if (page != p) setPage(p);
                binding.grid.requestFocus();
            });
        }

        @Override
        public int getItemCount() {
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
            Episode item = episodes.get(getPageFrom(page) + pos);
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
