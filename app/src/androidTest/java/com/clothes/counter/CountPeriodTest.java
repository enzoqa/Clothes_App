package com.clothes.counter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.fail;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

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
        // 用 deleteDatabase 而不是删主文件：它会连 -journal / -wal / -shm 一起清掉，
        // 只 delete 主文件会在设备上留下 journal 残留。
        ctx.deleteDatabase(TEST_DB);
        // 首次访问会走 onCreate：建表 + 一份示例结构（1组 / 8123 / -1 -2 -3）和一期
        db = new Db(ctx, TEST_DB);
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        ctx.deleteDatabase(TEST_DB);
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

        Map<Long, long[]> stats = db.sizeStats(bid, today, weekFrom, weekTo, monthFrom, monthTo);
        long[] v = stats.get(sz);
        assertEquals("聚合结果里必须有这个尺码", true, v != null);

        assertEquals(db.sizeCounts(bid, today, today).get(sz).intValue(), v[0]);
        assertEquals(db.sizeCounts(bid, weekFrom, weekTo).get(sz).longValue(), v[1]);
        assertEquals(db.sizeCounts(bid, monthFrom, monthTo).get(sz).longValue(), v[2]);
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

        Map<Long, long[]> oldStats = db.sizeStats(oldBatch, today,
                Dates.weekStart(today), Dates.weekEnd(today),
                Dates.monthStart(today), Dates.monthEnd(today));
        Map<Long, long[]> newStats = db.sizeStats(newBatch, today,
                Dates.weekStart(today), Dates.weekEnd(today),
                Dates.monthStart(today), Dates.monthEnd(today));

        assertEquals(6, oldStats.get(sz)[0]);
        assertEquals(2, newStats.get(sz)[0]);
        assertEquals(6, oldStats.get(sz)[3]);
        assertEquals(2, newStats.get(sz)[3]);
    }

    // ------------------------------------------------------------ 同一天两期的纠错

    @Test
    public void 显式带期号的写入只动指定那一期() {
        long sz = firstSizeId();
        String today = Dates.today();

        db.addCount(sz, today, 5);                // 落到老期
        long a = db.batchIdOf(today);
        long b = db.newBatch("第二期");
        db.addCount(sz, today, 2);                // 落到新期

        // 往老期写，新期一动不能动
        assertEquals(true, db.addCount(a, sz, today, 3));
        assertEquals(8, db.countOf(a, sz, today));
        assertEquals("新期不能被带着走", 2, db.countOf(b, sz, today));

        // 便捷重载仍然按「建期日 ≤ 这一天」里最新的一期归期
        db.addCount(sz, today, 1);
        assertEquals(3, db.countOf(b, sz, today));
        assertEquals(8, db.countOf(a, sz, today));
    }

    /** 就是用户报的那个场景：今天记了几笔 → 开了新计数 → 想改回之前那笔。 */
    @Test
    public void 改旧期当天的记录不会动到新期() {
        long sz = firstSizeId();
        String today = Dates.today();

        db.addCount(sz, today, 5);                // 记错的那一笔，落在老期
        long a = db.batchIdOf(today);
        long b = db.newBatch("第二期");
        db.addCount(sz, today, 2);

        db.setCount(a, sz, today, 3);             // 纠错：5 → 3
        assertEquals(3, db.countOf(a, sz, today));
        assertEquals("新期不能被改到", 2, db.countOf(b, sz, today));
        assertEquals(3, db.batchTotal(a));
        assertEquals(2, db.batchTotal(b));

        db.setCount(a, sz, today, 0);             // 清零：只清老期那一行
        assertEquals(0, db.countOf(a, sz, today));
        assertEquals("新期那一行必须还在", 2, db.countOf(b, sz, today));
    }

    @Test
    public void 历史明细带得出可写回的尺码id() {
        long sz = firstSizeId();
        String today = Dates.today();
        db.addCount(sz, today, 4);
        long bid = db.batchIdOf(today);

        List<Db.DetailRow> rows = db.batchDetail(bid);
        assertEquals(1, rows.size());
        assertEquals("明细不带 szid 界面就没法改", sz, rows.get(0).szid);
        assertEquals(today, rows.get(0).day);
        assertEquals(4, rows.get(0).cnt);

        // 拿明细里的信息直接写回，模拟历史页点了那一下
        Db.DetailRow r = rows.get(0);
        db.setCount(bid, r.szid, r.day, 1);
        assertEquals(1, db.countOf(bid, sz, today));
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

    /**
     * 直接调数据层的删除方法，账目也必须纹丝不动。
     * hasRecords() 只说明「能问出来」，真正会删账的是 delete*()，所以必须真的调一次。
     */
    @Test
    public void 真去调用删除也删不掉有账的组款式尺码() {
        long sz = firstSizeId();
        Db.Group g = db.loadAll().get(0);
        Db.Style s = g.styles.get(0);
        String today = Dates.today();
        db.addCount(sz, today, 7);
        long bid = db.batchIdOf(today);

        int groupsBefore = db.loadAll().size();
        int stylesBefore = db.loadAll().get(0).styles.size();
        int sizesBefore = db.loadAll().get(0).styles.get(0).sizes.size();

        assertEquals("有账的组不能删", false, db.deleteGroup(g.id));
        assertEquals("有账的款式不能删", false, db.deleteStyle(s.id));
        assertEquals("有账的尺码不能删", false, db.deleteSize(sz));

        assertEquals("分组不能少", groupsBefore, db.loadAll().size());
        assertEquals("款式不能少", stylesBefore, db.loadAll().get(0).styles.size());
        assertEquals("尺码不能少", sizesBefore, db.loadAll().get(0).styles.get(0).sizes.size());
        assertEquals("账目不能少", 7, db.countOf(bid, sz, today));
        assertEquals("合计不能少", 7, db.batchTotal(bid));
        assertEquals("历史明细不能少", 1, db.batchDetail(bid).size());
        assertEquals("导出明细不能少", 1, db.allDetails().size());
    }

    @Test
    public void 空的分组款式尺码仍然能删掉() {
        long gid = db.addGroup("空组");
        assertEquals(true, db.deleteGroup(gid));
        assertEquals("删干净了名字也该释放", false, db.groupNameTaken("空组", -1));

        Db.Group g = db.loadAll().get(0);
        long sid = db.addStyle(g.id, "9999", "测试款", new String[]{"XXL"});
        long szid = -1;
        for (Db.Style s : db.loadAll().get(0).styles) {
            if (s.id == sid) szid = s.sizes.get(0).id;
        }
        assertEquals(true, db.deleteSize(szid));
        assertEquals(true, db.deleteStyle(sid));
        for (Db.Style s : db.loadAll().get(0).styles) {
            assertEquals("款式应该已经删掉", false, s.id == sid);
        }
    }

    // ------------------------------------------------------------ 默认期名跨年

    /** 直接塞一条指定建期日的期，用来构造历史数据（newBatch 只会用今天）。 */
    private void insertBatch(String name, String startDay) {
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        cv.put("start_day", startDay);
        cv.put("created", 0);
        db.getWritableDatabase().insertOrThrow("batch", null, cv);
    }

    @Test
    public void 未来建期后回拨日期_今日仍归当前期_历史补录不改变() {
        String today = Dates.today();
        String yesterday = Dates.prevDay(today);
        long oldBatch = db.currentBatch().id;
        db.getWritableDatabase().execSQL("UPDATE batch SET start_day=? WHERE id=?",
                new Object[]{yesterday, oldBatch});
        long sz = firstSizeId();
        db.setCount(oldBatch, sz, yesterday, 5);
        insertBatch("未来创建的新期", Dates.nextDay(today));
        long newBatch = db.currentBatch().id;

        assertNotEquals(oldBatch, newBatch);
        assertEquals(newBatch, db.batchIdOf(today));
        assertEquals(oldBatch, db.batchIdOf(yesterday));
        db.addCount(sz, today, 2);
        db.addCount(sz, yesterday, 1);
        assertEquals(2, db.countOf(newBatch, sz, today));
        assertEquals(0, db.countOf(oldBatch, sz, today));
        assertEquals(6, db.countOf(oldBatch, sz, yesterday));
        assertEquals(0, db.countOf(newBatch, sz, yesterday));
    }

    @Test
    public void 回拨当天记账后_转为历史日期仍归原期_清零也保留起点() {
        String today = Dates.today();
        long oldBatch = db.currentBatch().id;
        long sz = firstSizeId();
        insertBatch("未来创建的新期", Dates.nextDay(today));
        long newBatch = db.currentBatch().id;
        db.addCount(sz, today, 2);
        assertEquals(today, db.currentBatch().startDay);
        db.setCount(newBatch, sz, today, 0);

        // 日期成为昨天时 batchOf 会走这条历史查询，无需修改设备时间。
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id FROM batch WHERE start_day<=? ORDER BY id DESC LIMIT 1",
                new String[]{today});
        try {
            assertEquals(true, c.moveToFirst());
            assertEquals(newBatch, c.getLong(0));
        } finally {
            c.close();
        }
        assertEquals(0, db.batchTotal(oldBatch));
        assertEquals(0, db.batchTotal(newBatch));
        assertEquals(oldBatch, db.batchIdOf(Dates.prevDay(today)));
    }

    @Test
    public void 日期回拨后新期仍是当前期_日期恢复后也不串回旧期() {
        String today = Dates.today();
        long oldBatch = db.currentBatch().id;
        long sz = firstSizeId();
        db.setCount(oldBatch, sz, today, 5);
        insertBatch("回拨后新期", Dates.prevDay(today));
        long newBatch = db.batchIdOf(Dates.prevDay(today));

        assertNotEquals(oldBatch, newBatch);
        assertEquals(newBatch, db.currentBatch().id);
        assertEquals(newBatch, db.batches().get(0).id);
        assertEquals(true, db.batches().get(0).current);
        assertEquals(newBatch, db.batchIdOf(today));
        db.addCount(sz, today, 2);
        assertEquals(2, db.countOf(newBatch, sz, today));
        assertEquals(5, db.countOf(oldBatch, sz, today));
    }

    @Test
    public void 默认期名跨年也不能撞上上一年的同名期() {
        // 2026 年 9 月已经有一期（老格式，不带年份）
        insertBatch("9月第1次", "2026-09-05");
        assertEquals("（对照）老格式的名字确实已被占用，所以默认值不能长这样",
                true, db.batchNameTaken("9月第1次"));

        // 一年后的 9 月。默认名如果还只写「9月第…」，这里生成的就是一个已存在的名字，
        // 用户点「开启新计数」会直接吃到「已经有一期叫这个名字了」—— 默认值等于不可用
        String next = db.nextBatchName("2027-09-14");
        assertEquals("2027年9月第1次", next);
        assertEquals("默认名必须是没被占用的", false, db.batchNameTaken(next));

        // 真开一期之后再来一次，要顺延
        insertBatch(next, "2027-09-14");
        assertEquals("2027年9月第2次", db.nextBatchName("2027-09-20"));
    }

    @Test
    public void 默认期名在任何情况下都不是已占用的名字() {
        insertBatch("9月第1次", "2026-09-05");        // 老格式
        insertBatch("2026年9月第1次", "2026-09-08");   // 新格式
        insertBatch("客户", "2026-09-20");            // 用户自定义名
        // 死角：手动起的名字写的是 2026 年 9 月，建期日却不在 9 月 ——
        // 只按「建期日在当月」算序号会漏掉它，生成完必须再全局查一遍、撞了就顺延
        insertBatch("2026年9月第2次", "2026-08-31");

        for (String day : new String[]{"2026-09-14", "2027-09-14", "2028-09-01"}) {
            String n = db.nextBatchName(day);
            assertEquals("生成的默认名不能已经被占用：" + n, false, db.batchNameTaken(n));
        }
        assertEquals("撞名的序号要被顺延跳过", "2026年9月第3次", db.nextBatchName("2026-09-14"));
    }

    @Test
    public void 用户自定义期名不参与自动编号() {
        insertBatch("客户", "2027-03-05");   // 解不出「第K次」的名字不该把 K 顶上去
        assertEquals("2027年3月第1次", db.nextBatchName("2027-03-14"));
    }

    // ------------------------------------------------------------ 跨日累计溢出

    /**
     * 单日各自封顶在 int 不代表加起来不溢出：今天 2147483647、昨天 1，
     * 跨日合计 2147483648 已经超过 int 了。SQLite 的 SUM 是 64 位，
     * 用 Cursor.getInt 读等于自己把它截断成负数。
     */
    @Test
    public void 跨日累计超过int上限时合计仍然正确() {
        long sz = firstSizeId();
        String today = Dates.today();
        String yesterday = Dates.prevDay(today);
        long bid = db.batchIdOf(today);

        db.setCount(sz, today, Db.MAX_COUNT);
        assertEquals(true, db.addCount(sz, yesterday, 1));
        assertEquals("补录那天的账要落在同一期", bid, db.batchIdOf(yesterday));

        long expected = (long) Db.MAX_COUNT + 1;

        assertEquals("单日仍是 int 范围内的值", Db.MAX_COUNT, db.countOf(bid, sz, today));
        assertEquals("昨天那笔也在", 1, db.countOf(bid, sz, yesterday));

        assertEquals("整期合计必须用 long", expected, db.batchTotal(bid));
        assertEquals("本期按尺码汇总也不能截断",
                expected, db.sizeCountsInBatch(bid).get(sz).longValue());

        Map<Long, long[]> stats = db.sizeStats(bid, today,
                Dates.weekStart(today), Dates.weekEnd(today),
                Dates.monthStart(today), Dates.monthEnd(today));
        assertEquals("当日口径", Db.MAX_COUNT, stats.get(sz)[0]);
        assertEquals("本期累计口径必须用 long", expected, stats.get(sz)[3]);
        assertEquals("区间汇总口径也必须用 long",
                db.sizeCounts(bid, yesterday, today).get(sz).longValue(), expected);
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

    @Test
    public void 期名重名或为空时数据层直接拒绝() {
        db.newBatch("第二期");
        try {
            db.newBatch("第二期");
            fail("重名期必须被拒绝");
        } catch (IllegalArgumentException expected) {
            // 与界面提示同样的语义：数据层自己兜底，不依赖调用方先查
        }
        try {
            db.newBatch("   ");
            fail("空期名必须被拒绝");
        } catch (IllegalArgumentException expected) {
        }
    }

    @Test
    public void 件数设为负数会被拒绝_不能当成清零删账() {
        long sz = firstSizeId();
        String today = Dates.today();
        long bid = db.batchIdOf(today);
        db.setCount(sz, today, 3);
        try {
            db.setCount(sz, today, -1);
            fail("负数必须在数据层被拒绝");
        } catch (IllegalArgumentException expected) {
        }
        assertEquals("被拒绝之后账必须原样还在", 3, db.countOf(bid, sz, today));
    }
}
