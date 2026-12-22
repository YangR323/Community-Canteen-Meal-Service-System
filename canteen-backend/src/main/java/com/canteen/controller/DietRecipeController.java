package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.entity.Recipe;
import com.canteen.service.DietPlanService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/recipe")
@RequiredArgsConstructor
public class DietRecipeController {

    private final DietPlanService service;

    @GetMapping
    public R<List<Recipe>> list(@RequestParam(required = false) String status,
                                @RequestParam(required = false)
                                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                @RequestParam(required = false)
                                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                @RequestParam(required = false)
                                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return R.ok(service.list(status, date, startDate, endDate));
    }

    @PostMapping("/generate")
    public R<Recipe> generate(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            body = new java.util.HashMap<>();
        }
        Long tagId = body.get("tagId") == null ? null : ((Number) body.get("tagId")).longValue();
        LocalDate date = body.get("date") == null ? null : LocalDate.parse(String.valueOf(body.get("date")));
        String mealType = body.get("mealType") == null ? null : String.valueOf(body.get("mealType"));
        List<Long> dishIds = parseDishIds(body.get("dishIds"));
        return R.ok(service.generate(tagId, date, mealType, dishIds));
    }

    @PostMapping("/solve")
    public R<List<Long>> solve(@RequestBody Map<String, Object> body) {
        Object raw = body.get("healthTagId");
        if (raw == null) {
            raw = body.get("tagId");
        }
        Long tagId = raw == null ? null : ((Number) raw).longValue();
        return R.ok(service.solve(tagId));
    }

    /** 修改食谱：已发布不允许直接修改。 */
    @PutMapping("/{id}")
    public R<Recipe> update(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body,
                            HttpServletRequest request) {
        LocalDate date = body == null || body.get("date") == null ? null : LocalDate.parse(String.valueOf(body.get("date")));
        LocalDate mealDate = body == null || body.get("mealDate") == null ? null : LocalDate.parse(String.valueOf(body.get("mealDate")));
        String opinion = body == null || body.get("opinion") == null ? null : String.valueOf(body.get("opinion"));
        String recipeName = body == null || body.get("recipeName") == null ? null : String.valueOf(body.get("recipeName"));
        String mealType = body == null || body.get("mealType") == null ? null : String.valueOf(body.get("mealType"));
        List<Long> dishIds = body == null ? new ArrayList<>() : parseDishIds(body.get("dishIds"));
        return R.ok(service.update(id, date != null ? date : mealDate, opinion, currentUser(request), recipeName, mealType, dishIds));
    }

    /** 兼容数组 [1,2] 与逗号分隔字符串 "1,2" 两种菜品ID入参。 */
    private List<Long> parseDishIds(Object raw) {
        List<Long> ids = new ArrayList<>();
        if (raw == null) {
            return ids;
        }
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Number n) {
                    ids.add(n.longValue());
                } else if (o != null && !String.valueOf(o).isBlank()) {
                    ids.add(Long.parseLong(String.valueOf(o).trim()));
                }
            }
        } else if (raw instanceof String s) {
            for (String p : s.split(",")) {
                if (!p.isBlank()) {
                    ids.add(Long.parseLong(p.trim()));
                }
            }
        }
        return ids;
    }

    /** 删除食谱：存在有效订单引用时禁止删除。 */
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        service.delete(id, currentUser(request));
        return R.ok();
    }

    @PostMapping("/{id}/confirm")
    public R<Recipe> confirm(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body,
                             HttpServletRequest request) {
        String opinion = body == null || body.get("opinion") == null ? null : String.valueOf(body.get("opinion"));
        return R.ok(service.confirm(id, opinion, currentUser(request)));
    }

    @PostMapping("/{id}/withdraw")
    public R<Recipe> withdraw(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body,
                              HttpServletRequest request) {
        String opinion = body == null || body.get("opinion") == null ? null : String.valueOf(body.get("opinion"));
        return R.ok(service.revoke(id, opinion, currentUser(request)));
    }

    @PostMapping("/{id}/publish")
    public R<Recipe> publish(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body,
                             HttpServletRequest request) {
        String opinion = body == null || body.get("opinion") == null ? null : String.valueOf(body.get("opinion"));
        return R.ok(service.publish(id, opinion, currentUser(request)));
    }

    private String currentUser(HttpServletRequest request) {
        Object u = request.getAttribute("currentUser");
        return u == null ? "system" : String.valueOf(u);
    }
}
