package com.community.persistence;

import org.apache.ibatis.annotations.*;
import java.util.List;
import java.util.Map;

/** SQL text is supplied only by application services; all external values are bound parameters. */
public interface DataMapper {
    @SelectProvider(type = Sql.class, method = "statement")
    List<Map<String, Object>> select(@Param("sql") String sql, @Param("p") Map<String, Object> parameters);

    @UpdateProvider(type = Sql.class, method = "statement")
    int update(@Param("sql") String sql, @Param("p") Map<String, Object> parameters);

    @InsertProvider(type = Sql.class, method = "statement")
    @Options(useGeneratedKeys = true, keyProperty = "p.id")
    int insert(@Param("sql") String sql, @Param("p") Map<String, Object> parameters);

    class Sql {
        public static String statement(Map<String, Object> parameters) { return (String) parameters.get("sql"); }
    }
}
