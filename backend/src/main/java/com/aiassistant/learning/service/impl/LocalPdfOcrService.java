package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedPage;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.config.PdfOcrProperties;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 本地免费 PDF OCR 引擎封装（基于 OCRmyPDF + Tesseract）。
 *
 * <p>核心能力：将无文字层的扫描版 PDF 在后台异步转换为<b>双层可搜索 PDF</b>（原位原子替换），
 * 既让前端 PDF 阅读器恢复划词提问、选中复制与页内搜索，又让后端提取完整分页文本以解锁
 * 检索、总结、出题与向量化全链路。</p>
 */
@Service
public class LocalPdfOcrService {

    private static final Logger log = LoggerFactory.getLogger(LocalPdfOcrService.class);
    private static final int OCRMYPDF_PRIOR_OCR_EXIT_CODE = 6;
    private static final int MAX_CAPTURED_OUTPUT_BYTES = 16 * 1024;
    private static final long CAPABILITY_CACHE_TTL_MS = 60_000L;

    @FunctionalInterface
    interface ProcessRunner {
        ProcessOutcome run(List<String> command, long timeoutSeconds) throws Exception;
    }

    record ProcessOutcome(int exitCode, String output, boolean timedOut) {}

    public record OcrCapability(
            boolean enabled,
            boolean available,
            String engine,
            String version,
            String languages,
            int jobs,
            String detail
    ) {}

    public record OcrExecutionResult(
            boolean success,
            String message,
            ParsedFile parsedFile,
            long durationMs
    ) {
        public static OcrExecutionResult failed(String message, long durationMs) {
            return new OcrExecutionResult(false, message, null, durationMs);
        }
    }

    private final PdfOcrProperties properties;
    private final ProcessRunner processRunner;
    private final ThreadPoolExecutor ocrExecutor;

    private volatile OcrCapability cachedCapability;
    private volatile long capabilityCheckedAtMs;

    @Autowired
    public LocalPdfOcrService(PdfOcrProperties properties) {
        this(properties, LocalPdfOcrService::runSystemProcess, createDefaultExecutor());
    }

    LocalPdfOcrService(PdfOcrProperties properties, ProcessRunner processRunner, ThreadPoolExecutor ocrExecutor) {
        this.properties = properties == null ? new PdfOcrProperties() : properties;
        this.processRunner = processRunner;
        this.ocrExecutor = ocrExecutor;
    }

