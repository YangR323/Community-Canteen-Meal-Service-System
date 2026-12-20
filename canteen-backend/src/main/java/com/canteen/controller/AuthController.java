package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.service.AuthService;
import com.canteen.service.UserAccountService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final UserAccountService userAccountService;

    @PostMapping("/login")
    public R<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        return R.ok(authService.login(body.get("username"), body.get("password")));
    }

    /** 公开注册：居民角色直接创建账号；营养师/厨师/管理员只能提交待审核申请。 */
    @PostMapping("/register")
    public R<Map<String, Object>> register(@RequestBody Map<String, String> body) {
        return R.ok(userAccountService.register(body));
    }

    @GetMapping("/me")
    public R<Map<String, Object>> current(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
        return R.ok(authService.currentUser(token));
    }
}
