package com.aiassistant.learning.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Qdrant 向量数据库 Actuator 健康探针。
 *
 * <p>集成到 {@code /actuator/health} 中，自动检测 Qdrant 服务连通性与响应耗时；
 * 未启用时报告 UP 并注明文本检索降级模式，探活响应中绝不泄露 API Key。</p>
 */
@Component("qdrant")
public class QdrantHealthIndicator implements HealthIndicator {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(2);

    private final QdrantProperties qdrantProperties;
    private final HttpClient httpClient;

    @Autowired
    public QdrantHealthIndicator(QdrantProperties qdrantProperties) {
        this(qdrantProperties, HttpClient.newBuilder()
                .connectTimeout(PROBE_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
    }

    QdrantHealthIndicator(QdrantProperties qdrantProperties, HttpClient httpClient) {
        this.qdrantProperties = qdrantProperties;
        this.httpClient = httpClient;
    }

    @Override
    public Health health() {
        if (qdrantProperties == null || !Boolean.TRUE.equals(qdrantProperties.getEnabled())) {
            return Health.up()
                    .withDetail("enabled", false)
                    .withDetail("mode", "disabled-text-fallback")
                    .build();
        }
        String baseUrl = qdrantProperties.getBaseUrl();
        if (!StringUtils.hasText(baseUrl)) {
            return Health.down()
                    .withDetail("enabled", true)
                    .withDetail("reason", "Qdrant baseUrl 未配置")
                    .build();
        }

        String normalizedBase = baseUrl.trim().replaceAll("/+$", "");
        String probeUrl = normalizedBase + "/healthz";
        long startNs = System.nanoTime();
        try {
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(probeUrl))
                    .timeout(PROBE_TIMEOUT)
                    .GET();
            if (StringUtils.hasText(qdrantProperties.getApiKey())) {
                requestBuilder.header("api-key", qdrantProperties.getApiKey().trim());
            }
            HttpResponse<Void> response = httpClient.send(
                    requestBuilder.build(),
                    HttpResponse.BodyHandlers.discarding()
            );
            long latencyMs = Duration.ofNanos(System.nanoTime() - startNs).toMillis();
            int statusCode = response.statusCode();
            if (statusCode >= 200 && statusCode < 300) {
                return Health.up()
                        .withDetail("enabled", true)
                        .withDetail("collection", qdrantProperties.getCollectionName())
                        .withDetail("httpStatus", statusCode)
                        .withDetail("latencyMs", latencyMs)
                        .build();
            }
            return Health.down()
                    .withDetail("enabled", true)
                    .withDetail("collection", qdrantProperties.getCollectionName())
                    .withDetail("httpStatus", statusCode)
                    .withDetail("latencyMs", latencyMs)
                    .build();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return Health.down()
                    .withDetail("enabled", true)
                    .withDetail("collection", qdrantProperties.getCollectionName())
                    .withDetail("error", "健康检查被中断")
                    .build();
        } catch (Exception exception) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - startNs).toMillis();
            return Health.down()
                    .withDetail("enabled", true)
                    .withDetail("collection", qdrantProperties.getCollectionName())
                    .withDetail("latencyMs", latencyMs)
                    .withDetail("error", exception.getClass().getSimpleName())
                    .build();
        }
    }
}
