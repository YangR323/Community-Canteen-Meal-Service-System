package com.canteen.controller;

import com.canteen.common.PendingAuditContext;
import com.canteen.common.BizException;
import com.canteen.common.R;
import com.canteen.dto.SimulationVO;
import com.canteen.dto.StatVO;
import com.canteen.entity.AuditLog;
import com.canteen.service.RetryAuditService;
import com.canteen.service.DashboardStatService;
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
    private final DashboardStatService dashboardStatService;
    private final RetryAuditService retryAuditService;

    @GetMapping("/summary")
    public R<List<StatVO>> summary(@RequestParam(required = false)
                                   @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                                   @RequestParam(required = false)
                                   @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                   @RequestParam(required = false)
                                   @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate[] range = resolveRange(mealDate, startDate, endDate);
        if (range[0] == null && range[1] == null) {
            return R.ok(summaryStatService.summary(LocalDate.now()));
        }
        return R.ok(summaryStatService.summaryRange(range[0], range[1]));
    }

    /** 统计看板：概览、趋势、结构与基础数据统一返回；日期范围必填。 */
    @GetMapping("/dashboard")
    public R<Map<String, Object>> dashboard(@RequestParam(required = false)
                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                            @RequestParam(required = false)
                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                            @RequestParam(required = false) String mealType,
                                            @RequestParam(required = false) String orgName,
                                            @RequestParam(required = false) Long healthTagId) {
        return R.ok(dashboardStatService.dashboard(startDate, endDate, mealType, orgName, healthTagId));
    }

    /** 多维统计：groupBy=mealDate|mealType|status|org|category，支持条件筛选与分页。 */
    @GetMapping("/multi")
    public R<Map<String, Object>> multi(@RequestParam(defaultValue = "mealDate") String groupBy,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                        @RequestParam(required = false) String mealType,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) String orgName,
                                        @RequestParam(required = false) String category,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer size) {
        LocalDate[] range = resolveRange(mealDate, startDate, endDate);
        return R.ok(summaryStatService.multiDim(groupBy, range[0], range[1], mealType, status, orgName, category, page, size));
    }

    @GetMapping("/simulation")
    public R<SimulationVO> simulation(@RequestParam(required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                                      @RequestParam(required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                      @RequestParam(required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                      @RequestParam(required = false) String mealType,
                                      @RequestParam(required = false) Integer plannedQuantity) {
        LocalDate[] range = resolveRange(mealDate, startDate, endDate);
        if ((range[0] == null) != (range[1] == null)) {
            throw new BizException("备餐仿真需要完整的开始日期和结束日期");
        }
        return R.ok(range[0] == null
                ? summaryStatService.simulate(null, mealType, plannedQuantity)
                : summaryStatService.simulateRange(range[0], range[1], mealType, plannedQuantity));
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
                       @RequestParam(required = false)
                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                       @RequestParam(required = false)
                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                       @RequestParam(defaultValue = "summary") String type,
                       @RequestParam(required = false) String groupBy,
                       @RequestParam(required = false) String mealType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String orgName,
                       @RequestParam(required = false) String category,
                       @RequestParam(required = false) Long healthTagId,
                       HttpServletResponse response) throws Exception {
        LocalDate[] range = resolveRange(mealDate, startDate, endDate);
        boolean multi = "multi".equalsIgnoreCase(type);
        boolean dashboard = "dashboard".equalsIgnoreCase(type);
        if (!multi && !dashboard && range[0] == null && range[1] == null) {
            range[0] = LocalDate.now();
            range[1] = LocalDate.now();
        }
        String prefix = dashboard ? "统计看板-" : (multi ? "多维统计-" : "餐次统计-");
        String name = prefix + rangeLabel(range[0], range[1]);
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment;filename*=UTF-8''" + java.net.URLEncoder.encode(name + ".xlsx", StandardCharsets.UTF_8));
        PendingAuditContext.record((Long) null, "Export", "", "EXPORTED", "", "system", "导出统计：" + name);
        if (dashboard) {
            dashboardStatService.exportDashboard(response.getOutputStream(),
                    dashboardStatService.dashboard(range[0], range[1], mealType, orgName, healthTagId));
        } else if (multi) {
            summaryStatService.exportMultiDim(response.getOutputStream(), groupBy, range[0], range[1], mealType, status, orgName, category);
        } else {
            summaryStatService.exportExcel(response.getOutputStream(), range[0], range[1]);
        }
    }

    /** 新范围参数优先；仅传旧 mealDate 时视为单日，兼容既有调用。 */
    private LocalDate[] resolveRange(LocalDate mealDate, LocalDate startDate, LocalDate endDate) {
        LocalDate start;
        LocalDate end;
        if (startDate != null || endDate != null) {
            start = startDate;
            end = endDate;
        } else {
            start = mealDate;
            end = mealDate;
        }
        if (start != null && end != null && start.isAfter(end)) {
            throw new BizException("开始日期不能晚于结束日期");
        }
        return new LocalDate[]{start, end};
    }

    private String rangeLabel(LocalDate startDate, LocalDate endDate) {
        if (startDate == null && endDate == null) return "全部";
        if (startDate != null && endDate != null) {
            return startDate.equals(endDate) ? startDate.toString() : startDate + "至" + endDate;
        }
        return startDate != null ? startDate + "起" : "截至" + endDate;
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
