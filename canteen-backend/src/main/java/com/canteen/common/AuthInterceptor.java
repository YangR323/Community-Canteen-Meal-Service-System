package com.canteen.common;

import com.canteen.entity.CanteenUser;
import com.canteen.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * JWT 鉴权 + 基于 URL 前缀与角色的访问控制。
 */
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
        CanteenUser user = authService.parseToken(token);
        if (user == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        String role = user.getRole();
        request.setAttribute("currentUser", user.getUsername());
        request.setAttribute("currentRole", role);

        String uri = request.getRequestURI();
        String method = request.getMethod();
        boolean adminOnly = uri.startsWith("/api/users") || uri.startsWith("/api/stats/audit")
                || uri.startsWith("/api/stats/retry");
        if (adminOnly && !"ADMIN".equals(role)) {
            throw new BizException(403, "无权执行该管理操作");
        }
        if (uri.startsWith("/api/base")) {
            boolean residentRead = uri.equals("/api/base/residents") && "GET".equals(method)
                    && "RESIDENT".equals(role);
            boolean dishRead = uri.startsWith("/api/base/dishes") && "GET".equals(method)
                    && ("KITCHEN".equals(role) || "RESIDENT".equals(role));
            boolean residentWrite = uri.equals("/api/base/residents") && "POST".equals(method)
                    && "RESIDENT".equals(role);
            if (!Set.of("ADMIN", "NUTRITIONIST").contains(role) && !residentRead && !dishRead && !residentWrite) {
                throw new BizException(403, "无权操作基础数据");
            }
        }
        if (uri.contains("/stats")) {
            boolean export = uri.endsWith("/export") || uri.endsWith("/template");
            boolean kitchenOrAdmin = Set.of("ADMIN", "KITCHEN").contains(role);
            if (!kitchenOrAdmin && !(export && "NUTRITIONIST".equals(role))) {
                throw new BizException(403, "无权查看统计");
            }
        }
        if (uri.startsWith("/api/recipe")) {
            boolean readOnly = "GET".equals(method) || uri.endsWith("/solve");
            if (("RESIDENT".equals(role) || "KITCHEN".equals(role)) && !readOnly) {
                throw new BizException(403, "当前角色仅可查看或求解食谱");
            }
        }
        if (uri.startsWith("/api/order")) {
            boolean save = "POST".equals(method) || "PUT".equals(method);
            boolean cancel = uri.endsWith("/cancel");
            if ("NUTRITIONIST".equals(role) && (save || cancel)) {
                throw new BizException(403, "营养师仅可查看订餐");
            }
            if ("RESIDENT".equals(role) && uri.endsWith("/advance")) {
                throw new BizException(403, "居民无权推进厨房状态");
            }
        }
        return true;
    }
}
