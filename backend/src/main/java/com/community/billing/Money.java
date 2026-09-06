package com.community.billing;

import com.community.common.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Money {
    private static final BigDecimal MAX = new BigDecimal("9999999999.99");
    private Money() {}

    public static BigDecimal input(Map<String, Object> body, String key, int scale, boolean signed) {
        Object value = body.get(key);
        if (!(value instanceof String) && !(value instanceof Number)) throw ApiException.bad(key + " 必须为十进制金额或数量");
        try {
            String decimal = value.toString();
            if (decimal.length() > 40) throw new ArithmeticException();
            BigDecimal amount = new BigDecimal(decimal);
            BigDecimal maximum = scale == 3 ? new BigDecimal("999999999.999") : MAX;
            if (amount.abs().compareTo(maximum) > 0 || amount.scale() > 12 || amount.signum() == 0 || (!signed && amount.signum() < 0)) throw new ArithmeticException();
            return amount.setScale(scale, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException error) {
            throw ApiException.bad(key + " 必须为非零" + (signed ? "" : "正") + "十进制数，最多 " + scale + " 位小数");
        }
    }

    public static BigDecimal value(Object value) {
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(String.valueOf(value));
    }

    public static BigDecimal product(BigDecimal price, BigDecimal quantity) {
        BigDecimal result = price.multiply(quantity).setScale(2, RoundingMode.HALF_UP);
        if (result.signum() <= 0 || result.compareTo(MAX) > 0) throw ApiException.bad("计算金额超出允许范围");
        return result;
    }

    public static Map<String, Object> row(Map<String, Object> source) {
        var result = new LinkedHashMap<String, Object>();
        source.forEach((key, value) -> result.put(key, convert(value)));
        return result;
    }

    private static Object convert(Object value) {
        if (value instanceof BigDecimal decimal) return decimal.toPlainString();
        if (value instanceof java.sql.Date date) return date.toLocalDate().toString();
        if (value instanceof Map<?, ?> map) {
            var result = new LinkedHashMap<String, Object>();
            map.forEach((key, item) -> result.put(String.valueOf(key), convert(item)));
            return result;
        }
        if (value instanceof List<?> list) return list.stream().map(Money::convert).toList();
        return value;
    }
}
