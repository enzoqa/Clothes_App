package com.clothes.counter;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteException;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 全局样式、控件工厂、弹窗工具。 */
public final class Ui {

    public static final int BG = 0xFFF4F6FB;
    public static final int CARD = 0xFFFFFFFF;
    public static final int PRIMARY = 0xFF3D7BFF;
    public static final int PRIMARY_DEEP = 0xFF2559D6;
    public static final int ACCENT = 0xFFFF7A59;
    public static final int TEXT = 0xFF14172B;
    public static final int TEXT2 = 0xFF8A90A8;
    public static final int LINE = 0xFFEBEFF8;
    public static final int SOFT = 0xFFF1F4FB;
    public static final int DANGER = 0xFFE5484D;

    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(float radiusDp, int color, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(float radiusDp, int color, int strokeColor, Context c) {
        GradientDrawable d = round(radiusDp, color, c);
        d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    public static GradientDrawable roundDash(float radiusDp, int color, int strokeColor, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(dp(c, 1.2f), strokeColor, dp(c, 4), dp(c, 4));
        return d;
    }

    public static GradientDrawable gradientLR(int[] colors, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x1F000000), content, null);
    }

    public static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    public static Typeface bold() {
        return Typeface.create("sans-serif", Typeface.BOLD);
    }

    public static TextView tv(Context c, CharSequence text, float sp, int color) {
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        return v;
    }

    public static TextView tvMedium(Context c, CharSequence text, float sp, int color) {
        TextView v = tv(c, text, sp, color);
        v.setTypeface(medium());
        return v;
    }

    public static TextView tvBold(Context c, CharSequence text, float sp, int color) {
        TextView v = tv(c, text, sp, color);
        v.setTypeface(bold());
        return v;
    }

    // ---------------------------------------------------------------- 按钮

    /**
     * 通用按钮：圆角底 + 可选描边 + 阴影 + 按下反馈。
     * 之前不少“按钮”只是一块纯色底贴着文字，看着像字放上去 —— 统一走这里。
     *
     * @param strokeColor 传 0 表示不要描边
     */
    public static TextView button(Context c, CharSequence text, int bg, int fg, int strokeColor,
                                  float radiusDp, float padHDp, int heightDp, float sp) {
        TextView v = tvMedium(c, text, sp, fg);
        v.setGravity(Gravity.CENTER);
        GradientDrawable d = round(radiusDp, bg, c);
        if (strokeColor != 0) d.setStroke(dp(c, 1.2f), strokeColor);
        v.setBackground(ripple(d));
        v.setPadding(dp(c, padHDp), 0, dp(c, padHDp), 0);
        v.setMinHeight(dp(c, heightDp));
        v.setElevation(dp(c, 1.5f));
        return v;
    }

    /** 平板返回 tabletDp，手机返回 phoneDp（按最小屏宽 600dp 分界）。 */
    public static int tablet(Context c, int tabletDp, int phoneDp) {
        return c.getResources().getConfiguration().smallestScreenWidthDp >= 600
                ? tabletDp : phoneDp;
    }

