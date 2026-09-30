package com.clothes.counter;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PageStateTest {
    @Test
    public void 查看口径和展开状态可以保存恢复_旧状态也能打开() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        instrumentation.runOnMainSync(() -> {
            Bundle saved = new Bundle();
            saved.putInt("statsMode", 3);
            saved.putLongArray("statsExpanded", new long[]{7});
            saved.putLongArray("historyExpanded", new long[]{9});
            StatsView stats = new StatsView(context);
            HistoryView history = new HistoryView(context);
            stats.restoreState(saved);
            history.restoreState(saved);
            Bundle restored = new Bundle();
            stats.saveState(restored);
            history.saveState(restored);
            assertEquals(3, restored.getInt("statsMode"));
            assertArrayEquals(new long[]{7}, restored.getLongArray("statsExpanded"));
            assertArrayEquals(new long[]{9}, restored.getLongArray("historyExpanded"));

            stats.restoreState(new Bundle());
            history.restoreState(new Bundle());
            restored = new Bundle();
            stats.saveState(restored);
            history.saveState(restored);
            assertEquals(0, restored.getInt("statsMode"));
            assertArrayEquals(new long[0], restored.getLongArray("statsExpanded"));
            assertArrayEquals(new long[0], restored.getLongArray("historyExpanded"));

            saved.putInt("statsMode", 99);
            stats.restoreState(saved);
            stats.saveState(restored);
            assertEquals(0, restored.getInt("statsMode"));
        });
    }

    @Test
    public void 午夜后首次点击立即记到今天_主动补录仍写原日期() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        String databaseName = "midnight_page_test.db";
        context.deleteDatabase(databaseName);
        Db isolated = new Db(context, databaseName);
        Field singleton = Db.class.getDeclaredField("S");
        singleton.setAccessible(true);
        Object previous = singleton.get(null);
        singleton.set(null, isolated);
        Activity activity = null;
        try {
            long sizeId = isolated.loadAll().get(0).styles.get(0).sizes.get(0).id;
            Intent intent = new Intent(context, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = instrumentation.startActivitySync(intent);
            Activity target = activity;
            Field shownDay = MainActivity.class.getDeclaredField("shownDay");
            shownDay.setAccessible(true);
            String today = Dates.today();
            String yesterday = Dates.prevDay(today);
            instrumentation.runOnMainSync(() -> {
                CountView count = findCount(target.getWindow().getDecorView());
                assertNotNull(count);
                // 模拟跨午夜前的页面状态，不改系统时间，也不碰真实账目。
                count.restoreDay(yesterday);
                count.reload();
                try {
                    shownDay.set(target, yesterday);
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
                View plus = find(target.getWindow().getDecorView(), "尺码 -1，增加一件", true);
                assertNotNull(plus);
                plus.performClick();
                assertEquals(today, count.currentDay());
                assertEquals(1, isolated.countOf(isolated.batchIdOf(today), sizeId, today));
                assertEquals(0, isolated.countOf(isolated.batchIdOf(yesterday), sizeId, yesterday));

                // 同一天主动补录昨天，不应被写前检查强制改成今天。
                count.restoreDay(yesterday);
                count.reload();
                find(target.getWindow().getDecorView(), "尺码 -1，增加一件", true).performClick();
                assertEquals(yesterday, count.currentDay());
                assertEquals(1, isolated.countOf(isolated.batchIdOf(yesterday), sizeId, yesterday));
                assertEquals(1, isolated.countOf(isolated.batchIdOf(today), sizeId, today));
            });
        } finally {
            if (activity != null) {
                Activity target = activity;
                instrumentation.runOnMainSync(target::finish);
                instrumentation.waitForIdleSync();
            }
            singleton.set(null, previous);
            isolated.close();
            context.deleteDatabase(databaseName);
        }
    }

    private static CountView findCount(View view) {
        if (view instanceof CountView) return (CountView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                CountView count = findCount(group.getChildAt(i));
                if (count != null) return count;
            }
        }
        return null;
    }

    @Test
    public void Activity重建后仍显示本期统计() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Intent intent = new Intent(instrumentation.getTargetContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity activity = instrumentation.startActivitySync(intent);
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
                MainActivity.class.getName(), null, false);
        Activity restored = null;
        try {
            instrumentation.runOnMainSync(() -> {
                View tab = find(activity.getWindow().getDecorView(), "统计页签", true);
                assertNotNull(tab);
                tab.performClick();
                View mode = find(activity.getWindow().getDecorView(), "本期", false);
                assertNotNull(mode);
                mode.performClick();
                activity.recreate();
            });
            restored = monitor.waitForActivityWithTimeout(5000);
            assertNotNull("重建后的 Activity 应当启动", restored);
            instrumentation.waitForIdleSync();
            Activity result = restored;
            instrumentation.runOnMainSync(() -> assertNotNull(
                    "重建后不能变回今日口径",
                    find(result.getWindow().getDecorView(), "本期全部", false)));
        } finally {
            instrumentation.removeMonitor(monitor);
            Activity result = restored == null ? activity : restored;
            instrumentation.runOnMainSync(result::finish);
        }
    }

    private static View find(View view, String text, boolean description) {
        if (view.getVisibility() != View.VISIBLE) return null;
        CharSequence value = description ? view.getContentDescription()
                : view instanceof TextView ? ((TextView) view).getText() : null;
        if (value != null && (description ? text.contentEquals(value)
                : value.toString().startsWith(text))) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), text, description);
                if (found != null) return found;
            }
        }
        return null;
    }
}
