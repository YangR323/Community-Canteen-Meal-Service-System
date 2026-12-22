package com.canteen.service;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 四类登录角色的前端页面与页面内操作权限。接口鉴权由 AuthInterceptor 独立执行。
 */
@Service
public class PermissionService {

    public static final String PAGE_BASE = "page:base";
    public static final String PAGE_RECIPE = "page:recipe:view";
    public static final String PAGE_ORDER = "page:order";
    public static final String PAGE_STATS = "page:stats";
    public static final String PAGE_AUDIT = "page:audit";
    public static final String PAGE_USERS = "page:users";
    public static final String PAGE_REVIEWS = "page:reviews";

    public static final String RECIPE_CONFIRM = "recipe:confirm";
    public static final String RECIPE_PUBLISH = "recipe:publish";
    public static final String RECIPE_WITHDRAW = "recipe:withdraw";
    public static final String RECIPE_EDIT = "recipe:edit";
    public static final String RECIPE_GENERATE = "recipe:generate";
    public static final String ORDER_CREATE = "order:create";
    public static final String ORDER_EDIT = "order:edit";
    public static final String ORDER_CANCEL = "order:cancel";
    public static final String ORDER_ADVANCE = "order:advance";
    public static final String STATS_VIEW = "stats:view";
    public static final String STATS_SIMULATE = "stats:simulate";
    public static final String STATS_EXPORT = "stats:export";
    public static final String AUDIT_RETRY = "audit:retry";

    private static final List<String> RECIPE_BASE = List.of(PAGE_RECIPE,
            RECIPE_CONFIRM, RECIPE_PUBLISH, RECIPE_WITHDRAW, RECIPE_EDIT, RECIPE_GENERATE);
    private static final List<String> ORDER_BASE = List.of(PAGE_ORDER,
            ORDER_CREATE, ORDER_EDIT, ORDER_CANCEL, ORDER_ADVANCE);
    private static final List<String> STATS_BASE = List.of(PAGE_STATS,
            STATS_VIEW, STATS_SIMULATE, STATS_EXPORT);

    private static final Map<String, List<String>> ROLE_PERMISSIONS = rolePermissions();

    public List<String> permissions(String role) {
        return ROLE_PERMISSIONS.getOrDefault(role, List.of());
    }

    public String home(String role) {
        List<String> permissions = permissions(role);
        for (String page : List.of(PAGE_BASE, PAGE_RECIPE, PAGE_ORDER, PAGE_STATS, PAGE_REVIEWS, PAGE_AUDIT, PAGE_USERS)) {
            if (permissions.contains(page)) {
                return switch (page) {
                    case PAGE_BASE -> "/base";
                    case PAGE_RECIPE -> "/recipe";
                    case PAGE_ORDER -> "/order";
                    case PAGE_STATS -> "/stats";
                    case PAGE_REVIEWS -> "/reviews";
                    case PAGE_AUDIT -> "/audit";
                    default -> "/users";
                };
            }
        }
        return "/login";
    }

    private static Map<String, List<String>> rolePermissions() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("ADMIN", concat(List.of(PAGE_BASE), RECIPE_BASE, ORDER_BASE, STATS_BASE,
                List.of(PAGE_REVIEWS, PAGE_AUDIT, AUDIT_RETRY, PAGE_USERS)));
        map.put("NUTRITIONIST", concat(List.of(PAGE_BASE), RECIPE_BASE.stream()
                        .filter(p -> !p.equals(RECIPE_PUBLISH) && !p.equals(RECIPE_WITHDRAW)).toList(),
                List.of(PAGE_ORDER)));
        map.put("KITCHEN", concat(List.of(PAGE_RECIPE, PAGE_ORDER, ORDER_ADVANCE), STATS_BASE));
        map.put("RESIDENT", List.of(PAGE_RECIPE, PAGE_ORDER, ORDER_CREATE, ORDER_CANCEL));
        return Map.copyOf(map);
    }

    @SafeVarargs
    private static List<String> concat(List<String>... groups) {
        return java.util.Arrays.stream(groups).flatMap(List::stream).toList();
    }
}
