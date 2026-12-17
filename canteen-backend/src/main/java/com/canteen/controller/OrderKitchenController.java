package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.dto.OrderReq;
import com.canteen.entity.Order;
import com.canteen.service.OrderService;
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

    @PostMapping
    public R<Order> create(@RequestBody OrderReq req) {
        return R.ok(service.create(req));
    }

    @PostMapping("/{id}/cancel")
    public R<Void> cancel(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        service.cancel(id, body == null ? null : body.get("reason"));
        return R.ok();
    }

    @PostMapping("/{id}/advance")
    public R<Void> advance(@PathVariable Long id, @RequestBody Map<String, String> body) {
        service.advance(id, body.get("status"));
        return R.ok();
    }
}
