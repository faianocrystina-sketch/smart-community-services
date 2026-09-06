package com.community.common;

import java.time.LocalDateTime;
import java.util.*;

public final class Input {
    private Input() {}
    public static String text(Map<String, Object> input, String key, int max) {
        Object value = input.get(key);
        if (!(value instanceof String)) throw ApiException.bad(key + " 不能为空");
        String text = ((String) value).trim();
        if (text.isEmpty() || text.length() > max) throw ApiException.bad(key + " 长度应为 1—" + max + " 个字符");
        return text;
    }
    public static String optional(Map<String, Object> input, String key, int max) {
        if (input.get(key) == null || "".equals(input.get(key))) return "";
        return text(input, key, max);
    }
    public static long number(Map<String, Object> input, String key) {
        Object value = input.get(key);
        if (!(value instanceof Number n) || n.doubleValue() != n.longValue() || n.longValue() < 1) throw ApiException.bad(key + " 必须为正整数");
        return n.longValue();
    }
    public static boolean bool(Map<String, Object> input, String key) {
        if (!(input.get(key) instanceof Boolean b)) throw ApiException.bad(key + " 必须为布尔值");
        return b;
    }
    public static String choice(Map<String, Object> input, String key, String... allowed) {
        String value = text(input, key, 30);
        if (!Arrays.asList(allowed).contains(value)) throw ApiException.bad(key + " 取值不正确");
        return value;
    }
    public static LocalDateTime date(Map<String, Object> input, String key) {
        try { return LocalDateTime.parse(text(input, key, 40)); }
        catch (java.time.format.DateTimeParseException e) { throw ApiException.bad(key + " 时间格式不正确"); }
    }
    public static long id(Map<String, Object> row, String key) { return ((Number) row.get(key)).longValue(); }
    public static boolean truth(Object value) { return Boolean.TRUE.equals(value) || (value instanceof Number n && n.intValue() != 0); }
    public static Map<String, Object> required(Map<String, Object> row) { if (row == null) throw ApiException.missing(); return row; }
    public static void changed(int count) { if (count != 1) throw ApiException.conflict("记录已更新，请刷新后重试"); }
}
