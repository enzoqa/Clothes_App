package com.clothes.counter;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 统计页：今日 / 本周 / 本月 / 本期，按组 → 款式逐级下钻。
 * 全部只统计**当前这一期** —— 开了新计数就重新开始，上一期的数去「历史」里看。
 */
public class StatsView extends FrameLayout {

    private static final int MODE_DAY = 0;
    private static final int MODE_WEEK = 1;
    private static final int MODE_MONTH = 2;
    private static final int MODE_BATCH = 3;
    private static final String[] MODE_NAME = {"今日", "本周", "本月", "本期"};

    private final Db db;
    private final LinearLayout root;
    private final LinearLayout segBox;
    private final ScrollView scroll;

    private final TextView[] segs = new TextView[4];
    private int mode = MODE_DAY;

    private final Map<Long, Boolean> expanded = new HashMap<>();

    public StatsView(Context c) {
        super(c);
        db = Db.get(c);
        setBackgroundColor(Ui.BG);

        ScrollView scroll = new ScrollView(c);
        scroll.setClipToPadding(false);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        this.scroll = scroll;

        root = Ui.col(c);
        int p = Ui.dp(c, 14);
        root.setPadding(p, Ui.dp(c, 12), p, Ui.dp(c, 26));
        scroll.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        root.addView(Ui.tvBold(c, "统计", 24, Ui.TEXT));

        segBox = Ui.row(c);
        root.addView(segBox, Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 14, c));

