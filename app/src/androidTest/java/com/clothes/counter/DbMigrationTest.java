package com.clothes.counter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

/**
 * 老库升级测试：v1→v3、v2→v3。
 * <p>
 * 升级是这 App 唯一会「动到别人账目」的代码路径，而且只在用户升级安装那一刻跑一次 ——
 * 手动测几乎测不到，出事就是整期账目消失。这里用临时库造出 v1 / v2 的真实结构，
 * 跑一遍真正的迁移 SQL，核对「条数和合计一条不变」。
 * <p>
 * 临时库放 cacheDir，@Before/@After 都会删掉，绝不碰设备上真实的 clothes.db。
 */
@RunWith(AndroidJUnit4.class)
public class DbMigrationTest {

    private File file;

    @Before
    public void setUp() {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        file = new File(ctx.getCacheDir(), "migration_test.db");
        if (file.exists()) assertTrue(file.delete());
    }

    @After
    public void tearDown() {
        if (file != null && file.exists()) file.delete();
    }

    // ------------------------------------------------------------ v1 → v3

    /** v1：有结构表和账目表，但账目没有「期」的概念（record 只有 szid/day/cnt）。 */
    private SQLiteDatabase openV1() {
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null);
        db.execSQL("CREATE TABLE grp(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE style(id INTEGER PRIMARY KEY AUTOINCREMENT, gid INTEGER NOT NULL,"
                + " code TEXT NOT NULL, name TEXT NOT NULL DEFAULT '', sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE size(id INTEGER PRIMARY KEY AUTOINCREMENT, stid INTEGER NOT NULL,"
                + " name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE record(szid INTEGER NOT NULL, day TEXT NOT NULL,"
                + " cnt INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(szid,day))");

        db.execSQL("INSERT INTO grp(id,name,sort) VALUES(1,'1组',1)");
        db.execSQL("INSERT INTO style(id,gid,code,name,sort) VALUES(1,1,'8123','圆领T恤',1)");
        db.execSQL("INSERT INTO size(id,stid,name,sort) VALUES(1,1,'-1',1),(2,1,'-2',2)");
        // 合计 3+2+5 = 10
        db.execSQL("INSERT INTO record(szid,day,cnt) VALUES"
                + "(1,'2026-09-10',3),(1,'2026-09-11',2),(2,'2026-09-11',5)");
        db.setVersion(1);
        return db;
    }

    @Test
    public void v1升到v3_记录条数与合计一条不变() {
        SQLiteDatabase db = openV1();
        try {
            int before = count(db, "SELECT COUNT(*) FROM record");
            long sumBefore = scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record");

            Db.migrate(db, 1, 3);

            assertEquals("老账一笔都不能少", before, count(db, "SELECT COUNT(*) FROM record"));
            assertEquals("合计不能变", sumBefore, scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record"));
            assertEquals(1, count(db, "SELECT COUNT(*) FROM batch"));
            assertEquals("补录到最早的那笔账", 1, count(db,
                    "SELECT COUNT(*) FROM batch WHERE start_day='2026-09-10'"));
            assertEquals("账目全部归到第 1 期", before, count(db,
                    "SELECT COUNT(*) FROM record WHERE batch_id=1"));
            assertEquals("结构表原样保留", 2, count(db, "SELECT COUNT(*) FROM size"));
        } finally {
            db.close();
        }
    }

    @Test
    public void v1升到v3_旧版默认期名不再是第N期() {
        SQLiteDatabase db = openV1();
        try {
            Db.migrate(db, 1, 3);
            assertEquals("老名字要换成「M月第K次」形式", 0, count(db,
                    "SELECT COUNT(*) FROM batch WHERE name LIKE '第%期'"));
            assertTrue("期名不能为空", scalar(db, "SELECT COUNT(*) FROM batch WHERE name=''") == 0);
        } finally {
            db.close();
        }
    }

    // ------------------------------------------------------------ v2 → v3

    /** v2：已经有「期」了，但默认期名还是「第N期」。 */
    private SQLiteDatabase openV2() {
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null);
        db.execSQL("CREATE TABLE grp(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE style(id INTEGER PRIMARY KEY AUTOINCREMENT, gid INTEGER NOT NULL,"
                + " code TEXT NOT NULL, name TEXT NOT NULL DEFAULT '', sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE size(id INTEGER PRIMARY KEY AUTOINCREMENT, stid INTEGER NOT NULL,"
                + " name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE batch(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " name TEXT NOT NULL, start_day TEXT NOT NULL, created INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE record(batch_id INTEGER NOT NULL, szid INTEGER NOT NULL,"
                + " day TEXT NOT NULL, cnt INTEGER NOT NULL DEFAULT 0,"
                + " PRIMARY KEY(batch_id, szid, day))");

        db.execSQL("INSERT INTO grp(id,name,sort) VALUES(1,'1组',1)");
        db.execSQL("INSERT INTO style(id,gid,code,name,sort) VALUES(1,1,'8123','圆领T恤',1)");
        db.execSQL("INSERT INTO size(id,stid,name,sort) VALUES(1,1,'-1',1)");
        db.execSQL("INSERT INTO batch(id,name,start_day,created) VALUES"
                + "(1,'第1期','2026-09-10',0),(2,'客户A','2026-09-12',0)");
        // 合计 4+6 = 10
        db.execSQL("INSERT INTO record(batch_id,szid,day,cnt) VALUES"
                + "(1,1,'2026-09-10',4),(2,1,'2026-09-12',6)");
        db.setVersion(2);
        return db;
    }

    @Test
    public void v2升到v3_期数记录条数合计都不变() {
        SQLiteDatabase db = openV2();
        try {
            int rowsBefore = count(db, "SELECT COUNT(*) FROM record");
            long sumBefore = scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record");
            long b1Before = scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record WHERE batch_id=1");
            long b2Before = scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record WHERE batch_id=2");

            Db.migrate(db, 2, 3);

            assertEquals(2, count(db, "SELECT COUNT(*) FROM batch"));
            assertEquals(rowsBefore, count(db, "SELECT COUNT(*) FROM record"));
            assertEquals(sumBefore, scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record"));
            assertEquals("每一期的合计也不能串", b1Before,
                    scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record WHERE batch_id=1"));
            assertEquals(b2Before, scalar(db, "SELECT IFNULL(SUM(cnt),0) FROM record WHERE batch_id=2"));
        } finally {
            db.close();
        }
    }

    @Test
    public void v2升到v3_只改自动名用户自己起的名不动() {
        SQLiteDatabase db = openV2();
        try {
            Db.migrate(db, 2, 3);
            assertEquals("「第1期」要换掉", 0, count(db,
                    "SELECT COUNT(*) FROM batch WHERE name='第1期'"));
            assertEquals("用户自己起的名字保持原样", 1, count(db,
                    "SELECT COUNT(*) FROM batch WHERE name='客户A'"));
            assertEquals("建期日不能被改动", 1, count(db,
                    "SELECT COUNT(*) FROM batch WHERE start_day='2026-09-10'"));
            assertFalse("每期名字必须唯一", count(db,
                    "SELECT COUNT(*) FROM batch") != scalar(db,
                    "SELECT COUNT(DISTINCT name) FROM batch"));
        } finally {
            db.close();
        }
    }

    // ------------------------------------------------------------ 小工具

    private static int count(SQLiteDatabase db, String sql) {
        return (int) scalar(db, sql);
    }

    private static long scalar(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        long v = c.moveToFirst() ? c.getLong(0) : 0;
        c.close();
        return v;
    }
}
