package com.canteen.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.canteen.common.BizException;
import com.canteen.config.AiProperties;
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
import java.util.List;
import java.util.Map;

/**
 * 登录认证服务：账号来自 canteen_user 表，密码以「canteen$ + SHA-256」存储。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String SECRET = "canteen-diet-jwt-secret-2026";

    private final CanteenUserMapper userMapper;
    private final PermissionService permissionService;
    private final AiProperties aiProperties;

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
        return userInfo(user, sign(username));
    }

    /** 当前会话的角色与权限始终以数据库中的账号状态和角色为准。 */
    public Map<String, Object> currentUser(String token) {
        CanteenUser user = parseToken(token);
        if (user == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        return userInfo(user, null);
    }

    public String getHome(CanteenUser user) {
        return permissionService.home(user.getRole());
    }

    public List<String> getPermissions(CanteenUser user) {
        return permissionService.permissions(user.getRole());
    }

    private Map<String, Object> userInfo(CanteenUser user, String token) {
        String role = user.getRole();
        Map<String, Object> info = new java.util.LinkedHashMap<>();
        info.put("userId", user.getId());
        info.put("token", token);
        info.put("username", user.getUsername());
        info.put("realName", user.getRealName() == null ? "" : user.getRealName());
        info.put("roleName", roleName(role));
        info.put("role", role);
        info.put("residentId", user.getResidentId());
        info.put("permissions", permissionService.permissions(role));
        info.put("home", permissionService.home(role));
        // [AI-FEATURE-BEGIN]
        info.put("aiEnabled", aiProperties.isEnabled());
        // [AI-FEATURE-END]
        if (token == null) {
            info.remove("token");
        }
        return info;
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

    public static String roleName(String role) {
        return switch (role) {
            case "ADMIN" -> "社区管理员";
            case "NUTRITIONIST" -> "营养师";
            case "KITCHEN" -> "食堂厨师";
            case "RESIDENT" -> "居民";
            default -> "访客";
        };
    }
}
