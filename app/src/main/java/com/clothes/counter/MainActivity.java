package com.clothes.counter;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 主界面：底部三个页签 —— 计数 / 统计 / 管理。 */
public class MainActivity extends Activity {

    private static final int NAV_HEIGHT_DP = 60;

    private static final String[] TAB_NAME = {"计数", "统计", "历史", "管理"};
    private static final int[] TAB_ICON = {
            R.drawable.ic_tab_count, R.drawable.ic_tab_stats,
            R.drawable.ic_tab_history, R.drawable.ic_tab_manage
    };

    private final View[] pages = new View[TAB_NAME.length];
    private final ImageView[] icons = new ImageView[TAB_NAME.length];
    private final TextView[] labels = new TextView[TAB_NAME.length];

    private FrameLayout rootBox;
    private LinearLayout nav;

    private CountView countView;
    private StatsView statsView;
    private HistoryView historyView;
    private ManageView manageView;

    private int currentTab = 0;
    /** 上一次界面刷新时用的是哪一天，用来发现跨天。 */
    private String shownDay;

    /** 半分钟一跳的闹钟：屏幕亮着挂过午夜时不会触发 onResume，靠它兜底发现跨天。 */
    private final Handler uiTick = new Handler(Looper.getMainLooper());
    private final Runnable dayWatch = new Runnable() {
        @Override
        public void run() {
            checkDayRollover();
            uiTick.postDelayed(this, 30 * 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        rootBox = new FrameLayout(this);
        rootBox.setBackgroundColor(Ui.BG);

        FrameLayout content = new FrameLayout(this);
        rootBox.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        countView = new CountView(this);
        statsView = new StatsView(this);
        historyView = new HistoryView(this);
        manageView = new ManageView(this);
        pages[0] = countView;
        pages[1] = statsView;
        pages[2] = historyView;
        pages[3] = manageView;
        for (View p : pages) {
            content.addView(p, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        nav = buildNav();
        // 高度交给内容撑（下限 60dp，见 applySystemBarSpace）：
        // 系统字体放大到 1.5 倍时标签会变高，写死 60dp 会把「计数/统计/历史/管理」裁掉下半截。
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.gravity = Gravity.BOTTOM;
        rootBox.addView(nav, navLp);

        // 页面底部留白跟着页签栏的实测高度走，字体放大后页签栏长高，内容也不会被压在下面。
        nav.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            for (View p : pages) p.setPadding(0, 0, 0, b - t);
        });

        // Android 15 起系统强制全屏（edge-to-edge），状态栏和手势条会直接压在画面上：
        // 顶部日期会被状态栏盖住、底部页签会被手势条盖住。必须自己按系统栏高度让位。
        rootBox.setOnApplyWindowInsetsListener((v, insets) -> {
            applySystemBarSpace(insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetBottom());
            return insets;
        });

        setContentView(rootBox);
        // 必须放在 setContentView 之后：DecorView 还没建出来时调 getInsetsController() 会 NPE 闪退。
        darkStatusBarIcons();
        // 先按“没有系统栏”算一遍兜底，之后 insets 回调会修正成真实高度。
        applySystemBarSpace(0, 0);
        if (savedInstanceState != null) {
            // 进程被杀、以及旋转 / 分屏 / 字体放大触发重建时都走这里：
            // 上次停在哪个页签、补录到哪一天、在看哪个分组，都接上，
            // 不然补录到一半回来发现落回了今天，很容易把账记错日子。
            int tab = savedInstanceState.getInt("tab", 0);
            currentTab = tab >= 0 && tab < pages.length ? tab : 0;
            countView.restoreDay(savedInstanceState.getString("day"));
            countView.restoreGroup(savedInstanceState.getLong("gid", -1));
            // shownDay 也要接上：不接的话跨午夜重建后 checkDayRollover 首次只赋值不比较，
            // 补录日期会被静默恢复成昨天，没人提醒
            shownDay = savedInstanceState.getString("shownDay");
            statsView.restoreState(savedInstanceState);
            historyView.restoreState(savedInstanceState);
        }
        select(currentTab);
    }

    /**
     * 状态栏区域让给 rootBox 的浅色背景，页签栏自己把系统手势条压在白色底上，
     * 页面内容再留出页签的实测高度（见上面的布局监听），滚到底不会被挡住。
     */
    private void applySystemBarSpace(int top, int bottom) {
        rootBox.setPadding(0, top, 0, 0);
        nav.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 4) + bottom);
        // 观感下限：正常字号下仍是原来的 60dp；字体放大后允许它更高
        nav.setMinimumHeight(Ui.dp(this, NAV_HEIGHT_DP) + bottom);
    }

