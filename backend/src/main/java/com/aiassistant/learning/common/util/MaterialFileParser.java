package com.aiassistant.learning.common.util;

import com.aiassistant.learning.common.exception.BusinessException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFNotes;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTableRow;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

/** 只提取原始文件文本和页码；分块、持久化及解析状态由调用方负责。 */
public final class MaterialFileParser {
    private static final Charset GB18030 = Charset.forName("GB18030");

    private MaterialFileParser() {
    }

    /**
     * 扫描版 PDF 或拍照图片的 OCR 兜底提取器，由调用方按需注入（如多模态视觉大模型 OCR）。
     */
    @FunctionalInterface
    public interface OcrExtractor {
        ParsedFile extract(Path path, String materialType);
    }

    public static ParsedFile parse(Path path, String materialType) {
        return parse(path, materialType, null);
    }

    public static ParsedFile parse(Path path, String materialType, OcrExtractor ocrExtractor) {
        if (path == null || !Files.isRegularFile(path)) {
            throw new BusinessException(404, "原始文件不存在");
        }
        String type = materialType == null ? "" : materialType.trim().toUpperCase(Locale.ROOT);
        try {
            return switch (type) {
                case "TXT", "TEXT" -> parseText(path, false);
                case "MARKDOWN", "MD" -> parseText(path, true);
                case "PDF" -> parsePdf(path, ocrExtractor);
                case "DOCX" -> parseDocx(path);
                case "PPTX" -> parsePptx(path);
                case "IMAGE", "PNG", "JPG", "JPEG", "WEBP" -> parseImage(path, type, ocrExtractor);
                default -> throw new BusinessException("暂不支持解析该文件类型");
            };
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(type + " 文件无法解析，请确认文件格式正确、未损坏且未加密");
        }
    }

