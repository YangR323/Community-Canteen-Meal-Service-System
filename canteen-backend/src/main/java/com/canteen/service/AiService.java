package com.canteen.service;

import com.canteen.common.BizException;
import com.canteen.config.AiProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// [AI-FEATURE-BEGIN]
/** 只在本机调用 Python 轻量模型服务；不直接修改任何业务数据。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiService {

    private final AiProperties properties;
    private final ObjectMapper objectMapper;

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", properties.isEnabled());
        if (!properties.isEnabled()) {
            result.put("available", false);
            result.put("message", "AI辅助功能已关闭");
            return result;
        }
        try {
            Map<String, Object> health = call("GET", "/health", null);
            result.put("available", true);
            result.put("message", "AI辅助服务可用");
            result.put("service", health);
        } catch (BizException e) {
            result.put("available", false);
            result.put("message", e.getMessage());
        }
        return result;
    }

    public Map<String, Object> meta() {
        return call("GET", "/meta", null);
    }

    public Map<String, Object> recommend(Map<String, Object> payload) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (payload != null) {
            body.put("healthTagId", payload.get("healthTagId"));
            body.put("maxDishes", payload.getOrDefault("maxDishes", 4));
            body.put("page", payload.getOrDefault("page", 1));
            body.put("pageSize", payload.getOrDefault("pageSize", 6));
        }
        return call("POST", "/recommend", body);
    }

    public Map<String, Object> forecast(Map<String, Object> payload) {
        Object days = payload == null ? 7 : payload.getOrDefault("days", 7);
        return call("POST", "/forecast", Map.of("days", days == null ? 7 : days));
    }

    public Map<String, Object> analyseReviews(Map<String, Object> payload) {
        Object raw = payload == null ? null : payload.get("reviews");
        if (!(raw instanceof List<?> list)) {
            throw new BizException(400, "reviews 必须为数组");
        }
        List<?> reviews = list.size() > 50 ? list.subList(0, 50) : list;
        return call("POST", "/review-analysis", Map.of("reviews", reviews));
    }

    private Map<String, Object> call(String method, String path, Object payload) {
        if (!properties.isEnabled()) {
            throw new BizException(403, "AI辅助功能已关闭");
        }
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(
                            URI.create(properties.getBaseUrl().replaceAll("/+$", "") + path))
                    .timeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                    .header("Accept", "application/json");
            if ("POST".equals(method)) {
                String json = objectMapper.writeValueAsString(payload);
                builder.header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
            } else {
                builder.GET();
            }
            HttpResponse<String> response = client.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            Map<String, Object> body = objectMapper.readValue(response.body(),
                    new TypeReference<LinkedHashMap<String, Object>>() {});
            if (response.statusCode() >= 400) {
                String message = String.valueOf(body.getOrDefault("error", "AI服务返回错误"));
                throw new BizException(response.statusCode() >= 500 ? 502 : 400, "AI辅助分析失败：" + message);
            }
            return body;
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(503, "AI辅助服务请求被中断，请稍后重试");
        } catch (Exception e) {
            log.warn("AI辅助服务调用失败 {} {}: {}", method, path, e.toString());
            throw new BizException(503, "AI辅助服务暂不可用，请确认 ai-service 已启动（127.0.0.1:8001）；该功能只做辅助，不影响原业务");
        }
    }
}
// [AI-FEATURE-END]
