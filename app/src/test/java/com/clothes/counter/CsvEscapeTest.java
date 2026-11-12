package com.clothes.counter;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 导出 CSV 的字段转义测试。
 * <p>
 * 这是导出唯一会被 Excel / Sheets 执行的地方：用户把分组名起成「=1+1」，
 * 导出来的表一打开就会计算公式（CSV 注入）。这组用例把验收数据钉死，
 * 以后谁再动 csv() 都必须过这一关。
 * <p>
 * 纯 JVM 测试：只调 ManageView 的静态方法，不加载 Android 运行时。
 */
public class CsvEscapeTest {

    // ------------------------------------------------------------ 公式注入

    @Test
    public void 危险的公式形态都被加单引号() {
        assertEquals("'=1+1", ManageView.csv("=1+1"));
        assertEquals("'+SUM(A1:A2)", ManageView.csv("+SUM(A1:A2)"));
        assertEquals("'-1+1", ManageView.csv("-1+1"));
        assertEquals("'-A1", ManageView.csv("-A1"));
        assertEquals("'@TEST", ManageView.csv("@TEST"));
    }

    @Test
    public void 纯数字正负号不加前缀_默认尺码名不受污染() {
        // -1/-2/-3 是新建款式自带的默认尺码名，Excel 只会把它们读成数值 -1，
        // 没有注入风险；加前缀会让每份导出的尺码列都变成「'-1」（撇号原样显示）
        assertEquals("-1", ManageView.csv("-1"));
        assertEquals("-2", ManageView.csv("-2"));
        assertEquals("+5", ManageView.csv("+5"));
        assertEquals("-2.5", ManageView.csv("-2.5"));
    }

    @Test
    public void 带符号但不是纯数字的仍然被挡() {
        assertEquals("'-", ManageView.csv("-"));
        assertEquals("'-.", ManageView.csv("-."));
        assertEquals("'-1..2", ManageView.csv("-1..2"));
        assertEquals("'-1e5", ManageView.csv("-1e5"));
    }

    @Test
    public void 只有开头才加前缀中间不误伤() {
        assertEquals("a=1", ManageView.csv("a=1"));
        assertEquals("1-2", ManageView.csv("1-2"));
        assertEquals("x@y", ManageView.csv("x@y"));
    }

    @Test
    public void 公式前缀和常规转义要同时生效() {
        // 以 - 开头又带逗号：既要挡公式，也要按 CSV 规则加引号
        assertEquals("\"'-1,2\"", ManageView.csv("-1,2"));
        assertEquals("\"'=a\"\"b\"", ManageView.csv("=a\"b"));
    }

    // ------------------------------------------------------------ 常规转义

    @Test
    public void 普通中文与数字原样输出() {
        assertEquals("圆领T恤", ManageView.csv("圆领T恤"));
        assertEquals("8123", ManageView.csv("8123"));
        assertEquals("1组", ManageView.csv("1组"));
    }

    @Test
    public void 含逗号时整体加引号不错列() {
        assertEquals("\"1组,2组\"", ManageView.csv("1组,2组"));
    }

    @Test
    public void 含双引号时内部引号翻倍() {
        // 验收数据：衣服,"A"  →  一个单元格，内容仍是 衣服,"A"
        assertEquals("\"衣服,\"\"A\"\"\"", ManageView.csv("衣服,\"A\""));
    }

    @Test
    public void 含换行时整体加引号不断行() {
        assertEquals("\"第一行\n第二行\"", ManageView.csv("第一行\n第二行"));
        assertEquals("\"a\r\nb\"", ManageView.csv("a\r\nb"));
    }

    @Test
    public void 空串与null都返回空字段() {
        assertEquals("", ManageView.csv(null));
        assertEquals("", ManageView.csv(""));
    }

    // ------------------------------------------------------------ 货号文本保真

    @Test
    public void 前导零货号用文本常量保住零() {
        assertEquals("\"=\"\"0123\"\"\"", ManageView.csvCode("0123"));
    }

    @Test
    public void 超过15位的纯数字货号不被科学计数法截断() {
        assertEquals("\"=\"\"1234567890123456\"\"\"",
                ManageView.csvCode("1234567890123456"));
    }

    @Test
    public void 普通货号与空值仍走常规转义() {
        assertEquals("8123", ManageView.csvCode("8123"));
        assertEquals("123456789012345", ManageView.csvCode("123456789012345"));
        // 「-1」是默认尺码名，不走文本常量，也不该被加公式前缀
        assertEquals("-1", ManageView.csvCode("-1"));
        assertEquals("", ManageView.csvCode(null));
        assertEquals("", ManageView.csvCode(""));
    }
}
