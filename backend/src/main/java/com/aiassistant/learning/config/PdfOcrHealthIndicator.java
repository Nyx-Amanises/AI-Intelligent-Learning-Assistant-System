package com.aiassistant.learning.config;

import com.aiassistant.learning.service.impl.LocalPdfOcrService;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 本地 PDF OCR 引擎（OCRmyPDF）Actuator 健康探针。
 *
 * <p>始终返回 UP（避免本地开发环境未装 ocrmypdf 时把整站健康状态拉红），
 * 同时清晰展示引擎是否可用、版本号与语言包，方便管理员在「运行健康探针」面板核对。</p>
 */
@Component("pdfOcr")
public class PdfOcrHealthIndicator implements HealthIndicator {

    private final LocalPdfOcrService localPdfOcrService;

    public PdfOcrHealthIndicator(LocalPdfOcrService localPdfOcrService) {
        this.localPdfOcrService = localPdfOcrService;
    }

    @Override
    public Health health() {
        LocalPdfOcrService.OcrCapability cap = localPdfOcrService.checkCapability();
        Health.Builder builder = Health.up()
                .withDetail("enabled", cap.enabled())
                .withDetail("available", cap.available())
                .withDetail("engine", cap.engine())
                .withDetail("languages", cap.languages())
                .withDetail("jobs", cap.jobs());
        if (cap.version() != null) {
            builder.withDetail("version", cap.version());
        }
        if (cap.detail() != null) {
            builder.withDetail("detail", cap.detail());
        }
        return builder.build();
    }
}
