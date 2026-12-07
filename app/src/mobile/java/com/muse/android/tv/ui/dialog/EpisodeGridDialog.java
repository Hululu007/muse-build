package com.muse.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.muse.android.tv.bean.Episode;
import com.muse.android.tv.databinding.DialogEpisodeGridBinding;
import com.muse.android.tv.ui.adapter.EpisodeAdapter;
import com.muse.android.tv.ui.fragment.EpisodeFragment;
import com.muse.android.tv.utils.ResUtil;
import com.google.android.material.tabs.TabLayoutMediator;

import java.util.ArrayList;
import java.util.List;

public class EpisodeGridDialog extends BaseBottomSheetDialog {

    private final List<String> titles;
    private DialogEpisodeGridBinding binding;
    private List<Episode> episodes;
    private boolean reverse;
    private int spanCount;
    private int itemCount;

    public EpisodeGridDialog() {
        this.titles = new ArrayList<>();
        this.spanCount = 5;
    }

    public static EpisodeGridDialog create() {
        return new EpisodeGridDialog();
    }

    public EpisodeGridDialog reverse(boolean reverse) {
        this.reverse = reverse;
        return this;
    }

    public EpisodeGridDialog episodes(List<Episode> episodes) {
        // 快照拷贝：调用方传的是适配器活引用，详情晚到/切线路时后台会原地 clear+重填同一列表，
        // 对话框的段标题与页数按打开时集数建好，若共用活引用，预取旧页 subList 会越界崩溃。
        this.episodes = episodes == null ? new ArrayList<>() : new ArrayList<>(episodes);
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof EpisodeGridDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogEpisodeGridBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setSpanCount();
        setTitles();
        setPager();
    }

    @Override
    protected void initEvent() {
        getChildFragmentManager().setFragmentResultListener("result", this, (requestKey, bundle) -> {
            ((EpisodeAdapter.OnClickListener) requireActivity()).onItemClick(bundle.getParcelable("episode"));
            dismiss();
        });
    }

    private void setSpanCount() {
        // 每页固定 5 行：横屏 4 列 = 20 集，竖屏 3 列 = 15 集；列宽由网格按屏宽均分，胶囊等宽对齐
        spanCount = ResUtil.isLand(requireActivity()) ? 4 : 3;
        itemCount = spanCount * 5;
    }

    private void setTitles() {
        // 视图重建（旋转/全屏切换）时 initView 会再跑，先清空避免段标题整份重复追加。
        titles.clear();
        if (episodes == null || itemCount <= 0) return;
        if (reverse) for (int i = episodes.size(); i > 0; i -= itemCount) titles.add(i + " - " + Math.max(i - itemCount + 1, 1));
        else for (int i = 0; i < episodes.size(); i += itemCount) titles.add((i + 1) + " - " + Math.min(i + itemCount, episodes.size()));
    }

    private void setPager() {
        binding.pager.setAdapter(new PageAdapter(this));
        new TabLayoutMediator(binding.tabs, binding.pager, (tab, position) -> tab.setText(titles.get(position))).attach();
        setCurrentPage();
    }

    private void setCurrentPage() {
        if (episodes == null || itemCount <= 0) return;
        for (int i = 0; i < episodes.size(); i++) {
            if (episodes.get(i).isSelected()) {
                // 打开时直接定位当前集所在段，不平滑滚动穿过中间页（避免沿途预取建页）。
                binding.pager.setCurrentItem(i / itemCount, false);
                break;
            }
        }
    }

    class PageAdapter extends FragmentStateAdapter {

        public PageAdapter(@NonNull Fragment fragment) {
            super(fragment);
        }

        @NonNull
        @Override
        public Fragment createFragment(int position) {
            // 钳制切片范围：页号与集表大小不一致时返回空页，绝不让 subList 越界崩溃。
            int size = episodes == null ? 0 : episodes.size();
            int from = itemCount <= 0 ? size : Math.min(position * itemCount, size);
            int to = itemCount <= 0 ? size : Math.min(from + itemCount, size);
            return EpisodeFragment.newInstance(spanCount, episodes == null ? new ArrayList<>() : episodes.subList(from, to));
        }

        @Override
        public int getItemCount() {
            // 页数以集表快照为准，与段标题同源生成，互相对应。
            if (episodes == null || episodes.isEmpty() || itemCount <= 0) return 0;
            return (episodes.size() + itemCount - 1) / itemCount;
        }
    }
}
