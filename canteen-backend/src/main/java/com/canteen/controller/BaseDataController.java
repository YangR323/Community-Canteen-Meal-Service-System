package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.dto.PageVO;
import com.canteen.entity.Dish;
import com.canteen.entity.HealthTag;
import com.canteen.entity.Nutrition;
import com.canteen.entity.Resident;
import com.canteen.service.BaseDataService;
import com.canteen.service.BaseImportService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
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
    private final BaseImportService importService;

    // ---------- 居民 ----------

    @GetMapping("/residents")
    public R<PageVO<Resident>> residents(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) Integer status,
                                         @RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size,
                                         HttpServletRequest request) {
        // 居民账号只能看到本人的居民档案，不能借查询参数浏览其他居民信息
        if ("RESIDENT".equals(request.getAttribute("currentRole"))) {
            Object rid = request.getAttribute("currentResidentId");
            if (rid == null) {
                return R.ok(new PageVO<>(List.of(), 0, 1, 500));
            }
            Resident self = service.getResident(((Number) rid).longValue());
            boolean visible = self != null && (status == null || status.equals(self.getStatus()));
            return R.ok(new PageVO<>(visible ? List.of(self) : List.of(), 0, 1, 500));
        }
        if (page == null && size == null) {
            return R.ok(new PageVO<>(service.listResidents(keyword, status), 0, 1, 500));
        }
        return R.ok(service.pageResidents(keyword, status, page, size));
    }

    @PostMapping("/residents")
    public R<Resident> saveResident(@RequestBody Resident resident) {
        return R.ok(service.saveResident(resident));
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

    // ---------- 批量导入（文本 / Excel） ----------

    /** 导入预览：只解析与校验，不写入数据库。text 与 file 二选一。 */
    @PostMapping("/import/preview")
    public R<Map<String, Object>> importPreview(@RequestParam("type") String type,
                                                @RequestParam(value = "text", required = false) String text,
                                                @RequestParam(value = "file", required = false) MultipartFile file) {
        return R.ok(importService.preview(type, text, file));
    }

    /** 执行导入：全量校验通过后在一个事务内写入；任一行失败则整批不写入并返回失败明细。 */
    @PostMapping("/import/commit")
    public R<Map<String, Object>> importCommit(@RequestParam("type") String type,
                                               @RequestParam(value = "text", required = false) String text,
                                               @RequestParam(value = "file", required = false) MultipartFile file) {
        return R.ok(importService.commit(type, text, file));
    }

    /** 下载某类数据的导入模板（含示例行）。 */
    @GetMapping("/import/template")
    public void importTemplate(@RequestParam("type") String type, HttpServletResponse response) throws Exception {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("UTF-8");
        String[] names = {"resident", "tag", "dish", "nutrition"};
        String[] labels = {"居民", "健康标签", "菜品", "营养成分"};
        String label = "居民";
        for (int i = 0; i < names.length; i++) {
            if (names[i].equalsIgnoreCase(type)) {
                label = labels[i];
            }
        }
        String name = URLEncoder.encode(label + "导入模板.xlsx", StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment;filename*=UTF-8''" + name);
        importService.writeTemplate(type, response.getOutputStream());
    }
}
