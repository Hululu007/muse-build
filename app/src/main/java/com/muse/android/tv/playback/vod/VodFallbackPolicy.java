package com.muse.android.tv.playback.vod;

import com.muse.android.tv.api.config.VodConfig;
import com.muse.android.tv.bean.Flag;
import com.muse.android.tv.bean.Result;
import com.muse.android.tv.bean.Site;
import com.muse.android.tv.bean.Vod;
import com.github.catvod.utils.Trans;

import java.util.ArrayList;
import java.util.List;

class VodFallbackPolicy {

    private final VodPlaybackController controller;
    private final VodPlaybackState state;
    private final VodPlaybackHost host;
    private final VodDataSource dataSource;

    VodFallbackPolicy(VodPlaybackController controller, VodPlaybackState state, VodPlaybackHost host, VodDataSource dataSource) {
        this.controller = controller;
        this.state = state;
        this.host = host;
        this.dataSource = dataSource;
    }

    void playbackError() {
        fallbackToNextLineOrSource();
    }

    void emptyFlag() {
        fallbackToNextLineOrSource();
    }

    void emptyDetail() {
        fallbackToNextSource(false);
    }

    void manualSwitchSource() {
        fallbackToNextSource(true);
    }

    void search(String keyword, boolean autoFallback) {
        state.setSearchKeyword(keyword);
        state.setAutoFallback(autoFallback);
        state.setSelectFirstSource(autoFallback);
        state.setSources(new ArrayList<>());
        host.onSearchStarted(keyword);
        dataSource.searchContent(getSearchableSites(), keyword, true);
    }

    // 电视快搜批（Liu 2026-12-02 报）：各站结果累加去重（原来每站回来都整表覆盖，
    // 后回来的空站会把先回来的结果冲掉）；renderSources 每次交出完整列表，由界面整表替换。
    void onSearchResult(Result result) {
        if (result == null) return;
        List<Vod> items = new ArrayList<>(result.getList());
        items.removeIf(this::mismatch);
        if (items.isEmpty()) return;
        List<Vod> merged = new ArrayList<>(state.getSources());
        for (Vod item : items) if (!contains(merged, item)) merged.add(item);
        state.setSources(merged);
        if (state.isSelectFirstSource() && state.hasSources()) nextSource();
        else host.renderSources(state.getSources());
        host.onSearchResult();
    }

    private boolean contains(List<Vod> items, Vod target) {
        for (Vod item : items) if (item.getSiteKey().equals(target.getSiteKey()) && item.getId().equals(target.getId())) return true;
        return false;
    }

    private void fallbackToNextLineOrSource() {
        if (!host.isSiteChangeable()) return;
        if (fallbackToNextLine()) return;
        fallbackToNextSource(false);
    }

    private boolean fallbackToNextLine() {
        int position = state.getFlagPosition() + 1;
        if (position >= state.getFlags().size()) return false;
        Flag flag = state.getFlags().get(position);
        host.showSwitchLine(flag);
        controller.selectFlag(flag);
        return true;
    }

    private void fallbackToNextSource(boolean force) {
        if (!state.hasSources()) search(host.getVodName(), true);
        else if (state.isAutoFallback() || force) nextSource();
    }

    private void nextSource() {
        if (!state.hasSources()) return;
        Vod item = state.removeFirstSource();
        host.renderSources(state.getSources());
        host.showSwitchSource(item);
        state.addFailedId(host.getVodId());
        state.setSelectFirstSource(false);
        controller.fallbackSource(item);
    }

    private List<Site> getSearchableSites() {
        List<Site> sites = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) if (isPass(site)) sites.add(site);
        return sites;
    }

    private boolean isPass(Site item) {
        if (state.isAutoFallback() && !item.isChangeable()) return false;
        return item.isSearchable();
    }

    private boolean mismatch(Vod item) {
        if (host.getVodId().equals(item.getId()) && (item.getSiteKey().isEmpty() || item.getSiteKey().equals(host.getVodKey()))) return true;
        if (state.hasFailedId(item.getId())) return true;
        // 搜索词发出前已做繁转简，比对时两边同样转简，免得繁体片名把各站结果全筛掉
        String keyword = simplify(state.getSearchKeyword());
        String name = simplify(item.getName());
        if (state.isAutoFallback()) return !name.equals(keyword);
        return !name.contains(keyword);
    }

    private static String simplify(String text) {
        if (text == null) return "";
        String result = Trans.t2s(text);
        return result == null ? text.trim() : result.trim();
    }
}
