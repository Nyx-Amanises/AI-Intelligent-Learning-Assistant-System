package com.aiassistant.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 第三方 OAuth 登录配置（Google / GitHub）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.oauth")
public class OAuthProperties {

    /**
     * 前端访问根地址，例如 https://example.com 或 http://localhost:5173。
     * 留空时回调会自动回退到当前请求的 Origin/Host。
     */
    private String frontendBaseUrl = "";

    private ProviderConfig google = new ProviderConfig();
    private ProviderConfig github = new ProviderConfig();

    public ProviderConfig getProvider(String provider) {
        if ("GOOGLE".equalsIgnoreCase(provider)) {
            return google;
        }
        if ("GITHUB".equalsIgnoreCase(provider)) {
            return github;
        }
        return null;
    }

    @Data
    public static class ProviderConfig {
        private String clientId = "";
        private String clientSecret = "";
        private String redirectUri = "";

        public boolean isConfigured() {
            return StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
        }
    }
}
