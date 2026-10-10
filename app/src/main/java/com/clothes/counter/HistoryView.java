package com.clothes.counter;

import android.app.DatePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 历史页：每一期都完整保留，可以展开看到那一期里的每一笔。 */
public class HistoryView extends FrameLayout {

    private final Db db;
    private final LinearLayout root;
    private final ScrollView scroll;
    /** 展开了哪几期。 */
    private final Set<Long> expanded = new HashSet<>();

    public HistoryView(Context c) {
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
    }

    public void saveState(Bundle state) {
        long[] ids = new long[expanded.size()];
        int i = 0;
        for (long id : expanded) ids[i++] = id;
        state.putLongArray("historyExpanded", ids);
    }

    public void restoreState(Bundle state) {
        expanded.clear();
        long[] ids = state.getLongArray("historyExpanded");
        if (ids != null) for (long id : ids) expanded.add(id);
    }

    public void reload() {
        // 展开/收起是整页重建：不保滚动位置，长列表会跳回顶部
        Ui.keepScroll(scroll, this::doReload);
    }

    private void doReload() {
        Context c = getContext();
        root.removeAllViews();

        root.addView(Ui.tvBold(c, "历史", 24, Ui.TEXT));
        root.addView(Ui.tv(c, "每一期都完整保留，点开能看那一期的每一笔", 13, Ui.TEXT2),
                Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 6, c));