    private static ParsedFile parseText(Path path, boolean markdown) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        String label = markdown ? "Markdown" : "TXT";
        if (startsWith(bytes, 0xff, 0xfe) || startsWith(bytes, 0xfe, 0xff)
                || startsWith(bytes, 0x00, 0x00, 0xfe, 0xff)) {
            throw new BusinessException("暂不支持 UTF-16/UTF-32 文本，请另存为 UTF-8 后重新上传");
        }
        if (startsWith(bytes, 0x50, 0x4b, 0x03, 0x04) || startsWith(bytes, 0x25, 0x50, 0x44, 0x46)
                || startsWith(bytes, 0x89, 0x50, 0x4e, 0x47) || startsWith(bytes, 0xff, 0xd8, 0xff)
                || startsWith(bytes, 0x47, 0x49, 0x46, 0x38)) {
            throw new BusinessException(label + " 文件包含二进制文件内容，请使用正确的文件格式上传");
        }
        boolean utf8Bom = startsWith(bytes, 0xef, 0xbb, 0xbf);
        String text;
        try {
            text = decode(bytes, utf8Bom ? 3 : 0, StandardCharsets.UTF_8);
        } catch (CharacterCodingException invalidUtf8) {
            if (utf8Bom) {
                throw invalidTextEncoding(label);
            }
            try {
                // GB18030 兼容 GBK，包括 GBK 无法表示的四字节字符；两次解码都不允许替换坏字节。
                text = decode(bytes, 0, GB18030);
            } catch (CharacterCodingException invalidLegacyEncoding) {
                throw invalidTextEncoding(label);
            }
        }
        if (text.codePoints().anyMatch(value -> value == 0xfffd
                || (Character.isISOControl(value) && value != '\n' && value != '\r' && value != '\t' && value != '\f'))) {
            throw new BusinessException(label + " 文件包含二进制控制字符或无效文字，请另存为 UTF-8 后重新上传");
        }
        String normalized = markdown ? cleanMarkdownText(text) : text;
        return unpaged(normalized, label + " 文件没有可解析的文字内容");
    }

    /**
     * 轻量清理 Markdown 中的 YAML front-matter 与多余装饰，同时保留标题层次与正文结构便于分块和检索。
     */
    static String cleanMarkdownText(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n");
        if (text.startsWith("---\n")) {
            int end = text.indexOf("\n---\n", 4);
            if (end > 0 && end < 1500) {
                text = text.substring(end + 5);
            }
        }
        // 将 Markdown 图片 ![alt](url) 转成可读提示，链接 [text](url) 保留可读锚文本
        text = text.replaceAll("!\\[([^\\]]*)\\]\\([^)]+\\)", "$1");
        text = text.replaceAll("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)", "$1");
        return text;
    }

    private static String decode(byte[] bytes, int offset, Charset charset) throws CharacterCodingException {
        return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
    }

    private static BusinessException invalidTextEncoding(String label) {
        return new BusinessException(label + " 文件编码无法识别或内容已损坏，请另存为 UTF-8（或 GB18030/GBK）后重新上传");
    }

    public record PdfTextProbe(int totalPages, boolean hasTextLayer) {
    }

    /**
     * 快速检测 PDF 是否包含可选中文字层（逐页扫描并在发现首段有效文字时立即提前结束）。
     */
    public static PdfTextProbe probePdfTextLayer(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return new PdfTextProbe(0, false);
        }
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            int totalPages = document.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            for (int pageNo = 1; pageNo <= totalPages; pageNo++) {
                stripper.setStartPage(pageNo);
                stripper.setEndPage(pageNo);
                String pageText = MaterialTextChunker.normalize(stripper.getText(document));
                if (hasVisibleText(pageText)) {
                    return new PdfTextProbe(totalPages, true);
                }
            }
            return new PdfTextProbe(totalPages, false);
        } catch (Exception ex) {
            return new PdfTextProbe(0, false);
        }
    }

    /** 一次遍历页树。PDFBox 会跳过没有内容流的页面，按物理页编号回填，保留空页。 */
    public static ParsedFile readPdfPages(Path path) throws IOException {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            int count = document.getNumberOfPages();
            List<ParsedPage> pages = new ArrayList<>(count);
            for (int n = 1; n <= count; n++) pages.add(new ParsedPage(n, ""));
            StringWriter buffer = new StringWriter();
            new PDFTextStripper() {
                @Override
                protected void writePage() throws IOException {
                    buffer.getBuffer().setLength(0);
                    super.writePage();
                    String text = MaterialTextChunker.normalize(buffer.toString().replace('\f', '\n'));
                    int n = getCurrentPageNo();
                    if (hasVisibleText(text)) pages.set(n - 1, new ParsedPage(n, text));
                }
            }.writeText(document, buffer);
            return fromPdfPages(pages);
        }
    }

    public static ParsedFile fromPdfPages(List<ParsedPage> pages) {
        String text = pages.stream().map(ParsedPage::text).filter(value -> !value.isEmpty())
                .collect(java.util.stream.Collectors.joining("\n"));
        return new ParsedFile(text, pages.size(), pages);
    }

    /** 仅接受页数可核对的原文，保留首尾和连续空页。 */
    public static ParsedFile fromPdfSource(String source, int pageCount) {
        String[] texts = source.split("\f", -1);
        if (texts.length != pageCount) return null;
        List<ParsedPage> pages = new ArrayList<>(texts.length);
        for (int i = 0; i < texts.length; i++) {
            pages.add(new ParsedPage(i + 1, MaterialTextChunker.normalize(texts[i])));
        }
        return fromPdfPages(pages);
    }

    private static ParsedFile parsePdf(Path path, OcrExtractor ocrExtractor) throws IOException {
        ParsedFile pdf = readPdfPages(path);
        if (!pdf.text().isEmpty()) return pdf;
        if (ocrExtractor != null) {
            ParsedFile ocrResult = ocrExtractor.extract(path, "PDF");
            if (ocrResult != null && hasVisibleText(ocrResult.text())) {
                return ocrResult;
            }
        }
        throw new BusinessException("PDF 未提取到文字层，可能是扫描件或图片 PDF。系统在 Docker 环境下会自动启用本地 OCR（OCRmyPDF），也可配置视觉多模态 AI 模型或先转换为可搜索 PDF 后重新上传");
    }

    private static ParsedFile parseDocx(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path); XWPFDocument document = new XWPFDocument(input)) {
            List<String> paragraphs = document.getParagraphs().stream()
                    .map(paragraph -> MaterialTextChunker.normalize(paragraph.getText()))
                    .filter(MaterialFileParser::hasVisibleText).toList();
            return unpaged(String.join("\n", paragraphs), "Word 文件没有可解析的段落文字，请确认文档包含正文，图片内容需先进行 OCR 转换");
        }
    }

    /**
     * 使用已引入的 Apache POI（XMLSlideShow）解析 PPTX 课件：
     * 逐页提取文本框、表格单元格与演讲者备注，并保留物理幻灯片页码。
     */
    private static ParsedFile parsePptx(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path); XMLSlideShow slideShow = new XMLSlideShow(input)) {
            List<XSLFSlide> slides = slideShow.getSlides();
            List<ParsedPage> pages = new ArrayList<>();
            List<String> slideTexts = new ArrayList<>();
            int slideNo = 1;
            for (XSLFSlide slide : slides) {
                List<String> lines = new ArrayList<>();
                for (XSLFShape shape : slide.getShapes()) {
                    extractShapeText(shape, lines);
                }
                XSLFNotes notes = slide.getNotes();
                if (notes != null) {
                    List<String> noteLines = new ArrayList<>();
                    for (XSLFShape shape : notes.getShapes()) {
                        extractShapeText(shape, noteLines);
                    }
                    // 过滤掉只含纯页码的备注占位符
                    List<String> meaningfulNotes = noteLines.stream()
                            .filter(line -> !line.matches("^\\d{1,4}$"))
                            .toList();
                    if (!meaningfulNotes.isEmpty()) {
                        lines.add("【讲师备注】" + String.join("\n", meaningfulNotes));
                    }
                }
                String pageText = MaterialTextChunker.normalize(String.join("\n", lines));
                if (!hasVisibleText(pageText)) {
                    pageText = "";
                }
                pages.add(new ParsedPage(slideNo, pageText));
                if (!pageText.isEmpty()) {
                    slideTexts.add(pageText);
                }
                slideNo++;
            }
            if (slideTexts.isEmpty()) {
                throw new BusinessException("PPTX 课件没有可解析的文字内容，若整份课件均为纯图片请先使用视觉 OCR 或导出文字后上传");
            }
            return new ParsedFile(String.join("\n", slideTexts), slides.size(), pages);
        }
    }

    private static void extractShapeText(XSLFShape shape, List<String> collector) {
        if (shape instanceof XSLFTextShape textShape) {
            String text = MaterialTextChunker.normalize(textShape.getText());
            if (hasVisibleText(text)) {
                collector.add(text);
            }
        } else if (shape instanceof XSLFTable table) {
            for (XSLFTableRow row : table.getRows()) {
                List<String> cells = new ArrayList<>();
                for (XSLFTableCell cell : row.getCells()) {
                    String cellText = MaterialTextChunker.normalize(cell.getText());
                    if (hasVisibleText(cellText)) {
                        cells.add(cellText.replace("\n", " "));
                    }
                }
                if (!cells.isEmpty()) {
                    collector.add(String.join(" | ", cells));
                }
            }
        }
    }

    private static ParsedFile parseImage(Path path, String type, OcrExtractor ocrExtractor) {
        if (ocrExtractor != null) {
            ParsedFile ocrResult = ocrExtractor.extract(path, type);
            if (ocrResult != null && hasVisibleText(ocrResult.text())) {
                return ocrResult;
            }
        }
        throw new BusinessException("图片资料需要通过多模态视觉模型 OCR 提取文字，请先在「AI 配置」中启用真实视觉模型（关闭演示模式）后再重新解析");
    }

    private static ParsedFile unpaged(String text, String emptyMessage) {
        String normalized = MaterialTextChunker.normalize(text);
        if (!hasVisibleText(normalized)) throw new BusinessException(emptyMessage);
        return new ParsedFile(normalized, null, List.of(new ParsedPage(null, normalized)));
    }

    private static boolean hasVisibleText(String value) {
        return value != null && value.codePoints().anyMatch(character -> !Character.isWhitespace(character)
                && !Character.isSpaceChar(character) && Character.getType(character) != Character.FORMAT
                && !Character.isISOControl(character));
    }

    private static boolean startsWith(byte[] value, int... prefix) {
        if (value.length < prefix.length) return false;
        for (int index = 0; index < prefix.length; index++) {
            if (Byte.toUnsignedInt(value[index]) != prefix[index]) return false;
        }
        return true;
    }

    public record ParsedFile(String text, Integer totalPages, List<ParsedPage> pages) {
        public ParsedFile {
            pages = List.copyOf(pages);
        }
    }

    public record ParsedPage(Integer pageNo, String text) {
    }
}