    private static ThreadPoolExecutor createDefaultExecutor() {
        AtomicInteger seq = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "pdf-ocr-worker-" + seq.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        // 单工作线程 + 有界队列，避免多本大教材并发 OCR 耗尽服务器 CPU / 内存。
        return new ThreadPoolExecutor(
                1,
                1,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(64),
                factory,
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    @PreDestroy
    public void shutdown() {
        if (ocrExecutor != null && !ocrExecutor.isShutdown()) {
            ocrExecutor.shutdownNow();
        }
    }

    public boolean isAvailable() {
        return checkCapability().available();
    }

    public OcrCapability checkCapability() {
        if (!properties.isEnabled()) {
            return new OcrCapability(
                    false, false, "ocrmypdf", null,
                    properties.getLanguages(), properties.getJobs(),
                    "本地 OCR 引擎已通过配置关闭（app.ocr.enabled=false）"
            );
        }
        long now = System.currentTimeMillis();
        OcrCapability current = cachedCapability;
        if (current != null && (now - capabilityCheckedAtMs) < CAPABILITY_CACHE_TTL_MS) {
            return current;
        }
        String cmd = resolveCommand();
        try {
            ProcessOutcome outcome = processRunner.run(List.of(cmd, "--version"), 5L);
            if (!outcome.timedOut() && outcome.exitCode() == 0) {
                String version = firstLine(outcome.output());
                OcrCapability cap = new OcrCapability(
                        true, true, "ocrmypdf",
                        StringUtils.hasText(version) ? version : "installed",
                        properties.getLanguages(),
                        Math.max(1, properties.getJobs()),
                        "就绪，支持自动将扫描版 PDF 转为双层可搜索 PDF"
                );
                cachedCapability = cap;
                capabilityCheckedAtMs = now;
                return cap;
            }
            OcrCapability cap = new OcrCapability(
                    true, false, "ocrmypdf", null,
                    properties.getLanguages(), properties.getJobs(),
                    "ocrmypdf 不可用（exit=" + outcome.exitCode() + "）"
            );
            cachedCapability = cap;
            capabilityCheckedAtMs = now;
            return cap;
        } catch (Exception ex) {
            OcrCapability cap = new OcrCapability(
                    true, false, "ocrmypdf", null,
                    properties.getLanguages(), properties.getJobs(),
                    "当前主机未安装 ocrmypdf（Docker 部署镜像已内置自动支持）"
            );
            cachedCapability = cap;
            capabilityCheckedAtMs = now;
            return cap;
        }
    }

    /**
     * 提交后台异步 OCR 任务到专用单线程有界队列。
     *
     * @return true 表示成功入队，false 表示队列已满被拒绝
     */
    public boolean submitAsync(Runnable task) {
        if (task == null) {
            return false;
        }
        if (ocrExecutor == null) {
            task.run();
            return true;
        }
        try {
            ocrExecutor.execute(task);
            return true;
        } catch (RejectedExecutionException ex) {
            log.warn("本地 PDF OCR 任务队列已满，拒绝新任务");
            return false;
        }
    }

    /**
     * 将目标扫描版 PDF 原位转换为双层可搜索 PDF，并按页提取识别后的完整文字。
     */
    public OcrExecutionResult ocrPdfInPlace(Path pdfPath, Integer knownPageCount) {
        long startedAt = System.currentTimeMillis();
        if (pdfPath == null || !Files.isRegularFile(pdfPath)) {
            return OcrExecutionResult.failed("待识别的 PDF 文件不存在", elapsed(startedAt));
        }
        OcrCapability capability = checkCapability();
        if (!capability.available()) {
            return OcrExecutionResult.failed(capability.detail(), elapsed(startedAt));
        }

        int pageCount = knownPageCount != null && knownPageCount > 0 ? knownPageCount : countPdfPagesQuietly(pdfPath);
        if (pageCount > properties.getMaxPages()) {
            return OcrExecutionResult.failed(
                    "PDF 页数（" + pageCount + " 页）超过单次本地 OCR 上限（" + properties.getMaxPages() + " 页）",
                    elapsed(startedAt)
            );
        }

        Path parent = pdfPath.toAbsolutePath().normalize().getParent();
        Path tempOutput = parent.resolve(pdfPath.getFileName() + ".ocr-" + UUID.randomUUID().toString().substring(0, 8) + ".pdf");
        List<String> cmd = buildOcrCommand(pdfPath.toAbsolutePath().normalize(), tempOutput);
        long timeoutSeconds = Math.max(60L, properties.getTimeoutSeconds());

        try {
            log.info("开始本地 OCRmyPDF 识别 file={} pages={} languages={} jobs={}",
                    pdfPath.getFileName(), pageCount, properties.getLanguages(), properties.getJobs());
            ProcessOutcome outcome = processRunner.run(cmd, timeoutSeconds);
            if (outcome.timedOut()) {
                return OcrExecutionResult.failed(
                        "本地 OCR 处理超时（已超过 " + timeoutSeconds + " 秒），请拆分大文件或调大超时配置后重试",
                        elapsed(startedAt)
                );
            }
            if (outcome.exitCode() != 0 && outcome.exitCode() != OCRMYPDF_PRIOR_OCR_EXIT_CODE) {
                String summary = summarizeProcessError(outcome.output());
                log.warn("OCRmyPDF 执行失败 file={} exit={} output={}",
                        pdfPath.getFileName(), outcome.exitCode(), summary);
                return OcrExecutionResult.failed(
                        "本地 OCR 识别失败（code=" + outcome.exitCode() + "）：" + summary,
                        elapsed(startedAt)
                );
            }

            if (Files.isRegularFile(tempOutput) && Files.size(tempOutput) > 0) {
                replaceAtomically(tempOutput, pdfPath);
            }

            ParsedFile parsed = extractTextPagesFromPdf(pdfPath);
            if (parsed == null || !StringUtils.hasText(parsed.text())) {
                return OcrExecutionResult.failed(
                        "本地 OCR 执行完成，但仍未识别出有效文字（可能是空白页或扫描清晰度过低）",
                        elapsed(startedAt)
                );
            }
            long durationMs = elapsed(startedAt);
            String msg = String.format(
                    "本地 OCR 已完成（共 %d 页，提取 %d 字，耗时 %.1f 秒），已生成双层可搜索 PDF",
                    parsed.totalPages(),
                    parsed.text().length(),
                    durationMs / 1000.0
            );
            log.info("本地 OCRmyPDF 完成 file={} {}", pdfPath.getFileName(), msg);
            return new OcrExecutionResult(true, msg, parsed, durationMs);
        } catch (Exception ex) {
            log.error("本地 OCRmyPDF 执行异常 file={}: {}", pdfPath.getFileName(), ex.getMessage(), ex);
            return OcrExecutionResult.failed("本地 OCR 执行异常：" + ex.getMessage(), elapsed(startedAt));
        } finally {
            try {
                Files.deleteIfExists(tempOutput);
            } catch (IOException ignored) {
                // 忽略临时文件清理异常
            }
        }
    }

    /**
     * 使用 PDFBox 逐页提取 PDF 文字层（用于判断是否为扫描版，或读取 OCR 后的双层 PDF）。
     */
    public ParsedFile extractTextPagesFromPdf(Path pdfPath) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            int totalPages = document.getNumberOfPages();
            List<ParsedPage> pages = new ArrayList<>(totalPages);
            List<String> textPages = new ArrayList<>();
            for (int pageNo = 1; pageNo <= totalPages; pageNo++) {
                stripper.setStartPage(pageNo);
                stripper.setEndPage(pageNo);
                String pageText = MaterialTextChunker.normalize(stripper.getText(document));
                if (!hasVisibleText(pageText)) {
                    pageText = "";
                }
                pages.add(new ParsedPage(pageNo, pageText));
                if (!pageText.isEmpty()) {
                    textPages.add(pageText);
                }
            }
            return new ParsedFile(String.join("\n", textPages), totalPages, pages);
        }
    }

