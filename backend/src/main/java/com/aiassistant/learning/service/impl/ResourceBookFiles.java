package com.aiassistant.learning.service.impl;

import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_COMPLETED;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_FAILED;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_NOT_NEEDED;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_PENDING;
import static com.aiassistant.learning.service.impl.ResourcePublication.optionalText;
import static com.aiassistant.learning.service.impl.ResourcePublication.truncate;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.entity.StudyResource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.multipart.MultipartFile;

/** 托管书籍及封面的文件操作。上传、编目和导入读取同一套路径与文件格式。 */
final class ResourceBookFiles {
    private static final Logger log = LoggerFactory.getLogger(ResourceBookFiles.class);
    private static final long MAX_UPLOAD_BOOK_BYTES = 100L * 1024 * 1024;
    private static final long MAX_UPLOAD_COVER_BYTES = 5L * 1024 * 1024;
    static final int MAX_STORED_TEXT_CHARS = 500_000;
    private static final int PDF_PREVIEW_PAGES = 200;
    private static final int MIN_PDF_TEXT_LAYER_CHARS = 40;
    private static final Pattern HOSTED_BOOK_PDF_URL = Pattern.compile("^/api/resources/files/([a-z0-9-]+)/book\\.pdf$");
    private static final Pattern STATIC_BOOK_PDF_URL = Pattern.compile("^/open-books/([a-z0-9-]+)/book\\.pdf$");
    private static final Pattern HOSTED_RESOURCE_FILE_URL = Pattern.compile("^/api/resources/files/([a-z0-9-]+)/.+$");
    private final FileStorageProperties fileStorageProperties;

    ResourceBookFiles(FileStorageProperties fileStorageProperties) {
        this.fileStorageProperties = fileStorageProperties;
    }

    Path hostedPdf(StudyResource resource) {
        String documentUrl = resource.getDocumentUrl();
        Matcher matcher = documentUrl == null ? null : HOSTED_BOOK_PDF_URL.matcher(documentUrl.trim());
        if (matcher == null || !matcher.matches()) {
            throw new BusinessException("仅支持对本站托管的 PDF 书籍执行本地 OCR 识别");
        }
        String slug = matcher.group(1);
        Path rootDir = resolveResourcesRootDir();
        Path pdfPath = rootDir.resolve(slug).resolve("book.pdf").normalize();
        if (!pdfPath.startsWith(rootDir) || !Files.isRegularFile(pdfPath)) {
            throw new BusinessException(404, "托管 PDF 原文件不存在，无法执行 OCR");
        }
        return pdfPath;
    }

    static String fileType(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new BusinessException("请选择需要上传的书籍文件（支持 PDF / TXT / MD）");
        if (file.getSize() > MAX_UPLOAD_BOOK_BYTES) {
            throw new BusinessException("书籍文件大小不能超过 100MB");
        }
        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().trim();
        String lowerName = originalName.toLowerCase(Locale.ROOT);
        String fileType;
        if (lowerName.endsWith(".pdf")) {
            fileType = "PDF";
        } else if (lowerName.endsWith(".md")) {
            fileType = "MD";
        } else if (lowerName.endsWith(".txt")) {
            fileType = "TXT";
        } else {
            throw new BusinessException("仅支持上传 PDF、TXT 或 Markdown(.md) 格式书籍");
        }
        return fileType;
    }

    record StoredBook(Path pdfPath, boolean needsOcr) {}

