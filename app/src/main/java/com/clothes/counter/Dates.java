package com.clothes.counter;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** 日期工具：统一使用 yyyy-MM-dd 文本存储，周一为一周的开始。 */
public final class Dates {

    private static final String[] WEEK_CN = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private Dates() {
    }

    private static SimpleDateFormat sdf() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
    }

    public static String today() {
        return fmt(Calendar.getInstance());
    }

    public static boolean isToday(String day) {
        return today().equals(day);
    }

    /** 前一天。 */
    public static String prevDay(String day) {
        Calendar c = parse(day);
        c.add(Calendar.DAY_OF_MONTH, -1);
        return fmt(c);
    }

    /** 后一天。 */
    public static String nextDay(String day) {
        Calendar c = parse(day);
        c.add(Calendar.DAY_OF_MONTH, 1);
        return fmt(c);
    }

    /** 两个日期相差几天（b - a）。 */
    public static long daysBetween(String a, String b) {
        long x = parse(a).getTimeInMillis();
        long y = parse(b).getTimeInMillis();
        return Math.round((y - x) / 86400000.0);
    }

    public static String fmt(Calendar c) {
        return sdf().format(c.getTime());
    }

    public static Calendar parse(String day) {
        Calendar c = Calendar.getInstance();
        try {
            c.setTime(sdf().parse(day));
        } catch (Exception ignored) {
        }
        return c;
    }

    public static String weekStart(String day) {
        Calendar c = parse(day);
        int d = c.get(Calendar.DAY_OF_WEEK);
        int back = (d == Calendar.SUNDAY) ? 6 : d - Calendar.MONDAY;
        c.add(Calendar.DAY_OF_MONTH, -back);
        return fmt(c);
    }

    public static String weekEnd(String day) {
        Calendar c = parse(weekStart(day));
        c.add(Calendar.DAY_OF_MONTH, 6);
        return fmt(c);
    }

    public static String monthStart(String day) {
        Calendar c = parse(day);
        c.set(Calendar.DAY_OF_MONTH, 1);
        return fmt(c);
    }

    public static String monthEnd(String day) {
        Calendar c = parse(day);
        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH));
        return fmt(c);
    }

    /** 例：9月11日 周五；非今年的日期带年份。 */
    public static String pretty(String day) {
        Calendar c = parse(day);
        return ymd(c, c.get(Calendar.YEAR) != Calendar.getInstance().get(Calendar.YEAR)) + " " + weekCn(c);
    }

    /** 例：9月7日 - 9月13日；跨年或非今年的区间带上两侧年份。 */
    public static String prettyRange(String a, String b) {
        Calendar ca = parse(a);
        Calendar cb = parse(b);
        boolean withYear = ca.get(Calendar.YEAR) != cb.get(Calendar.YEAR)
                || ca.get(Calendar.YEAR) != Calendar.getInstance().get(Calendar.YEAR);
        return ymd(ca, withYear) + " - " + ymd(cb, withYear);
    }

    private static String ymd(Calendar c, boolean withYear) {
        return (withYear ? c.get(Calendar.YEAR) + "年" : "")
                + (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日";
    }

    /** 例：2026年9月 */
    public static String prettyMonth(String day) {
        Calendar c = parse(day);
        return c.get(Calendar.YEAR) + "年" + (c.get(Calendar.MONTH) + 1) + "月";
    }

    private static String weekCn(Calendar c) {
        int w = c.get(Calendar.DAY_OF_WEEK);
        return WEEK_CN[(w == Calendar.SUNDAY) ? 6 : w - Calendar.MONDAY];
    }
}
