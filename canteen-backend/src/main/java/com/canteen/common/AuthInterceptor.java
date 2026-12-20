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
        String method = request.getMethod().toUpperCase();

        // 仅管理员：账号管理、审计与重试
        if (uri.startsWith("/api/users") || uri.startsWith("/api/stats/audit") || uri.startsWith("/api/stats/retry")) {
            if (!"ADMIN".equals(role)) {
                throw new BizException(403, "无权执行该管理操作");
            }
        }
        // 基础数据：管理员/营养师可读写；居民可读/写居民档案且只读菜品；厨师只读菜品
        if (uri.startsWith("/api/base")) {
            boolean privileged = Set.of("ADMIN", "NUTRITIONIST").contains(role);
            if (!privileged) {
                boolean allowed = false;
                if ("RESIDENT".equals(role)) {
                    allowed = uri.equals("/api/base/residents") && ("GET".equals(method) || "POST".equals(method))
                            || (uri.startsWith("/api/base/dishes") && "GET".equals(method));
                } else if ("KITCHEN".equals(role)) {
                    allowed = uri.startsWith("/api/base/dishes") && "GET".equals(method);
                }
                if (!allowed) {
                    throw new BizException(403, "无权操作基础数据");
                }
            }
        }
        // 统计：管理员/厨师可读；营养师仅导出与模板
        if (uri.startsWith("/api/stats")) {
            boolean export = uri.endsWith("/export") || uri.endsWith("/template");
            boolean kitchenOrAdmin = Set.of("ADMIN", "KITCHEN").contains(role);
            boolean nutritionExport = export && "NUTRITIONIST".equals(role);
            if (!kitchenOrAdmin && !nutritionExport) {
                throw new BizException(403, "无权查看统计");
            }
        }
        // 食谱：厨师/居民只读；发布/撤回仅管理员；确认仅营养师
        if (uri.startsWith("/api/recipe")) {
            boolean readOnly = "GET".equals(method);
            boolean publishOrWithdraw = uri.endsWith("/publish") || uri.endsWith("/withdraw");
            if ("ADMIN".equals(role)) {
                // 管理员可执行全部食谱操作
            } else if ("NUTRITIONIST".equals(role)) {
                if (publishOrWithdraw) {
                    throw new BizException(403, "营养师仅可确认/修改/生成食谱，发布与撤回由管理员执行");
                }
            } else if (!readOnly) {
                throw new BizException(403, "当前角色仅可查看食谱");
            }
        }
        // 订单：营养师只读；居民不可推进厨房状态；厨师不可修改订单
        if (uri.startsWith("/api/order")) {
            boolean write = "POST".equals(method) || "PUT".equals(method);
            if ("NUTRITIONIST".equals(role) && write) {
                throw new BizException(403, "营养师仅可查看订餐");
            }
            if ("RESIDENT".equals(role) && uri.contains("/advance")) {
                throw new BizException(403, "居民无权推进厨房状态");
            }
            if ("KITCHEN".equals(role) && "PUT".equals(method)) {
                throw new BizException(403, "厨师无权修改订单");
            }
        }
        return true;
    }
}