        for (int i = 0; i < MODE_NAME.length; i++) {
            final int idx = i;
            TextView t = Ui.tvMedium(c, MODE_NAME[i], 13.5f, Ui.TEXT2);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(c, 9), 0, Ui.dp(c, 9));
            t.setOnClickListener(v -> {
                mode = idx;
                reload();
            });
            segs[i] = t;
            LinearLayout.LayoutParams lp = Ui.lp(0, LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = Ui.dp(c, 3);
            segBox.addView(t, lp);
        }
    }

    public void saveState(Bundle state) {
        state.putInt("statsMode", mode);
        long[] ids = new long[expanded.size()];
        int i = 0;
        for (Map.Entry<Long, Boolean> entry : expanded.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue())) ids[i++] = entry.getKey();
        }
        state.putLongArray("statsExpanded", java.util.Arrays.copyOf(ids, i));
    }

    public void restoreState(Bundle state) {
        int savedMode = state.getInt("statsMode", MODE_DAY);
        mode = savedMode >= MODE_DAY && savedMode <= MODE_BATCH ? savedMode : MODE_DAY;
        expanded.clear();
        long[] ids = state.getLongArray("statsExpanded");
        if (ids != null) for (long id : ids) expanded.put(id, true);
    }

    public void reload() {
        // 展开/收起是整页重建：不保滚动位置，长列表会跳回顶部
        Ui.keepScroll(scroll, this::doReload);
    }

    private void doReload() {
        paintSeg();
        while (root.getChildCount() > 2) root.removeViewAt(2);

        Context c = getContext();
        Db.Batch b = db.currentBatch();
        if (b == null) {
            root.addView(hintCard("还没有计数期", "回「计数」页记第一笔就会自动建期"),
                    Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 14, c));
            return;
        }

        String today = Dates.today();
        String from, to, rangeText;
        if (mode == MODE_DAY) {
            from = to = today;
            rangeText = Dates.pretty(today);
        } else if (mode == MODE_WEEK) {
            from = Dates.weekStart(today);
            to = Dates.weekEnd(today);
            rangeText = "本周 " + Dates.prettyRange(from, to);
        } else if (mode == MODE_MONTH) {
            from = Dates.monthStart(today);
            to = Dates.monthEnd(today);
            rangeText = Dates.prettyMonth(today);
        } else {
            // 本期不用日期卡范围 —— 补录可以把账记到建期日之前，按日期卡会漏账
            from = to = null;
            rangeText = "本期全部" + (b.dataStart == null ? " · 还没记数"
                    : " · " + (b.dataStart.equals(b.dataEnd) ? Dates.pretty(b.dataStart)
                    : Dates.prettyRange(b.dataStart, b.dataEnd)));
        }

        LinearLayout head = Ui.row(c);
        head.addView(Ui.tv(c, rangeText, 13, Ui.TEXT2), Ui.lp(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = Ui.tvMedium(c, b.name, 12, Ui.PRIMARY);
        badge.setBackground(Ui.round(9, 0xFFE8F0FF, c));
        badge.setPadding(Ui.dp(c, 9), Ui.dp(c, 4), Ui.dp(c, 9), Ui.dp(c, 4));
        head.addView(badge);
        root.addView(head, Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 12, c));

        List<Db.Group> groups = db.loadAll();
        // 本期按「期号」直接汇总；其余口径按「期号 + 日期区间」
        // 用 long 接：区间内的 SUM 是跨天累加，可能超过 int 上限
        Map<Long, Long> counts = (mode == MODE_BATCH)
                ? db.sizeCountsInBatch(b.id)
                : db.sizeCounts(b.id, from, to);

        long grand = 0;
        int styles = 0;
        Map<Long, Long> groupTotals = new HashMap<>();
        for (Db.Group g : groups) {
            long gt = 0;
            for (Db.Style s : g.styles) {
                styles++;
                for (Db.Size z : s.sizes) gt += n(counts, z.id);
            }
            grand += gt;
            groupTotals.put(g.id, gt);
        }

        LinearLayout card = Ui.col(c);
        card.setBackground(Ui.gradientLR(new int[]{0xFF4E8CFF, 0xFF7A5CFF}, 22, c));
        card.setElevation(Ui.dp(c, 5));
        int hp = Ui.dp(c, 18);
        card.setPadding(hp, hp, hp, hp);

        LinearLayout big = Ui.row(c);
        big.setGravity(Gravity.CENTER);
        big.addView(Ui.tvBold(c, String.valueOf(grand), 42, 0xFFFFFFFF));
        TextView unit = Ui.tvMedium(c, " 件", 15, 0xCCFFFFFF);
        LinearLayout.LayoutParams up = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        up.bottomMargin = Ui.dp(c, 5);
        up.leftMargin = Ui.dp(c, 4);
        big.addView(unit, up);
        card.addView(big);
        card.addView(Ui.tv(c, "总计 · 共 " + groups.size() + " 组 · " + styles + " 款",
                13, 0xCCFFFFFF), Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 6, c));
        root.addView(card, Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 14, c));

        if (groups.isEmpty()) {
            root.addView(hintCard("还没有数据", "先去「管理」建组、加款式"),
                    Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 12, c));
            return;
        }

        for (Db.Group g : groups) {
            Long gt = groupTotals.get(g.id);
            root.addView(groupCard(c, g, gt == null ? 0 : gt, counts, grand), Ui.lpTop(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 10, c));
        }
    }

    private void paintSeg() {
        Context c = getContext();
        segBox.setBackground(Ui.round(14, Ui.SOFT, c));
        segBox.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
        for (int i = 0; i < segs.length; i++) {
            boolean on = i == mode;
            segs[i].setTextColor(on ? Ui.PRIMARY : Ui.TEXT2);
            segs[i].setBackground(on ? Ui.round(11, Ui.CARD, c) : null);
        }
    }

    private View groupCard(Context c, Db.Group g, long total, Map<Long, Long> counts, long grand) {
        LinearLayout card = Ui.col(c);
        card.setBackground(Ui.round(18, Ui.CARD, c));
        card.setElevation(Ui.dp(c, 2));
        int p = Ui.dp(c, 14);
        card.setPadding(p, p, p, p);

        boolean on = Boolean.TRUE.equals(expanded.get(g.id));

        LinearLayout head = Ui.row(c);
        LinearLayout left = Ui.col(c);
        left.addView(Ui.tvBold(c, g.name, 16, Ui.TEXT));
        left.addView(Ui.tv(c, g.styles.size() + " 款" + (grand > 0 ? " · 占 "
                        + Math.round(total * 100.0 / grand) + "%" : ""),
                12, Ui.TEXT2), Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 2, c));
        head.addView(left, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = Ui.row(c);
        right.addView(Ui.tvBold(c, String.valueOf(total), 20, Ui.PRIMARY));
        TextView u = Ui.tv(c, " 件", 12, Ui.TEXT2);
        LinearLayout.LayoutParams uLp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.bottomMargin = Ui.dp(c, 2);
        right.addView(u, uLp);
        TextView arrow = Ui.tv(c, on ? "▾" : "▸", 13, Ui.TEXT2);
        LinearLayout.LayoutParams aLp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.leftMargin = Ui.dp(c, 8);
        right.addView(arrow, aLp);
        head.addView(right);
        card.addView(head);

        head.setOnClickListener(v -> {
            expanded.put(g.id, !on);
            reload();
        });

        if (on) {
            card.addView(Ui.divider(c, Ui.LINE, 1), Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 12, c));
            if (g.styles.isEmpty()) {
                card.addView(Ui.tv(c, "暂无款式", 12, Ui.TEXT2), Ui.lpTop(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));
            }
            for (Db.Style s : g.styles) {
                long st = 0;
                for (Db.Size z : s.sizes) st += n(counts, z.id);

                LinearLayout row = Ui.row(c);
                LinearLayout names = Ui.col(c);
                names.addView(Ui.tvMedium(c, s.code, 14, Ui.TEXT));
                if (s.name != null && !s.name.isEmpty()) {
                    names.addView(Ui.tv(c, s.name + " · " + s.sizes.size() + " 个尺码", 11, Ui.TEXT2),
                            Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT, 2, c));
                }
                row.addView(names, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                // 货号总数要一眼看到：有数时主题色加粗放大，0 件时淡化
                LinearLayout totalBox = Ui.row(c);
                totalBox.addView(Ui.tvBold(c, String.valueOf(st), 17,
                        st > 0 ? Ui.PRIMARY : 0xFFB4B9CC));
                TextView tu = Ui.tv(c, " 件", 11, Ui.TEXT2);
                LinearLayout.LayoutParams tuLp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                tuLp.bottomMargin = Ui.dp(c, 1);
                totalBox.addView(tu, tuLp);
                row.addView(totalBox);
                card.addView(row, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 12, c));

                // 尺码明细（今日口径不给看，只给货号总数）：带「件」字才看得懂，
                // 0 件的淡化；自动换行，不会被横滑藏住
                if (mode != MODE_DAY && !s.sizes.isEmpty()) {
                    FlowLayout chips = new FlowLayout(c, 6, 6);
                    for (Db.Size z : s.sizes) {
                        long v = n(counts, z.id);
                        TextView chip = Ui.tv(c, z.name + " " + v + "件", 11,
                                v > 0 ? Ui.PRIMARY_DEEP : 0xFFAAB0C4);
                        chip.setBackground(Ui.round(9, Ui.SOFT, c));
                        chip.setPadding(Ui.dp(c, 9), Ui.dp(c, 4), Ui.dp(c, 9), Ui.dp(c, 4));
                        chips.addView(chip);
                    }
                    card.addView(chips, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 8, c));
                }
            }
        }
        return card;
    }

    private View hintCard(String title, String sub) {
        Context c = getContext();
        LinearLayout box = Ui.col(c);
        box.setGravity(Gravity.CENTER);
        box.setBackground(Ui.round(18, Ui.CARD, c));
        int p = Ui.dp(c, 26);
        box.setPadding(p, p, p, p);
        box.addView(Ui.tvMedium(c, title, 15, Ui.TEXT2));
        box.addView(Ui.tv(c, sub, 12, 0xFFB4B9CC), Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, c));
        return box;
    }

    private static long n(Map<Long, Long> m, long id) {
        Long v = m.get(id);
        return v == null ? 0 : v;
    }
}
