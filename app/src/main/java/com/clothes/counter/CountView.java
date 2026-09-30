package com.clothes.counter;

import android.app.DatePickerDialog;
import android.content.Context;
import android.database.sqlite.SQLiteException;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 计数页：按天记录每个款式、每个尺码计了多少件。
 * 顶部可以前后翻日期 —— 翻到今天之前就是「补录」，账会自动落到那天所属的那一期。
 */
public class CountView extends FrameLayout {

    private final Db db;
    private final LinearLayout root;
    /** 分组标签容器：自动换行。分组再多、名字再长都全部可见，不横滑、不裁字。 */
    private final FlowLayout chipFlow;
    private final LinearLayout section;

    private List<Db.Group> groups;
    private long gid = -1;
    /** 当前正在记/看的日期。默认今天，往前翻就是补录。 */
    private String day = Dates.today();
    /**
     * 这一屏正在往哪一期写。刷新时按「建期日 ≤ 当前日期」里最新的一期定好，
     * 加减和改件数都显式带上它 —— 不让「该写哪一期」在数据层里被重新猜一遍。
     * -1 表示还没定过（此时兜底现算一次）。
     */
    private long pageBatchId = -1;

    private LinearLayout headCard;
    private TextView modeLabel;
    private TextView batchLabel;
    private TextView dateLabel;
    private TextView prevBtn;
    private TextView nextBtn;
    /** 补录模式下才出现，一键回到今天。 */
    private TextView backToday;
    private TextView bigTotal;
    private TextView weekTotal;
    private TextView monthTotal;

    private final Map<Long, TextView> chipToday = new HashMap<>();
    private final Map<Long, TextView> styleToday = new HashMap<>();
    private final Map<Long, TextView> sizeCount = new HashMap<>();
    private final Map<Long, TextView> headToday = new HashMap<>();
    private final Map<Long, TextView> headWeek = new HashMap<>();
    private final Map<Long, TextView> headMonth = new HashMap<>();

    public CountView(Context c) {
        super(c);
        db = Db.get(c);
        setBackgroundColor(Ui.BG);

        ScrollView scroll = new ScrollView(c);
        scroll.setClipToPadding(false);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        root = Ui.col(c);
        int p = Ui.dp(c, 14);
        root.setPadding(p, Ui.dp(c, 8), p, Ui.dp(c, 26));
        scroll.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        chipFlow = new FlowLayout(c, 8, 8);

        section = Ui.col(c);

        buildHeader();
    }

    // ------------------------------------------------------------ 头部

