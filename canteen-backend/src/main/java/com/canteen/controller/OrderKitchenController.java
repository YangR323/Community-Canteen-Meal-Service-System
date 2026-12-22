package com.canteen.controller;

import com.canteen.common.BizException;
import com.canteen.common.R;
import com.canteen.dto.OrderReq;
import com.canteen.entity.Order;
import com.canteen.service.OrderService;
import com.canteen.service.ReviewService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/order")
@RequiredArgsConstructor
public class OrderKitchenController {

    private final OrderService service;
    private final ReviewService reviewService;

    @GetMapping
    public R<List<Order>> list(@RequestParam(required = false) String status,
                               @RequestParam(required = false)
                               @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                               @RequestParam(required = false) String mealType,
                               @RequestParam(required = false) Long residentId,
                               HttpServletRequest request) {
        // 居民只能查看本人订单，忽略前端传入的 residentId/其他筛选
        if ("RESIDENT".equals(currentRole(request))) {
            Long own = currentResidentId(request);
            if (own == null) {
                return R.ok(List.of());
            }
            return R.ok(reviewService.decorateForResident(service.list(status, mealDate, own, mealType), own));
        }
        return R.ok(service.list(status, mealDate, residentId, mealType));
    }

    @GetMapping("/{id}")
    public R<Order> get(@PathVariable Long id, HttpServletRequest request) {
        Order order = service.get(id);
        ensureOwnOrder(order, request);
        return R.ok(order);
    }

    @PostMapping
    public R<Order> create(@RequestBody OrderReq req, HttpServletRequest request) {
        // 居民下单强制使用账号绑定的居民档案，不能替他人订餐
        if ("RESIDENT".equals(currentRole(request))) {
            Long own = currentResidentId(request);
            if (own == null) {
                throw new BizException(403, "当前账号未关联居民档案，请联系管理员");
            }
            req.setResidentId(own);
        }
        return R.ok(service.create(req));
    }

    /** 修改订餐：仅管理员可修改 CREATED 状态订单（拦截器同时限制其他角色）。 */
    @PutMapping("/{id}")
    public R<Order> update(@PathVariable Long id, @RequestBody OrderReq req, HttpServletRequest request) {
        return R.ok(service.update(id, req, currentUser(request)));
    }

    @PostMapping("/{id}/cancel")
    public R<Void> cancel(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                          HttpServletRequest request) {
        Order order = service.get(id);
        ensureOwnOrder(order, request);
        service.cancel(id, body == null ? null : body.get("reason"), currentUser(request));
        return R.ok();
    }

    @PostMapping("/{id}/advance")
    public R<Void> advance(@PathVariable Long id, @RequestBody Map<String, String> body, HttpServletRequest request) {
        service.advance(id, body.get("status"), currentUser(request), body.get("opinion"));
        return R.ok();
    }

    /** 居民只能操作本人的订单；管理员/厨师按角色权限放行。 */
    private void ensureOwnOrder(Order order, HttpServletRequest request) {
        if ("RESIDENT".equals(currentRole(request))
                && !Objects.equals(order.getResidentId(), currentResidentId(request))) {
            throw new BizException(403, "仅可查看或操作本人的订单");
        }
    }

    private String currentRole(HttpServletRequest request) {
        Object r = request.getAttribute("currentRole");
        return r == null ? "" : String.valueOf(r);
    }

    private Long currentResidentId(HttpServletRequest request) {
        Object rid = request.getAttribute("currentResidentId");
        return rid == null ? null : ((Number) rid).longValue();
    }

    private String currentUser(HttpServletRequest request) {
        Object u = request.getAttribute("currentUser");
        return u == null ? "system" : String.valueOf(u);
    }
}
