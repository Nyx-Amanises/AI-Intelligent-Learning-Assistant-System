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
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.ScratchFile;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.multipdf.Splitter;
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
 * 对多页教材采用<b>按批次分片 OCR + 独立数据盘 TMPDIR + 逐批清理临时文件 + 合并回写</b>策略，
 * 将临时磁盘峰值占用从数 GB 压低至数十 MB，彻底避免云服务器 /tmp (tmpfs) 空间不足报错。</p>
 */
@Service
public class LocalPdfOcrService {

    private static final Logger log = LoggerFactory.getLogger(LocalPdfOcrService.class);
    private static final int OCRMYPDF_PRIOR_OCR_EXIT_CODE = 6;
    private static final int MAX_CAPTURED_OUTPUT_BYTES = 16 * 1024;
    private static final long CAPABILITY_CACHE_TTL_MS = 60_000L;
    private static final long MIN_USABLE_DISK_BYTES = 150L * 1024 * 1024;
    private static final long LINEARIZE_EXTRA_DISK_BYTES = 20L * 1024 * 1024;
    private static final long LINEARIZE_TIMEOUT_SECONDS = 60L;
    private static final int QPDF_WARNING_EXIT_CODE = 3;

    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(int completedPages, int totalPages);
    }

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
    private volatile Boolean cachedQpdfAvailable;
    private volatile long qpdfCheckedAtMs;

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
                        "就绪，支持自动将扫描版 PDF 分批转为双层可搜索 PDF"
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
                    "当前主机未安装 ocrmypdf（部署环境支持自动安装）"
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

    public OcrExecutionResult ocrPdfInPlace(Path pdfPath, Integer knownPageCount) {
        return ocrPdfInPlace(pdfPath, knownPageCount, null);
    }

    /**
     * 将目标扫描版 PDF 原位转换为双层可搜索 PDF，并按页提取识别后的完整文字。
     */
    public OcrExecutionResult ocrPdfInPlace(Path pdfPath, Integer knownPageCount, ProgressListener progressListener) {
        long startedAt = System.currentTimeMillis();
        if (pdfPath == null || !Files.isRegularFile(pdfPath)) {
            return OcrExecutionResult.failed("待识别的 PDF 文件不存在", elapsed(startedAt));
        }
        OcrCapability capability = checkCapability();
        if (!capability.available()) {
            return OcrExecutionResult.failed(capability.detail(), elapsed(startedAt));
        }

        int pageCount = knownPageCount != null && knownPageCount > 0 ? knownPageCount : countPdfPagesQuietly(pdfPath);
        if (pageCount <= 0) {
            return OcrExecutionResult.failed("无法读取 PDF 页数，请确认文件未损坏且未加密", elapsed(startedAt));
        }
        if (pageCount > properties.getMaxPages()) {
            return OcrExecutionResult.failed(
                    "PDF 页数（" + pageCount + " 页）超过单次本地 OCR 上限（" + properties.getMaxPages() + " 页）",
                    elapsed(startedAt)
            );
        }

        Path normalizedPdf = pdfPath.toAbsolutePath().normalize();
        Path parent = normalizedPdf.getParent();
        Path workDir = parent.resolve(".ocr-work-" + UUID.randomUUID().toString().substring(0, 8));

        try {
            Files.createDirectories(workDir);
            long usableBytes = checkUsableDiskSpace(workDir);
            if (usableBytes >= 0 && usableBytes < MIN_USABLE_DISK_BYTES) {
                long usableMb = usableBytes / (1024 * 1024);
                return OcrExecutionResult.failed(
                        "服务器磁盘可用空间不足（当前仅剩 " + usableMb + " MB，至少需要 150 MB），请先清理磁盘后重试",
                        elapsed(startedAt)
                );
            }

            int batchPages = Math.max(5, Math.min(100, properties.getBatchPages()));
            long totalTimeoutSeconds = Math.max(60L, properties.getTimeoutSeconds());
            long deadlineMs = startedAt + totalTimeoutSeconds * 1000L;

            log.info("开始本地 OCRmyPDF 识别 file={} pages={} batchPages={} languages={} jobs={}",
                    normalizedPdf.getFileName(), pageCount, batchPages, properties.getLanguages(), properties.getJobs());

            Path finalCandidate;
            if (pageCount <= batchPages) {
                Path outPdf = workDir.resolve("out.pdf");
                String err = runSingleOcrBatch(normalizedPdf, outPdf, totalTimeoutSeconds);
                if (err != null) {
                    return OcrExecutionResult.failed(err, elapsed(startedAt));
                }
                finalCandidate = Files.isRegularFile(outPdf) && Files.size(outPdf) > 0 ? outPdf : null;
                notifyProgress(progressListener, pageCount, pageCount);
            } else {
                List<Path> completedBatches = new ArrayList<>();
                try (PDDocument sourceDoc = Loader.loadPDF(normalizedPdf.toFile())) {
                    int actualPages = sourceDoc.getNumberOfPages();
                    int batchIndex = 0;
                    for (int start = 1; start <= actualPages; start += batchPages) {
                        int end = Math.min(actualPages, start + batchPages - 1);
                        batchIndex++;
                        long remainingSec = Math.max(30L, (deadlineMs - System.currentTimeMillis()) / 1000L);
                        if (System.currentTimeMillis() >= deadlineMs) {
                            return OcrExecutionResult.failed(
                                    "本地 OCR 处理超时（已完成 " + (start - 1) + "/" + actualPages + " 页，超过 "
                                            + totalTimeoutSeconds + " 秒），可调大超时配置后重试",
                                    elapsed(startedAt)
                            );
                        }

                        Path batchIn = workDir.resolve("in-" + batchIndex + ".pdf");
                        Path batchOut = workDir.resolve("out-" + batchIndex + ".pdf");
                        try {
                            extractPageRange(sourceDoc, start, end, batchIn);
                            String err = runSingleOcrBatch(batchIn, batchOut, remainingSec);
                            if (err != null) {
                                return OcrExecutionResult.failed(
                                        "第 " + start + "~" + end + " 页" + err,
                                        elapsed(startedAt)
                                );
                            }
                            if (Files.isRegularFile(batchOut) && Files.size(batchOut) > 0) {
                                completedBatches.add(batchOut);
                            } else {
                                // Exit code 6 且未输出文件时保留原分页切片（说明该批次已有文字层）
                                Path kept = workDir.resolve("kept-" + batchIndex + ".pdf");
                                Files.move(batchIn, kept, StandardCopyOption.REPLACE_EXISTING);
                                completedBatches.add(kept);
                            }
                        } finally {
                            Files.deleteIfExists(batchIn);
                        }
                        notifyProgress(progressListener, end, actualPages);
                    }
                }

                Path mergedPdf = workDir.resolve("merged.pdf");
                mergePdfBatches(completedBatches, mergedPdf, workDir);
                for (Path batchFile : completedBatches) {
                    Files.deleteIfExists(batchFile);
                }
                finalCandidate = mergedPdf;
            }

            if (finalCandidate != null && Files.isRegularFile(finalCandidate) && Files.size(finalCandidate) > 0) {
                replaceAtomically(finalCandidate, normalizedPdf);
            }
            // 分批 OCR 使用 --fast-web-view 0 降低 /tmp 占用，合并落盘后统一补做一次线性化实现首屏按需秒开。
            linearizePdfInPlace(normalizedPdf);

            ParsedFile parsed = extractTextPagesFromPdf(normalizedPdf);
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
            log.info("本地 OCRmyPDF 完成 file={} {}", normalizedPdf.getFileName(), msg);
            return new OcrExecutionResult(true, msg, parsed, durationMs);
        } catch (Exception ex) {
            log.error("本地 OCRmyPDF 执行异常 file={}: {}", normalizedPdf.getFileName(), ex.getMessage(), ex);
            return OcrExecutionResult.failed("本地 OCR 执行异常：" + ex.getMessage(), elapsed(startedAt));
        } finally {
            deleteDirectoryQuietly(workDir);
        }
    }

    private String runSingleOcrBatch(Path inputPdf, Path outputPdf, long timeoutSeconds) throws Exception {
        List<String> cmd = buildOcrCommand(inputPdf, outputPdf);
        ProcessOutcome outcome = processRunner.run(cmd, timeoutSeconds);
        if (outcome.timedOut()) {
            return "本地 OCR 处理超时（已超过 " + timeoutSeconds + " 秒），请拆分大文件或调大超时配置后重试";
        }
        if (outcome.exitCode() != 0 && outcome.exitCode() != OCRMYPDF_PRIOR_OCR_EXIT_CODE) {
            String summary = summarizeProcessError(outcome.output());
            log.warn("OCRmyPDF 批次执行失败 file={} exit={} output={}",
                    inputPdf.getFileName(), outcome.exitCode(), summary);
            return "本地 OCR 识别失败（code=" + outcome.exitCode() + "）：" + summary;
        }
        return null;
    }

    private static void extractPageRange(PDDocument sourceDoc, int startPage, int endPage, Path targetFile) throws IOException {
        Splitter splitter = new Splitter();
        splitter.setStartPage(startPage);
        splitter.setEndPage(endPage);
        splitter.setSplitAtPage(endPage - startPage + 1);
        List<PDDocument> parts = splitter.split(sourceDoc);
        try {
            if (parts.isEmpty()) {
                throw new IOException("无法切分 PDF 第 " + startPage + "~" + endPage + " 页");
            }
            parts.get(0).save(targetFile.toFile());
        } finally {
            for (PDDocument part : parts) {
                try {
                    part.close();
                } catch (IOException ignored) {
                    // 忽略关闭异常
                }
            }
        }
    }

    private static void mergePdfBatches(List<Path> batchFiles, Path mergedTarget, Path scratchDir) throws IOException {
        PDFMergerUtility merger = new PDFMergerUtility();
        merger.setDestinationFileName(mergedTarget.toString());
        for (Path batch : batchFiles) {
            merger.addSource(batch.toFile());
        }
        merger.mergeDocuments(() -> new ScratchFile(scratchDir.toFile()));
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
                "--fast-web-view", "0",
                "--jobs", String.valueOf(jobs),
                "-l", languages,
                "--output-type", "pdf",
                inputPdf.toString(),
                outputPdf.toString()
        );
    }

    /**
     * 使用 qpdf 将 PDF 原位线性化（Fast Web View），把页面目录与首页对象重排到文件开头，
     * 避免 PDF.js 打开未线性化大文件时触发数百次 206 分片请求。
     *
     * <p>本方法是尽力而为优化：主机未安装 qpdf、磁盘空间不足、文件已线性化或执行异常时，
     * 会安全保留原 PDF 且不中断上传或 OCR 主流程。</p>
     *
     * @return true 表示成功将目标 PDF 替换为线性化版本
     */
    public boolean linearizePdfInPlace(Path pdfPath) {
        if (pdfPath == null || !Files.isRegularFile(pdfPath)) {
            return false;
        }
        if (!isQpdfAvailable()) {
            log.debug("当前主机未安装 qpdf，跳过 PDF 自动线性化 file={}", pdfPath.getFileName());
            return false;
        }
        Path normalizedPdf = pdfPath.toAbsolutePath().normalize();
        Path parent = normalizedPdf.getParent();
        if (parent == null) {
            return false;
        }
        String qpdfCmd = resolveQpdfCommand();
        long startedAt = System.currentTimeMillis();
        try {
            ProcessOutcome check = processRunner.run(
                    List.of(qpdfCmd, "--check-linearization", normalizedPdf.toString()),
                    15L
            );
            if (!check.timedOut() && check.exitCode() == 0) {
                log.debug("PDF 已是线性化格式，无需重复处理 file={}", normalizedPdf.getFileName());
                return false;
            }
            long pdfSize = Files.size(normalizedPdf);
            long usableBytes = checkUsableDiskSpace(parent);
            long requiredBytes = pdfSize + LINEARIZE_EXTRA_DISK_BYTES;
            if (usableBytes >= 0 && usableBytes < requiredBytes) {
                log.warn("磁盘可用空间不足（剩 {} MB，需 {} MB），跳过 PDF 自动线性化 file={}",
                        usableBytes / (1024 * 1024), requiredBytes / (1024 * 1024), normalizedPdf.getFileName());
                return false;
            }
        } catch (Exception ex) {
            log.debug("检查 PDF 线性化状态失败，跳过 file={}: {}", normalizedPdf.getFileName(), ex.getMessage());
            return false;
        }

        Path tempOut = parent.resolve(".linearize-" + UUID.randomUUID().toString().substring(0, 8) + ".pdf");
        try {
            ProcessOutcome outcome = processRunner.run(
                    List.of(qpdfCmd, "--linearize", normalizedPdf.toString(), tempOut.toString()),
                    LINEARIZE_TIMEOUT_SECONDS
            );
            if (outcome.timedOut()) {
                log.warn("PDF 自动线性化超时（>{}s），保留原文件 file={}",
                        LINEARIZE_TIMEOUT_SECONDS, normalizedPdf.getFileName());
                return false;
            }
            if (outcome.exitCode() != 0 && outcome.exitCode() != QPDF_WARNING_EXIT_CODE) {
                log.warn("PDF 自动线性化失败（exit={}），保留原文件 file={} detail={}",
                        outcome.exitCode(), normalizedPdf.getFileName(), summarizeProcessError(outcome.output()));
                return false;
            }
            if (!Files.isRegularFile(tempOut) || Files.size(tempOut) == 0 || !hasPdfHeader(tempOut)) {
                log.warn("PDF 自动线性化输出无效，保留原文件 file={}", normalizedPdf.getFileName());
                return false;
            }
            replaceAtomically(tempOut, normalizedPdf);
            log.info("PDF 自动线性化完成 file={} size={}B exit={} elapsed={}ms",
                    normalizedPdf.getFileName(), Files.size(normalizedPdf), outcome.exitCode(), elapsed(startedAt));
            return true;
        } catch (Exception ex) {
            log.warn("PDF 自动线性化异常，保留原文件 file={}: {}", normalizedPdf.getFileName(), ex.getMessage());
            return false;
        } finally {
            try {
                Files.deleteIfExists(tempOut);
            } catch (IOException ignored) {
                // 忽略临时文件清理异常
            }
        }
    }

    private boolean isQpdfAvailable() {
        long now = System.currentTimeMillis();
        Boolean cached = cachedQpdfAvailable;
        if (cached != null && (now - qpdfCheckedAtMs) < CAPABILITY_CACHE_TTL_MS) {
            return cached;
        }
        boolean available = false;
        try {
            ProcessOutcome outcome = processRunner.run(List.of(resolveQpdfCommand(), "--version"), 5L);
            available = !outcome.timedOut() && outcome.exitCode() == 0;
        } catch (Exception ignored) {
            available = false;
        }
        cachedQpdfAvailable = available;
        qpdfCheckedAtMs = now;
        return available;
    }

    private static String resolveQpdfCommand() {
        for (String candidate : List.of("/usr/bin/qpdf", "/usr/local/bin/qpdf")) {
            Path path = Path.of(candidate);
            if (Files.isRegularFile(path) && Files.isExecutable(path)) {
                return candidate;
            }
        }
        return "qpdf";
    }

    private static boolean hasPdfHeader(Path pdfPath) {
        try (InputStream in = Files.newInputStream(pdfPath)) {
            byte[] header = in.readNBytes(5);
            return header.length == 5
                    && header[0] == '%'
                    && header[1] == 'P'
                    && header[2] == 'D'
                    && header[3] == 'F'
                    && header[4] == '-';
        } catch (IOException ex) {
            return false;
        }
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

    private static void notifyProgress(ProgressListener listener, int completedPages, int totalPages) {
        if (listener == null) return;
        try {
            listener.onProgress(completedPages, totalPages);
        } catch (Exception ex) {
            log.debug("OCR 进度回调异常: {}", ex.getMessage());
        }
    }

    private static long checkUsableDiskSpace(Path dir) {
        try {
            return Files.getFileStore(dir).getUsableSpace();
        } catch (Exception ex) {
            return -1L;
        }
    }

    private static void replaceAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 忽略单个临时文件清理异常
                }
            });
        } catch (IOException ignored) {
            // 忽略目录遍历异常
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
        // 不覆盖系统默认 TMPDIR（保持 /tmp），避免 Ghostscript 10.06 -dSAFER 拒绝在非标准目录创建 gs_* 临时文件；
        // 依靠每批 10 页分片 + 批次结束自动释放 /tmp 控制临时空间在数十 MB 以内。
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
