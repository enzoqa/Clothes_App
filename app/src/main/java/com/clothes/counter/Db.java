package com.clothes.counter;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据层。
 * <p>
 * 结构：组 grp ──1:N── 款式 style ──1:N── 尺码 size（结构是长期不变的）
 * 账目：期 batch ──1:N── 记录 record(batch_id, szid, day, cnt)
 * <p>
 * 「期」是一次计数周期。点「开启新计数」就新开一期，之前的整期原样归档，
 * 不会被清掉，随时能在历史里按每一笔查看。
 */
public class Db extends SQLiteOpenHelper {

    private static final int VERSION = 3;
    private static final String DB_NAME = "clothes.db";
    private static Db S;

    /**
     * 单个尺码单天能记的最大件数。
     * <p>
     * cnt 列在库里是 64 位整数，但读数一律走 {@code Cursor.getInt()}，所以这里按 int 封顶。
     * 关键是**加法必须先按 long 算再判断**：int 溢出会变成负数，
     * 而负数在 {@link #writeCount} 里等于「清零」，会把整条记录删掉 —— 那就是丢账。
     */
    public static final int MAX_COUNT = Integer.MAX_VALUE;

    public static synchronized Db get(Context c) {
        if (S == null) S = new Db(c.getApplicationContext());
        return S;
    }

    private Db(Context c) {
        super(c, DB_NAME, null, VERSION);
    }

    /**
     * 用另一个库文件开一个连接。给升级 / 跨期这类会造数据的测试用，
     * 让它们不会碰到设备上真实的账目库。
     */
    public Db(Context c, String dbName) {
        super(c, dbName, null, VERSION);
    }

    // ------------------------------------------------------------ 模型

    public static class Size {
        public long id;
        public String name;

