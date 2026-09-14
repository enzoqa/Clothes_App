package com.clothes.counter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.List;
import java.util.Map;

/**
 * 跨期计数测试。
 * <p>
 * 这个 App 最容易记错账的三处，全在「同一天横跨两期」上：
 * 同一天先记了几笔、当天又开了新计数，这一天就同时存在于两期里；
 * 此时任何按 (尺码, 日期) 而不是按 (期, 尺码, 日期) 去读写的地方，都会把两期的数加在一起，账直接翻倍。
 * <p>
 * 测试用独立的库文件（period_test.db），跑完删掉，不碰设备上真实账目。
 */
@RunWith(AndroidJUnit4.class)
public class CountPeriodTest {

    private static final String TEST_DB = "period_test.db";

    private Context ctx;
    private Db db;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File f = ctx.getDatabasePath(TEST_DB);
        if (f.exists()) f.delete();
        // 首次访问会走 onCreate：建表 + 一份示例结构（1组 / 8123 / -1 -2 -3）和一期
        db = new Db(ctx, TEST_DB);
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        File f = ctx.getDatabasePath(TEST_DB);
        if (f.exists()) f.delete();
    }

    /** 示例结构里第一个尺码的 id。 */
    private long firstSizeId() {
        List<Db.Group> groups = db.loadAll();
        return groups.get(0).styles.get(0).sizes.get(0).id;
    }

    // ------------------------------------------------------------ 同一天开新期

    @Test
    public void 同一天开新期_两期的账各自独立() {
        long sz = firstSizeId();
        String today = Dates.today();

        db.addCount(sz, today, 2);
        long oldBatch = db.batchIdOf(today);
        assertEquals(2, db.countOf(oldBatch, sz, today));

        long newBatch = db.newBatch("第二期");
        assertNotEquals("新期必须是另一期", oldBatch, newBatch);
        assertEquals(0, db.countOf(newBatch, sz, today));

        db.addCount(sz, today, 3);

        assertEquals(3, db.countOf(newBatch, sz, today));
        assertEquals("往新期加数不能写回老期", 2, db.countOf(oldBatch, sz, today));
        assertEquals(2, db.batchTotal(oldBatch));
        assertEquals(3, db.batchTotal(newBatch));
    }

    // ------------------------------------------------------------ 减到零

    @Test
    public void 一期减到零_不会误删另一期同一天的账() {
        long sz = firstSizeId();
        String today = Dates.today();

        db.addCount(sz, today, 5);
        long oldBatch = db.batchIdOf(today);

        long newBatch = db.newBatch("第二期");
        db.addCount(sz, today, 4);

        db.setCount(sz, today, 0);

        assertEquals(0, db.countOf(newBatch, sz, today));
        assertEquals("清零只清自己那一期", 5, db.countOf(oldBatch, sz, today));
        assertEquals(5, db.batchTotal(oldBatch));
        assertEquals(0, db.batchTotal(newBatch));
    }

    @Test
    public void 减到零后该行不再保留() {
        long sz = firstSizeId();
        String today = Dates.today();

        db.addCount(sz, today, 1);
        long bid = db.batchIdOf(today);
        db.addCount(sz, today, -1);

        assertEquals(0, db.countOf(bid, sz, today));
        assertEquals(0, db.batchTotal(bid));
    }

    // ------------------------------------------------------------ 补录

    @Test
    public void 补录早于建期日的账_落到最早那一期() {
        long sz = firstSizeId();
        String today = Dates.today();
        String old = Dates.prevDay(today);

        db.addCount(sz, today, 1);
        long firstBatch = db.batchIdOf(today);

        assertEquals("早于第 1 期的日期归到最早那期", firstBatch, db.batchIdOf(old));

        db.addCount(sz, old, 4);

        assertEquals(4, db.countOf(firstBatch, sz, old));
        assertEquals("补录的账要算进本期合计", 5, db.batchTotal(firstBatch));

        // 区间/合计只有 currentBatch() / batches() 才填，batchOf() 只给归属
        Db.Batch b = db.currentBatch();
        assertEquals("期区间按实际记过数的日子推", old, b.dataStart);
        assertEquals(today, b.dataEnd);
        assertEquals("补录的账也算进这一期的合计", 5, b.total);
    }

    // ------------------------------------------------------------ 单次聚合

    @Test
    public void 单次聚合的四种口径与分次查询完全一致() {
        long sz = firstSizeId();
        String today = Dates.today();
        String weekFrom = Dates.weekStart(today), weekTo = Dates.weekEnd(today);
        String monthFrom = Dates.monthStart(today), monthTo = Dates.monthEnd(today);

        db.addCount(sz, today, 3);
        db.addCount(sz, Dates.prevDay(today), 4);
        long bid = db.batchIdOf(today);

        Map<Long, int[]> stats = db.sizeStats(bid, today, weekFrom, weekTo, monthFrom, monthTo);
        int[] v = stats.get(sz);
        assertEquals("聚合结果里必须有这个尺码", true, v != null);

        assertEquals(db.sizeCounts(bid, today, today).get(sz).intValue(), v[0]);
        assertEquals(db.sizeCounts(bid, weekFrom, weekTo).get(sz).intValue(), v[1]);
        assertEquals(db.sizeCounts(bid, monthFrom, monthTo).get(sz).intValue(), v[2]);
        assertEquals(db.batchTotal(bid), (long) v[3]);
        assertEquals(3, v[0]);
    }

    @Test
    public void 单次聚合不串期_只算自己那一期() {
        long sz = firstSizeId();
        String today = Dates.today();

        db.addCount(sz, today, 6);
        long oldBatch = db.batchIdOf(today);
        long newBatch = db.newBatch("第二期");
        db.addCount(sz, today, 2);

        Map<Long, int[]> oldStats = db.sizeStats(oldBatch, today,
                Dates.weekStart(today), Dates.weekEnd(today),
                Dates.monthStart(today), Dates.monthEnd(today));
        Map<Long, int[]> newStats = db.sizeStats(newBatch, today,
                Dates.weekStart(today), Dates.weekEnd(today),
                Dates.monthStart(today), Dates.monthEnd(today));

        assertEquals(6, oldStats.get(sz)[0]);
        assertEquals(2, newStats.get(sz)[0]);
        assertEquals(6, oldStats.get(sz)[3]);
        assertEquals(2, newStats.get(sz)[3]);
    }

    // ------------------------------------------------------------ 删除保护

    @Test
    public void 记过账的组款式尺码都不能删_空结构可以删() {
        long sz = firstSizeId();
        Db.Group g = db.loadAll().get(0);
        Db.Style s = g.styles.get(0);

        assertEquals("还没记过账，不算有记录", false, db.groupHasRecords(g.id));
        assertEquals(false, db.styleHasRecords(s.id));
        assertEquals(false, db.sizeHasRecords(sz));

        db.addCount(sz, Dates.today(), 1);

        assertEquals(true, db.groupHasRecords(g.id));
        assertEquals(true, db.styleHasRecords(s.id));
        assertEquals(true, db.sizeHasRecords(sz));
    }

    // ------------------------------------------------------------ 件数上限

    @Test
    public void 到上限再加会被拒绝_而且不能把账删掉() {
        long sz = firstSizeId();
        String today = Dates.today();
        long bid = db.batchIdOf(today);

        db.setCount(sz, today, Db.MAX_COUNT);
        assertEquals(Db.MAX_COUNT, db.countOf(bid, sz, today));

        // 就是这一步：int 相加溢出成负数，负数会被 writeCount 当成「清零」把整条记录删掉
        assertEquals("到上限必须拒绝", false, db.addCount(sz, today, 1));

        assertEquals("被拒绝之后账必须原样还在", Db.MAX_COUNT, db.countOf(bid, sz, today));
        assertEquals("整期合计也不能掉", Db.MAX_COUNT, db.batchTotal(bid));
    }

    @Test
    public void 长按连发到上限后继续连发_账目依旧不丢() {
        long sz = firstSizeId();
        String today = Dates.today();
        long bid = db.batchIdOf(today);

        db.setCount(sz, today, Db.MAX_COUNT - 2);
        // 模拟按住不放：连发 10 次，只有前 2 次能落库
        int accepted = 0;
        for (int i = 0; i < 10; i++) {
            if (db.addCount(sz, today, 1)) accepted++;
        }

        assertEquals(2, accepted);
        assertEquals(Db.MAX_COUNT, db.countOf(bid, sz, today));
    }

    @Test
    public void 从上限往下减是正常的() {
        long sz = firstSizeId();
        String today = Dates.today();
        long bid = db.batchIdOf(today);

        db.setCount(sz, today, Db.MAX_COUNT);
        assertEquals(true, db.addCount(sz, today, -1));
        assertEquals(Db.MAX_COUNT - 1, db.countOf(bid, sz, today));

        // 减到 0 之后继续减，停在 0，不影响其他日期
        String other = Dates.prevDay(today);
        db.addCount(sz, other, 5);
        db.setCount(sz, today, 1);
        db.addCount(sz, today, -1);
        db.addCount(sz, today, -1);
        assertEquals(0, db.countOf(bid, sz, today));
        assertEquals("别的日期的账不能被带走", 5, db.countOf(bid, sz, other));
    }
}
