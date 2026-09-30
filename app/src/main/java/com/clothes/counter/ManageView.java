package com.clothes.counter;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** 管理页：维护组、款式（货号）、尺码。 */
public class ManageView extends FrameLayout {

    /** 新建款式时默认带上的三个尺码，之后可以自己删、自己一个一个加。 */
    private static final String[] DEFAULT_SIZES = {"-1", "-2", "-3"};

    private final Db db;
    private final LinearLayout root;
    private final ScrollView scroll;

    public ManageView(Context c) {
        super(c);
        db = Db.get(c);
        setBackgroundColor(Ui.BG);

        scroll = new ScrollView(c);
        scroll.setClipToPadding(false);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        root = Ui.col(c);
        int p = Ui.dp(c, 14);
        root.setPadding(p, Ui.dp(c, 12), p, Ui.dp(c, 26));
        scroll.addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void reload() {
        // 改完名/加完尺码会整页重建：不保滚动位置，改到列表深处会跳回顶部
        Ui.keepScroll(scroll, this::doReload);
    }

    private void doReload() {
        Context c = getContext();
        root.removeAllViews();

        root.addView(Ui.tvBold(c, "管理", 24, Ui.TEXT));
        root.addView(Ui.tv(c, "分组、货号、尺码都能自己改名和增删", 13, Ui.TEXT2),
                Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 6, c));

        TextView addGroup = Ui.btnPrimary(c, "＋  新建分组");
        addGroup.setOnClickListener(v -> Ui.input(c, "新建分组", "例如：1组 / A区 / 张三", "", false, s -> {
            if (s.isEmpty()) {
                Ui.toast(c, "分组名不能为空");
                return false;
            }
            if (db.groupNameTaken(s, -1)) {
                Ui.toast(c, "已经有叫「" + s + "」的分组了，换个名字");
                return false;
            }
            if (!Ui.save(c, () -> db.addGroup(s))) return false;
            reload();
            return true;
        }));
        root.addView(addGroup, Ui.lpTop(LayoutParams.MATCH_PARENT, Ui.dp(c, 52), 14, c));

        List<Db.Group> groups = db.loadAll();
        if (groups.isEmpty()) {
            root.addView(hintCard(c, "还没有分组", "点击上面的按钮新建一个分组"),
                    Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 12, c));
        }
        for (Db.Group g : groups) {
            root.addView(groupCard(c, g), Ui.lpTop(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, 10, c));
        }

        root.addView(periodCard(c), Ui.lpTop(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 16, c));

