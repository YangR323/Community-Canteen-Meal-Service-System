package com.canteen.common;

import com.canteen.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService authService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String token = request.getHeader("Authorization");
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
        }
        String username = authService.parseToken(token);
        if (username == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        String role = authService.roleOf(username);
        request.setAttribute("currentUser", username);
        request.setAttribute("currentRole", role);

        String uri = request.getRequestURI();
        if (uri.startsWith("/api/base") && !Set.of("ADMIN", "NUTRITIONIST").contains(role)) {
            throw new BizException(403, "无权操作基础数据");
        }
        if (uri.contains("/stats") && !Set.of("ADMIN", "KITCHEN").contains(role)) {
            throw new BizException(403, "无权查看统计");
        }
        return true;
    }
}