    private List<String> buildOcrCommand(Path inputPdf, Path outputPdf) {
        int jobs = Math.max(1, Math.min(8, properties.getJobs()));
        int optimize = Math.max(0, Math.min(3, properties.getOptimize()));
        String languages = StringUtils.hasText(properties.getLanguages())
                ? properties.getLanguages().trim()
                : "chi_sim+eng";
        return List.of(
                resolveCommand(),
                "--skip-text",
                "--optimize", String.valueOf(optimize),
                "--jobs", String.valueOf(jobs),
                "-l", languages,
                "--output-type", "pdf",
                inputPdf.toString(),
                outputPdf.toString()
        );
    }

    private String resolveCommand() {
        String configured = StringUtils.hasText(properties.getCommand()) ? properties.getCommand().trim() : "ocrmypdf";
        if ("ocrmypdf".equals(configured)) {
            for (String candidate : List.of("/usr/bin/ocrmypdf", "/usr/local/bin/ocrmypdf", "/opt/ocrmypdf-venv/bin/ocrmypdf")) {
                Path path = Path.of(candidate);
                if (Files.isRegularFile(path) && Files.isExecutable(path)) {
                    return candidate;
                }
            }
        }
        return configured;
    }

    private static void replaceAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static int countPdfPagesQuietly(Path pdfPath) {
        try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
            return document.getNumberOfPages();
        } catch (Exception ex) {
            return 0;
        }
    }

    private static boolean hasVisibleText(String text) {
        return text != null && text.codePoints().anyMatch(cp -> !Character.isWhitespace(cp) && !Character.isISOControl(cp));
    }

    private static long elapsed(long startedAt) {
        return Math.max(0L, System.currentTimeMillis() - startedAt);
    }

    private static String firstLine(String text) {
        if (!StringUtils.hasText(text)) return "";
        int idx = text.indexOf('\n');
        return (idx >= 0 ? text.substring(0, idx) : text).trim();
    }

    private static String summarizeProcessError(String output) {
        if (!StringUtils.hasText(output)) {
            return "进程未返回详细错误输出";
        }
        String compact = output.replaceAll("\\s+", " ").trim();
        return compact.length() > 260 ? compact.substring(compact.length() - 260) : compact;
    }

    private static ProcessOutcome runSystemProcess(List<String> command, long timeoutSeconds) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        String currentPath = pb.environment().get("PATH");
        if (currentPath == null || currentPath.isBlank()) {
            pb.environment().put("PATH", "/usr/local/bin:/usr/bin:/bin");
        } else if (!currentPath.contains("/usr/local/bin") && !currentPath.contains(";")) {
            pb.environment().put("PATH", "/usr/local/bin:" + currentPath);
        }
        Process process = pb.start();

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = process.getInputStream()) {
                byte[] chunk = new byte[2048];
                int n;
                while ((n = in.read(chunk)) != -1) {
                    if (buffer.size() < MAX_CAPTURED_OUTPUT_BYTES) {
                        int remaining = MAX_CAPTURED_OUTPUT_BYTES - buffer.size();
                        buffer.write(chunk, 0, Math.min(n, remaining));
                    }
                }
            } catch (IOException ignored) {
                // 进程结束或被中断时停止读取
            }
        }, "pdf-ocr-stdout-drainer");
        reader.setDaemon(true);
        reader.start();

        boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            reader.join(1000L);
            return new ProcessOutcome(-1, buffer.toString(StandardCharsets.UTF_8), true);
        }
        reader.join(2000L);
        return new ProcessOutcome(process.exitValue(), buffer.toString(StandardCharsets.UTF_8), false);
    }
}
