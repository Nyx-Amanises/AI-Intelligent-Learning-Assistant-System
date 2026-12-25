package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResource;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.AiConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 题目配图提取、视觉定位裁剪与存储服务。
 *
 * <p>采用混合策略：
 * 1) 优先从 PDF / DOCX / PPTX 抽取内嵌位图并按页关联；
 * 2) 当题干引用图示但页内未检出独立位图（如矢量几何图、电路图、扫描件）时，
 *    渲染该页图像并优先调用视觉模型定位裁剪，视觉不可用时降级为原页参考附图。</p>
 */
@Service
public class QuestionImageService {

    private static final Logger log = LoggerFactory.getLogger(QuestionImageService.class);
    private static final String IMAGE_DIR_NAME = "question-images";
    private static final String PUBLIC_PREFIX = "/api/question-images/";
    private static final String FILENAME_PATTERN = "^[a-f0-9]{32}\\.png$";
    private static final int MIN_IMAGE_DIM = 80;
    private static final int MAX_IMAGE_WIDTH = 1200;
    private static final int MAX_IMAGES_PER_PAGE = 4;
    private static final int MAX_IMAGES_PER_EXTRACT = 20;
    private static final float FALLBACK_RENDER_DPI = 144f;

    private final FileStorageProperties fileStorageProperties;
    private final StudyMaterialMapper studyMaterialMapper;
    private final AiConfigService aiConfigService;
    private final OutboundUrlGuard outboundUrlGuard;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public QuestionImageService(
            FileStorageProperties fileStorageProperties,
            @Autowired(required = false) StudyMaterialMapper studyMaterialMapper,
            @Autowired(required = false) AiConfigService aiConfigService,
            @Autowired(required = false) OutboundUrlGuard outboundUrlGuard,
            ObjectMapper objectMapper
    ) {
        this.fileStorageProperties = fileStorageProperties;
        this.studyMaterialMapper = studyMaterialMapper;
        this.aiConfigService = aiConfigService;
        this.outboundUrlGuard = outboundUrlGuard;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * 按页码集合从资料源文件中抽取内嵌位图。
     * 返回 key 为 pageNo（无页码资料如 DOCX 使用 0），value 为该页抽取出的配图列表。
     */
    public Map<Integer, List<QuestionImageAsset>> extractEmbeddedImages(
            Long userId,
            StudyMaterial material,
            Set<Integer> targetPages
    ) {
        if (material == null) {
            return Map.of();
        }
        SourceFile source = resolveSourceFile(userId, material);
        if (source == null || !Files.isRegularFile(source.path())) {
            return Map.of();
        }
        try {
            return switch (source.type()) {
                case "PDF" -> extractPdfEmbeddedImages(source.path(), targetPages);
                case "DOCX" -> extractDocxEmbeddedImages(source.path());
                case "PPTX" -> extractPptxEmbeddedImages(source.path(), targetPages);
                default -> Map.of();
            };
        } catch (Exception ex) {
            log.warn("抽取资料内嵌配图失败 materialId={} type={}: {}", material.getId(), source.type(), ex.getMessage());
            return Map.of();
        }
    }

    /**
     * 当题干明确引用配图但尚未嵌入图片时，从 PDF 渲染对应页并尝试视觉模型精准裁剪；
     * 视觉不可用或未定位到局部图时，降级保存原卷该页参考附图，保证学生做题可见图。
     */
    public QuestionImageAsset resolveFallbackDiagramForQuestion(
            Long userId,
            StudyMaterial material,
            int pageNo,
            String stemText,
            String modelName,
            Map<Integer, QuestionImageAsset> renderedPageCache
    ) {
        if (material == null || pageNo < 1) {
            return null;
        }
        SourceFile source = resolveSourceFile(userId, material);
        if (source == null || !"PDF".equals(source.type()) || !Files.isRegularFile(source.path())) {
            return null;
        }
        try (PDDocument document = Loader.loadPDF(source.path().toFile())) {
            if (pageNo > document.getNumberOfPages()) {
                return null;
            }
            PDFRenderer renderer = new PDFRenderer(document);
            BufferedImage pageImage = renderer.renderImageWithDPI(pageNo - 1, FALLBACK_RENDER_DPI, ImageType.RGB);

            // 1. 优先尝试视觉大模型定位裁剪该题对应的局部配图
            BufferedImage cropped = tryVisionCropDiagram(userId, pageImage, stemText, modelName);
            if (cropped != null) {
                return saveBufferedImage(cropped, pageNo, "题目配图（第" + pageNo + "页）");
            }

            // 2. 降级兜底：保存该页原卷参考附图（同页在单次任务内缓存复用）
            if (renderedPageCache != null && renderedPageCache.containsKey(pageNo)) {
                return renderedPageCache.get(pageNo);
            }
            QuestionImageAsset pageAsset = saveBufferedImage(
                    scaleDownIfNeeded(pageImage, MAX_IMAGE_WIDTH),
                    pageNo,
                    "原卷第" + pageNo + "页参考附图"
            );
            if (renderedPageCache != null && pageAsset != null) {
                renderedPageCache.put(pageNo, pageAsset);
            }
            return pageAsset;
        } catch (Exception ex) {
            log.warn("生成题目兜底配图失败 materialId={} page={}: {}", material.getId(), pageNo, ex.getMessage());
            return null;
        }
    }

    /** 读取已保存的题目配图字节（严格校验 32 位随机 hex 文件名，防止路径穿越）。 */
    public byte[] readImage(String filename) {
        if (!StringUtils.hasText(filename) || !filename.matches(FILENAME_PATTERN)) {
            throw new BusinessException(404, "题目配图不存在");
        }
        Path root = resolveImageRootDir();
        Path target = root.resolve(filename).normalize();
        if (!target.startsWith(root) || !Files.isRegularFile(target)) {
            throw new BusinessException(404, "题目配图不存在");
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException ex) {
            throw new BusinessException(500, "读取题目配图失败");
        }
    }

    private Map<Integer, List<QuestionImageAsset>> extractPdfEmbeddedImages(Path pdfPath, Set<Integer> targetPages)
            throws IOException {
        Map<Integer, List<QuestionImageAsset>> byPage = new LinkedHashMap<>();
        Set<String> seenHashes = new HashSet<>();
        int totalSaved = 0;

        try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
            int totalPages = document.getNumberOfPages();
            List<Integer> pagesToScan = new ArrayList<>();
            if (targetPages != null && !targetPages.isEmpty()) {
                targetPages.stream().filter(p -> p != null && p >= 1 && p <= totalPages).sorted().forEach(pagesToScan::add);
            } else {
                int cap = Math.min(totalPages, 20);
                for (int p = 1; p <= cap; p++) pagesToScan.add(p);
            }

            for (int pageNo : pagesToScan) {
                if (totalSaved >= MAX_IMAGES_PER_EXTRACT) break;
                PDPage page = document.getPage(pageNo - 1);
                List<BufferedImage> pageImages = new ArrayList<>();
                collectPdfImages(page.getResources(), pageImages, new HashSet<>(), 0);
                if (pageImages.isEmpty()) continue;

                float pageW = page.getMediaBox() == null ? 0f : page.getMediaBox().getWidth();
                float pageH = page.getMediaBox() == null ? 0f : page.getMediaBox().getHeight();
                int savedOnPage = 0;
                for (BufferedImage image : pageImages) {
                    if (savedOnPage >= MAX_IMAGES_PER_PAGE || totalSaved >= MAX_IMAGES_PER_EXTRACT) break;
                    if (!isEligibleDiagram(image, pageW, pageH, true)) continue;
                    BufferedImage scaled = scaleDownIfNeeded(image, MAX_IMAGE_WIDTH);
                    byte[] png = encodePng(scaled);
                    String hash = sha256(png);
                    if (!seenHashes.add(hash)) continue;
                    QuestionImageAsset asset = savePngBytes(
                            png, scaled.getWidth(), scaled.getHeight(), pageNo,
                            "第" + pageNo + "页图" + (savedOnPage + 1));
                    if (asset != null) {
                        byPage.computeIfAbsent(pageNo, k -> new ArrayList<>()).add(asset);
                        savedOnPage++;
                        totalSaved++;
                    }
                }
            }
        }
        return byPage;
    }