        public Size(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static class Style {
        public long id;
        public String code;
        public String name;
        public final List<Size> sizes = new ArrayList<>();

        public Style(long id, String code, String name) {
            this.id = id;
            this.code = code;
            this.name = name;
        }
    }

    public static class Group {
        public long id;
        public String name;
        public final List<Style> styles = new ArrayList<>();

        public Group(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /**
     * 一期。current 表示这是最新一期（还在计）。
     * 显示用的起止日期取**实际有数的第一天/最后一天** ——
     * 同一天里连开两期时，按“建期日”推区间会算出颠倒的日期，按数据推才准。
     */
    public static class Batch {
        public long id;
        public String name;
        /** 建期那天。 */
        public String startDay;
        /** 实际记过数的第一天 / 最后一天，没记过时为 null。 */
        public String dataStart;
        public String dataEnd;
        public boolean current;
        public long total;
        public int dayCount;
        public int styleCount;

        public Batch(long id, String name, String startDay) {
            this.id = id;
            this.name = name;
            this.startDay = startDay;
        }

        public String range() {
            if (dataStart == null) {
                return Dates.pretty(startDay) + " 起 · 还没记数";
            }
            String s = dataStart.equals(dataEnd)
                    ? Dates.pretty(dataStart)
                    : Dates.prettyRange(dataStart, dataEnd);
            return current ? s + "（进行中）" : s;
        }
    }

    /** 历史里的一笔：某天某组某货号某尺码计了多少件。 */
    public static class DetailRow {
        public String day;
        public String group;
        public String code;
        public String size;
        public int cnt;
        /** 这一笔落在哪个尺码上。历史页要能直接改这一期的件数，光有尺码名写不回去。 */
        public long szid;
        /** 导出用：所属期的名字 / 款式名。历史页的明细用不到，为 null。 */
        public String batchName;
        public String styleName;
    }

    // ------------------------------------------------------------ 建表 / 迁移

    @Override
    public void onCreate(SQLiteDatabase db) {
        createBatch(db);
        createStructure(db);
        createRecord(db);
        seed(db);
    }

    private static void createBatch(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE batch(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " name TEXT NOT NULL, start_day TEXT NOT NULL,"
                + " created INTEGER NOT NULL DEFAULT 0)");
    }

    private void createStructure(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE grp(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE style(id INTEGER PRIMARY KEY AUTOINCREMENT, gid INTEGER NOT NULL,"
                + " code TEXT NOT NULL, name TEXT NOT NULL DEFAULT '', sort INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE size(id INTEGER PRIMARY KEY AUTOINCREMENT, stid INTEGER NOT NULL,"
                + " name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0)");
    }

    private static void createRecord(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE record(batch_id INTEGER NOT NULL, szid INTEGER NOT NULL,"
                + " day TEXT NOT NULL, cnt INTEGER NOT NULL DEFAULT 0,"
                + " PRIMARY KEY(batch_id, szid, day))");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        migrate(db, oldV, newV);
    }

    /**
     * 升级逻辑本体。单独抽成可调用的方法，是为了让升级测试能拿临时库造出 v1 / v2 的老结构，
     * 跑一遍这里真正执行的 SQL，核对账目条数与合计一条不变 —— 手动测根本测不到这条路径。
     */
    public static void migrate(SQLiteDatabase db, int oldV, int newV) {
        if (oldV < 2) {
            // v1 没有「期」的概念：把已有的全部账目归到第 1 期，一条都不丢。
            createBatch(db);
            String first = null;
            Cursor c = db.rawQuery("SELECT MIN(day) FROM record", null);
            if (c.moveToFirst()) first = c.getString(0);
            c.close();
            if (first == null) first = Dates.today();

            db.execSQL("INSERT INTO batch(name,start_day,created) VALUES(?,?,?)",
                    new Object[]{"第1期", first, System.currentTimeMillis()});
            db.execSQL("ALTER TABLE record RENAME TO record_v1");
            createRecord(db);
            db.execSQL("INSERT INTO record(batch_id,szid,day,cnt)"
                    + " SELECT 1,szid,day,cnt FROM record_v1 WHERE cnt>0");
            db.execSQL("DROP TABLE record_v1");
        }
        if (oldV < 3) {
            // 老版本默认期名是「第N期」，改成「YYYY年M月第K次」；用户自己起过名的不动。
            renameAutoBatches(db);
        }
    }

    // 这里**故意不重写 onDowngrade**：默认实现会在「高版本库被低版本 APK 打开」时直接抛异常。
    // 以前写了个空实现想「先用着」，其实是留了个雷：
    //   1. 它只把版本号降回旧值，表结构一点没动，之后再装回新版会从头再跑一遍迁移，
    //      在已有的表上执行 CREATE TABLE / ALTER TABLE 直接崩，甚至重复搬数据把账弄丢；
    //   2. 所谓「旧代码照常读写」也不成立 —— v1 的 record 表没有 batch_id 列，旧代码根本插不进去。
    // 所以让它明确失败：装回正确的新版本即可，不要去建议用户清数据。

    /**
     * 把老版的「第N期」这类默认名改成「YYYY年M月第K次」，同月内不重复。
     * <p>
     * **必须两轮**：先把全表里已经占用的序号扫完，再动手改名。
     * 如果边扫边改，排在后面的用户期名（比如他自己建的「9月第1次」）还没被统计到，
     * 前面的「第1期」就会被改成同一个名字，撞名。
     * <p>
     * 另外老自动名的数字（「第1期」里的 1）不参与序号计算 —— 那是一套已经废弃的编号，
     * 把它算进 used 会让第一期的名字凭空跳到「第2次」。
     */
    private static void renameAutoBatches(SQLiteDatabase db) {
        List<Long> ids = new ArrayList<>();
        List<String> days = new ArrayList<>();
        List<String> names = new ArrayList<>();
        Cursor c = db.rawQuery("SELECT id,start_day,name FROM batch ORDER BY start_day ASC, id ASC", null);
        while (c.moveToNext()) {
            ids.add(c.getLong(0));
            days.add(c.getString(1));
            names.add(c.getString(2));
        }
        c.close();

        // 第一轮：把每个月的已占用序号全部扫出来，只认「…第K次」形式的名字
        // （老库里可能还是不带年份的「9月第1次」，seqOf 照样能解出 K，一并算进占用）
        Map<String, Integer> used = new HashMap<>();
        List<Integer> needRename = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            String name = names.get(i);
            if (isOldAutoName(name)) {
                needRename.add(i);
                continue;
            }
            String ym = monthKey(days.get(i));
            int k = seqOf(name);
            Integer cur = used.get(ym);
            if (k > 0 && (cur == null || k > cur)) used.put(ym, k);
        }

        // 第二轮：按时间顺序依次取名，取到就立刻占住，保证同月内不撞
        for (int i : needRename) {
            String ym = monthKey(days.get(i));
            Integer cur = used.get(ym);
            int next = (cur == null ? 0 : cur) + 1;
            // ponytail: 升级时只有少量期名；期数很大时换 HashSet。
            while (names.contains(monthName(ym, next))) next++;
            used.put(ym, next);
            names.set(i, monthName(ym, next));
            ContentValues cv = new ContentValues();
            cv.put("name", names.get(i));
            db.update("batch", cv, "id=?", new String[]{String.valueOf(ids.get(i))});
        }
    }

    /** 老版本的自动名形如「第1期」。 */
    private static boolean isOldAutoName(String name) {
        if (name == null || name.length() < 3 || !name.startsWith("第") || !name.endsWith("期")) {
            return false;
        }
        for (int i = 1; i < name.length() - 1; i++) {
            if (!Character.isDigit(name.charAt(i))) return false;
        }
        return true;
    }

    /** yyyy-MM-dd -> yyyy-MM */
    private static String monthKey(String day) {
        return (day != null && day.length() >= 7) ? day.substring(0, 7) : (day == null ? "" : day);
    }

    /**
     * 「2026-09」+ 3 -> 「2026年9月第3次」。
     * <p>
     * **必须带年份**：只写「9月第3次」的话，2026 年 9 月用过之后，
     * 2027 年 9 月算出来的默认名会和它一字不差，接着被重名校验拦下 ——
     * 用户点「开启新计数」会看到一个「已经有一期叫这个名字了」的默认值，等于默认值不可用。
     */
    private static String monthName(String ym, int seq) {
        int year = 0, month = 0;
        if (ym != null && ym.length() >= 7) {
            try {
                year = Integer.parseInt(ym.substring(0, 4));
                month = Integer.parseInt(ym.substring(5, 7));
            } catch (NumberFormatException ignored) {
                // 日期格式不对时按 0 走，不崩就行（正常数据不会走到这）
            }
        }
        return year + "年" + month + "月第" + seq + "次";
    }

    /** 从「9月第3次」里解出 3；解不出返回 0。 */
    private static int seqOf(String name) {
        if (name == null) return 0;
        int i = name.indexOf("第");
        int j = name.indexOf("次", i + 1);
        if (i < 0 || j <= i + 1) return 0;
        try {
            return Integer.parseInt(name.substring(i + 1, j));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 首次安装给一份示例数据，方便直接上手。 */
    private void seed(SQLiteDatabase db) {
        db.execSQL("INSERT INTO batch(name,start_day,created) VALUES(?,?,?)",
                new Object[]{monthName(monthKey(Dates.today()), 1), Dates.today(),
                        System.currentTimeMillis()});

        ContentValues g = new ContentValues();
        g.put("name", "1组");
        g.put("sort", 1);
        long gid = db.insertOrThrow("grp", null, g);

        long sid = insertStyle(db, gid, "8123", "圆领T恤", 1);
        insertSize(db, sid, "-1", 1);
        insertSize(db, sid, "-2", 2);
        insertSize(db, sid, "-3", 3);
    }

    // ------------------------------------------------------------ 期

    /** 当前正在计的这一期（最后创建的一期，日期回拨不改变创建顺序）。 */
    public Batch currentBatch() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,start_day FROM batch ORDER BY id DESC LIMIT 1", null);
        Batch b = null;
        if (c.moveToFirst()) b = new Batch(c.getLong(0), c.getString(1), c.getString(2));
        c.close();
        if (b != null) {
            Cursor k = getReadableDatabase().rawQuery(
                    "SELECT MIN(day), MAX(day), IFNULL(SUM(cnt),0) FROM record WHERE batch_id=?",
                    new String[]{String.valueOf(b.id)});
            if (k.moveToFirst()) {
                b.dataStart = k.getString(0);
                b.dataEnd = k.getString(1);
                b.total = k.getLong(2);
            }
            k.close();
        }
        return b;
    }

    /**
     * 今天归当前期；历史补录取「建期日 ≤ 这一天」里最后创建的一期。
     * 注意这指的是**写入时**的归属 —— 若某天先记了账、当天又开了新计数，
     * 那这一天会同时存在两期里（各自的数据互不干扰），这是正常的。
     * <p>
     * 只填 id / name / startDay：要给用户看区间和合计，用 {@link #currentBatch()} 或 {@link #batches()}。
     */
    public Batch batchOf(String day) {
        // 系统日期回拨可能让当前期的建期日落到未来，今日计数仍须与统计/管理一致。
        boolean today = Dates.isToday(day);
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,start_day FROM batch"
                        + (today ? "" : " WHERE start_day<=?")
                        + " ORDER BY id DESC LIMIT 1", today ? null : new String[]{day});
        Batch b = null;
        if (c.moveToFirst()) b = new Batch(c.getLong(0), c.getString(1), c.getString(2));
        c.close();
        if (b != null) return b;
        // 早于第 1 期的日期（补录更早的账）→ 归到最早那一期
        c = getReadableDatabase().rawQuery(
                "SELECT id,name,start_day FROM batch ORDER BY start_day ASC, id ASC LIMIT 1", null);
        if (c.moveToFirst()) b = new Batch(c.getLong(0), c.getString(1), c.getString(2));
        c.close();
        return b;
    }

    /** 某一天该落到哪一期的 id。 */
    public long batchIdOf(String day) {
        Batch b = batchOf(day);
        // 兜底：期表是空的（正常不会发生，建库/迁移都会先建第 1 期）
        return b != null ? b.id : newBatch(nextBatchName());
    }

    /** 所有期，最新的排在最前。范围 / 合计 / 天数都算好。 */
    public List<Batch> batches() {
        List<Batch> list = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,start_day FROM batch ORDER BY id DESC", null);
        while (c.moveToNext()) list.add(new Batch(c.getLong(0), c.getString(1), c.getString(2)));
        c.close();

        for (int i = 0; i < list.size(); i++) {
            Batch b = list.get(i);
            b.current = (i == 0);

            Cursor k = getReadableDatabase().rawQuery(
                    "SELECT MIN(day), MAX(day), IFNULL(SUM(cnt),0) FROM record WHERE batch_id=?",
                    new String[]{String.valueOf(b.id)});
            if (k.moveToFirst()) {
                b.dataStart = k.getString(0);
                b.dataEnd = k.getString(1);
                b.total = k.getLong(2);
            }
            k.close();

            b.styleCount = styleCountInBatch(b.id);
            b.dayCount = b.dataStart == null ? 0
                    : (int) (Dates.daysBetween(b.dataStart, b.dataEnd) + 1);
        }
        return list;
    }

    public int batchCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM batch", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    public long batchTotal(long batchId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT IFNULL(SUM(cnt),0) FROM record WHERE batch_id=?", new String[]{String.valueOf(batchId)});
        long v = c.moveToFirst() ? c.getLong(0) : 0;
        c.close();
        return v;
    }

    private int styleCountInBatch(long batchId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(DISTINCT st.id) FROM record r"
                        + " JOIN size sz ON sz.id=r.szid JOIN style st ON st.id=sz.stid"
                        + " WHERE r.batch_id=? AND r.cnt>0", new String[]{String.valueOf(batchId)});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    /**
     * 开新一期：从今天起重新计数，之前那一期原样归档。
     * 用 insertOrThrow：开期失败绝对不能只返回 -1 让界面报「已开启」。
     */
    public long newBatch(String name) {
        // 与分组 / 款式 / 尺码保持一致：空名和重名由数据层自己兜底，
        // 不能只靠某个调用方记得先查——否则 nextBatchName() 的「默认名一定可用」也会被破坏。
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("期名不能为空");
        }
        if (batchNameTaken(name)) {
            throw new IllegalArgumentException("期名「" + name + "」已存在，换个名字");
        }
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        cv.put("start_day", Dates.today());
        cv.put("created", System.currentTimeMillis());
        return getWritableDatabase().insertOrThrow("batch", null, cv);
    }

