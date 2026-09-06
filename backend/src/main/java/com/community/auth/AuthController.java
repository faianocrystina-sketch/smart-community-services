package com.community.auth;

import com.community.common.*;
import com.community.persistence.Db;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
    private final Db db; private final Actor actor; private final PasswordEncoder passwords;
    private final SecurityContextRepository contexts; private final HttpSessionCsrfTokenRepository csrf;
    private final String dummyHash;
    public AuthController(Db db, Actor actor, PasswordEncoder passwords, SecurityContextRepository contexts, HttpSessionCsrfTokenRepository csrf) {
        this.db = db; this.actor = actor; this.passwords = passwords; this.contexts = contexts; this.csrf = csrf;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }
    @GetMapping("/health") public Map<String, String> health() { return Map.of("status", "UP"); }
    @GetMapping("/auth/csrf") public Map<String, String> csrf(CsrfToken token) { return Map.of("token", token.getToken(), "headerName", token.getHeaderName()); }
    @PostMapping("/auth/login") public Map<String, Object> login(@RequestBody Map<String, Object> body, HttpServletRequest request, HttpServletResponse response) {
        String username = Input.text(body, "username", 40), password = Input.text(body, "password", 72);
        var user = db.one("SELECT * FROM users WHERE username=#{p.name}", "name", username);
        boolean matches = passwords.matches(password, user == null ? dummyHash : (String) user.get("passwordHash"));
        if (user == null || !matches || !Input.truth(user.get("enabled"))) throw new ApiException(401, "账号或密码错误");
        request.getSession(); request.changeSessionId();
        var principal = new Actor.Principal(Input.id(user, "id"), username, (String) user.get("role"));
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.get("role"))));
        var context = SecurityContextHolder.createEmptyContext(); context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context); contexts.saveContext(context, request, response); csrf.saveToken(null, request, response);
        return publicUser(principal.id());
    }
    @PostMapping("/auth/register") @Transactional public Map<String, String> register(@RequestBody Map<String, Object> body) {
        String username = validUsername(body), password = validPassword(body, "password");
        db.insert("INSERT INTO users(username,password_hash,display_name,phone,role) VALUES(#{p.username},#{p.password},#{p.name},#{p.phone},'RESIDENT')",
            "username", username, "password", passwords.encode(password), "name", Input.text(body, "displayName", 40), "phone", phone(body));
        return Map.of("message", "注册成功，请登录后申请房屋认证");
    }
    @GetMapping("/auth/me") public Map<String, Object> me() { return publicUser(Actor.id(actor.current())); }
    @PostMapping("/auth/logout") public Map<String, String> logout(HttpServletRequest request, HttpServletResponse response) {
        csrf.saveToken(null, request, response); var session = request.getSession(false); if (session != null) session.invalidate();
        SecurityContextHolder.clearContext(); return Map.of("message", "已退出登录");
    }
    @PutMapping("/auth/profile") public Map<String, Object> profile(@RequestBody Map<String, Object> body) {
        long id = Actor.id(actor.current());
        db.update("UPDATE users SET display_name=#{p.name},phone=#{p.phone} WHERE id=#{p.id}", "id", id, "name", Input.text(body,"displayName",40), "phone", phone(body));
        return publicUser(id);
    }
    @PutMapping("/auth/password") public Map<String, String> password(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        long id = Actor.id(actor.current()); var user = db.one("SELECT password_hash FROM users WHERE id=#{p.id}", "id", id);
        if (!passwords.matches(Input.text(body,"oldPassword",72), (String) user.get("passwordHash"))) throw ApiException.bad("原密码不正确");
        db.update("UPDATE users SET password_hash=#{p.hash} WHERE id=#{p.id}", "id", id, "hash", passwords.encode(validPassword(body,"newPassword")));
        return Map.of("message", "密码已更新");
    }
    public Map<String, Object> publicUser(long id) {
        return actor.enrich(db.one("SELECT u.id,u.username,u.display_name,u.phone,u.role,u.enabled,u.house_id,CONCAT(h.building,' · ',h.unit,' · ',h.room) house_label FROM users u LEFT JOIN houses h ON h.id=u.house_id WHERE u.id=#{p.id}", "id", id));
    }
    public static String validUsername(Map<String,Object> body) {
        String name = Input.text(body,"username",40);
        if (!name.matches("[A-Za-z0-9_]{3,40}")) throw ApiException.bad("用户名需为 3—40 位字母、数字或下划线"); return name;
    }
    public static String validPassword(Map<String,Object> body, String key) {
        String password = Input.text(body,key,72);
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72 || password.length() < 8 || !password.matches(".*[A-Za-z].*") || !password.matches(".*[0-9].*")) throw ApiException.bad("密码至少 8 位且包含字母和数字，最多 72 字节");
        return password;
    }
    public static String phone(Map<String,Object> body) {
        String phone = Input.optional(body,"phone",24);
        if (!phone.isBlank() && !phone.matches("[0-9+() -]{5,24}")) throw ApiException.bad("联系电话格式不正确"); return phone;
    }
}
