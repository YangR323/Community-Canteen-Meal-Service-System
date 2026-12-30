package com.canteen.common;

import com.canteen.entity.CanteenUser;
import com.canteen.config.AiProperties;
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
    private final AiProperties aiProperties;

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
        request.setAttribute("currentUserId", user.getId());
        request.setAttribute("currentResidentId", user.getResidentId());

        String uri = request.getRequestURI();
        String method = request.getMethod().toUpperCase();

        // [AI-FEATURE-BEGIN]
        // AI辅助：总开关关闭后直接拒绝，不请求Python；启用时按业务角色限制入口。
        if (uri.startsWith("/api/ai")) {
            if (!aiProperties.isEnabled()) {
                throw new BizException(403, "AI辅助功能已关闭");
            }
            boolean admin = "ADMIN".equals(role);
            boolean nutrition = "NUTRITIONIST".equals(role);
            boolean kitchen = "KITCHEN".equals(role);
            boolean resident = "RESIDENT".equals(role);
            boolean recommend = uri.equals("/api/ai/recommend");
            boolean recipeGenerate = uri.equals("/api/ai/recipes/candidates") || uri.equals("/api/ai/recipes/generate");
            boolean forecast = uri.equals("/api/ai/forecast");
            boolean review = uri.equals("/api/ai/review-analysis");
            boolean read = uri.equals("/api/ai/status") || uri.equals("/api/ai/meta");
            if (resident
                    || ((recommend || recipeGenerate) && !(admin || nutrition))
                    || (forecast && !(admin || nutrition || kitchen))
                    || (review && !admin)
                    || (!read && !recommend && !recipeGenerate && !forecast && !review)) {
                throw new BizException(403, "当前角色无权使用该AI辅助功能");
            }
        }
        // [AI-FEATURE-END]

        // 仅管理员：账号管理、审计与重试
        if (uri.startsWith("/api/users") || uri.startsWith("/api/stats/audit") || uri.startsWith("/api/stats/retry")) {
            if (!"ADMIN".equals(role)) {
                throw new BizException(403, "无权执行该管理操作");
            }
        }
        // 基础数据：管理员/营养师可读写；居民不能维护基础数据，仅可读本人居民档案；厨师只读菜品
        if (uri.startsWith("/api/base")) {
            boolean privileged = Set.of("ADMIN", "NUTRITIONIST").contains(role);
            if (!privileged) {
                boolean allowed = false;
                if ("RESIDENT".equals(role)) {
                    allowed = ("/api/base/residents".equals(uri) && "GET".equals(method))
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
        // 订单：营养师只读；厨师仅查看与推进入餐；居民仅查看本人订单、订餐与取消；管理员可执行全部操作
        if (uri.startsWith("/api/order")) {
            boolean post = "POST".equals(method);
            boolean put = "PUT".equals(method);
            if ("NUTRITIONIST".equals(role) && (post || put)) {
                throw new BizException(403, "营养师仅可查看订餐");
            }
            if ("KITCHEN".equals(role)) {
                boolean advance = post && uri.endsWith("/advance");
                if (put || (post && !advance)) {
                    throw new BizException(403, "厨师仅可推进入餐，无权修改订单");
                }
            }
            if ("RESIDENT".equals(role)) {
                boolean create = post && uri.matches("^/api/order/?$");
                boolean cancel = post && uri.endsWith("/cancel");
                if (put) {
                    throw new BizException(403, "居民无权修改订单");
                }
                if (post && !create && !cancel) {
                    throw new BizException(403, "居民仅可订餐、取消和查看自己的订单");
                }
            }
        }
        // 满意度评价：居民仅提交本人评价/看本人评价/看选项；管理员看列表、处理差评；其他角色不可访问
        if (uri.startsWith("/api/reviews")) {
            if (!"ADMIN".equals(role)) {
                if ("RESIDENT".equals(role)) {
                    boolean residentAllowed = ("GET".equals(method)
                            && (uri.equals("/api/reviews/options") || uri.equals("/api/reviews/mine")))
                            || ("POST".equals(method) && uri.matches("^/api/reviews/?$"));
                    if (!residentAllowed) throw new BizException(403, "无权访问该评价功能");
                } else {
                    throw new BizException(403, "无权访问满意度评价管理");
                }
            }
        }
        return true;
    }
}