        TextView export = Ui.btnDash(c, "⇩  导出全部账目（CSV）", Ui.PRIMARY, 46);
        export.setOnClickListener(v -> startExportCsv());
        root.addView(export, Ui.lpTop(LayoutParams.MATCH_PARENT, Ui.dp(c, 46), 12, c));
    }

    // ------------------------------------------------------------ 卡片

    private View groupCard(final Context c, final Db.Group g) {
        LinearLayout card = Ui.col(c);
        card.setBackground(Ui.round(18, Ui.CARD, c));
        card.setElevation(Ui.dp(c, 2));
        int p = Ui.dp(c, 14);
        card.setPadding(p, p, p, Ui.dp(c, 12));

        LinearLayout head = Ui.row(c);
        head.addView(Ui.tvBold(c, g.name, 17, Ui.TEXT), Ui.lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tinyBtn(c, "重命名", false, v ->
                Ui.input(c, "重命名分组", "分组名称", g.name, false, s -> {
                    if (s.isEmpty()) {
                        Ui.toast(c, "分组名不能为空");
                        return false;
                    }
                    if (db.groupNameTaken(s, g.id)) {
                        Ui.toast(c, "已经有叫「" + s + "」的分组了，换个名字");
                        return false;
                    }
                    if (!Ui.save(c, () -> db.renameGroup(g.id, s))) return false;
                    reload();
                    return true;
                })));
        head.addView(tinyBtn(c, "删除", true, v -> {
            if (db.groupHasRecords(g.id)) {
                Ui.toast(c, "「" + g.name + "」已记过账，不能删除；要改就点「重命名」");
                return;
            }
            Ui.confirm(c, "删除分组", "会同时删掉「" + g.name + "」下的所有款式和尺码，确定吗？",
                    "删除", () -> {
                        if (!Ui.save(c, () -> db.deleteGroup(g.id))) return;
                        reload();
                    });
        }));
        card.addView(head);

        card.addView(Ui.divider(c, Ui.LINE, 1), Ui.lpTop(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT, 12, c));

        if (g.styles.isEmpty()) {
            card.addView(Ui.tv(c, "还没有款式，点下面的按钮添加（会自动带 -1、-2、-3）",
                            12, Ui.TEXT2),
                    Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 12, c));
        }

        for (Db.Style s : g.styles) {
            card.addView(styleBox(c, g.id, s), Ui.lpTop(LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT, 10, c));
        }

        TextView addStyle = Ui.btnDash(c, "＋  添加款式（货号）", Ui.PRIMARY, 46);
        addStyle.setOnClickListener(v -> Ui.input2(c, "添加款式（会自动带上 -1、-2、-3）",
                "货号（必填），例如 8123", "",
                "款式名称（选填），例如 圆领T恤", "", (code, name) -> {
                    if (db.styleCodeTaken(g.id, code, -1)) {
                        Ui.toast(c, "「" + g.name + "」里已经有货号 " + code + " 了");
                        return false;
                    }
                    if (!Ui.save(c, () -> db.addStyle(g.id, code, name, DEFAULT_SIZES))) return false;
                    reload();
                    return true;
                }));
        card.addView(addStyle, Ui.lpTop(LayoutParams.MATCH_PARENT, Ui.dp(c, 46), 12, c));

        return card;
    }

    private View styleBox(final Context c, final long gid, final Db.Style s) {
        LinearLayout box = Ui.col(c);
        box.setBackground(Ui.round(14, Ui.SOFT, c));
        int p = Ui.dp(c, 12);
        box.setPadding(p, p, p, p);

        LinearLayout head = Ui.row(c);
        LinearLayout names = Ui.col(c);
        names.addView(Ui.tvMedium(c, s.code, 15, Ui.TEXT));
        if (s.name != null && !s.name.isEmpty()) {
            names.addView(Ui.tv(c, s.name, 11, Ui.TEXT2), Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 2, c));
        }
        head.addView(names, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tinyBtn(c, "编辑", false, v ->
                Ui.input2(c, "编辑款式", "货号", s.code, "款式名称", s.name, (code, name) -> {
                    if (db.styleCodeTaken(gid, code, s.id)) {
                        Ui.toast(c, "同组里已经有货号 " + code + " 了");
                        return false;
                    }
                    if (!Ui.save(c, () -> db.updateStyle(s.id, code, name))) return false;
                    reload();
                    return true;
                })));
        head.addView(tinyBtn(c, "删除", true, v -> {
            if (db.styleHasRecords(s.id)) {
                Ui.toast(c, "货号「" + s.code + "」已记过账，不能删除；要改就点「编辑」");
                return;
            }
            Ui.confirm(c, "删除款式", "会同时删掉「" + s.code + "」的所有尺码，确定吗？",
                    "删除", () -> {
                        if (!Ui.save(c, () -> db.deleteStyle(s.id))) return;
                        reload();
                    });
        }));
        box.addView(head);

        FlowLayout flow = new FlowLayout(c, 8, 8);
        flow.setPadding(0, Ui.dp(c, 10), 0, 0);
        for (final Db.Size z : s.sizes) {
            // 尺码标签做成小按钮的样子：白底细边 + 轻微立体感
            TextView chip = Ui.button(c, z.name, Ui.CARD, Ui.TEXT, 0xFFD6DFF2, 10, 13, 38, 13.5f);
            chip.setMinWidth(Ui.dp(c, 44));
            chip.setOnClickListener(v -> Ui.pick(c, "尺码「" + z.name + "」", new String[]{"重命名", "删除"},
                    which -> {
                        if (which == 0) {
                            Ui.input(c, "重命名尺码", "尺码名称", z.name, false, s2 -> {
                                if (s2.isEmpty()) {
                                    Ui.toast(c, "尺码名不能为空");
                                    return false;
                                }
                                if (db.sizeNameTaken(s.id, s2, z.id)) {
                                    Ui.toast(c, "这款已经有「" + s2 + "」了");
                                    return false;
                                }
                                if (!Ui.save(c, () -> db.renameSize(z.id, s2))) return false;
                                reload();
                                return true;
                            });
                        } else {
                            if (db.sizeHasRecords(z.id)) {
                                Ui.toast(c, "尺码「" + z.name + "」已记过账，不能删除；要改就选「重命名」");
                                return;
                            }
                            Ui.confirm(c, "删除尺码", "确定删掉尺码「" + z.name + "」？",
                                    "删除", () -> {
                                        if (!Ui.save(c, () -> db.deleteSize(z.id))) return;
                                        reload();
                                    });
                        }
                    }));
            flow.addView(chip);
        }

        // 一次加一个，直接写名字就行
        TextView addSize = Ui.btnDash(c, "＋ 加尺码", Ui.PRIMARY, 38);
        addSize.setOnClickListener(v -> Ui.input(c, "加一个尺码",
                "直接写尺码名，例如 -4 / XL", "", false, name -> {
                    if (name.isEmpty()) {
                        Ui.toast(c, "尺码名不能为空");
                        return false;
                    }
                    if (db.sizeNameTaken(s.id, name, -1)) {
                        Ui.toast(c, "这款已经有「" + name + "」了");
                        return false;
                    }
                    if (!Ui.save(c, () -> db.addSize(s.id, name))) return false;
                    reload();
                    return true;
                }));
        flow.addView(addSize);

        box.addView(flow);
        return box;
    }

    /** 计数期：看当前这一期，并开启新一期。旧的一期不会被删，去「历史」里看。 */
    private View periodCard(final Context c) {
        LinearLayout card = Ui.col(c);
        card.setBackground(Ui.round(18, Ui.CARD, c));
        card.setElevation(Ui.dp(c, 2));
        int p = Ui.dp(c, 14);
        card.setPadding(p, p, p, p);
        card.addView(Ui.tvBold(c, "计数期", 15, Ui.TEXT));

        Db.Batch cur = db.currentBatch();
        List<Db.Batch> all = db.batches();
        if (cur != null) {
            card.addView(Ui.tv(c, "当前：" + cur.name + " · 从 " + Dates.pretty(cur.startDay) + " 开始",
                            12.5f, Ui.TEXT2),
                    Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 8, c));
            card.addView(Ui.tv(c, "已计 " + db.batchTotal(cur.id) + " 件 · 一共 " + all.size() + " 期",
                            12.5f, Ui.TEXT2),
                    Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 3, c));
        }
        card.addView(Ui.tv(c, "开启后当前这一期完整归档，随时能在「历史」里看每一笔，不会丢。",
                        11.5f, 0xFFB4B9CC),
                Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 8, c));

        TextView go = Ui.btnPrimary(c, "开启新计数");
        go.setOnClickListener(v -> {
            Db.Batch cu = db.currentBatch();
            long sum = cu == null ? 0 : db.batchTotal(cu.id);
            if (sum == 0) {
                Ui.toast(c, "当前这一期还没数过，先去「计数」页记一笔");
                return;
            }
            Ui.input(c, "开启新计数（默认 " + db.nextBatchName() + "）",
                    "期名，可改成客户名", db.nextBatchName(), false, name -> {
                        if (name.isEmpty()) {
                            Ui.toast(c, "期名不能为空");
                            return false;
                        }
                        if (db.batchNameTaken(name)) {
                            Ui.toast(c, "已经有一期叫「" + name + "」了，换个名字");
                            return false;
                        }
                        // 写失败就只提示失败，绝不报「已开启」—— 之前 insert 返回 -1 也会照样报成功
                        if (!Ui.save(c, () -> db.newBatch(name))) return false;
                        Ui.toast(c, "已开启「" + name + "」，计数从 0 开始");
                        reload();
                        return true;
                    });
        });
        card.addView(go, Ui.lpTop(LayoutParams.MATCH_PARENT, Ui.dp(c, 52), 12, c));
        return card;
    }

    // ------------------------------------------------------------ 导出

    /** SAF 建档请求码，MainActivity 的 onActivityResult 按它转发。 */
    static final int REQ_EXPORT_CSV = 4101;

    private Activity activity() {
        return getContext() instanceof Activity ? (Activity) getContext() : null;
    }

    private void startExportCsv() {
        Activity a = activity();
        if (a == null) return;
        if (!db.hasAnyRecord()) {
            Ui.toast(getContext(), "还没有记过数，没有可导出的内容");
            return;
        }
        try {
            // 走系统「另存为」：不用申请存储权限，用户自己挑位置
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/csv");
            i.putExtra(Intent.EXTRA_TITLE, "衣物账目_" + Dates.today() + ".csv");
            a.startActivityForResult(i, REQ_EXPORT_CSV);
        } catch (Exception e) {
            Ui.toast(getContext(), "这台设备打不开保存文件的窗口");
        }
    }

    /** MainActivity 的 onActivityResult 转发到这里。 */
    void onExportPicked(int resultCode, Intent data) {
        Activity a = activity();
        if (a == null || resultCode != Activity.RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        // 写文件放后台线程：记录多时不能卡住界面
        new Thread(() -> {
            String fail = null;
            int n = 0;
            try (OutputStream os = a.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IOException("所选位置不可写");
                n = exportCsvTo(os);
            } catch (Exception e) {
                fail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }
            final String msg = fail == null ? "已导出 " + n + " 笔记录" : "导出失败：" + fail;
            // 用 application context：导出期间用户可能已经退出页面，别吊着已销毁的 Activity
            Context app = a.getApplicationContext();
            a.runOnUiThread(() -> Ui.toast(app, msg));
        }).start();
    }

    /** 全部明细写成 CSV（带 UTF-8 BOM，Excel 直接打开不乱码）。返回笔数。 */
    private int exportCsvTo(OutputStream out) throws IOException {
        List<Db.DetailRow> rows = db.allDetails();
        StringBuilder sb = new StringBuilder();
        sb.append("期,日期,分组,货号,款式,尺码,件数\r\n");
        for (Db.DetailRow r : rows) {
            sb.append(csv(r.batchName)).append(',')
                    .append(csv(r.day)).append(',')
                    .append(csv(r.group)).append(',')
                    .append(csv(r.code)).append(',')
                    .append(csv(r.styleName)).append(',')
                    .append(csv(r.size)).append(',')
                    .append(r.cnt).append("\r\n");
        }
        Writer w = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        w.write('\uFEFF');
        w.write(sb.toString());
        w.flush();
        return rows.size();
    }

    /**
     * CSV 字段转义。分两步：
     * 1. 会被 Excel / Sheets 当成公式执行的内容（用户给分组起名「=1+1」就能触发），
     *    先补一个单引号，让它落成纯文本。范围要收窄：
     *    「-1」「-2」这种纯数字是本应用的默认尺码名，Excel 只会把它读成数值 -1，
     *    没有注入风险，加前缀反而让导出文件里所有尺码都变成「'-1」—— 撇号会原样显示；
     * 2. 再做常规转义：含逗号 / 引号 / 换行时整体加引号，内部引号翻倍。
     * <p>
     * 包内可见是为了能被 CsvEscapeTest 直接调 —— 这是导出唯一会被 Excel 执行的地方，值得钉死。
     */
    static String csv(String s) {
        if (s == null) return "";
        if (!s.isEmpty()) {
            char head = s.charAt(0);
            if (head == '=' || head == '@'
                    || ((head == '+' || head == '-') && !isPlainNumber(s))) {
                s = "'" + s;
            }
        }
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0
                && s.indexOf('\n') < 0 && s.indexOf('\r') < 0) {
            return s;
        }
        return '"' + s.replace("\"", "\"\"") + '"';
    }

    /** 「-1」「+2.5」这类 Excel 只会读成数值的写法；「-1+1」这种公式形态不算。 */
    private static boolean isPlainNumber(String s) {
        boolean dot = false, digit = false;
        for (int i = 1; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '.') {
                if (dot) return false;
                dot = true;
            } else if (ch >= '0' && ch <= '9') {
                digit = true;
            } else {
                return false;
            }
        }
        return digit;
    }

    private View hintCard(Context c, String title, String sub) {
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

    private TextView tinyBtn(Context c, String text, boolean danger, View.OnClickListener l) {
        TextView v = danger ? Ui.btnDanger(c, text) : Ui.btnGhost(c, text);
        v.setOnClickListener(l);
        LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(c, 6);
        v.setLayoutParams(lp);
        return v;
    }

}
