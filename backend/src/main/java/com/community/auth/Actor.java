package com.community.auth;

import com.community.common.ApiException;
import com.community.common.Input;
import com.community.persistence.Db;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import java.io.Serializable;
import java.util.Map;

@Component
public class Actor {
    public record Principal(long id, String username, String role) implements Serializable {}
    private final Db db;
    public Actor(Db db) { this.db = db; }
    public Map<String, Object> current() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Principal p)) throw new ApiException(401, "请先登录");
        var user = db.one("SELECT id,username,display_name,phone,role,enabled,house_id FROM users WHERE id=#{p.id}", "id", p.id());
        if (user == null || !Input.truth(user.get("enabled"))) throw new ApiException(401, "账号已停用，请联系管理员");
        return user;
    }
    public Map<String, Object> role(String... allowed) {
        var user = current();
        if (!java.util.Arrays.asList(allowed).contains(user.get("role"))) throw ApiException.forbidden();
        return user;
    }
    public Map<String, Object> verified() {
        var user = role("RESIDENT");
        if (user.get("houseId") == null) throw new ApiException(403, "请先完成房屋绑定认证");
        return user;
    }
    public static long id(Map<String, Object> user) { return Input.id(user, "id"); }
}
