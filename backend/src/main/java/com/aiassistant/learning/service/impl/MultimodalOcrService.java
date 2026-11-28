package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedPage;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.service.AiConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 多模态视觉大模型 OCR 兜底提取器。
 *
 * <p>当遇到无文字层的扫描版 PDF 或拍照题目/板书图片时，将 PDF 逐页渲染为 PNG（最多前 8 页控制耗时与成本）
 * 或直接读取上传图片，以 OpenAI 兼容多模态 image_url（data URI）格式调用已配置的真实 AI 模型提取文本；
 * 未配置真实模型或处于演示模式时返回 null，交由上层给出清晰的操作提示。</p>
 */
@Component
public class MultimodalOcrService {

    private static final Logger log = LoggerFactory.getLogger(MultimodalOcrService.class);
    private static final int MAX_OCR_PDF_PAGES = 8;
    private static final float OCR_RENDER_DPI = 150f;
    private static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024;
    private static final String OCR_PROMPT =
            "请精准识别并提取这张学习资料/试题图片中的全部文字、标题、公式（可用简洁纯文本或 LaTeX 表示）与选项，按原阅读顺序输出纯文本，不要添加额外解释。";

    private final AiConfigService aiConfigService;
    private final OutboundUrlGuard outboundUrlGuard;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public MultimodalOcrService(
            AiConfigService aiConfigService,
            OutboundUrlGuard outboundUrlGuard,
            ObjectMapper objectMapper
    ) {
        this.aiConfigService = aiConfigService;
        this.outboundUrlGuard = outboundUrlGuard;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * 为指定用户构建可传入 {@link MaterialFileParser#parse(Path, String, MaterialFileParser.OcrExtractor)} 的回调。
     */
    public MaterialFileParser.OcrExtractor forUser(Long userId) {
        return (path, materialType) -> extract(userId, path, materialType);
    }

    public ParsedFile extract(Long userId, Path path, String materialType) {
        AiConfigService.ResolvedAiConfig config;
        try {
            config = aiConfigService.getResolvedConfig(userId);
        } catch (Exception ex) {
            log.debug("读取用户 AI 配置失败，跳过多模态 OCR: {}", ex.getMessage());
            return null;
        }
        if (config == null || !Boolean.TRUE.equals(config.enabled()) || Boolean.TRUE.equals(config.mockMode())
                || !StringUtils.hasText(config.apiKey()) || !StringUtils.hasText(config.defaultModel())) {
            return null;
        }
        String type = materialType == null ? "" : materialType.trim().toUpperCase(Locale.ROOT);
        try {
            if ("PDF".equals(type)) {
                return extractScannedPdf(config, path);
            }
            if (List.of("IMAGE", "PNG", "JPG", "JPEG", "WEBP").contains(type)) {
                return extractImage(config, path);
            }
            return null;
        } catch (Exception ex) {
            log.warn("多模态 OCR 提取失败 type={} file={}: {}", type, path.getFileName(), ex.getMessage());
            return null;
        }
    }

    private ParsedFile extractScannedPdf(AiConfigService.ResolvedAiConfig config, Path path) throws Exception {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            int totalPages = document.getNumberOfPages();
            int pagesToOcr = Math.min(totalPages, MAX_OCR_PDF_PAGES);
            PDFRenderer renderer = new PDFRenderer(document);
            List<ParsedPage> pages = new ArrayList<>();
            List<String> extractedTexts = new ArrayList<>();

            for (int pageIndex = 0; pageIndex < pagesToOcr; pageIndex++) {
                BufferedImage image = renderer.renderImageWithDPI(pageIndex, OCR_RENDER_DPI, ImageType.RGB);
                byte[] pngBytes = encodePng(image);
                String text = callVisionOcr(config, pngBytes, "image/png");
                String normalized = MaterialTextChunker.normalize(text);
                pages.add(new ParsedPage(pageIndex + 1, normalized));
                if (StringUtils.hasText(normalized)) {
                    extractedTexts.add(normalized);
                }
            }
            for (int remaining = pagesToOcr + 1; remaining <= totalPages; remaining++) {
                pages.add(new ParsedPage(remaining, ""));
            }
            if (extractedTexts.isEmpty()) {
                return null;
            }
            return new ParsedFile(String.join("\n", extractedTexts), totalPages, pages);
        }
    }

    private ParsedFile extractImage(AiConfigService.ResolvedAiConfig config, Path path) throws Exception {
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) {
            return null;
        }
        String mimeType = detectImageMimeType(bytes);
        String text = callVisionOcr(config, bytes, mimeType);
        String normalized = MaterialTextChunker.normalize(text);
        if (!StringUtils.hasText(normalized)) {
            return null;
        }
        return new ParsedFile(normalized, 1, List.of(new ParsedPage(1, normalized)));
    }

    private String callVisionOcr(AiConfigService.ResolvedAiConfig config, byte[] imageBytes, String mimeType) throws Exception {
        URI target = OutboundUrlGuard.joinUrl(config.baseUrl(), config.chatPath(), "AI 视觉接口地址");
        outboundUrlGuard.checkRequestTarget(target, "AI 视觉接口地址");

        String dataUri = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(imageBytes);
        Map<String, Object> body = buildVisionRequestBody(config, dataUri);
        HttpRequest request = HttpRequest.newBuilder(target)
                .timeout(Duration.ofSeconds(90))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + config.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.warn("多模态 OCR 接口返回 HTTP {}", response.statusCode());
            return "";
        }
        JsonNode root = objectMapper.readTree(response.body());
        JsonNode choices = root.path("choices");
        if (choices.isArray() && !choices.isEmpty()) {
            JsonNode content = choices.get(0).path("message").path("content");
            if (content.isTextual()) {
                return content.asText("").trim();
            }
        }
        String outputText = root.path("output_text").asText("").trim();
        if (StringUtils.hasText(outputText)) {
            return outputText;
        }
        return "";
    }

    private Map<String, Object> buildVisionRequestBody(AiConfigService.ResolvedAiConfig config, String dataUri) {
        boolean isResponses = StringUtils.hasText(config.chatPath())
                && config.chatPath().trim().toLowerCase(Locale.ROOT).contains("/responses");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.defaultModel().trim());
        body.put("temperature", 0.1);
        if (isResponses) {
            body.put("input", List.of(Map.of(
                    "role", "user",
                    "content", List.of(
                            Map.of("type", "input_text", "text", OCR_PROMPT),
                            Map.of("type", "input_image", "image_url", dataUri)
                    )
            )));
            return body;
        }
        body.put("stream", false);
        body.put("messages", List.of(Map.of(
                "role", "user",
                "content", List.of(
                        Map.of("type", "text", "text", OCR_PROMPT),
                        Map.of("type", "image_url", "image_url", Map.of("url", dataUri))
                )
        )));
        return body;
    }

    private byte[] encodePng(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private String detectImageMimeType(byte[] bytes) {
        if (bytes.length >= 4 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "image/png";
        }
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return "image/jpeg";
    }
}
