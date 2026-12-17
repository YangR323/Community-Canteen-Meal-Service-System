package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Resident;
import com.canteen.service.BaseDataService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/base")
@RequiredArgsConstructor
public class BaseDataController {

    private final BaseDataService service;

    @GetMapping("/residents")
    public R<List<Resident>> residents(@RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) Integer status) {
        return R.ok(service.listResidents(keyword, status));
    }

    @PostMapping("/residents")
    public R<Resident> saveResident(@RequestBody Resident resident) {
        return R.ok(service.saveResident(resident));
    }

    @PostMapping("/residents/batch")
    public R<Void> batchResidents(@RequestBody List<Resident> residents) {
        service.batchResidents(residents);
        return R.ok();
    }

    @DeleteMapping("/residents/{id}")
    public R<Void> deleteResident(@PathVariable Long id) {
        service.deleteResident(id);
        return R.ok();
    }

    @GetMapping("/tags")
    public R<List<HealthTag>> tags() {
        return R.ok(service.listTags());
    }

    @PostMapping("/tags")
    public R<HealthTag> saveTag(@RequestBody HealthTag tag) {
        return R.ok(service.saveTag(tag));
    }

    @GetMapping("/dishes")
    public R<List<Dish>> dishes(@RequestParam(required = false) String keyword,
                                @RequestParam(required = false) String category,
                                @RequestParam(required = false) Integer status) {
        return R.ok(service.listDishes(keyword, category, status));
    }

    @PostMapping("/dishes")
    public R<Dish> saveDish(@RequestBody Dish dish) {
        return R.ok(service.saveDish(dish));
    }

    @DeleteMapping("/dishes/{id}")
    public R<Void> deleteDish(@PathVariable Long id) {
        service.deleteDish(id);
        return R.ok();
    }

    @GetMapping("/nutrition")
    public R<List<Nutrition>> nutrition(@RequestParam(required = false) Long dishId) {
        return R.ok(service.listNutrition(dishId));
    }

    @PostMapping("/nutrition")
    public R<Nutrition> saveNutrition(@RequestBody Nutrition nutrition) {
        return R.ok(service.saveNutrition(nutrition));
    }
}