    StoredBook store(String slug, Path resourceDir, StudyResource entity, String fileType, MultipartFile file,
                     MultipartFile coverFile, String summary, LocalPdfOcrService localPdfOcrService) throws IOException {
        String title = entity.getTitle();
        Files.createDirectories(resourceDir);
        String documentUrl;
        String coverUrl = null;
        Integer pageCount = null;
        int fullCharCount;
        String storedContentText;
        Path uploadedPdfPath = null;
        String ocrStatus = OCR_NOT_NEEDED;
        String ocrMessage = null;
        boolean scheduleAutoOcr = false;

        if ("PDF".equals(fileType)) {
            Path pdfPath = resourceDir.resolve("book.pdf");
            uploadedPdfPath = pdfPath;
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, pdfPath, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!hasPdfHeader(pdfPath)) {
                throw new BusinessException("上传文件不是有效的 PDF 文档，请确认文件未损坏");
            }
            PdfInspection inspection = inspectUploadedPdf(pdfPath, resourceDir, coverFile == null || coverFile.isEmpty());
            pageCount = inspection.pageCount();
            if (inspection.generatedCoverName() != null) {
                coverUrl = "/api/resources/files/" + slug + "/" + inspection.generatedCoverName();
            }
            if (localPdfOcrService != null) {
                localPdfOcrService.linearizePdfInPlace(pdfPath);
            }
            String extracted = inspection.extractedText();
            if (extracted == null || extracted.trim().length() < MIN_PDF_TEXT_LAYER_CHARS) {
                String fallback = title + "\n" + (summary == null || summary.isBlank()
                        ? "本站托管 PDF 教材（共 " + pageCount + " 页），支持直接在线阅读。"
                        : summary.strip());
                storedContentText = fallback;
                fullCharCount = fallback.length();
                if (localPdfOcrService != null && localPdfOcrService.isAvailable()) {
                    ocrStatus = OCR_PENDING;
                    ocrMessage = "检测到扫描版 PDF（无文字层），已加入后台本地 OCR 队列自动生成双层可搜索 PDF";
                    scheduleAutoOcr = true;
                } else {
                    ocrStatus = OCR_FAILED;
                    ocrMessage = "检测到扫描版 PDF（无文字层），当前主机未安装 OCRmyPDF 本地引擎（Docker 部署环境已内置自动支持）";
                }
            } else {
                fullCharCount = extracted.length();
                storedContentText = truncate(extracted, MAX_STORED_TEXT_CHARS);
            }
            documentUrl = "/api/resources/files/" + slug + "/book.pdf";
        } else {
            Path tempSource = resourceDir.resolve("upload-source." + fileType.toLowerCase(Locale.ROOT));
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, tempSource, StandardCopyOption.REPLACE_EXISTING);
            }
            MaterialFileParser.ParsedFile parsed = MaterialFileParser.parse(tempSource, fileType);
            Files.deleteIfExists(tempSource);
            String normalizedText = parsed.text();
            Path fullTxtPath = resourceDir.resolve("full.txt");
            Files.writeString(fullTxtPath, normalizedText, StandardCharsets.UTF_8);
            fullCharCount = normalizedText.length();
            storedContentText = truncate(normalizedText, MAX_STORED_TEXT_CHARS);
            documentUrl = "/api/resources/files/" + slug + "/full.txt";
        }

        if (coverFile != null && !coverFile.isEmpty()) {
            String savedCoverName = storeUploadedCover(coverFile, resourceDir);
            coverUrl = "/api/resources/files/" + slug + "/" + savedCoverName;
        }
        entity.setCoverUrl(coverUrl);
        entity.setDocumentUrl(documentUrl);
        entity.setPageCount(pageCount);
        entity.setFullCharCount(fullCharCount);
        entity.setOcrStatus(ocrStatus);
        entity.setOcrMessage(ocrMessage);
        entity.setOcrUpdatedAt(OCR_NOT_NEEDED.equals(ocrStatus) ? null : LocalDateTime.now());
        entity.setContentText(storedContentText);
        return new StoredBook(uploadedPdfPath, scheduleAutoOcr);
    }

    ParsedFile readBookPdf(StudyResource resource) {
        String url = resource.getDocumentUrl();
        if (url == null) return null;
        Matcher uploaded = HOSTED_BOOK_PDF_URL.matcher(url);
        Matcher bundled = STATIC_BOOK_PDF_URL.matcher(url);
        Path path;
        if (uploaded.matches()) {
            path = Path.of(fileStorageProperties.getUploadDir(), "resources", uploaded.group(1), "book.pdf");
        } else if (bundled.matches()) {
            String body = resource.getContentText();
            if (body != null && body.contains("\f") && resource.getPageCount() != null) {
                ParsedFile stored = MaterialFileParser.fromPdfSource(body, resource.getPageCount());
                if (stored != null && !stored.text().isBlank()) return stored;
            }
            String configured = fileStorageProperties.getOpenBooksDir();
            List<Path> roots = configured == null || configured.isBlank()
                    ? List.of(Path.of("../frontend/public/open-books"), Path.of("frontend/public/open-books"),
                            Path.of("/opt/ai-learning-assistant/frontend/open-books"))
                    : List.of(Path.of(configured));
            path = roots.stream().map(root -> root.resolve(bundled.group(1)).resolve("book.pdf"))
                    .filter(Files::isRegularFile).findFirst().orElse(null);
        } else {
            return null;
        }
        if (path == null || !Files.isRegularFile(path)) return null;
        try {
            ParsedFile pdf = MaterialFileParser.readPdfPages(path);
            return pdf.text().isBlank() ? null : pdf;
        } catch (IOException | RuntimeException ex) {
            log.warn("无法读取公共教材 PDF，保留可用正文，不推测页码 resourceId={}", resource.getId(), ex);
            return null;
        }
    }

    AdminResourceAutofillRequest sampleForAutofill(
            StudyResource resource, AdminResourceAutofillRequest overrides) {
        final int maxSamplePages = 10;
        final int maxSampleChars = 12_000;

        AdminResourceAutofillRequest req = new AdminResourceAutofillRequest();
        String existingTitle = overrides == null ? null : optionalText(overrides.getExistingTitle(), 200, "已有书名");
        if (existingTitle == null) {
            existingTitle = truncate(resource.getTitle(), 200);
        }
        req.setExistingTitle(existingTitle);
        req.setPageCount(resource.getPageCount());

        String documentUrl = resource.getDocumentUrl() == null ? "" : resource.getDocumentUrl().trim();
        String lowerDocUrl = documentUrl.toLowerCase(Locale.ROOT);
        String hostedSlug = extractHostedSlug(documentUrl);

        String sampleText = null;
        if (lowerDocUrl.endsWith("/book.pdf")) {
            req.setFileType("PDF");
            req.setFileName(buildAutofillFileName(resource.getTitle(), ".pdf"));
            if (hostedSlug != null) {
                Path rootDir = resolveResourcesRootDir();
                Path pdfPath = rootDir.resolve(hostedSlug).resolve("book.pdf").normalize();
                if (pdfPath.startsWith(rootDir) && Files.isRegularFile(pdfPath)) {
                    try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
                        int pages = document.getNumberOfPages();
                        if (pages >= 1 && pages <= 20_000) {
                            req.setPageCount(pages);
                        }
                        var info = document.getDocumentInformation();
                        if (info != null) {
                            req.setPdfTitle(cleanSampleMeta(info.getTitle(), 300));
                            req.setPdfAuthor(cleanSampleMeta(info.getAuthor(), 200));
                            req.setPdfSubject(cleanSampleMeta(info.getSubject(), 300));
                            req.setPdfKeywords(cleanSampleMeta(info.getKeywords(), 400));
                        }
                        PDFTextStripper stripper = new PDFTextStripper();
                        stripper.setStartPage(1);
                        stripper.setEndPage(Math.min(Math.max(1, pages), maxSamplePages));
                        String extracted = MaterialTextChunker.normalize(stripper.getText(document));
                        if (extracted != null && !extracted.isBlank()) {
                            sampleText = truncate(extracted, maxSampleChars);
                        }
                    } catch (Exception ex) {
                        log.warn("读取已上传 PDF 样本用于 AI 补全失败 resourceId={}: {}", resource.getId(), ex.getMessage());
                    }
                }
            }
        } else if (lowerDocUrl.endsWith("/full.txt")) {
            req.setFileType("TXT");
            req.setFileName(buildAutofillFileName(resource.getTitle(), ".txt"));
            if (hostedSlug != null) {
                Path rootDir = resolveResourcesRootDir();
                Path txtPath = rootDir.resolve(hostedSlug).resolve("full.txt").normalize();
                if (txtPath.startsWith(rootDir) && Files.isRegularFile(txtPath)) {
                    try (var reader = Files.newBufferedReader(txtPath, StandardCharsets.UTF_8)) {
                        char[] buf = new char[maxSampleChars * 2];
                        int read = reader.read(buf);
                        if (read > 0) {
                            String normalized = MaterialTextChunker.normalize(new String(buf, 0, read));
                            if (normalized != null && !normalized.isBlank()) {
                                sampleText = truncate(normalized, maxSampleChars);
                            }
                        }
                    } catch (Exception ex) {
                        log.warn("读取已上传文本样本用于 AI 补全失败 resourceId={}: {}", resource.getId(), ex.getMessage());
                    }
                }
            }
        } else if (resource.getTitle() != null && !resource.getTitle().isBlank()) {
            req.setFileName(truncate(resource.getTitle().strip(), 260));
        }

        if (sampleText == null || sampleText.trim().length() < MIN_PDF_TEXT_LAYER_CHARS) {
            String fallbackBody = resource.getContentText();
            if (fallbackBody != null && !fallbackBody.isBlank() && !isScannedPlaceholderText(resource, fallbackBody)) {
                String normalized = MaterialTextChunker.normalize(fallbackBody);
                if (normalized != null && !normalized.isBlank()) {
                    sampleText = truncate(normalized, maxSampleChars);
                }
            }
        }
        req.setSampleText(sampleText);
        return req;
    }

    private static String buildAutofillFileName(String title, String ext) {
        String base = title == null || title.isBlank() ? "resource" : title.strip();
        int maxBase = 260 - ext.length();
        return truncate(base, maxBase) + ext;
    }

    private static String cleanSampleMeta(String raw, int maxLen) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = raw.replaceAll("\\s+", " ").strip();
        return cleaned.isEmpty() ? null : truncate(cleaned, maxLen);
    }

    static boolean isScannedPlaceholderText(StudyResource resource, String contentText) {
        String stripped = contentText.strip();
        if (stripped.contains("本站托管 PDF 教材（共 ") && stripped.contains("支持直接在线阅读")) {
            return true;
        }
        String ocrStatus = resource.getOcrStatus();
        if (ocrStatus != null && !OCR_NOT_NEEDED.equals(ocrStatus) && !OCR_COMPLETED.equals(ocrStatus)) {
            String summary = resource.getSummary() == null ? "" : resource.getSummary().strip();
            String title = resource.getTitle() == null ? "" : resource.getTitle().strip();
            return stripped.equals(title) || (!summary.isEmpty() && stripped.equals(title + "\n" + summary));
        }
        return false;
    }

    static String extractHostedSlug(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        Matcher matcher = HOSTED_RESOURCE_FILE_URL.matcher(url.trim());
        return matcher.matches() ? matcher.group(1) : null;
    }

    Path resolveResourcesRootDir() {
        try {
            Path base = Path.of(fileStorageProperties.getUploadDir()).toAbsolutePath().normalize();
            Path dir = base.resolve("resources").normalize();
            if (!dir.startsWith(base)) {
                throw new BusinessException(500, "文件存储目录配置异常");
            }
            Files.createDirectories(dir);
            return dir;
        } catch (IOException ex) {
            throw new BusinessException(500, "无法初始化资料文件目录");
        }
    }

    private static boolean hasPdfHeader(Path path) throws IOException {
        byte[] head = new byte[5];
        try (InputStream in = Files.newInputStream(path)) {
            int read = in.read(head);
            return read == 5 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F' && head[4] == '-';
        }
    }

    private record PdfInspection(int pageCount, String extractedText, String generatedCoverName) {
    }

    private static PdfInspection inspectUploadedPdf(Path pdfPath, Path resourceDir, boolean generateCover) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
            int pageCount = document.getNumberOfPages();
            if (pageCount < 1) {
                throw new BusinessException("PDF 文档没有任何页面");
            }
            String generatedCoverName = null;
            if (generateCover) {
                try {
                    var box = document.getPage(0).getCropBox();
                    float edge = Math.max(box.getWidth(), box.getHeight());
                    if (Float.isFinite(edge) && edge > 0) {
                        PDFRenderer renderer = new PDFRenderer(document);
                        renderer.setSubsamplingAllowed(true);
                        var image = renderer.renderImage(0, 640f / edge);
                        try {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            ImageIO.write(image, "jpeg", out);
                            Files.write(resourceDir.resolve("cover.jpg"), out.toByteArray());
                            generatedCoverName = "cover.jpg";
                        } finally {
                            image.flush();
                        }
                    }
                } catch (Exception coverEx) {
                    log.warn("自动生成 PDF 首页封面失败，将回退至学科默认封面: {}", coverEx.getMessage());
                }
            }
            String extractedText = null;
            try {
                String raw = extractPdfPreview(document);
                if (raw != null && !raw.isBlank()) {
                    extractedText = raw;
                }
            } catch (Exception textEx) {
                log.warn("提取上传 PDF 文本层失败，将仅保留 PDF 原件阅读: {}", textEx.getMessage());
            }
            return new PdfInspection(pageCount, extractedText, generatedCoverName);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException("PDF 文件无法解析，请确认文件未加密且未损坏");
        }
    }

    // 检索预览通常取前 200 页。开头全是扫描图片时继续探测后文，避免把可按页导入的书误判为无文字层。
    private static String extractPdfPreview(PDDocument document) throws IOException {
        StringWriter preview = new StringWriter();
        new PDFTextStripper() {
            private boolean readable;

            @Override
            protected void writePage() throws IOException {
                super.writePage();
                if (!readable && preview.getBuffer().length() >= MIN_PDF_TEXT_LAYER_CHARS
                        && preview.toString().trim().length() >= MIN_PDF_TEXT_LAYER_CHARS) {
                    readable = true;
                    setEndPage(Math.max(PDF_PREVIEW_PAGES, getCurrentPageNo()));
                }
            }
        }.writeText(document, preview);
        return MaterialTextChunker.normalize(preview.toString());
    }

    private static String storeUploadedCover(MultipartFile coverFile, Path resourceDir) throws IOException {
        if (coverFile.getSize() > MAX_UPLOAD_COVER_BYTES) {
            throw new BusinessException("封面图片不能超过 5MB");
        }
        byte[] bytes = coverFile.getBytes();
        String ext = detectImageExtension(bytes);
        if (ext == null) {
            throw new BusinessException("封面图片仅支持 JPG、PNG 或 WebP 格式");
        }
        String fileName = "cover." + ext;
        Files.write(resourceDir.resolve(fileName), bytes);
        return fileName;
    }

    private static String detectImageExtension(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return null;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "png";
        }
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "webp";
        }
        return null;
    }

    static String inferTitleFromFilename(String filename) {
        if (filename == null || filename.isBlank()) return null;
        String base = Path.of(filename.trim()).getFileName().toString();
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        stem = stem.replace('_', ' ').strip();
        return truncate(stem, 200);
    }

    static void cleanupDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best effort cleanup
                }
            });
        } catch (IOException ignored) {
            // best effort cleanup
        }
    }
}