        List<Db.Batch> list = db.batches();
        if (list.isEmpty()) {
            root.addView(hintCard("还没有任何一期", "回「计数」页记第一笔就会自动建期"),
                    Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 14, c));
            return;
        }

        long all = 0;
        for (Db.Batch b : list) all += b.total;

        LinearLayout sum = Ui.row(c);
        sum.setBackground(Ui.gradientLR(new int[]{0xFF4E8CFF, 0xFF7A5CFF}, 20, c));
        sum.setElevation(Ui.dp(c, 4));
        int sp = Ui.dp(c, 16);
        sum.setPadding(sp, sp, sp, sp);
        LinearLayout left = Ui.col(c);
        left.addView(Ui.tvMedium(c, "共 " + list.size() + " 期 · 合计", 12, 0xCCFFFFFF));
        left.addView(Ui.tvBold(c, all + " 件", 26, 0xFFFFFFFF),
                Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4, c));
        sum.addView(left, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(sum, Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 14, c));

        for (Db.Batch b : list) {
            root.addView(batchCard(c, b), Ui.lpTop(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, 10, c));
        }
    }

    private View batchCard(Context c, Db.Batch b) {
        LinearLayout card = Ui.col(c);
        card.setBackground(Ui.round(18, Ui.CARD, c));
        card.setElevation(Ui.dp(c, 2));
        int p = Ui.dp(c, 14);
        card.setPadding(p, p, p, p);

        boolean on = expanded.contains(b.id);

        LinearLayout head = Ui.row(c);
        LinearLayout left = Ui.col(c);
        LinearLayout nameRow = Ui.row(c);
        nameRow.addView(Ui.tvBold(c, b.name, 16, Ui.TEXT));
        if (b.current) {
            TextView now = Ui.tvMedium(c, "进行中", 11, 0xFFFFFFFF);
            now.setBackground(Ui.round(8, 0xFF22C55E, c));
            now.setPadding(Ui.dp(c, 7), Ui.dp(c, 3), Ui.dp(c, 7), Ui.dp(c, 3));
            LinearLayout.LayoutParams nlp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.leftMargin = Ui.dp(c, 7);
            nameRow.addView(now, nlp);
        }
        left.addView(nameRow);
        left.addView(Ui.tv(c, b.range(), 11.5f, Ui.TEXT2),
                Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4, c));
        left.addView(Ui.tv(c, b.dataStart == null ? "还没记过数"
                                : b.dayCount + " 天 · " + b.styleCount + " 款",
                        11.5f, Ui.TEXT2), Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 2, c));
        head.addView(left, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = Ui.row(c);
        right.addView(Ui.tvBold(c, String.valueOf(b.total), 20, Ui.PRIMARY));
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
            if (on) expanded.remove(b.id);
            else expanded.add(b.id);
            reload();
        });

        if (!on) return card;

        card.addView(Ui.divider(c, Ui.LINE, 1), Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, c));

        TextView add = Ui.btnDash(c, "＋  补录本期记录", Ui.PRIMARY, 46);
        add.setOnClickListener(v -> addDetail(c, b));
        card.addView(add, Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 10, c));

        List<Db.DetailRow> rows = db.batchDetail(b.id);
        if (rows.isEmpty()) {
            card.addView(Ui.tv(c, "这一期还没有计过数", 12, Ui.TEXT2), Ui.lpTop(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));
            return card;
        }

        card.addView(Ui.tv(c, "点任意一笔可以直接改这一期的件数（只影响这一期）", 11.5f, 0xFFB4B9CC),
                Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));

        // 按天分组（detail 已按日期倒序）
        LinkedHashMap<String, List<Db.DetailRow>> byDay = new LinkedHashMap<>();
        for (Db.DetailRow r : rows) {
            List<Db.DetailRow> v = byDay.get(r.day);
            if (v == null) {
                v = new java.util.ArrayList<>();
                byDay.put(r.day, v);
            }
            v.add(r);
        }

        for (Map.Entry<String, List<Db.DetailRow>> e : byDay.entrySet()) {
            String d = e.getKey();
            List<Db.DetailRow> dr = e.getValue();
            long sum = 0;
            for (Db.DetailRow r : dr) sum += r.cnt;

            LinearLayout dayRow = Ui.row(c);
            dayRow.addView(Ui.tvMedium(c, Dates.pretty(d), 13, Ui.TEXT),
                    Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            dayRow.addView(Ui.tvBold(c, sum + " 件", 13, Ui.PRIMARY));
            card.addView(dayRow, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 14, c));

            for (final Db.DetailRow r : dr) {
                LinearLayout line = Ui.row(c);
                TextView who = Ui.tv(c, r.group + " · " + r.code + " · " + r.size, 12.5f, Ui.TEXT2);
                line.addView(who, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                line.addView(Ui.tvMedium(c, r.cnt + " 件", 12.5f, Ui.TEXT));
                // 点一笔就能改这一期当天的数。同一天横跨两期时计数页只会写到最新那期，
                // 旧期当天记错的账只能从这里纠 —— 所以这里的写入必须带期号。
                line.setBackground(Ui.ripple(Ui.round(8, 0x00000000, c)));
                line.setPadding(Ui.dp(c, 6), Ui.dp(c, 5), Ui.dp(c, 6), Ui.dp(c, 5));
                line.setOnClickListener(v -> editDetail(c, b.id, b.name, r));
                LinearLayout.LayoutParams llp = Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 4, c);
                llp.leftMargin = Ui.dp(c, 6);
                card.addView(line, llp);
            }
        }
        return card;
    }

    /** 补录始终带上所选期号，清零后的旧期也能重新记回。 */
    private void addDetail(Context c, Db.Batch b) {
        List<Db.DetailRow> choices = new ArrayList<>();
        for (Db.Group g : db.loadAll()) {
            for (Db.Style s : g.styles) {
                for (Db.Size z : s.sizes) {
                    Db.DetailRow r = new Db.DetailRow();
                    r.group = g.name;
                    r.code = s.code;
                    r.size = z.name;
                    r.szid = z.id;
                    choices.add(r);
                }
            }
        }
        if (choices.isEmpty()) {
            Ui.toast(c, "还没有尺码，请先去「管理」添加");
            return;
        }
        String[] labels = new String[choices.size()];
        for (int i = 0; i < labels.length; i++) {
            Db.DetailRow r = choices.get(i);
            labels[i] = r.group + " · " + r.code + " · " + r.size;
        }
        Ui.pick(c, "补录「" + b.name + "」：选择尺码", labels, which -> {
            Db.DetailRow r = choices.get(which);
            String initial = b.dataEnd == null ? b.startDay : b.dataEnd;
            if (initial.compareTo(Dates.today()) > 0) initial = Dates.today();
            Calendar init = Dates.parse(initial);
            DatePickerDialog picker = new DatePickerDialog(c, (dp, y, m, d) -> {
                Calendar picked = Calendar.getInstance();
                picked.set(y, m, d);
                r.day = Dates.fmt(picked);
                if (r.day.compareTo(Dates.today()) > 0) {
                    Ui.toast(c, "不能记到以后");
                    return;
                }
                r.cnt = db.countOf(b.id, r.szid, r.day);
                editDetail(c, b.id, b.name, r);
            }, init.get(Calendar.YEAR), init.get(Calendar.MONTH), init.get(Calendar.DAY_OF_MONTH));
            picker.setTitle("补录「" + b.name + "」：选择日期");
            picker.getDatePicker().setMaxDate(System.currentTimeMillis());
            picker.show();
        });
    }

    /**
     * 改「这一期」里某天某尺码的件数。
     * 一定要带期号：同一天可能横跨两期，不带期号写回去只会改到最新那一期，
     * 用户点了旧期的明细、改的却是新期的账，那就更糟了。
     * 改成 0 等于把这笔从这一期清掉，别的期不受影响。
     */
    private void editDetail(final Context c, final long batchId, String batchName, final Db.DetailRow r) {
        Ui.inputNumber(c, "修改「" + batchName + "」\n" + r.group + " · " + r.code
                        + " · " + r.size + " · " + Dates.pretty(r.day),
                "输入件数", String.valueOf(r.cnt), s -> {
                    int n = 0;
                    if (!s.isEmpty()) {
                        try {
                            n = Integer.parseInt(s);
                        } catch (NumberFormatException e) {
                            Ui.toast(c, "请输入数字");
                            return false;
                        }
                    }
                    final int cnt = n;
                    if (!Ui.save(c, () -> db.setCount(batchId, r.szid, r.day, cnt))) return false;
                    reload();
                    return true;
                });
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
}
