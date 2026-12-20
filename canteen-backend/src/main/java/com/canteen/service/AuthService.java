package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.entity.CanteenUser;
import com.canteen.mapper.CanteenUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

/**
 * 登录认证服务：账号来自 canteen_user 表，密码以「canteen$ + SHA-256」存储。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String SECRET = "canteen-diet-jwt-secret-2026";

    private final CanteenUserMapper userMapper;

    public Map<String, Object> login(String username, String password) {
        if (username == null || password == null) {
            throw new BizException(400, "用户名和密码不能为空");
        }
        CanteenUser user = findByUsername(username);
        if (user == null || !passwordHash(password).equals(user.getPassword())) {
            throw new BizException(401, "用户名或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(403, "账号已停用，请联系管理员");
        }
        return Map.of(
                "token", sign(username),
                "username", username,
                "roleName", roleName(user.getRole()),
                "role", user.getRole(),
                "realName", user.getRealName() == null ? "" : user.getRealName());
    }

    public CanteenUser findByUsername(String username) {
        return userMapper.selectOne(new LambdaQueryWrapper<CanteenUser>()
                .eq(CanteenUser::getUsername, username));
    }

    /** 校验 Token 并返回仍处于启用状态的用户；账号被停用后 Token 立即失效。 */
    public CanteenUser parseToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String[] parts = token.split("\\.");
        if (parts.length != 2) {
            return null;
        }
        try {
            String username = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            if (!constantEquals(parts[1], signature(username))) {
                return null;
            }
            CanteenUser user = findByUsername(username);
            if (user == null || user.getStatus() == null || user.getStatus() != 1) {
                return null;
            }
            return user;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static String passwordHash(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(("canteen$" + raw).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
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
        return MessageDigest.isEqual(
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
