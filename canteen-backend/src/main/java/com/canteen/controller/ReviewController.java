package com.canteen.controller;

import com.canteen.common.BizException;
import com.canteen.common.R;
import com.canteen.dto.ReviewFollowupReq;
import com.canteen.dto.ReviewSubmitReq;
import com.canteen.service.ReviewService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService service;

    @GetMapping("/options")
    public R<Map<String, Object>> options() {
        return R.ok(service.options());
    }

    @GetMapping("/mine")
    public R<List<Map<String, Object>>> mine(HttpServletRequest request) {
        if (!"RESIDENT".equals(role(request))) throw new BizException(403, "仅居民可查看本人评价");
        return R.ok(service.mine(residentId(request)));
    }

    /** 居民提交订单满意度评价，归属居民强制取登录账号绑定档案。 */
    @PostMapping
    public R<Map<String, Object>> submit(@RequestBody ReviewSubmitReq req, HttpServletRequest request) {
        if (!"RESIDENT".equals(role(request))) throw new BizException(403, "仅居民本人可以提交评价");
        return R.ok(service.submit(req, userId(request), residentId(request), username(request)));
    }

    /** 管理端满意度/差评待处理列表。 */
    @GetMapping
    public R<Map<String, Object>> list(@RequestParam(required = false) Integer page,
                                       @RequestParam(required = false) Integer size,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                       @RequestParam(required = false) Integer score,
                                       @RequestParam(required = false) String handlingStatus,
                                       @RequestParam(required = false) Boolean negativeOnly,
                                       @RequestParam(required = false) Boolean anonymous,
                                       @RequestParam(required = false) String tag,
                                       @RequestParam(required = false) String keyword) {
        return R.ok(service.list(page, size, startDate, endDate, score, handlingStatus, negativeOnly, anonymous, tag, keyword));
    }

    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id) {
        return R.ok(service.detail(id));
    }

    /** 管理员追加差评回访/售后记录并更新处理状态，原始评价内容保持不可改。 */
    @PostMapping("/{id}/followup")
    public R<Map<String, Object>> followup(@PathVariable Long id, @RequestBody ReviewFollowupReq req,
                                           HttpServletRequest request) {
        return R.ok(service.followup(id, req, userId(request), username(request)));
    }

    private String role(HttpServletRequest request) {
        Object v = request.getAttribute("currentRole");
        return v == null ? "" : String.valueOf(v);
    }

    private String username(HttpServletRequest request) {
        Object v = request.getAttribute("currentUser");
        return v == null ? "system" : String.valueOf(v);
    }

    private Long userId(HttpServletRequest request) {
        Object v = request.getAttribute("currentUserId");
        return v instanceof Number n ? n.longValue() : null;
    }

    private Long residentId(HttpServletRequest request) {
        Object v = request.getAttribute("currentResidentId");
        return v instanceof Number n ? n.longValue() : null;
    }
}