    /** 默认的新期名：YYYY年M月第K次（K 取该月已用过的最大序号 + 1，保证同月不重复）。 */
    public String nextBatchName() {
        return nextBatchName(Dates.today());
    }

    /**
     * 指定日期所在月份的默认期名。带参数的重载是为了能测跨年 ——
     * 跨年只有「2026 年 9 月的名字撞上 2027 年 9 月」这种场景才发作，
     * 靠改设备时间来测既不可靠也会污染别的用例。
     * <p>
     * 必须是 public：测试 APK 和主代码是不同的运行时包，包内可见会在运行期抛 IllegalAccessError。
     */
    public String nextBatchName(String day) {
        String ym = monthKey(day);
        int seq = 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT name FROM batch WHERE start_day LIKE ?", new String[]{ym + "%"});
        while (c.moveToNext()) {
            int k = seqOf(c.getString(0));
            if (k > seq) seq = k;
        }
        c.close();
        // 只按「建期日在当月」算序号有个死角：用户手动把别的月建的期命名成「2026年9月第3次」，
        // 这里算出来的默认名就会撞上它。所以生成后再全局查一遍，撞了就顺延，
        // 保证「默认期名任何情况下都不是已占用的名字」。
        String name;
        do {
            name = monthName(ym, ++seq);
        } while (batchNameTaken(name));
        return name;
    }

