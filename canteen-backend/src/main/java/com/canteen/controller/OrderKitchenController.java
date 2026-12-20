package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.dto.OrderReq;
import com.canteen.entity.Order;
import com.canteen.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/order")
@RequiredArgsConstructor
public class OrderKitchenController {

    private final OrderService service;

    @GetMapping
    public R<List<Order>> list(@RequestParam(required = false) String status,
                               @RequestParam(required = false)
                               @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                               @RequestParam(required = false) Long residentId) {
        return R.ok(service.list(status, mealDate, residentId));
    }

    @GetMapping("/{id}")
    public R<Order> get(@PathVariable Long id) {
        return R.ok(service.get(id));
    }

    @PostMapping
    public R<Order> create(@RequestBody OrderReq req) {
        return R.ok(service.create(req));
    }

    /** 修改订餐：仅 CREATED 状态允许修改食谱/份数/配送地址，并重校验营养、忌口、预算。 */
    @PutMapping("/{id}")
    public R<Order> update(@PathVariable Long id, @RequestBody OrderReq req, HttpServletRequest request) {
        return R.ok(service.update(id, req, currentUser(request)));
    }

    @PostMapping("/{id}/cancel")
    public R<Void> cancel(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                          HttpServletRequest request) {
        service.cancel(id, body == null ? null : body.get("reason"), currentUser(request));
        return R.ok();
    }

    @PostMapping("/{id}/advance")
    public R<Void> advance(@PathVariable Long id, @RequestBody Map<String, String> body, HttpServletRequest request) {
        service.advance(id, body.get("status"), currentUser(request), body.get("opinion"));
        return R.ok();
    }

    private String currentUser(HttpServletRequest request) {
        Object u = request.getAttribute("currentUser");
        return u == null ? "system" : String.valueOf(u);
    }
}
