package com.canteen.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

// [AI-FEATURE-BEGIN]
/** 轻量 AI 辅助功能总开关与本地推理服务地址。 */
@Data
@Component
@ConfigurationProperties(prefix = "ai")
public class AiProperties {
    private boolean enabled = true;
    private String baseUrl = "http://127.0.0.1:8001";
    private int connectTimeoutMs = 1500;
    private int readTimeoutMs = 20000;
}
// [AI-FEATURE-END]