    /** 期名是否已被占用（手动起名时挡住重复）。 */
    public boolean batchNameTaken(String name) {
        return exists("SELECT COUNT(*) FROM batch WHERE name=?", name);
    }

    /** 一期里所有计过数的明细，按日期倒序。带 szid，界面可以直接改这一期的件数。 */
    public List<DetailRow> batchDetail(long batchId) {
        List<DetailRow> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT r.day, g.name, st.code, sz.name, r.cnt, sz.id FROM record r"
                        + " JOIN size sz ON sz.id=r.szid"
                        + " JOIN style st ON st.id=sz.stid"
                        + " JOIN grp g ON g.id=st.gid"
                        + " WHERE r.batch_id=? AND r.cnt>0"
                        + " ORDER BY r.day DESC, g.sort, st.sort, sz.sort",
                new String[]{String.valueOf(batchId)});
        while (c.moveToNext()) {
            DetailRow d = new DetailRow();
            d.day = c.getString(0);
            d.group = c.getString(1);
            d.code = c.getString(2);
            d.size = c.getString(3);
            d.cnt = c.getInt(4);
            d.szid = c.getLong(5);
            out.add(d);
        }
        c.close();
        return out;
    }

    /** 是否存在任何一笔有效记录（导出入口用来决定要不要给导）。 */
    public boolean hasAnyRecord() {
        return exists("SELECT COUNT(*) FROM record WHERE cnt>0");
    }

