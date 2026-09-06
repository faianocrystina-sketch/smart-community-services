package com.community.operations;

import com.community.common.ApiException;

import java.util.*;

public final class Pages {
    private Pages() {}

    public static int offset(int page, int size) {
        if (page < 1 || size < 1 || size > 100 || page > 1000000) throw ApiException.bad("分页参数不正确");
        return (page - 1) * size;
    }

    public static Map<String, Object> of(
            List<Map<String, Object>> items, long total, int page, int size) {
        return Map.of("items", items, "total", total, "page", page, "size", size);
    }
}