    /** 固定尺寸按钮（计数的 +/−、分段控件等）。 */
    public static TextView buttonSized(Context c, CharSequence text, int bg, int fg, int strokeColor,
                                       int wDp, int hDp, float radiusDp, float sp) {
        TextView v = tvBold(c, text, sp, fg);
        v.setGravity(Gravity.CENTER);
        GradientDrawable d = round(radiusDp, bg, c);
        if (strokeColor != 0) d.setStroke(dp(c, 1.2f), strokeColor);
        v.setBackground(ripple(d));
        v.setElevation(dp(c, 2f));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, wDp), dp(c, hDp)));
        return v;
    }

    /**
     * 可长按连发的按钮：单击一下走一步，按住 holdMillis 后开始连发（间隔 intervalMillis）。
     * 衣物计数的核心动作就是连续 +1，按住连发比反复点按省力得多。
     * <p>
     * 触摸事件在这里全权接管（DOWN 返回 true），但计数动作一律交回 OnClickListener：
     * 短按走 performClick()，连发才直接 step.run()。这样手势、无障碍服务两条路
     * 都只有一处结算点，不会一次点击记两件。
     */
    public static void holdRepeat(final View v, long holdMillis, long intervalMillis, Runnable step) {
        Handler h = new Handler(Looper.getMainLooper());
        Runnable repeater = new Runnable() {
            @Override
            public void run() {
                // 手指滑出按钮（pressed 被框架置回 false）就自停；框架不会因为滑回来
                // 而恢复按压态，所以滑出即视为取消本次按压（与系统按钮的取消语义一致）
                if (!v.isPressed()) return;
                step.run();
                h.postDelayed(this, intervalMillis);
            }
        };
        final boolean[] repeating = {false};
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.setPressed(true);
                    repeating[0] = false;
                    h.postDelayed(() -> {
                        // 手指还压着才起发；若已抬起（isPressed=false）说明是短按，交给 UP 结算
                        if (view.isPressed()) {
                            repeating[0] = true;
                            step.run();
                            h.postDelayed(repeater, intervalMillis);
                        }
                    }, holdMillis);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    // 按压态必须在清掉之前记下来：滑出按钮后框架已把 pressed 置回 false
                    boolean wasPressed = view.isPressed();
                    view.setPressed(false);
                    h.removeCallbacksAndMessages(null);
                    // 在按钮上抬起、且从没进入连发 → 这是一次单击，交给 OnClickListener 结算
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP && !repeating[0] && wasPressed) {
                        view.performClick();
                    }
                    repeating[0] = false;
                    return true;
            }
            return false;
        });
        v.setOnClickListener(view -> step.run());
    }

    /** 次级小按钮：浅底（重命名 / 编辑）。 */
    public static TextView btnGhost(Context c, String text) {
        return button(c, text, SOFT, 0xFF5A6178, 0, 11, 14, 38, 12.5f);
    }

    /** 危险小按钮：浅红底红字（删除）。 */
    public static TextView btnDanger(Context c, String text) {
        return button(c, text, 0xFFFFF0F0, DANGER, 0, 11, 14, 38, 12.5f);
    }

    /** 主按钮：实心主题色，大号（新建分组 / 开启新计数）。 */
    public static TextView btnPrimary(Context c, String text) {
        return button(c, text, PRIMARY, 0xFFFFFFFF, 0, 15, 22, 50, 15.5f);
    }

    /** 虚线按钮：白底虚线描边（添加款式 / 添加尺码）。 */
    public static TextView btnDash(Context c, String text, int fg, int heightDp) {
        TextView v = tvMedium(c, text, 13.5f, fg);
        v.setGravity(Gravity.CENTER);
        v.setBackground(ripple(roundDash(12, 0xFFFFFFFF, 0xFFBFD0F2, c)));
        v.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        v.setMinHeight(dp(c, heightDp));
        v.setElevation(dp(c, 1f));
        return v;
    }

    /** 上下分隔线。 */
    public static View divider(Context c, int color, float heightDp) {
        View v = new View(c);
        v.setBackgroundColor(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, heightDp))));
        return v;
    }

    /**
     * 重建列表内容时保持滚动位置：先记下位置，重建完再贴回去（多出的部分自动夹到内容底）。
     * 直接 removeAllViews 会让 ScrollView 短暂失去高度、被夹回 0，
     * 「展开一张长卡片就跳回顶部」的体验就是这么来的。
     */
    public static void keepScroll(final ScrollView sv, Runnable rebuild) {
        final int y = sv.getScrollY();
        rebuild.run();
        sv.post(() -> {
            View content = sv.getChildAt(0);
            if (content == null) return;
            int max = Math.max(0, content.getHeight() - sv.getHeight());
            sv.scrollTo(sv.getScrollX(), Math.min(y, max));
        });
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static LinearLayout.LayoutParams lpTop(int w, int h, float topDp, Context c) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(c, topDp);
        return p;
    }

    // ---------------------------------------------------------------- 弹窗

    public interface TextCb {
        /** 返回 false 表示校验没过（重名等）：弹窗不关、输入原样保留，用户可直接改。 */
        boolean onText(String s);
    }

    /** 单输入框弹窗。 */
    public static void input(Context c, String title, String hint, String initial,
                             boolean multiline, TextCb cb) {
        inputCore(c, title, hint, initial, multiline, false, cb);
    }

    /** 数字键盘版单输入框：给「件数」这类纯数字输入用，从源头挡住非数字字符。 */
    public static void inputNumber(Context c, String title, String hint, String initial, TextCb cb) {
        inputCore(c, title, hint, initial, false, true, cb);
    }

    private static void inputCore(Context c, String title, String hint, String initial,
                                  boolean multiline, boolean numeric, TextCb cb) {
        EditText et = new EditText(c);
        et.setText(initial == null ? "" : initial);
        et.setHint(hint);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        et.setSelectAllOnFocus(true);
        if (numeric) {
            // 数字键盘 + 只放行 0-9 的过滤（无符号、无小数点），解析兜底仍在调用方
            et.setInputType(InputType.TYPE_CLASS_NUMBER);
            et.setKeyListener(DigitsKeyListener.getInstance(false, false));
            et.setSingleLine(true);
        } else {
            int type = InputType.TYPE_CLASS_TEXT;
            if (multiline) {
                type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
                et.setSingleLine(false);
                et.setMinLines(2);
                et.setGravity(Gravity.TOP | Gravity.START);
            } else {
                et.setSingleLine(true);
            }
            et.setInputType(type);
        }

        FrameLayout box = new FrameLayout(c);
        int p = dp(c, 20);
        box.setPadding(p, dp(c, 2), p, 0);
        box.addView(et, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null)
                .create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String s = et.getText().toString().trim();
            // 本来就是空着让用户填的输入框，不允许交空白；
            // 有初值的（比如“修改件数”）清空后提交按 0 处理，交给调用方。
            if (s.isEmpty() && (initial == null || initial.isEmpty())) {
                toast(c, "内容不能为空");
                return;
            }
            // 校验不过（重名等）弹窗不关，输入保留，用户可以直接改
            if (cb.onText(s)) {
                hideKeyboard(c, et);
                d.dismiss();
            }
        });
        et.requestFocus();
        showKeyboard(c, et);
    }

    /** 双输入框弹窗（款式：货号 + 名称）。 */
    public static void input2(Context c, String title, String hint1, String val1,
                              String hint2, String val2, TextCb2 cb) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 20);
        box.setPadding(p, dp(c, 2), p, 0);

        EditText e1 = new EditText(c);
        e1.setHint(hint1);
        e1.setText(val1 == null ? "" : val1);
        e1.setSingleLine(true);
        e1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        box.addView(e1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText e2 = new EditText(c);
        e2.setHint(hint2);
        e2.setText(val2 == null ? "" : val2);
        e2.setSingleLine(true);
        e2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        box.addView(e2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final AlertDialog d = new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null)
                .create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = e1.getText().toString().trim();
            String b = e2.getText().toString().trim();
            if (a.isEmpty()) {
                toast(c, "货号不能为空");
                return;
            }
            // 校验不过（同组重名货号等）弹窗不关，两个框的输入都保留
            if (cb.onText(a, b)) {
                hideKeyboard(c, e1);
                d.dismiss();
            }
        });
        e1.requestFocus();
        showKeyboard(c, e1);
    }

    public interface TextCb2 {
        /** 返回 false 表示校验没过：弹窗不关、输入保留。 */
        boolean onText(String a, String b);
    }

    public interface ConfirmCb {
        void onOk();
    }

    public static void confirm(Context c, String title, String message, String okText, ConfirmCb cb) {
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(okText, (d, w) -> cb.onOk())
                .setNegativeButton("取消", null)
                .show();
    }

    /** 一组选项弹窗，返回被选中的下标（-1 表示取消）。 */
    public interface PickCb {
        void onPick(int index);
    }

    public static void pick(Context c, String title, String[] items, PickCb cb) {
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setItems(items, (d, which) -> cb.onPick(which))
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 跑一段会写库的操作。库报错时统一提示「保存失败」，既不往上抛、也不能让调用方接着报成功。
     * 写库用的都是 insertOrThrow / replaceOrThrow，失败一定会抛，所以这里兜得住。
     *
     * @return true 表示真的写进去了；false 表示失败，调用方不要显示成功提示
     */
    public static boolean save(Context c, Runnable op) {
        try {
            op.run();
            return true;
        } catch (SQLiteException e) {
            toast(c, "保存失败，请重试");
            return false;
        } catch (IllegalArgumentException e) {
            // 数据层的业务校验没过（例如分组重名）。Db 自己也挡了一道，消息可以直接给用户看。
            toast(c, e.getMessage() != null ? e.getMessage() : "内容不合法");
            return false;
        }
    }

    public static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
    }

    public static void hideKeyboard(Context c, View v) {
        InputMethodManager im = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    public static void showKeyboard(Context c, View v) {
        InputMethodManager im = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
    }
}