    /** 导出用：所有期的每一笔，按 期 → 日期 → 组 → 款式 → 尺码 排好，带期名和款式名。 */
    public List<DetailRow> allDetails() {
        List<DetailRow> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT b.name, r.day, g.name, st.code, st.name, sz.name, r.cnt, sz.id"
                        + " FROM record r"
                        + " JOIN size sz ON sz.id=r.szid"
                        + " JOIN style st ON st.id=sz.stid"
                        + " JOIN grp g ON g.id=st.gid"
                        + " JOIN batch b ON b.id=r.batch_id"
                        + " WHERE r.cnt>0"
                        + " ORDER BY b.start_day ASC, b.id ASC, r.day ASC, g.sort, st.sort, sz.sort",
                null);
        while (c.moveToNext()) {
            DetailRow d = new DetailRow();
            d.batchName = c.getString(0);
            d.day = c.getString(1);
            d.group = c.getString(2);
            d.code = c.getString(3);
            d.styleName = c.getString(4);
            d.size = c.getString(5);
            d.cnt = c.getInt(6);
            d.szid = c.getLong(7);
            out.add(d);
        }
        c.close();
        return out;
    }

    // ------------------------------------------------------------ 读取

    /** 一次性把全部组/款式/尺码读出来，避免逐级查询。 */
    public List<Group> loadAll() {
        SQLiteDatabase d = getReadableDatabase();
        List<Group> groups = new ArrayList<>();
        Map<Long, Group> gById = new HashMap<>();
        Map<Long, Style> sById = new HashMap<>();

        Cursor c = d.rawQuery("SELECT id,name FROM grp ORDER BY sort,id", null);
        while (c.moveToNext()) {
            Group g = new Group(c.getLong(0), c.getString(1));
            groups.add(g);
            gById.put(g.id, g);
        }
        c.close();

        c = d.rawQuery("SELECT id,gid,code,name FROM style ORDER BY sort,id", null);
        while (c.moveToNext()) {
            Style s = new Style(c.getLong(0), c.getString(2), c.getString(3));
            Group g = gById.get(c.getLong(1));
            if (g != null) {
                g.styles.add(s);
                sById.put(s.id, s);
            }
        }
        c.close();

        c = d.rawQuery("SELECT id,stid,name FROM size ORDER BY sort,id", null);
        while (c.moveToNext()) {
            Style s = sById.get(c.getLong(1));
            if (s != null) s.sizes.add(new Size(c.getLong(0), c.getString(2)));
        }
        c.close();

        return groups;
    }

    /**
     * 某一期**全部**数据的每尺码合计，不加日期条件。
     * 统计「本期」必须走这个：补录可以把一笔账记到建期日之前，
     * 若按「建期日~今天」去卡区间，那些补录的账会被漏掉。
     */
    public Map<Long, Long> sizeCountsInBatch(long batchId) {
        Map<Long, Long> m = new HashMap<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT szid, SUM(cnt) FROM record WHERE batch_id=? GROUP BY szid",
                new String[]{String.valueOf(batchId)});
        // 必须 getLong：SUM 在 SQLite 里是 64 位，getInt 会把跨日累计截断成负数
        while (c.moveToNext()) m.put(c.getLong(0), c.getLong(1));
        c.close();
        return m;
    }

    /** 某一期里、某区间内每个尺码的件数合计：sizeId -> cnt（跨天累加，必须用 long）。 */
    public Map<Long, Long> sizeCounts(long batchId, String from, String to) {
        Map<Long, Long> m = new HashMap<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT szid, SUM(cnt) FROM record"
                        + " WHERE batch_id=? AND day>=? AND day<=? GROUP BY szid",
                new String[]{String.valueOf(batchId), from, to});
        while (c.moveToNext()) m.put(c.getLong(0), c.getLong(1));
        c.close();
        return m;
    }

    /**
     * 计数页刷新要的四种口径，一次扫表全拿回来：sizeId -> [当日, 本周, 本月, 本期累计]。
     * <p>
     * 以前是 4 条独立 SELECT（当日 / 本周 / 本月 / 本期总数），每按一次加减都要跑一遍；
     * 这里用 SUM(CASE WHEN ...) 把四种口径压进一次扫描，刷新由约 4 次查询降到 1 次。
     * 本期累计是按尺码汇总后相加，等同于整期的 SUM(cnt)，不会漏掉结构里已经删掉的老尺码的账。
     * <p>
     * 四个数一律是 long：本周 / 本月 / 本期都是**跨天累加**，
     * 每天各自封顶在 int 不代表加起来不溢出（今天 2147483647 + 昨天 1 就超了）。
     * SQLite 的 SUM 本来就是 64 位，用 getInt 读等于自己把它截断成负数。
     */
    public Map<Long, long[]> sizeStats(long batchId, String day,
                                       String weekFrom, String weekTo,
                                       String monthFrom, String monthTo) {
        Map<Long, long[]> m = new HashMap<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT szid,"
                        + " SUM(CASE WHEN day=? THEN cnt ELSE 0 END),"
                        + " SUM(CASE WHEN day>=? AND day<=? THEN cnt ELSE 0 END),"
                        + " SUM(CASE WHEN day>=? AND day<=? THEN cnt ELSE 0 END),"
                        + " IFNULL(SUM(cnt),0)"
                        + " FROM record WHERE batch_id=? GROUP BY szid",
                new String[]{day, weekFrom, weekTo, monthFrom, monthTo,
                        String.valueOf(batchId)});
        while (c.moveToNext()) {
            m.put(c.getLong(0), new long[]{c.getLong(1), c.getLong(2), c.getLong(3), c.getLong(4)});
        }
        c.close();
        return m;
    }

    /**
     * 某一期里、某尺码某天的件数。
     * 必须带期号：同一天可能横跨两期（当天先记了一些、然后又开了新计数），
     * 不带期号去 SUM 会把两期的数加在一起，再写回其中一期，账就翻倍了。
     */
    public int countOf(long batchId, long sizeId, String day) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT IFNULL(SUM(cnt),0) FROM record WHERE batch_id=? AND szid=? AND day=?",
                new String[]{String.valueOf(batchId), String.valueOf(sizeId), day});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    // ------------------------------------------------------------ 计数

    /**
     * 往**指定的一期**里增减某尺码某天的件数，结果不会小于 0。
     * <p>
     * 写入一律走这个带期号的重载：同一天可能横跨两期（当天先记了几笔、又开了新计数），
     * 「该写哪一期」是调用方才知道的事，不能让数据层自己猜 —— 猜错就是把账记到别的期上。
     *
     * @return true 表示已落库；false 表示加上去会超过 {@link #MAX_COUNT}，已经拒绝写入
     */
    public boolean addCount(long batchId, long sizeId, String day, int delta) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            // 读和写必须锁在同一期上。
            // 先按 long 相加：直接写 countOf()+delta 会在到顶那一下溢出成负数，
            // 负数会被 writeCount 当成「清零」把整条记录删掉。
            long next = (long) countOf(batchId, sizeId, day) + delta;
            if (next > MAX_COUNT) return false;
            writeCount(d, batchId, sizeId, day, (int) next);
            d.setTransactionSuccessful();
            return true;
        } finally {
            d.endTransaction();
        }
    }

    /**
     * 便捷版：按日期自动归期，落到「建期日 ≤ 这一天」里最新的一期。
     * 只适合调用方确实拿不到期号的场合；界面里能用 {@link #batchIdOf(String)} 定期号的，
     * 请直接调带期号的那个重载。
     */
    public boolean addCount(long sizeId, String day, int delta) {
        return addCount(batchIdOf(day), sizeId, day, delta);
    }

    /**
     * 把**指定一期**里某尺码某天的件数直接设为 n。
     * 历史页「改这一期当天的记录」就是靠它 —— 不带期号的话只会改到最新那一期。
     */
    public void setCount(long batchId, long sizeId, String day, int n) {
        // 与 addCount 的 MAX_COUNT 保护对齐：负数一旦漏进来会被 writeCount 当成「清零」删账，
        // 界面看起来像保存成功、账却没了，所以在数据层直接拒绝。
        if (n < 0) {
            throw new IllegalArgumentException("件数不能小于 0");
        }
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            writeCount(d, batchId, sizeId, day, n);
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    /** 便捷版：按日期自动归期，落到「建期日 ≤ 这一天」里最新的一期。 */
    public void setCount(long sizeId, String day, int n) {
        setCount(batchIdOf(day), sizeId, day, n);
    }

    /**
     * 落库。件数 ≤ 0 时不保留行（顺手把旧行删掉），
     * 这样 record 里只存在真正计过数的账，区间求和与「最早记录」都不受 0 行干扰。
     */
    private void writeCount(SQLiteDatabase d, long batchId, long sizeId, String day, int n) {
        if (n <= 0) {
            // 只清掉这一期的这一行。若按 (szid, day) 删，会把别的期同一天的账一起删掉。
            d.delete("record", "batch_id=? AND szid=? AND day=?",
                    new String[]{String.valueOf(batchId), String.valueOf(sizeId), day});
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("batch_id", batchId);
        cv.put("szid", sizeId);
        cv.put("day", day);
        cv.put("cnt", n);
        // replaceOrThrow = CONFLICT_REPLACE + 失败就抛。写账失败绝不能静默。
        d.replaceOrThrow("record", null, cv);
        // 当前期在回拨后的今天实际记过账，就接住这个起点；明天补录同一天仍归这一期。
        // 历史补录和旧期编辑不改起点；与记账共用事务，保存失败时一起回滚。
        if (Dates.isToday(day)) {
            d.execSQL("UPDATE batch SET start_day=? WHERE id=? AND start_day>?"
                            + " AND id=(SELECT MAX(id) FROM batch)",
                    new Object[]{day, batchId, day});
        }
    }

    // ------------------------------------------------------------ 组

    /**
     * 新建分组。重名在这里直接拒绝 —— 界面也会先拦一道并给出更友好的提示，
     * 但唯一性不能只靠某个调用方记得检查。
     *
     * @throws IllegalArgumentException 名字已被占用
     */
    public long addGroup(String name) {
        if (name != null && groupNameTaken(name, -1)) {
            throw new IllegalArgumentException("分组名「" + name + "」已存在");
        }
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        cv.put("sort", nextSort("grp", ""));
        return getWritableDatabase().insertOrThrow("grp", null, cv);
    }

    /**
     * 重命名分组。改名撞到别的分组同样拒绝（改回自己原来的名字不算重名）。
     *
     * @throws IllegalArgumentException 名字已被别的分组占用
     */
    public void renameGroup(long id, String name) {
        if (name != null && groupNameTaken(name, id)) {
            throw new IllegalArgumentException("分组名「" + name + "」已存在");
        }
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        getWritableDatabase().update("grp", cv, "id=?", new String[]{String.valueOf(id)});
    }

    /**
     * 删分组（连同款式、尺码）。**只要下面记过账就整体拒绝**，一条账都不动。
     * <p>
     * 保护写在这里而不是只写在界面上：界面只是「先问一句」，真正的安全底线得由数据层守，
     * 否则换个调用方（脚本、以后的批量操作）就能绕过，历史账目会跟着被物理删掉。
     *
     * @return true 删掉了；false 表示有计数记录，拒绝删除
     */
    public boolean deleteGroup(long id) {
        if (groupHasRecords(id)) return false;
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            for (Long stid : ids("SELECT id FROM style WHERE gid=?", String.valueOf(id))) {
                deleteStyleInner(d, stid);
            }
            d.delete("grp", "id=?", new String[]{String.valueOf(id)});
            d.setTransactionSuccessful();
            return true;
        } finally {
            d.endTransaction();
        }
    }

    // ------------------------------------------------------------ 款式

    public long addStyle(long gid, String code, String name, String[] defaultSizes) {
        // 与 addGroup 同理：同组货号唯一不能只靠界面先拦一道
        if (code != null && styleCodeTaken(gid, code, -1)) {
            throw new IllegalArgumentException("同组里货号「" + code + "」已存在");
        }
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            long sid = insertStyle(d, gid, code, name, nextSort("style", "WHERE gid=" + gid));
            if (defaultSizes != null) {
                int i = 1;
                for (String s : defaultSizes) {
                    if (s != null && !s.trim().isEmpty()) insertSize(d, sid, s.trim(), i++);
                }
            }
            d.setTransactionSuccessful();
            return sid;
        } finally {
            d.endTransaction();
        }
    }

    /**
     * 改款式。货号撞到同组别的款式同样在数据层拒绝（改回自己原来的货号不算重名）。
     *
     * @throws IllegalArgumentException 货号已被同组别的款式占用
     */
    public void updateStyle(long id, String code, String name) {
        long gid = longIdOf("SELECT gid FROM style WHERE id=?", String.valueOf(id));
        if (code != null && gid >= 0 && styleCodeTaken(gid, code, id)) {
            throw new IllegalArgumentException("同组里货号「" + code + "」已存在");
        }
        ContentValues cv = new ContentValues();
        cv.put("code", code);
        cv.put("name", name);
        getWritableDatabase().update("style", cv, "id=?", new String[]{String.valueOf(id)});
    }

    /**
     * 删款式（连同尺码）。记过账就整体拒绝。
     *
     * @return true 删掉了；false 表示有计数记录，拒绝删除
     */
    public boolean deleteStyle(long id) {
        if (styleHasRecords(id)) return false;
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            deleteStyleInner(d, id);
            d.setTransactionSuccessful();
            return true;
        } finally {
            d.endTransaction();
        }
    }

    /** 内部用：只在已确认该款式下没有账目时调用。 */
    private void deleteStyleInner(SQLiteDatabase d, long styleId) {
        for (Long szid : idsIn(d, "SELECT id FROM size WHERE stid=?", String.valueOf(styleId))) {
            d.delete("record", "szid=?", new String[]{String.valueOf(szid)});
        }
        d.delete("size", "stid=?", new String[]{String.valueOf(styleId)});
        d.delete("style", "id=?", new String[]{String.valueOf(styleId)});
    }

    // ------------------------------------------------------------ 尺码

    /**
     * 加尺码。同款式下重名在数据层直接拒绝，理由同 {@link #addGroup}。
     *
     * @throws IllegalArgumentException 同款下已有同名尺码
     */
    public long addSize(long stid, String name) {
        if (name != null && sizeNameTaken(stid, name, -1)) {
            throw new IllegalArgumentException("这款已有尺码「" + name + "」");
        }
        return insertSize(getWritableDatabase(), stid, name, nextSort("size", "WHERE stid=" + stid));
    }

    /**
     * 重命名尺码。撞到同款别的尺码同样拒绝（改回自己原来的名字不算重名）。
     *
     * @throws IllegalArgumentException 名字已被同款别的尺码占用
     */
    public void renameSize(long id, String name) {
        long stid = longIdOf("SELECT stid FROM size WHERE id=?", String.valueOf(id));
        if (name != null && stid >= 0 && sizeNameTaken(stid, name, id)) {
            throw new IllegalArgumentException("这款已有尺码「" + name + "」");
        }
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        getWritableDatabase().update("size", cv, "id=?", new String[]{String.valueOf(id)});
    }

    /**
     * 删尺码。记过账就拒绝。
     *
     * @return true 删掉了；false 表示有计数记录，拒绝删除
     */
    public boolean deleteSize(long id) {
        if (sizeHasRecords(id)) return false;
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("record", "szid=?", new String[]{String.valueOf(id)});
            d.delete("size", "id=?", new String[]{String.valueOf(id)});
            d.setTransactionSuccessful();
            return true;
        } finally {
            d.endTransaction();
        }
    }

    // ------------------------------------------------------------ 删除保护

    /**
     * 分组下是否已经记过账（含任意款式、任意尺码、任意一期）。
     * 记过账的分组一旦物理删除，历史里那一笔就跟着没了，所以宁可挡住不让删、只允许改名。
     */
    public boolean groupHasRecords(long gid) {
        return exists("SELECT COUNT(*) FROM record r"
                + " JOIN size sz ON sz.id=r.szid"
                + " JOIN style st ON st.id=sz.stid"
                + " WHERE st.gid=? AND r.cnt>0", String.valueOf(gid));
    }

    /** 款式下是否已经记过账。 */
    public boolean styleHasRecords(long stid) {
        return exists("SELECT COUNT(*) FROM record r"
                + " JOIN size sz ON sz.id=r.szid"
                + " WHERE sz.stid=? AND r.cnt>0", String.valueOf(stid));
    }

    /** 尺码是否已经记过账。 */
    public boolean sizeHasRecords(long szid) {
        return exists("SELECT COUNT(*) FROM record WHERE szid=? AND cnt>0", String.valueOf(szid));
    }

    // ------------------------------------------------------------ 重名校验

    /**
     * 是否已有同名分组。分组是顶层容器，计数页的分组芯片、统计、历史、CSV 里都只显示名字，
     * 重名之后用户根本分不清哪一行是哪个组 —— 货号、尺码、期名都挡了重名，分组也得挡。
     *
     * @param excludeGroupId 排除自己（重命名时传自己的 id），无需排除传 -1
     */
    public boolean groupNameTaken(String name, long excludeGroupId) {
        return exists("SELECT COUNT(*) FROM grp WHERE name=? AND id<>?",
                name, String.valueOf(excludeGroupId));
    }

    /**
     * 同一款式下是否已有同名尺码。两个同名尺码在计数页长得一模一样，
     * 用户分不清该点哪一行，统计也会变成两笔同名的账，所以必须挡住。
     *
     * @param excludeSizeId 排除自己（重命名时传自己的 id），无需排除传 -1
     */
    public boolean sizeNameTaken(long styleId, String name, long excludeSizeId) {
        return exists("SELECT COUNT(*) FROM size WHERE stid=? AND name=? AND id<>?",
                String.valueOf(styleId), name, String.valueOf(excludeSizeId));
    }

    /**
     * 同一分组下是否已有同货号的款式。货号是这一款衣服的身份，
     * 同组内重复会让「哪一款多少件」无法区分。
     *
     * @param excludeStyleId 排除自己（编辑时传自己的 id），无需排除传 -1
     */
    public boolean styleCodeTaken(long gid, String code, long excludeStyleId) {
        return exists("SELECT COUNT(*) FROM style WHERE gid=? AND code=? AND id<>?",
                String.valueOf(gid), code, String.valueOf(excludeStyleId));
    }

    private boolean exists(String sql, String... args) {
        Cursor c = getReadableDatabase().rawQuery(sql, args);
        boolean yes = c.moveToFirst() && c.getInt(0) > 0;
        c.close();
        return yes;
    }

    // ------------------------------------------------------------ 内部

    private long insertStyle(SQLiteDatabase d, long gid, String code, String name, int sort) {
        ContentValues cv = new ContentValues();
        cv.put("gid", gid);
        cv.put("code", code);
        cv.put("name", name == null ? "" : name);
        cv.put("sort", sort);
        return d.insertOrThrow("style", null, cv);
    }

    private long insertSize(SQLiteDatabase d, long stid, String name, int sort) {
        ContentValues cv = new ContentValues();
        cv.put("stid", stid);
        cv.put("name", name);
        cv.put("sort", sort);
        return d.insertOrThrow("size", null, cv);
    }

    private int nextSort(String table, String where) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT IFNULL(MAX(sort),0)+1 FROM " + table + " " + where, null);
        int n = c.moveToFirst() ? c.getInt(0) : 1;
        c.close();
        return n;
    }

    private List<Long> ids(String sql, String arg) {
        return idsIn(getReadableDatabase(), sql, arg);
    }

    /** 单值查询：查一行的某个 id 列；查不到返回 -1。 */
    private long longIdOf(String sql, String arg) {
        Cursor c = getReadableDatabase().rawQuery(sql, new String[]{arg});
        long v = c.moveToFirst() ? c.getLong(0) : -1;
        c.close();
        return v;
    }

    private List<Long> idsIn(SQLiteDatabase d, String sql, String arg) {
        List<Long> out = new ArrayList<>();
        Cursor c = d.rawQuery(sql, new String[]{arg});
        while (c.moveToNext()) out.add(c.getLong(0));
        c.close();
        return out;
    }
}