    private void buildHeader() {
        final Context c = getContext();

        headCard = Ui.col(c);
        int hp = Ui.dp(c, 16);
        headCard.setPadding(hp, hp, hp, hp);
        headCard.setElevation(Ui.dp(c, 5));

        LinearLayout topRow = Ui.row(c);
        modeLabel = Ui.tvMedium(c, "", 13, 0xE6FFFFFF);
        topRow.addView(modeLabel, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        batchLabel = Ui.tv(c, "", 12, 0xCCFFFFFF);
        topRow.addView(batchLabel);
        headCard.addView(topRow);

        // 补录模式下的醒目回位入口 —— 免得补录完忘了翻回来，接着往过去那天上加数
        backToday = Ui.tvMedium(c, "⟲  回到今天", 12, 0xFFFFFFFF);
        backToday.setGravity(Gravity.CENTER);
        backToday.setBackground(Ui.ripple(Ui.round(10, 0x40FFFFFF, c)));
        backToday.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 8));
        backToday.setOnClickListener(v -> {
            day = Dates.today();
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            onDayChanged();
        });
        backToday.setVisibility(GONE);
        headCard.addView(backToday, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));

        // 日期导航
        LinearLayout navRow = Ui.row(c);
        navRow.setGravity(Gravity.CENTER);
        prevBtn = navBtn(c, "‹");
        nextBtn = navBtn(c, "›");
        dateLabel = Ui.tvBold(c, "", 16, 0xFFFFFFFF);
        dateLabel.setGravity(Gravity.CENTER);
        // 做成可点的感觉：淡淡的圆角底 + 按压反馈，点它直接挑日子
        dateLabel.setBackground(Ui.ripple(Ui.round(10, 0x26FFFFFF, c)));
        dateLabel.setPadding(0, Ui.dp(c, 5), 0, Ui.dp(c, 5));
        dateLabel.setOnClickListener(v -> pickDate());
        LinearLayout.LayoutParams dlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.leftMargin = Ui.dp(c, 10);
        dlp.rightMargin = Ui.dp(c, 10);
        navRow.addView(prevBtn);
        navRow.addView(dateLabel, dlp);
        navRow.addView(nextBtn);
        headCard.addView(navRow, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, c));

        LinearLayout bigRow = Ui.row(c);
        bigRow.setGravity(Gravity.CENTER);
        bigTotal = Ui.tvBold(c, "0", 42, 0xFFFFFFFF);
        bigRow.addView(bigTotal);
        TextView unit = Ui.tvMedium(c, " 件", 15, 0xCCFFFFFF);
        LinearLayout.LayoutParams up = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        up.bottomMargin = Ui.dp(c, 5);
        up.leftMargin = Ui.dp(c, 4);
        bigRow.addView(unit, up);
        headCard.addView(bigRow, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, c));

        View line = new View(c);
        line.setBackgroundColor(0x33FFFFFF);
        headCard.addView(line, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 1), 12, c));

        LinearLayout statRow = Ui.row(c);
        statRow.setGravity(Gravity.CENTER);
        weekTotal = Ui.tvMedium(c, "本周 0 件", 12, 0xE6FFFFFF);
        TextView mid = Ui.tv(c, "·", 12, 0x80FFFFFF);
        mid.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
        monthTotal = Ui.tvMedium(c, "本月 0 件", 12, 0xE6FFFFFF);
        statRow.addView(weekTotal);
        statRow.addView(mid);
        statRow.addView(monthTotal);
        headCard.addView(statRow, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));

        root.addView(headCard, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(chipFlow, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, c));
        root.addView(section, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4, c));

        prevBtn.setOnClickListener(v -> {
            day = Dates.prevDay(day);
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            onDayChanged();
        });
        nextBtn.setOnClickListener(v -> {
            if (Dates.isToday(day)) {
                Ui.toast(c, "已经是今天了，不能记到以后");
                return;
            }
            day = Dates.nextDay(day);
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            onDayChanged();
        });
    }

    private TextView navBtn(Context c, String s) {
        TextView v = Ui.tvBold(c, s, 20, 0xFFFFFFFF);
        v.setGravity(Gravity.CENTER);
        v.setBackground(Ui.ripple(Ui.round(12, 0x33FFFFFF, c)));
        v.setPadding(Ui.dp(c, 14), Ui.dp(c, 3), Ui.dp(c, 14), Ui.dp(c, 3));
        v.setLayoutParams(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return v;
    }

    /**
     * 按文本实测宽度给 TextView 显式定宽。
     * 这台设备上，套在「FlowLayout → 竖排 WRAP_CONTENT 容器」里的 TextView 会被量错
     * （量成最宽的断行段，长组名只剩开头几个字母，第一轮「1组」被裁成「1」就是它），
     * 所以分组芯片里的文字不再依赖 wrap_content：短文本一行铺开，长名字封顶换行，一个字不裁。
     *
     * @param maxDp 宽度上限，超过就换行；传 0 表示不封顶
     */
    private void fitText(TextView v, int minDp, int maxDp) {
        Context c = getContext();
        int w = Math.round(v.getPaint().measureText(v.getText().toString()));
        w = Math.max(Ui.dp(c, minDp), w);
        if (maxDp > 0) w = Math.min(w, Ui.dp(c, maxDp));
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp == null) {
            lp = new ViewGroup.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        } else {
            lp.width = w;
        }
        v.setLayoutParams(lp);
    }

    /** 点日期弹日期选择器：上限今天；选完直接切到那天，期归属照常按日期算。 */
    private void pickDate() {        Calendar init = Dates.parse(day);
        DatePickerDialog dlg = new DatePickerDialog(getContext(), (dp, y, m, d) -> {
            Calendar picked = Calendar.getInstance();
            picked.set(y, m, d);
            String pickedDay = Dates.fmt(picked);
            // 选择器已限制上限，这里再兜一道（比如系统时间在弹窗期间被改动）
            if (pickedDay.compareTo(Dates.today()) > 0) {
                Ui.toast(getContext(), "不能记到以后");
                return;
            }
            day = pickedDay;
            onDayChanged();
        }, init.get(Calendar.YEAR), init.get(Calendar.MONTH), init.get(Calendar.DAY_OF_MONTH));
        dlg.getDatePicker().setMaxDate(System.currentTimeMillis());
        dlg.show();
    }

    /** 切换日期后：换配色、重建列表、重算数字。 */
    private void onDayChanged() {
        paintHeader();
        buildChips();
        buildSection();
        refreshNumbers();
    }

    private void paintHeader() {
        Context c = getContext();
        boolean today = Dates.isToday(day);
        headCard.setBackground(today
                ? Ui.gradientLR(new int[]{0xFF4E8CFF, 0xFF7A5CFF}, 22, c)
                : Ui.gradientLR(new int[]{0xFFFF9A5A, 0xFFF76B8A}, 22, c));
        modeLabel.setText(today ? "今日计数" : "补录模式");
        nextBtn.setAlpha(today ? 0.35f : 1f);
        backToday.setVisibility(today ? GONE : VISIBLE);
    }

    // ------------------------------------------------------------ 数据

    /** 跨过午夜时把画面拉回今天，免得继续往昨天那屏上加数。 */
    public void resetToToday() {
        day = Dates.today();
    }

    /** 进程被杀重建时恢复上次停留的日期 —— 正在补录哪天，不能因为切去回个微信就丢。 */
    public void restoreDay(String d) {
        if (d != null && !d.isEmpty()) day = d;
    }

    /** 当前停留的日期，存进 savedInstanceState 用。 */
    public String currentDay() {
        return day;
    }

    /** 当前选中的分组，旋转 / 重建后接回去用。 */
    public long currentGroupId() {
        return gid;
    }

    /** 恢复上次停留的分组；分组已经不存在时按 -1 处理，reload 会自动落到第一个。 */
    public void restoreGroup(long id) {
        gid = id;
    }

    public void reload() {
        // 万一看的日期跑到未来（改过系统时间），拉回今天
        if (day.compareTo(Dates.today()) > 0) day = Dates.today();
        groups = db.loadAll();
        if (groups.isEmpty()) {
            gid = -1;
        } else {
            boolean stillThere = false;
            for (Db.Group g : groups) if (g.id == gid) stillThere = true;
            if (!stillThere) gid = groups.get(0).id;
        }
        paintHeader();
        buildChips();
        buildSection();
        refreshNumbers();
    }

    private void buildChips() {
        Context c = getContext();
        chipFlow.removeAllViews();
        chipToday.clear();
        if (groups == null || groups.isEmpty()) {
            chipFlow.setVisibility(GONE);
            return;
        }
        chipFlow.setVisibility(VISIBLE);
        for (Db.Group g : groups) {
            boolean on = g.id == gid;
            LinearLayout chip = Ui.col(c);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(c, 14), Ui.dp(c, 9), Ui.dp(c, 14), Ui.dp(c, 9));
            chip.setBackground(Ui.ripple(on
                    ? Ui.roundStroke(16, 0xFFFF8A5C, 0xFFFF8A5C, c)
                    : Ui.roundStroke(16, Ui.CARD, Ui.LINE, c)));

            TextView name = Ui.tvMedium(c, g.name, 14, on ? 0xFFFFFFFF : Ui.TEXT);
            name.setGravity(Gravity.CENTER);
            // 竖排 WRAP_CONTENT 容器里的 TextView 会被量错（长名只剩开头几个字母），显式定宽
            fitText(name, 36, 150);
            TextView cnt = Ui.tv(c, "0 件", 11, on ? 0xE6FFFFFF : Ui.TEXT2);
            cnt.setGravity(Gravity.CENTER);
            fitText(cnt, 36, 0);
            chip.addView(name);
            chip.addView(cnt);
            // addView 再传 LayoutParams 会把 fitText 定好的宽度覆盖掉，这里只补上间距
            ((LinearLayout.LayoutParams) cnt.getLayoutParams()).topMargin = Ui.dp(c, 3);

            chipToday.put(g.id, cnt);
            chip.setOnClickListener(v -> {
                gid = g.id;
                buildChips();
                buildSection();
                refreshNumbers();
            });

            chipFlow.addView(chip);
        }
    }

    private void buildSection() {
        Context c = getContext();
        section.removeAllViews();
        styleToday.clear();
        sizeCount.clear();
        headToday.clear();
        headWeek.clear();
        headMonth.clear();

        if (groups == null || groups.isEmpty()) {
            section.addView(emptyCard("还没有分组", "去「管理」里先建一个组吧"));
            return;
        }

        Db.Group g = null;
        for (Db.Group x : groups) if (x.id == gid) g = x;
        if (g == null) return;

        LinearLayout box = Ui.col(c);
        box.setBackground(Ui.round(18, Ui.CARD, c));
        box.setElevation(Ui.dp(c, 2));
        int p = Ui.dp(c, 14);
        box.setPadding(p, p, p, p);

        LinearLayout nameRow = Ui.row(c);
        nameRow.addView(Ui.tvBold(c, g.name, 17, Ui.TEXT), Ui.lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nameRow.addView(Ui.tv(c, g.styles.size() + " 款", 12, Ui.TEXT2));
        box.addView(nameRow);

        LinearLayout stats = Ui.row(c);
        stats.addView(statCell(c, g.id, "当日", headToday), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statCell(c, g.id, "本周", headWeek), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statCell(c, g.id, "本月", headMonth), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(stats, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, c));

        section.addView(box, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));

        if (g.styles.isEmpty()) {
            section.addView(emptyCard("这个组还没有款式", "去「管理」里添加货号和尺码"));
            return;
        }

        for (Db.Style s : g.styles) {
            section.addView(styleCard(c, s), Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));
        }
    }

    /** 三个统计格子只给当前选中的组建，groupId 显式传入，避免用字段造成错位。 */
    private LinearLayout statCell(Context c, long groupId, String label, Map<Long, TextView> sink) {
        LinearLayout cell = Ui.col(c);
        TextView num = Ui.tvBold(c, "0", 20, Ui.PRIMARY);
        cell.addView(num);
        cell.addView(Ui.tv(c, label, 11, Ui.TEXT2), Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 3, c));
        sink.put(groupId, num);
        return cell;
    }

    private View emptyCard(String title, String sub) {
        Context c = getContext();
        LinearLayout box = Ui.col(c);
        box.setGravity(Gravity.CENTER);
        box.setBackground(Ui.round(18, Ui.CARD, c));
        int p = Ui.dp(c, 26);
        box.setPadding(p, p, p, p);
        box.addView(Ui.tvMedium(c, title, 15, Ui.TEXT2));
        box.addView(Ui.tv(c, sub, 12, 0xFFB4B9CC), Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, c));
        box.setLayoutParams(Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, c));
        return box;
    }

    private View styleCard(final Context c, final Db.Style s) {
        LinearLayout card = Ui.col(c);
        card.setBackground(Ui.round(18, Ui.CARD, c));
        card.setElevation(Ui.dp(c, 2));
        int p = Ui.dp(c, 14);
        card.setPadding(p, p, p, Ui.dp(c, 8));

        LinearLayout titleRow = Ui.row(c);
        LinearLayout names = Ui.col(c);
        names.addView(Ui.tvBold(c, s.code, 16, Ui.TEXT));
        if (s.name != null && !s.name.isEmpty()) {
            names.addView(Ui.tv(c, s.name, 12, Ui.TEXT2), Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 2, c));
        }
        titleRow.addView(names, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView today = Ui.tvMedium(c, "0 件", 13, Ui.PRIMARY);
        titleRow.addView(today);
        styleToday.put(s.id, today);
        card.addView(titleRow);

        if (s.sizes.isEmpty()) {
            card.addView(Ui.tv(c, "该款式还没有尺码，去「管理」添加", 12, Ui.TEXT2),
                    Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 12, c));
            return card;
        }

        for (Db.Size z : s.sizes) {
            card.addView(sizeRow(c, z), Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 6, c));
        }
        return card;
    }

    private View sizeRow(final Context c, final Db.Size z) {
        LinearLayout row = Ui.row(c);

        TextView label = Ui.tvMedium(c, z.name, 14, Ui.TEXT);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setMinWidth(Ui.dp(c, 36));
        label.setBackground(Ui.round(10, Ui.SOFT, c));
        label.setPadding(Ui.dp(c, 12), Ui.dp(c, 7), Ui.dp(c, 12), Ui.dp(c, 7));
        row.addView(label);
        row.addView(new View(c), Ui.lp(0, 1, 1f));

        // 加减按钮做大做宽，手指好按；平板/手机各用一档尺寸
        int bw = Ui.tablet(c, 58, 48), bh = Ui.tablet(c, 52, 44);
        TextView minus = Ui.buttonSized(c, "−", Ui.CARD, 0xFF5A6178, Ui.LINE, bw, bh, 16, Ui.tablet(c, 26, 22));
        TextView value = Ui.tvBold(c, "0", Ui.tablet(c, 21, 18), Ui.TEXT);
        value.setGravity(Gravity.CENTER);
        value.setMinWidth(Ui.dp(c, Ui.tablet(c, 68, 56)));
        TextView plus = Ui.buttonSized(c, "＋", Ui.PRIMARY, 0xFFFFFFFF, 0, bw, bh, 16, Ui.tablet(c, 24, 20));

        // TalkBack 只念按钮上的「−」「＋」没人听得懂，补上尺码和动作
        minus.setContentDescription("尺码 " + z.name + "，减少一件");
        plus.setContentDescription("尺码 " + z.name + "，增加一件");

        // 单击走一步，按住连发；点数字仍是直接改件数
        Ui.holdRepeat(minus, 400, 130, () -> bump(z, -1, minus));
        Ui.holdRepeat(plus, 400, 130, () -> bump(z, 1, plus));
        // 点数字可直接改成任意件数；留空视为 0
        value.setOnClickListener(v -> {
            ((MainActivity) c).checkDayRollover();
            final String d = day;
            final long bid = db.batchIdOf(d);
            Ui.inputNumber(c, "修改 " + z.name + " · " + Dates.pretty(d) + " 的件数",
                    "输入件数", String.valueOf(db.countOf(bid, z.id, d)), s -> {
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
                        // 写回刚读出来的那一期：弹窗里显示的就是这一期的数，不能写去别期
                        if (!Ui.save(c, () -> db.setCount(bid, z.id, d, cnt))) return false;
                        refreshNumbers();
                        return true;
                    });
        });

        // 尺寸由 buttonSized 设定，这里只补左右间距；再传一次 LayoutParams 会把尺寸覆盖掉
        ((LinearLayout.LayoutParams) minus.getLayoutParams()).leftMargin = Ui.dp(c, 8);
        ((LinearLayout.LayoutParams) plus.getLayoutParams()).leftMargin = Ui.dp(c, 8);
        row.addView(minus);
        row.addView(value);
        row.addView(plus);

        sizeCount.put(z.id, value);
        return row;
    }

    /** 这一屏该写到哪一期：刷新时定好的那个；万一还没定过就现算一次兜底。 */
    private long pageBatch() {
        return pageBatchId >= 0 ? pageBatchId : db.batchIdOf(day);
    }

    /**
     * 加减一件。加了没成的事都必须在这里说清楚，不能让界面数字「悄悄没动」：
     * 到上限了提示上限，写库失败提示保存失败，两种情况都不刷新（数字本来就没变）。
     */
    private void bump(Db.Size z, int delta, View btn) {
        ((MainActivity) getContext()).checkDayRollover();
        try {
            if (!db.addCount(pageBatch(), z.id, day, delta)) {
                Ui.toast(getContext(), "「" + z.name + "」件数已达上限，不能再加了");
                return;
            }
        } catch (SQLiteException e) {
            Ui.toast(getContext(), "保存失败，请重试");
            return;
        }
        btn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        refreshNumbers();
    }

    // ------------------------------------------------------------ 刷新

    private void refreshNumbers() {
        if (groups == null) return;
        Db.Batch b = db.batchOf(day);
        if (b == null) return;
        long bid = b.id;
        pageBatchId = bid;    // 这一屏之后所有写入都落到它上面

        // 当日 / 本周 / 本月 / 本期累计四种口径，一次聚合查询拿全（都是 long，跨天累加会超过 int）
        Map<Long, long[]> stats = db.sizeStats(bid, day,
                Dates.weekStart(day), Dates.weekEnd(day),
                Dates.monthStart(day), Dates.monthEnd(day));

        // 本期累计取全体尺码之和，等于整期的 SUM(cnt)
        long grandBatch = 0;
        for (long[] v : stats.values()) grandBatch += v[3];

        dateLabel.setText(Dates.pretty(day) + (Dates.isToday(day) ? " · 今天" : ""));
        batchLabel.setText(b.name + " · 累计 " + grandBatch + " 件");

        long grandCur = 0, grandWeek = 0, grandMonth = 0;
        for (Db.Group g : groups) {
            long gt = 0, gw = 0, gm = 0;
            for (Db.Style s : g.styles) {
                long st = 0, sw = 0, sm = 0;
                for (Db.Size z : s.sizes) {
                    long[] v = stats.get(z.id);
                    long a = v == null ? 0 : v[0];
                    long c = v == null ? 0 : v[1];
                    long e = v == null ? 0 : v[2];
                    st += a;
                    sw += c;
                    sm += e;
                    TextView tv = sizeCount.get(z.id);
                    if (tv != null) tv.setText(String.valueOf(a));
                }
                gt += st;
                gw += sw;
                gm += sm;
                TextView tv = styleToday.get(s.id);
                if (tv != null) tv.setText(st + " 件");
            }
            grandCur += gt;
            grandWeek += gw;
            grandMonth += gm;
            TextView cp = chipToday.get(g.id);
            if (cp != null) {
                cp.setText(gt + " 件");
                fitText(cp, 36, 0);
            }
            setNum(headToday, g.id, gt);
            setNum(headWeek, g.id, gw);
            setNum(headMonth, g.id, gm);
        }

        bigTotal.setText(String.valueOf(grandCur));
        weekTotal.setText("本周 " + grandWeek + " 件");
        monthTotal.setText("本月 " + grandMonth + " 件");
    }

    private void setNum(Map<Long, TextView> m, long key, long value) {
        TextView tv = m.get(key);
        if (tv != null) tv.setText(String.valueOf(value));
    }
}
