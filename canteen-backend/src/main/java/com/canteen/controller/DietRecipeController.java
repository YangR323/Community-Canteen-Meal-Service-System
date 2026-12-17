package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.dto.DietSolveReq;
import com.canteen.entity.Recipe;
import com.canteen.service.DietPlanService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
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
                                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return R.ok(service.list(status, date));
    }

    @PostMapping("/solve")
    public R<List<Integer>> solve(@RequestBody DietSolveReq req) {
        return R.ok(service.solve(req));
    }

    @PostMapping("/generate")
    public R<Recipe> generate(@RequestBody Map<String, Object> body) {
        Long tagId = body.get("tagId") == null ? null : ((Number) body.get("tagId")).longValue();
        LocalDate date = body.get("date") == null ? null : LocalDate.parse(String.valueOf(body.get("date")));
        String mealType = body.get("mealType") == null ? null : String.valueOf(body.get("mealType"));
        @SuppressWarnings("unchecked")
        List<Integer> ids = (List<Integer>) body.get("dishIds");
        return R.ok(service.generate(tagId, date, mealType, ids));
    }

    @PostMapping("/{id}/confirm")
    public R<Recipe> confirm(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                             HttpServletRequest request) {
        String by = body == null ? null : body.get("by");
        if (by == null) {
            by = String.valueOf(request.getAttribute("currentUser"));
        }
        return R.ok(service.confirm(id, by, body == null ? null : body.get("opinion")));
    }

    @PostMapping("/{id}/withdraw")
    public R<Recipe> withdraw(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        return R.ok(service.withdraw(id, body == null ? null : body.get("opinion")));
    }

    @PostMapping("/{id}/publish")
    public R<Recipe> publish(@PathVariable Long id) {
        return R.ok(service.publish(id));
    }
}
