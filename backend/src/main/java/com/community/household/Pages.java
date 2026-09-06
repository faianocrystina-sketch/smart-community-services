package com.community.household;

import com.community.common.ApiException;
import java.util.List;
import java.util.Map;

public final class Pages {
    private Pages() {}

    public static int offset(int page, int size) {
        if (page < 1 || size < 1 || size > 100 || page > 1_000_000) {
            throw ApiException.bad("分页参数不正确，page 从 1 开始，size 为 1 至 100");
        }
        return (page - 1) * size;
    }

    public static Map<String, Object> result(List<?> items, Number total, int page, int size) {
        return Map.of("items", items, "total", total.longValue(), "page", page, "size", size);
    }
}
