package com.community.auth;

import com.community.common.ApiException;
import com.community.common.Input;
import org.springframework.stereotype.Component;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

/** Shared job-permission boundary. Resident ownership must be checked separately. */
@Component
public class Access {
    public static final Set<String> PERMISSIONS = Set.of("FINANCE", "INSPECTION", "RESOURCE", "DISPATCH");
    private final Actor actor;

    public Access(Actor actor) {
        this.actor = actor;
    }

    public Map<String, Object> require(String permission) {
        var user = actor.current();
        if (!has(user, permission)) throw ApiException.forbidden();
        return user;
    }

    public boolean has(Map<String, Object> user, String permission) {
        if (user == null || !PERMISSIONS.contains(permission) || !Input.truth(user.get("enabled"))) return false;
        if ("ADMIN".equals(user.get("role"))) return true;
        return "STAFF".equals(user.get("role"))
            && user.get("permissions") instanceof Collection<?> permissions
            && permissions.contains(permission);
    }
}