    /** 顶部是浅色底，状态栏图标必须用深色，否则白字看不见。 */
    private void darkStatusBarIcons() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    private LinearLayout buildNav() {
        LinearLayout nav = Ui.row(this);
        nav.setBackgroundColor(0xFFFFFFFF);
        nav.setElevation(Ui.dp(this, 12));
        nav.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 4));

        for (int i = 0; i < TAB_NAME.length; i++) {
            final int idx = i;
            LinearLayout item = Ui.col(this);
            item.setGravity(Gravity.CENTER);
            item.setBackground(Ui.ripple(Ui.round(14, 0x00FFFFFF, this)));
            item.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));

            ImageView icon = new ImageView(this);
            icon.setImageResource(TAB_ICON[i]);
            LinearLayout.LayoutParams ilp = Ui.lp(Ui.dp(this, 23), Ui.dp(this, 23));
            item.addView(icon, ilp);

            TextView label = Ui.tvMedium(this, TAB_NAME[i], 11, Ui.TEXT2);
            item.addView(label, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 3, this));

            icons[i] = icon;
            labels[i] = label;

            // 页签里只有图标 + 两个字的标签，读屏时补一个完整的说法
            item.setContentDescription(TAB_NAME[i] + "页签");
            item.setOnClickListener(v -> select(idx));
            nav.addView(item, Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        return nav;
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkDayRollover();
        uiTick.postDelayed(dayWatch, 30 * 1000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiTick.removeCallbacks(dayWatch);
    }

    /** 定时、恢复前台和每次计数前都同步检查，避免午夜后仍写入旧日期。 */
    public void checkDayRollover() {
        String day = Dates.today();
        if (shownDay == null) {
            shownDay = day;
        } else if (!shownDay.equals(day)) {
            // 跨过午夜了。先把计数页拉回今天，再整屏重刷，
            // 否则用户会对着昨天那一屏继续加数。
            shownDay = day;
            countView.resetToToday();
            select(currentTab);
            Ui.toast(this, "已是新的一天，计数从 0 重新开始");
        }
    }

    private void select(int index) {
        currentTab = index;
        for (int i = 0; i < pages.length; i++) {
            boolean on = i == index;
            pages[i].setVisibility(on ? View.VISIBLE : View.GONE);
            int color = on ? Ui.PRIMARY : 0xFFA9AFC4;
            icons[i].setColorFilter(color);
            labels[i].setTextColor(color);
        }
        // 切页时重新取一次数据，保证改完分组/款式回来能看到最新状态
        if (index == 0) countView.reload();
        else if (index == 1) statsView.reload();
        else if (index == 2) historyView.reload();
        else manageView.reload();
    }

    @Override
    public void onBackPressed() {
        if (pages[0].getVisibility() != View.VISIBLE) {
            select(0);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", currentTab);
        outState.putString("day", countView.currentDay());
        outState.putLong("gid", countView.currentGroupId());
        outState.putString("shownDay", shownDay);
        statsView.saveState(outState);
        historyView.saveState(outState);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == ManageView.REQ_EXPORT_CSV) {
            manageView.onExportPicked(resultCode, data);
        }
    }

    boolean submitInput(Bundle target, String first, String second) {
        String action = target.getString("action", "");
        if (!action.equals("count") && !action.equals("history")) {
            return manageView.submitInput(target, first, second);
        }
        int count;
        try {
            count = first.isEmpty() ? 0 : Integer.parseInt(first);
        } catch (NumberFormatException e) {
            Ui.toast(this, "请输入 0 到 " + Db.MAX_COUNT + " 之间的件数");
            return false;
        }
        // 输入过滤器之外（粘贴 / 无障碍服务写入）漏进来的负数会被当成清零，这里先挡掉。
        if (count < 0) {
            Ui.toast(this, "请输入 0 到 " + Db.MAX_COUNT + " 之间的件数");
            return false;
        }
        // 始终写回打开弹窗时的期号和日期，不能按重建后的页面重新归期。
        if (!Ui.save(this, () -> Db.get(this).setCount(target.getLong("batch"),
                target.getLong("id"), target.getString("day"), count))) return false;
        if (action.equals("count")) countView.reload();
        else historyView.reload();
        return true;
    }
}
