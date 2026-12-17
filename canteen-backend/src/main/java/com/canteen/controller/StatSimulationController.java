package com.canteen.controller;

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
    public R<List<StatVO>> summary(@RequestParam
                                   @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate) {
        return R.ok(summaryStatService.summary(mealDate));
    }

    @GetMapping("/simulation")
    public R<SimulationVO> simulation(@RequestParam
                                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                                      @RequestParam(required = false) String mealType) {
        return R.ok(summaryStatService.simulate(mealDate, mealType));
    }

    @GetMapping("/export")
    public void export(@RequestParam
                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate mealDate,
                       HttpServletResponse response) throws Exception {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment;filename=summary.csv");
        summaryStatService.exportCsv(response.getOutputStream(), mealDate);
    }

    @GetMapping("/audit")
    public R<List<AuditLog>> audit(@RequestParam(required = false) String module,
                                   @RequestParam(required = false) String operator) {
        return R.ok(retryAuditService.queryAudit(module, operator));
    }

    @PostMapping("/retry")
    public R<Integer> retry() {
        return R.ok(retryAuditService.retryFailedTasks());
    }
}
