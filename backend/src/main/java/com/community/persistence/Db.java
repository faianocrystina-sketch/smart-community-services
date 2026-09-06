package com.community.persistence;

import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.util.*;

@Repository
public class Db {
    private final DataMapper mapper;
    public Db(DataMapper mapper) { this.mapper = mapper; }
    public static Map<String, Object> params(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }
    public List<Map<String, Object>> list(String sql, Object... pairs) {
        return mapper.select(sql, params(pairs)).stream().map(this::normalize).toList();
    }
    public Map<String, Object> one(String sql, Object... pairs) {
        var rows = list(sql, pairs);
        return rows.isEmpty() ? null : rows.getFirst();
    }
    public int update(String sql, Object... pairs) { return mapper.update(sql, params(pairs)); }
    public long insert(String sql, Object... pairs) {
        var parameters = params(pairs);
        mapper.insert(sql, parameters);
        return ((Number) parameters.get("id")).longValue();
    }
    private Map<String, Object> normalize(Map<String, Object> row) {
        var result = new LinkedHashMap<String, Object>();
        row.forEach((key, value) -> {
            StringBuilder name = new StringBuilder(); boolean upper = false;
            for (char c : key.toCharArray()) {
                if (c == '_') upper = true;
                else { name.append(upper ? Character.toUpperCase(c) : c); upper = false; }
            }
            Object normalized=value instanceof Timestamp ts?ts.toLocalDateTime():
                value instanceof java.sql.Date date?date.toLocalDate():
                value instanceof java.sql.Time time?time.toLocalTime():value;
            result.put(name.toString(),normalized);
        });
        return result;
    }
}
