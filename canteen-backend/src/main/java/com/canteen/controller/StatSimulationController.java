package com.canteen.controller;

import com.canteen.common.PendingAuditContext;
import com.canteen.common.R;
import com.canteen.dto.SimulationVO;
import com.canteen.dto.StatVO;
import com.canteen.entity.AuditLog;
import com.canteen.service.RetryAuditService;
import com.canteen.service.SummaryStatService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/stats")
@RequiredArgsConstructor
public class StatSimulationController {

    private final SummaryStatService summaryStatService;
    private final RetryAuditService retryAuditService;

    @GetMapping("/summary")
    public R<List<StatVO>> summary(@RequestParam(required = false)
                                   @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate) {
        return R.ok(summaryStatService.summary(mealDate == null ? LocalDate.now() : mealDate));
    }

    /** 多维统计：groupBy=mealDate|mealType|status|org|category，支持条件筛选与分页。 */
    @GetMapping("/multi")
    public R<Map<String, Object>> multi(@RequestParam(defaultValue = "mealDate") String groupBy,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                                        @RequestParam(required = false) String mealType,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) String orgName,
                                        @RequestParam(required = false) String category,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer size) {
        return R.ok(summaryStatService.multiDim(groupBy, mealDate, mealType, status, orgName, category, page, size));
    }

    @GetMapping("/simulation")
    public R<SimulationVO> simulation(@RequestParam(required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                                      @RequestParam(required = false) String mealType,
                                      @RequestParam(required = false) Integer plannedQuantity) {
        return R.ok(summaryStatService.simulate(mealDate, mealType, plannedQuantity));
    }

    @GetMapping("/simulation/load")
    public R<Map<String, Object>> simulationLoad(@RequestParam(required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                                                 @RequestParam(required = false) Integer totalOrders) {
        return R.ok(summaryStatService.simulateLoad(mealDate, totalOrders));
    }

    /** 统计导出：真实 Excel（.xlsx），表头为业务列名。 */
    @GetMapping("/export")
    public void export(@RequestParam(required = false)
                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                       @RequestParam(defaultValue = "summary") String type,
                       @RequestParam(required = false) String groupBy,
                       @RequestParam(required = false) String mealType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String orgName,
                       @RequestParam(required = false) String category,
                       HttpServletResponse response) throws Exception {
        boolean multi = "multi".equalsIgnoreCase(type);
        String name = multi ? "多维统计-" + (mealDate == null ? "全部" : mealDate) : "餐次统计-" + (mealDate == null ? "全部" : mealDate);
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment;filename*=UTF-8''" + java.net.URLEncoder.encode(name + ".xlsx", StandardCharsets.UTF_8));
        PendingAuditContext.record((Long) null, "Export", "", "EXPORTED", "", "system", "导出统计：" + name);
        if (multi) {
            summaryStatService.exportMultiDim(response.getOutputStream(), groupBy, mealDate, mealType, status, orgName, category);
        } else {
            summaryStatService.exportExcel(response.getOutputStream(), mealDate == null ? LocalDate.now() : mealDate);
        }
    }

    @GetMapping("/template")
    public void template(HttpServletResponse response) throws Exception {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment;filename*=UTF-8''" + java.net.URLEncoder.encode("统计模板.xlsx", StandardCharsets.UTF_8));
        summaryStatService.exportTemplate(response.getOutputStream());
    }

    @GetMapping("/audit")
    public R<List<AuditLog>> audit(@RequestParam(required = false) String module,
                                   @RequestParam(required = false) String operator,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(required = false) String keyword,
                                   @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer size,
                                   @RequestParam(required = false) String moduleName,
                                   @RequestParam(required = false) String operatorName) {
        String mod = module != null && !module.isBlank() ? module : moduleName;
        String op = operator != null && !operator.isBlank() ? operator : operatorName;
        return R.ok(retryAuditService.queryAudit(mod, op, status, keyword, page, size));
    }

    @GetMapping("/audit/summary")
    public R<Map<String, Object>> auditSummary() {
        return R.ok(retryAuditService.retrySummary());
    }

    @PostMapping("/retry")
    public R<Integer> retry() {
        return R.ok(retryAuditService.retryFailedTasks());
    }
}
