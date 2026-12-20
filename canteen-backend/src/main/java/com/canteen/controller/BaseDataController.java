package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.dto.PageVO;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Resident;
import com.canteen.service.BaseDataService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/base")
@RequiredArgsConstructor
public class BaseDataController {

    private final BaseDataService service;

    // ---------- 居民 ----------

    @GetMapping("/residents")
    public R<PageVO<Resident>> residents(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) Integer status,
                                         @RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size) {
        if (page == null && size == null) {
            return R.ok(new PageVO<>(service.listResidents(keyword, status), 0, 1, 500));
        }
        return R.ok(service.pageResidents(keyword, status, page, size));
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

    @PostMapping("/residents/import")
    public R<Map<String, Object>> importResidents(@RequestParam("file") MultipartFile file) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new com.canteen.common.BizException(400, "请上传 Excel 文件");
        }
        return R.ok(service.importResidents(file.getInputStream()));
    }

    @GetMapping("/residents/export")
    public void exportResidents(HttpServletResponse response) throws Exception {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("UTF-8");
        String name = URLEncoder.encode("居民档案.xlsx", StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment;filename*=UTF-8''" + name);
        service.exportResidents(response.getOutputStream());
    }

    @GetMapping("/residents/template")
    public void residentTemplate(HttpServletResponse response) throws Exception {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        String name = URLEncoder.encode("居民导入模板.xlsx", StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment;filename*=UTF-8''" + name);
        service.writeTemplate(response.getOutputStream());
    }

    @DeleteMapping("/residents/{id}")
    public R<Void> deleteResident(@PathVariable Long id) {
        service.deleteResident(id);
        return R.ok();
    }

    // ---------- 标签 ----------

    @GetMapping("/tags")
    public R<PageVO<HealthTag>> tags(@RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) Integer status,
                                     @RequestParam(required = false) Integer page,
                                     @RequestParam(required = false) Integer size) {
        if (page == null && size == null) {
            return R.ok(new PageVO<>(service.listTags(), 0, 1, 500));
        }
        return R.ok(service.pageTags(keyword, status, page, size));
    }

    @PostMapping("/tags")
    public R<HealthTag> saveTag(@RequestBody HealthTag tag) {
        return R.ok(service.saveTag(tag));
    }

    @PostMapping("/tags/{id}/status")
    public R<HealthTag> toggleTag(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Integer status = body.get("status") == null ? null : ((Number) body.get("status")).intValue();
        return R.ok(service.toggleTagStatus(id, status));
    }

    // ---------- 菜品与营养 ----------

    @GetMapping("/dishes")
    public R<PageVO<Dish>> dishes(@RequestParam(required = false) String keyword,
                                  @RequestParam(required = false) String category,
                                  @RequestParam(required = false) Integer status,
                                  @RequestParam(required = false) Integer page,
                                  @RequestParam(required = false) Integer size) {
        if (page == null && size == null) {
            return R.ok(new PageVO<>(service.listDishes(keyword, category, status), 0, 1, 500));
        }
        return R.ok(service.pageDishes(keyword, category, status, page, size));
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
