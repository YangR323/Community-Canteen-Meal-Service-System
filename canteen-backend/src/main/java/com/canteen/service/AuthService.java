package com.canteen.service;

import com.canteen.common.BizException;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

@Service
public class AuthService {

    private static final String SECRET = "canteen-diet-jwt-secret-2026";
    private static final Map<String, String> ACCOUNTS = Map.of(
            "admin", "123456",
            "nutrition", "123456",
            "kitchen", "123456",
            "resident", "123456");
    private static final Map<String, String> ROLES = Map.of(
            "admin", "ADMIN",
            "nutrition", "NUTRITIONIST",
            "kitchen", "KITCHEN",
            "resident", "RESIDENT");

    public Map<String, Object> login(String username, String password) {
        if (!ACCOUNTS.containsKey(username) || !ACCOUNTS.get(username).equals(password)) {
            throw new BizException(401, "用户名或密码错误");
        }
        return Map.of(
                "token", sign(username),
                "username", username,
                "role", ROLES.get(username),
                "roleName", roleName(ROLES.get(username)));
    }

    public String parseToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String[] parts = token.split("\\.");
        if (parts.length != 2) {
            return null;
        }
        try {
            String user = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            if (ACCOUNTS.containsKey(user) && constantEquals(parts[1], signature(user))) {
                return user;
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    public String roleOf(String username) {
        return ROLES.getOrDefault(username, "GUEST");
    }

    private String sign(String user) {
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(user.getBytes(StandardCharsets.UTF_8));
        return payload + "." + signature(user);
    }

    private String signature(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean constantEquals(String a, String b) {
        return java.security.MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private String roleName(String role) {
        return switch (role) {
            case "ADMIN" -> "社区管理员";
            case "NUTRITIONIST" -> "营养师";
            case "KITCHEN" -> "食堂厨师";
            case "RESIDENT" -> "居民";
            default -> "访客";
        };
    }
}
