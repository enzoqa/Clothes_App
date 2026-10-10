package com.clothes.counter;

import static org.junit.Assert.assertEquals;

import java.util.Calendar;

import org.junit.Test;

/**
 * 日期计算的纯 JVM 测试（不碰 Android 运行时，跑得最快）。
 * <p>
 * 这些边界一旦算错，方向会很隐蔽：本周/本月的统计会整段偏一天、跨年那几天补录会落到错的期，
 * 而且只在特定日子才发作。所以把闰年、跨年、周一/周日、月末这四类钉死。
 */
public class DatesTest {

    // ------------------------------------------------------------ 前后一天

    @Test
    public void prevDay_月末回退上个月最后一天() {
        assertEquals("2026-02-28", Dates.prevDay("2026-03-01"));
        assertEquals("2026-04-30", Dates.prevDay("2026-05-01"));
    }

    @Test
    public void nextDay_月末进到下个月1号() {
        assertEquals("2026-02-01", Dates.nextDay("2026-01-31"));
        assertEquals("2026-03-01", Dates.nextDay("2026-02-28"));
    }

    @Test
    public void prevDay_平年3月1日的昨天是2月28日() {
        assertEquals("2023-02-28", Dates.prevDay("2023-03-01"));
    }

    @Test
    public void nextDay_闰年2月28日的明天是2月29日() {
        assertEquals("2024-02-29", Dates.nextDay("2024-02-28"));
    }

    @Test
    public void nextDay_闰年2月29日的明天是3月1日() {
        assertEquals("2024-03-01", Dates.nextDay("2024-02-29"));
    }

    // ------------------------------------------------------------ 跨年

    @Test
    public void prevDay_跨年回到12月31日() {
        assertEquals("2025-12-31", Dates.prevDay("2026-01-01"));
    }

    @Test
    public void nextDay_跨年进到次年1月1日() {
        assertEquals("2026-01-01", Dates.nextDay("2025-12-31"));
    }

    @Test
    public void daysBetween_跨年只差一天() {
        assertEquals(1, Dates.daysBetween("2025-12-31", "2026-01-01"));
    }

    @Test
    public void weekStart_跨年那一周从上年12月29日周一起算() {
        // 2026-01-01 是周四，所在这一周跨了年
        assertEquals("2025-12-29", Dates.weekStart("2026-01-01"));
        assertEquals("2026-01-04", Dates.weekEnd("2026-01-01"));
        assertEquals(6, Dates.daysBetween(Dates.weekStart("2026-01-01"), Dates.weekEnd("2026-01-01")));
    }

    // ------------------------------------------------------------ 一周的起止

    @Test
    public void weekStart_周一到周日都归到同一个周一() {
        // 2025-12-29 周一 … 2026-01-04 周日
        assertEquals("2025-12-29", Dates.weekStart("2025-12-29"));
        assertEquals("2025-12-29", Dates.weekStart("2025-12-31"));
        assertEquals("2025-12-29", Dates.weekStart("2026-01-01"));
        assertEquals("2025-12-29", Dates.weekStart("2026-01-04"));
        assertEquals("2026-01-04", Dates.weekEnd("2026-01-04"));
    }

    @Test
    public void weekStart_周日属于本周而不是下一周() {
        // 周日是最容易写成「下一周第一天」的那天
        assertEquals("2025-12-29", Dates.weekStart("2026-01-04"));
        assertEquals("2026-01-11", Dates.weekEnd("2026-01-05"));
    }

    // ------------------------------------------------------------ 月的起止

    @Test
    public void monthStart_任何一天都归到1号() {
        assertEquals("2026-09-01", Dates.monthStart("2026-09-14"));
        assertEquals("2026-01-01", Dates.monthStart("2026-01-31"));
    }

    @Test
    public void monthEnd_闰年2月是29日() {
        assertEquals("2024-02-29", Dates.monthEnd("2024-02-10"));
    }

    @Test
    public void monthEnd_平年2月是28日() {
        assertEquals("2023-02-28", Dates.monthEnd("2023-02-10"));
        assertEquals("2026-02-28", Dates.monthEnd("2026-02-15"));
    }

    @Test
    public void monthEnd_小月是30日大月是31日() {
        assertEquals("2026-04-30", Dates.monthEnd("2026-04-01"));
        assertEquals("2026-12-31", Dates.monthEnd("2026-12-01"));
    }

    // ------------------------------------------------------------ 展示文本

    @Test
    public void pretty_带月份日期和星期() {
        assertEquals("2000年1月1日 周六", Dates.pretty("2000-01-01"));
        assertEquals("2001年9月14日 周五", Dates.pretty("2001-09-14"));
        int year = Calendar.getInstance().get(Calendar.YEAR);
        Calendar day = Calendar.getInstance();
        day.set(year, Calendar.SEPTEMBER, 14);
        assertEquals(false, Dates.pretty(Dates.fmt(day)).contains("年"));
    }

    @Test
    public void prettyRange_同年两端都带月日() {
        assertEquals("2000年9月7日 - 2000年9月13日", Dates.prettyRange("2000-09-07", "2000-09-13"));
        int year = Calendar.getInstance().get(Calendar.YEAR);
        assertEquals("9月7日 - 9月13日", Dates.prettyRange(year + "-09-07", year + "-09-13"));
    }

    @Test
    public void prettyRange_跨年时两侧都带年份() {
        // 不带年份的「12月29日 - 1月4日」根本看不出是哪年，跨年的期必须带上
        assertEquals("2025年12月29日 - 2026年1月4日",
                Dates.prettyRange("2025-12-29", "2026-01-04"));
    }

    @Test
    public void isToday_只认当天() {
        assertEquals(true, Dates.isToday(Dates.today()));
        assertEquals(false, Dates.isToday("2000-01-01"));
    }
}