    private void collectPdfImages(
            PDResources resources,
            List<BufferedImage> collector,
            Set<PDResources> visited,
            int depth
    ) {
        if (resources == null || depth > 4 || !visited.add(resources)) {
            return;
        }
        for (COSName name : resources.getXObjectNames()) {
            try {
                PDXObject xObject = resources.getXObject(name);
                if (xObject instanceof PDImageXObject imageXObject) {
                    BufferedImage img = imageXObject.getImage();
                    if (img != null) {
                        collector.add(img);
                    }
                } else if (xObject instanceof PDFormXObject formXObject) {
                    collectPdfImages(formXObject.getResources(), collector, visited, depth + 1);
                }
            } catch (Exception ignored) {
                // 跳过损坏或不支持色彩空间的单个图像对象。
            }
        }
    }

    private Map<Integer, List<QuestionImageAsset>> extractDocxEmbeddedImages(Path docxPath) throws IOException {
        Map<Integer, List<QuestionImageAsset>> result = new LinkedHashMap<>();
        Set<String> seenHashes = new HashSet<>();
        int saved = 0;
        try (InputStream input = Files.newInputStream(docxPath); XWPFDocument doc = new XWPFDocument(input)) {
            for (XWPFPictureData pic : doc.getAllPictures()) {
                if (saved >= Math.min(12, MAX_IMAGES_PER_EXTRACT)) break;
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(pic.getData()));
                if (!isEligibleDiagram(img, 0f, 0f, false)) continue;
                BufferedImage scaled = scaleDownIfNeeded(img, MAX_IMAGE_WIDTH);
                byte[] png = encodePng(scaled);
                if (!seenHashes.add(sha256(png))) continue;
                QuestionImageAsset asset = savePngBytes(
                        png, scaled.getWidth(), scaled.getHeight(), 0, "文档配图" + (saved + 1));
                if (asset != null) {
                    result.computeIfAbsent(0, k -> new ArrayList<>()).add(asset);
                    saved++;
                }
            }
        }
        return result;
    }

    private Map<Integer, List<QuestionImageAsset>> extractPptxEmbeddedImages(Path pptxPath, Set<Integer> targetPages)
            throws IOException {
        Map<Integer, List<QuestionImageAsset>> byPage = new LinkedHashMap<>();
        Set<String> seenHashes = new HashSet<>();
        int totalSaved = 0;
        try (InputStream input = Files.newInputStream(pptxPath); XMLSlideShow slideShow = new XMLSlideShow(input)) {
            List<XSLFSlide> slides = slideShow.getSlides();
            for (int idx = 0; idx < slides.size() && totalSaved < MAX_IMAGES_PER_EXTRACT; idx++) {
                int pageNo = idx + 1;
                if (targetPages != null && !targetPages.isEmpty() && !targetPages.contains(pageNo)) continue;
                int savedOnPage = 0;
                for (XSLFShape shape : slides.get(idx).getShapes()) {
                    if (savedOnPage >= MAX_IMAGES_PER_PAGE || totalSaved >= MAX_IMAGES_PER_EXTRACT) break;
                    if (shape instanceof XSLFPictureShape picShape && picShape.getPictureData() != null) {
                        BufferedImage img = ImageIO.read(new ByteArrayInputStream(picShape.getPictureData().getData()));
                        if (!isEligibleDiagram(img, 0f, 0f, false)) continue;
                        BufferedImage scaled = scaleDownIfNeeded(img, MAX_IMAGE_WIDTH);
                        byte[] png = encodePng(scaled);
                        if (!seenHashes.add(sha256(png))) continue;
                        QuestionImageAsset asset = savePngBytes(
                                png, scaled.getWidth(), scaled.getHeight(), pageNo,
                                "第" + pageNo + "页图" + (savedOnPage + 1));
                        if (asset != null) {
                            byPage.computeIfAbsent(pageNo, k -> new ArrayList<>()).add(asset);
                            savedOnPage++;
                            totalSaved++;
                        }
                    }
                }
            }
        }
        return byPage;
    }

    /**
     * 过滤掉小图标、细长分割线、以及整页扫描底图。
     */
    static boolean isEligibleDiagram(BufferedImage img, float pdfPageW, float pdfPageH, boolean isPdf) {
        if (img == null) return false;
        int w = img.getWidth();
        int h = img.getHeight();
        if (w < MIN_IMAGE_DIM || h < MIN_IMAGE_DIM) {
            return false;
        }
        double aspect = (double) Math.max(w, h) / Math.max(1, Math.min(w, h));
        if (aspect > 8.0) {
            return false;
        }
        // 整页扫描底图（分辨率很大且长宽比接近 A4/纸张整页）不当作局部插图，留给后续视觉裁剪或整页附图处理。
        if (isPdf && w >= 1000 && h >= 1300 && pdfPageW > 0 && pdfPageH > 0) {
            double imgRatio = (double) w / h;
            double pageRatio = pdfPageW / pdfPageH;
            if (Math.abs(imgRatio - pageRatio) < 0.15) {
                return false;
            }
        }
        return true;
    }

    private BufferedImage tryVisionCropDiagram(
            Long userId,
            BufferedImage pageImage,
            String stemText,
            String modelName
    ) {
        if (aiConfigService == null || outboundUrlGuard == null || !StringUtils.hasText(stemText)) {
            return null;
        }
        try {
            AiConfigService.ResolvedAiConfig config = userId == null
                    ? aiConfigService.getResolvedConfig()
                    : aiConfigService.getResolvedConfig(userId);
            if (config == null || !Boolean.TRUE.equals(config.enabled()) || Boolean.TRUE.equals(config.mockMode())
                    || !StringUtils.hasText(config.apiKey()) || !StringUtils.hasText(config.baseUrl())) {
                return null;
            }
            String resolvedModel = StringUtils.hasText(modelName) ? modelName.trim() : config.defaultModel();
            if (!StringUtils.hasText(resolvedModel)) {
                return null;
            }
            URI target = OutboundUrlGuard.joinUrl(config.baseUrl(), config.chatPath(), "AI 视觉配图定位地址");
            outboundUrlGuard.checkRequestTarget(target, "AI 视觉配图定位地址");

            BufferedImage scaled = scaleDownIfNeeded(pageImage, 1024);
            byte[] pngBytes = encodePng(scaled);
            String dataUri = "data:image/png;base64," + Base64.getEncoder().encodeToString(pngBytes);
            String shortStem = stemText.length() > 160 ? stemText.substring(0, 160) : stemText;
            String prompt = """
                    这是习题集的一页图像。请找到与下面这道题目直接对应的插图/几何图/电路图/图表区域，
                    仅返回 JSON，不要输出其他任何内容：
                    {"found": true, "bbox": [ymin, xmin, ymax, xmax]}
                    其中坐标使用 0 到 1000 的归一化整数。如果该页没有找到对应配图，返回 {"found": false}。
                    题目：%s
                    """.formatted(shortStem);

            boolean isResponses = StringUtils.hasText(config.chatPath())
                    && config.chatPath().trim().toLowerCase(Locale.ROOT).contains("/responses");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", resolvedModel);
            body.put("temperature", 0.0);
            if (isResponses) {
                body.put("input", List.of(Map.of(
                        "role", "user",
                        "content", List.of(
                                Map.of("type", "input_text", "text", prompt),
                                Map.of("type", "input_image", "image_url", dataUri)
                        )
                )));
            } else {
                body.put("stream", false);
                body.put("messages", List.of(Map.of(
                        "role", "user",
                        "content", List.of(
                                Map.of("type", "text", "text", prompt),
                                Map.of("type", "image_url", "image_url", Map.of("url", dataUri))
                        )
                )));
            }

            HttpRequest request = HttpRequest.newBuilder(target)
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + config.apiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return null;
            }
            String reply = extractReplyText(response.body());
            return cropByNormalizedBbox(pageImage, reply);
        } catch (Exception ex) {
            log.debug("视觉定位裁剪配图跳过或失败: {}", ex.getMessage());
            return null;
        }
    }

    BufferedImage cropByNormalizedBbox(BufferedImage source, String jsonReply) {
        if (source == null || !StringUtils.hasText(jsonReply)) {
            return null;
        }
        try {
            String trimmed = jsonReply.trim();
            int start = trimmed.indexOf('{');
            int end = trimmed.lastIndexOf('}');
            if (start < 0 || end <= start) return null;
            JsonNode root = objectMapper.readTree(trimmed.substring(start, end + 1));
            if (!root.path("found").asBoolean(false)) return null;
            JsonNode bbox = root.path("bbox");
            if (!bbox.isArray() || bbox.size() != 4) return null;

            double ymin = bbox.get(0).asDouble(-1);
            double xmin = bbox.get(1).asDouble(-1);
            double ymax = bbox.get(2).asDouble(-1);
            double xmax = bbox.get(3).asDouble(-1);
            if (ymin < 0 || xmin < 0 || ymax <= ymin || xmax <= xmin || ymax > 1000 || xmax > 1000) {
                return null;
            }
            double areaRatio = ((ymax - ymin) / 1000.0) * ((xmax - xmin) / 1000.0);
            if (areaRatio < 0.015 || areaRatio > 0.78) {
                return null;
            }
            // 外扩 2% 留白避免裁切到标注字母
            ymin = Math.max(0, ymin - 20);
            xmin = Math.max(0, xmin - 20);
            ymax = Math.min(1000, ymax + 20);
            xmax = Math.min(1000, xmax + 20);

            int imgW = source.getWidth();
            int imgH = source.getHeight();
            int x = Math.max(0, (int) Math.floor(xmin * imgW / 1000.0));
            int y = Math.max(0, (int) Math.floor(ymin * imgH / 1000.0));
            int w = Math.min(imgW - x, (int) Math.ceil((xmax - xmin) * imgW / 1000.0));
            int h = Math.min(imgH - y, (int) Math.ceil((ymax - ymin) * imgH / 1000.0));
            if (w < MIN_IMAGE_DIM || h < MIN_IMAGE_DIM) {
                return null;
            }
            return source.getSubimage(x, y, w, h);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String extractReplyText(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode choices = root.path("choices");
            if (choices.isArray() && !choices.isEmpty()) {
                JsonNode content = choices.get(0).path("message").path("content");
                if (content.isTextual()) {
                    return content.asText("").trim();
                }
            }
            return root.path("output_text").asText("").trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    private SourceFile resolveSourceFile(Long userId, StudyMaterial material) {
        if (StringUtils.hasText(material.getFileUrl())) {
            Path local = Path.of(material.getFileUrl()).toAbsolutePath().normalize();
            if (Files.isRegularFile(local)) {
                String type = material.getMaterialType() == null ? "" : material.getMaterialType().trim().toUpperCase(Locale.ROOT);
                return new SourceFile(local, type);
            }
        }
        if (studyMaterialMapper != null && userId != null && material.getId() != null) {
            StudyResource sourceDoc = studyMaterialMapper.findPublishedSourceDocument(userId, material.getId());
            if (sourceDoc != null && StringUtils.hasText(sourceDoc.getDocumentUrl())) {
                String docUrl = sourceDoc.getDocumentUrl().trim();
                if (docUrl.matches("^/api/resources/files/[a-z0-9-]+/book\\.pdf$")) {
                    String slug = docUrl.substring("/api/resources/files/".length(), docUrl.length() - "/book.pdf".length());
                    Path pdfPath = Path.of(fileStorageProperties.getUploadDir(), "resources", slug, "book.pdf")
                            .toAbsolutePath().normalize();
                    if (Files.isRegularFile(pdfPath)) {
                        return new SourceFile(pdfPath, "PDF");
                    }
                } else if (docUrl.matches("^/open-books/[a-z0-9-]+/book\\.pdf$")) {
                    Path candidate = Path.of("frontend", "public", docUrl.substring(1)).toAbsolutePath().normalize();
                    if (Files.isRegularFile(candidate)) {
                        return new SourceFile(candidate, "PDF");
                    }
                }
            }
        }
        return null;
    }

    private QuestionImageAsset saveBufferedImage(BufferedImage image, int pageNo, String label) throws IOException {
        if (image == null) return null;
        BufferedImage scaled = scaleDownIfNeeded(image, MAX_IMAGE_WIDTH);
        byte[] png = encodePng(scaled);
        return savePngBytes(png, scaled.getWidth(), scaled.getHeight(), pageNo, label);
    }

    private QuestionImageAsset savePngBytes(byte[] png, int width, int height, int pageNo, String label) throws IOException {
        if (png == null || png.length == 0) return null;
        String filename = UUID.randomUUID().toString().replace("-", "") + ".png";
        Path root = resolveImageRootDir();
        Path target = root.resolve(filename).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException(500, "题目配图存储路径异常");
        }
        Files.write(target, png);
        return new QuestionImageAsset(PUBLIC_PREFIX + filename, pageNo, label, width, height);
    }

    private Path resolveImageRootDir() {
        try {
            Path base = Path.of(fileStorageProperties.getUploadDir()).toAbsolutePath().normalize();
            Path dir = base.resolve(IMAGE_DIR_NAME).normalize();
            if (!dir.startsWith(base)) {
                throw new BusinessException(500, "题目配图目录配置异常");
            }
            Files.createDirectories(dir);
            return dir;
        } catch (IOException ex) {
            throw new BusinessException(500, "创建题目配图目录失败");
        }
    }

    private BufferedImage scaleDownIfNeeded(BufferedImage src, int maxWidth) {
        if (src == null || src.getWidth() <= maxWidth) {
            return src;
        }
        int newW = maxWidth;
        int newH = Math.max(1, (int) Math.round((double) src.getHeight() * maxWidth / src.getWidth()));
        BufferedImage dst = new BufferedImage(newW, newH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(src, 0, 0, newW, newH, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    private byte[] encodePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception ex) {
            return UUID.randomUUID().toString();
        }
    }

    private record SourceFile(Path path, String type) {
    }

    public record QuestionImageAsset(String url, int pageNo, String label, int width, int height) {
    }
}
