package com.canteen.controller;

import com.canteen.common.R;
import com.canteen.service.AiRecipeService;
import com.canteen.service.AiService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

// [AI-FEATURE-BEGIN]
/** AI 辅助入口：分析与候选只读；仅人工确认生成时写入待确认食谱。 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiService aiService;
    private final AiRecipeService aiRecipeService;

    @GetMapping("/status")
    public R<Map<String, Object>> status() {
        return R.ok(aiService.status());
    }

    @GetMapping("/meta")
    public R<Map<String, Object>> meta() {
        return R.ok(aiService.meta());
    }

    @PostMapping("/recommend")
    public R<Map<String, Object>> recommend(@RequestBody(required = false) Map<String, Object> payload) {
        return R.ok(aiService.recommend(payload));
    }

    /** 读取各启用健康标签的 AI 首选候选，不写数据库。 */
    @PostMapping("/recipes/candidates")
    public R<Map<String, Object>> recipeCandidates(@RequestBody(required = false) Map<String, Object> payload) {
        return R.ok(aiRecipeService.candidates(payload));
    }

    /** 只为人工勾选中的健康标签生成待确认食谱；不自动确认或发布。 */
    @PostMapping("/recipes/generate")
    public R<Map<String, Object>> generateRecipes(@RequestBody(required = false) Map<String, Object> payload) {
        return R.ok(aiRecipeService.generateSelected(payload));
    }

    @PostMapping("/forecast")
    public R<Map<String, Object>> forecast(@RequestBody(required = false) Map<String, Object> payload) {
        return R.ok(aiService.forecast(payload));
    }

    @PostMapping("/review-analysis")
    public R<Map<String, Object>> analyseReviews(@RequestBody(required = false) Map<String, Object> payload) {
        return R.ok(aiService.analyseReviews(payload));
    }
}
// [AI-FEATURE-END]
