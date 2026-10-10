package com.clothes.counter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * 写入与重名校验测试。
 * <p>
 * 两件事必须钉死：
 * <ol>
 *   <li>分组名不能重复 —— 货号、尺码、期名都挡了重名，分组是唯一漏的，
 *       而计数、统计、历史、CSV 里都只显示分组名，重名就分不清了；</li>
 *   <li>写库失败必须抛出来。以前 insert() 失败只返回 -1 没人看，界面照样报「已开启」，
 *       用户以为存上了、其实什么都没写。</li>
 * </ol>
 * 测试用独立的库文件（write_test.db），跑完删掉，不碰设备上真实账目。
 */
@RunWith(AndroidJUnit4.class)
public class DbWriteTest {

    private static final String TEST_DB = "write_test.db";

    private Context ctx;
    private Db db;

    @Before
    public void setUp() {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // deleteDatabase 会连 -journal / -wal / -shm 一起清，避免在设备上留残留
        ctx.deleteDatabase(TEST_DB);
        // 首次访问会走 onCreate：建表 + 一份示例结构（1组 / 8123 / -1 -2 -3）
        db = new Db(ctx, TEST_DB);
    }

    @After
    public void tearDown() {
        if (db != null) db.close();
        ctx.deleteDatabase(TEST_DB);
    }

    // ------------------------------------------------------------ 分组重名

    @Test
    public void 分组重名能被识别出来() {
        Db.Group seed = db.loadAll().get(0);          // 建库自带的示例分组
        long other = db.addGroup("B组");
        assertTrue(other > 0);

        assertTrue("已经存在的名字", db.groupNameTaken(seed.name, -1));
        assertTrue("刚新建的名字", db.groupNameTaken("B组", -1));
        assertEquals("没被占用的名字", false, db.groupNameTaken("C组", -1));

        assertEquals("重命名时不该把自己算成重名", false, db.groupNameTaken("B组", other));
        assertTrue("重命名撞到别人已用的名字要挡住", db.groupNameTaken(seed.name, other));
    }

    @Test
    public void 分组重名由数据层自己挡住_不是只靠界面() {
        Db.Group seed = db.loadAll().get(0);

        try {
            db.addGroup(seed.name);
            fail("重名分组应当被数据层拒绝");
        } catch (IllegalArgumentException expected) {
            // 正确：唯一性不能只靠调用方记得检查
        }
        assertEquals("被拒绝之后不能多出分组", 1, db.loadAll().size());

        long b = db.addGroup("B组");
        try {
            db.renameGroup(b, seed.name);
            fail("重命名撞到已有分组应当被拒绝");
        } catch (IllegalArgumentException expected) {
            // 正确
        }
        assertEquals("名字没被改掉", true, db.groupNameTaken("B组", -1));

        // 改回自己原来的名字不算重名
        db.renameGroup(b, "B组");
        assertEquals(true, db.groupNameTaken("B组", -1));
    }

    // ------------------------------------------------------------ 货号 / 尺码重名

    @Test
    public void 货号和尺码重名由数据层自己挡住() {
        Db.Group g = db.loadAll().get(0);
        Db.Style s = g.styles.get(0);      // 示例款 8123，尺码 -1 -2 -3

        try {
            db.addStyle(g.id, s.code, "重复货号", null);
            fail("同组重复货号应当被数据层拒绝");
        } catch (IllegalArgumentException expected) {
            // 正确：界面之外也得有底线
        }
        assertEquals("被拒绝之后不能多出款式", 1, db.loadAll().get(0).styles.size());

        // 同货号跨组不算重复
        long g2 = db.addGroup("B组");
        assertTrue("不同组可以有同货号", db.addStyle(g2, s.code, "别组同款", null) > 0);

        long other = db.addStyle(g.id, "7777", "另一款", null);
        try {
            db.updateStyle(other, s.code, "改成重复货号");
            fail("编辑撞到同组别的货号应当被拒绝");
        } catch (IllegalArgumentException expected) {
            // 正确
        }
        db.updateStyle(other, "7777", "改回自己原来的货号");   // 不算重名

        try {
            db.addSize(s.id, "-1");
            fail("同款重复尺码应当被数据层拒绝");
        } catch (IllegalArgumentException expected) {
            // 正确
        }

        long z = db.addSize(s.id, "-9");
        try {
            db.renameSize(z, "-1");
            fail("重命名尺码撞到同款别的尺码应当被拒绝");
        } catch (IllegalArgumentException expected) {
            // 正确
        }
        db.renameSize(z, "-9");   // 改回自己原来的名字不算重名
        assertTrue(db.sizeNameTaken(s.id, "-9", -1));
    }

    // ------------------------------------------------------------ 写失败必须抛

    @Test
    public void 违反非空约束时必须抛异常而不是静默返回() {
        try {
            db.addGroup(null);   // name 列是 NOT NULL
            fail("分组名为 null 应当抛 SQLiteException，而不是悄悄返回 -1");
        } catch (SQLiteException expected) {
            // 正确：失败必须能被上层看见
        }
    }

    @Test
    public void 约束失败之后数据库仍然可用() {
        try {
            db.addGroup(null);
        } catch (SQLiteException ignored) {
            // 上一条用例已经单独验过，这里只关心有没有把库弄坏
        }
        long gid = db.addGroup("正常组");
        assertTrue("失败之后还能正常写入", gid > 0);
        assertTrue(db.groupNameTaken("正常组", -1));
        db.close();
        db = new Db(ctx, TEST_DB);          // 重新打开，数据还在
        assertTrue("重开之后数据也在", db.groupNameTaken("正常组", -1));
    }

    // ------------------------------------------------------------ 事务回滚

    @Test
    public void 建款式中途失败时不会留下半截数据() {
        Db.Group g = db.loadAll().get(0);
        int sizesBefore = db.loadAll().get(0).styles.get(0).sizes.size();

        db.getWritableDatabase().execSQL("CREATE TEMP TRIGGER fail_second_size BEFORE INSERT ON size"
                + " WHEN NEW.name='-9' BEGIN SELECT RAISE(ABORT,'size write failed'); END");
        try {
            // 款式和第一个尺码写入后，第二个尺码失败；必须全部回滚。
            db.addStyle(g.id, "9999", "坏款式", new String[]{"-8", "-9"});
            fail("第二个尺码写入应当抛 SQLiteException");
        } catch (SQLiteException expected) {
            assertTrue("应当由第二个尺码触发失败", expected.getMessage().contains("size write failed"));
        } finally {
            db.getWritableDatabase().execSQL("DROP TRIGGER fail_second_size");
        }

        Db.Group after = db.loadAll().get(0);
        assertEquals("失败之后不能多出款式", 1, after.styles.size());
        assertEquals("也不能多出尺码", sizesBefore, after.styles.get(0).sizes.size());
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM size", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("不能留下孤立尺码", sizesBefore, c.getInt(0));
        }
    }
}
