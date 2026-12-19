package com.aiassistant.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 本地 PDF OCR 引擎（OCRmyPDF + Tesseract）运行参数配置。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.ocr")
public class PdfOcrProperties {

    /** 是否启用本地 OCRmyPDF 引擎。 */
    private boolean enabled = true;

    /** OCRmyPDF 可执行命令路径，默认从 PATH 解析。 */
    private String command = "ocrmypdf";

    /** Tesseract 语言包组合，默认简体中文 + 英文。 */
    private String languages = "chi_sim+eng";

    /** 单次 OCRmyPDF 内部并行工作线程数（控制 CPU 与内存占用，小内存 ECS 推荐 1）。 */
    private int jobs = 1;

    /** 大 PDF 分批 OCR 时每批处理的页数（控制 /tmp 临时占用与内存峰值，避免 Ghostscript 占满磁盘）。 */
    private int batchPages = 10;

    /** 单本 PDF OCR 最大允许耗时（秒），默认 30 分钟。 */
    private int timeoutSeconds = 1800;

    /** 允许执行本地 OCR 的最大页数上限，防止超大恶意文件拖垮容器。 */
    private int maxPages = 1500;

    /** OCRmyPDF 压缩优化等级（0=不重压缩最快且最省临时磁盘，1=无损轻量压缩）。 */
    private int optimize = 0;
}
