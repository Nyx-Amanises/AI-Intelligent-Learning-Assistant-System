package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.vo.resource.AdminResourceAutofillVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Year;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 管理员上传书籍/资料时的 Chat AI 辅助编目器。
 *
 * <p>基于前端轻量提取的文档元数据与前几页样本正文，调用系统已配置的 Chat AI
 * 提取结构化编目信息，并对输出做严格的防幻觉校验与字段清洗。</p>
 */
@Slf4j
@Component
public class AdminResourceMetadataExtractor {

    private static final int MAX_PROMPT_SAMPLE_CHARS = 10_000;
    private static final Set<String> VALID_RESOURCE_KINDS = Set.of("TEXTBOOK", "COURSE_PACK", "REVIEW_PACK", "EXERCISE_SET");
    private static final List<String> STANDARD_SUBJECTS = List.of(
            "计算机", "人工智能", "操作系统", "计算机网络", "数据库", "计算机组成原理",
            "软件工程", "离散数学", "高等数学", "线性代数", "概率论与数理统计", "大学物理",
            "化学", "信号与系统", "电子信息", "大学英语", "经济学", "管理学",
            "心理学", "哲学", "历史", "文学", "地理", "国学与传统科技"
    );
    private static final Map<String, String> SUBJECT_ALIASES = Map.ofEntries(
            Map.entry("计网", "计算机网络"),
            Map.entry("网络", "计算机网络"),
            Map.entry("计组", "计算机组成原理"),
            Map.entry("高数", "高等数学"),
            Map.entry("微积分", "高等数学"),
            Map.entry("线代", "线性代数"),
            Map.entry("概率", "概率论与数理统计"),
            Map.entry("概率论", "概率论与数理统计"),
            Map.entry("物理", "大学物理"),
            Map.entry("英语", "大学英语"),
            Map.entry("信号", "信号与系统"),
            Map.entry("电子电路", "电子信息"),
            Map.entry("机器学习", "人工智能"),
            Map.entry("深度学习", "人工智能"),
            Map.entry("算法", "计算机"),
            Map.entry("数据结构", "计算机"),
            Map.entry("编程", "计算机"),
            Map.entry("计算机科学", "计算机"),
            Map.entry("数据库系统", "数据库"),
            Map.entry("国学科技", "国学与传统科技")
    );
    private static final Set<String> PLACEHOLDER_VALUES = Set.of(
            "未知", "无", "暂无", "不详", "未提供", "未提及", "空", "null", "none", "n/a", "unknown", "管理员上传"
    );
    private static final Pattern ISBN_13_PATTERN = Pattern.compile("97[89]\\d{10}");
    private static final Pattern ISBN_10_PATTERN = Pattern.compile("\\d{9}[\\dX]");
    private static final Pattern YEAR_PATTERN = Pattern.compile("(19\\d{2}|20\\d{2})");
    private static final Pattern ISBN_TEXT_PATTERN = Pattern.compile(
            "(?i)ISBN(?:-1[03])?[:：\\s]*([0-9X\\-\\s]{10,20})");

    private final AiChatService aiChatService;
    private final AiConfigService aiConfigService;
    private final ObjectMapper objectMapper;

    @Autowired
    public AdminResourceMetadataExtractor(
            @Autowired(required = false) AiChatService aiChatService,
            @Autowired(required = false) AiConfigService aiConfigService,
            ObjectMapper objectMapper
    ) {
        this.aiChatService = aiChatService;
        this.aiConfigService = aiConfigService;
        this.objectMapper = objectMapper == null ? new ObjectMapper() : objectMapper;
    }

    public AdminResourceAutofillVO extract(Long userId, AdminResourceAutofillRequest request) {
        if (request == null || !hasUsableInput(request)) {
            throw new BusinessException("请先选择书籍文件或填写书名后再使用 AI 智能填写");
        }

        AiConfigService.ResolvedAiConfig config = aiConfigService == null ? null : aiConfigService.getResolvedConfig(userId);
        if (config == null || !Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("尚未启用 AI 功能，请先在「AI 配置」中启用并配置 Chat 模型");
        }

        if (Boolean.TRUE.equals(config.mockMode())) {
            return buildRuleFallback(request, "当前处于 AI Mock 模式，已根据文件名与文档内容做规则提取，请核对补充");
        }

        if (aiChatService == null || !StringUtils.hasText(config.apiKey())) {
            throw new BusinessException("Chat AI 接口或 API Key 尚未配置，请先在「AI 配置」中完善聊天模型配置");
        }
        String modelName = StringUtils.hasText(config.defaultModel()) ? config.defaultModel().trim() : null;
        if (modelName == null) {
            throw new BusinessException("Chat AI 默认模型未配置，请先在「AI 配置」中选择默认聊天模型");
        }

        String systemPrompt = buildSystemPrompt();
        String userPrompt = buildUserPrompt(request);
        String rawReply = AiUsageContext.callWithScene(
                AiUsageContext.SCENE_RESOURCE_AUTOFILL,
                () -> aiChatService.chat(systemPrompt, userPrompt, modelName, 0.1D)
        );
        JsonNode json = parseJsonObject(rawReply);
        if (json == null || !json.isObject()) {
            log.warn("Chat AI 返回的资料编目结果无法解析为 JSON，raw={}", truncate(rawReply, 400));
            throw new BusinessException(502, "Chat AI 返回格式异常，请稍后重试或手动填写");
        }

        return sanitizeAndBuild(json, request, modelName);
    }

    private static boolean hasUsableInput(AdminResourceAutofillRequest request) {
        return StringUtils.hasText(request.getFileName())
                || StringUtils.hasText(request.getExistingTitle())
                || StringUtils.hasText(request.getPdfTitle())
                || StringUtils.hasText(request.getSampleText());
    }

    private String buildSystemPrompt() {
        return """
                你是高校数字图书馆的智能教材编目助手。请根据管理员上传文档的文件名、文档元数据与前几页样本内容，提取并整理标准的资料编目信息。

                【输出要求】
                1. 只返回一个合法的 JSON 对象，不要包含 Markdown 代码块（```）、注释或任何额外解释文字。
                2. JSON 字段定义如下：
                   - "title": string，规范书名或资料名称（去掉 .pdf/.txt/.md 后缀与无意义的下载站水印，不超过 200 字）。
                   - "subject": string，所属学科。请优先从以下标准学科列表中选择最匹配的一个：%s；若明显不属于以上任何学科，再给出简洁的中文学科名称。
                   - "resourceKind": string，仅允许以下四个值之一：
                     * "TEXTBOOK"（教材、专著、经典技术书籍、参考书）
                     * "COURSE_PACK"（课程讲义、PPT 讲义、实验指导书、教学大纲）
                     * "REVIEW_PACK"（复习笔记、重点整理、速查手册）
                     * "EXERCISE_SET"（习题集、真题试卷、模拟卷、课后题解答、题库）
                   - "author": string，作者姓名（多位作者用 " / " 分隔；若文档中未明确出现作者，返回 ""）。
                   - "publisher": string，出版社或发布机构/来源（若未明确出现，返回 ""）。
                   - "publicationYear": integer 或 null，4 位数字出版年份（如 2024；若未明确出现，返回 null）。
                   - "isbn": string，13 位或 10 位 ISBN（如 "9787040511888"；若文档中未明确出现 ISBN，返回 ""）。
                   - "knowledgePoints": string，提取 3 至 6 个核心知识点关键词，使用英文逗号 "," 分隔（如 "线性表, 栈与队列, 二叉树, 图算法, 排序"）。
                   - "summary": string，80 至 220 字的客观中文资料简介，概括核心主题、主要内容结构与适用读者。
                   - "difficultyLevel": integer，1 到 5 的难度等级（1=零基础入门，2=基础通识，3=本科专业/标准教材，4=进阶提高/考研专业，5=高阶专著/研究级）。

                【防幻觉硬性规则】
                - author、publisher、publicationYear、isbn 只有在给定材料（文件名、文档元数据、扉页、版权页、前言或正文样本）中明确出现或有确凿依据时才填写；不确定时必须留空（"" 或 null），严禁猜测或编造假 ISBN、假出版年份或假出版社。
                - summary 与 knowledgePoints 应忠实于材料内容，不编造不存在的章节。
                """.formatted(String.join("、", STANDARD_SUBJECTS));
    }

    private String buildUserPrompt(AdminResourceAutofillRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append("请从以下文档信息中提取编目 JSON：\n");
        if (StringUtils.hasText(request.getFileName())) {
            sb.append("- 原始文件名: ").append(request.getFileName().trim()).append('\n');
        }
        if (StringUtils.hasText(request.getFileType())) {
            sb.append("- 文件格式: ").append(request.getFileType().trim().toUpperCase(Locale.ROOT)).append('\n');
        }
        if (request.getPageCount() != null) {
            sb.append("- 文档总页数: ").append(request.getPageCount()).append('\n');
        }
        if (StringUtils.hasText(request.getExistingTitle())) {
            sb.append("- 表单当前书名: ").append(request.getExistingTitle().trim()).append('\n');
        }
        if (StringUtils.hasText(request.getPdfTitle())) {
            sb.append("- 文档内置 Title: ").append(request.getPdfTitle().trim()).append('\n');
        }
        if (StringUtils.hasText(request.getPdfAuthor())) {
            sb.append("- 文档内置 Author: ").append(request.getPdfAuthor().trim()).append('\n');
        }
        if (StringUtils.hasText(request.getPdfSubject())) {
            sb.append("- 文档内置 Subject: ").append(request.getPdfSubject().trim()).append('\n');
        }
        if (StringUtils.hasText(request.getPdfKeywords())) {
            sb.append("- 文档内置 Keywords: ").append(request.getPdfKeywords().trim()).append('\n');
        }
        String sample = request.getSampleText() == null ? "" : request.getSampleText().trim();
        if (!sample.isEmpty()) {
            sb.append("\n【文档前几页正文样本】\n");
            sb.append(truncate(sample, MAX_PROMPT_SAMPLE_CHARS));
        } else {
            sb.append("\n【文档前几页正文样本】\n（未提取到可选中文本层，可能为纯图片扫描版 PDF；请仅基于文件名与元数据谨慎推断，不确定的出版信息留空。）");
        }
        return sb.toString();
    }

    private AdminResourceAutofillVO sanitizeAndBuild(JsonNode json, AdminResourceAutofillRequest request, String modelName) {
        String fallbackTitle = inferFallbackTitle(request);
        String title = cleanText(textOf(json, "title"), 200);
        if (title == null) {
            title = fallbackTitle;
        }
        String subject = normalizeSubject(textOf(json, "subject"));
        String resourceKind = normalizeResourceKind(textOf(json, "resourceKind"));
        String author = cleanOptionalFact(textOf(json, "author"), 200);
        String publisher = cleanOptionalFact(textOf(json, "publisher"), 200);
        Integer publicationYear = normalizeYear(json.get("publicationYear"));
        String isbn = normalizeIsbn(textOf(json, "isbn"));
        String knowledgePoints = normalizeKnowledgePoints(json.get("knowledgePoints"));
        String summary = cleanSummary(textOf(json, "summary"));
        int difficulty = normalizeDifficulty(json.get("difficultyLevel"));

        boolean hasSample = StringUtils.hasText(request.getSampleText()) && request.getSampleText().trim().length() >= 40;
        String note = hasSample
                ? "已由 Chat AI（" + modelName + "）根据文档内容自动填写，请核对并按需修改后确认上传"
                : "文档未提取到足够文字层，已由 Chat AI（" + modelName + "）结合文件名与属性推断，请重点核对";

        return AdminResourceAutofillVO.builder()
                .title(title)
                .subject(subject)
                .resourceKind(resourceKind)
                .author(author)
                .publisher(publisher)
                .publicationYear(publicationYear)
                .isbn(isbn)
                .knowledgePoints(knowledgePoints)
                .summary(summary)
                .difficultyLevel(difficulty)
                .modelName(modelName)
                .mockFallback(false)
                .note(note)
                .build();
    }

    private AdminResourceAutofillVO buildRuleFallback(AdminResourceAutofillRequest request, String note) {
        String title = inferFallbackTitle(request);
        String sample = request.getSampleText() == null ? "" : request.getSampleText();
        String combined = (title == null ? "" : title) + " " + (request.getPdfSubject() == null ? "" : request.getPdfSubject())
                + " " + truncate(sample, 2000);
        String subject = guessSubjectByKeywords(combined);
        String resourceKind = guessKindByKeywords(combined);
        String author = cleanOptionalFact(request.getPdfAuthor(), 200);
        String isbn = extractIsbnFromText(sample);
        String kp = normalizeKnowledgePointsFromString(request.getPdfKeywords());
        if (kp == null) {
            kp = subject;
        }
        String summary = buildRuleSummary(title, subject, request.getPageCount(), sample);
        return AdminResourceAutofillVO.builder()
                .title(title)
                .subject(subject)
                .resourceKind(resourceKind)
                .author(author)
                .publisher(null)
                .publicationYear(null)
                .isbn(isbn)
                .knowledgePoints(kp)
                .summary(summary)
                .difficultyLevel(3)
                .modelName("mock-rule-extractor")
                .mockFallback(true)
                .note(note)
                .build();
    }

    private JsonNode parseJsonObject(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            trimmed = trimmed.replaceFirst("^```[a-zA-Z0-9_-]*\\s*", "");
            trimmed = trimmed.replaceFirst("\\s*```\\s*$", "");
            trimmed = trimmed.trim();
        }
        try {
            return objectMapper.readTree(trimmed);
        } catch (Exception ignored) {
            int start = trimmed.indexOf('{');
            int end = trimmed.lastIndexOf('}');
            if (start >= 0 && end > start) {
                try {
                    return objectMapper.readTree(trimmed.substring(start, end + 1));
                } catch (Exception ex) {
                    return null;
                }
            }
            return null;
        }
    }

    private static String textOf(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull() || child.isMissingNode()) {
            return null;
        }
        return child.isTextual() ? child.asText() : child.toString();
    }

    private static String cleanText(String raw, int maxLen) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return truncate(cleaned, maxLen);
    }

    private static String cleanOptionalFact(String raw, int maxLen) {
        String cleaned = cleanText(raw, maxLen);
        if (cleaned == null) {
            return null;
        }
        if (PLACEHOLDER_VALUES.contains(cleaned.toLowerCase(Locale.ROOT))) {
            return null;
        }
        return cleaned;
    }

    private static String normalizeSubject(String raw) {
        String cleaned = cleanOptionalFact(raw, 100);
        if (cleaned == null) {
            return "计算机";
        }
        if (STANDARD_SUBJECTS.contains(cleaned)) {
            return cleaned;
        }
        String alias = SUBJECT_ALIASES.get(cleaned);
        if (alias != null) {
            return alias;
        }
        for (String standard : STANDARD_SUBJECTS) {
            if (cleaned.contains(standard)) {
                return standard;
            }
        }
        return cleaned;
    }

    private static String normalizeResourceKind(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "TEXTBOOK";
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (VALID_RESOURCE_KINDS.contains(normalized)) {
            return normalized;
        }
        if (normalized.contains("EXERCISE") || normalized.contains("PROBLEM") || normalized.contains("QUESTION")
                || normalized.contains("EXAM") || normalized.contains("习题") || normalized.contains("题集")
                || normalized.contains("题库") || normalized.contains("真题") || normalized.contains("试卷")
                || normalized.contains("模拟卷") || normalized.contains("练习册") || normalized.contains("样卷")) {
            return "EXERCISE_SET";
        }
        if (normalized.contains("COURSE") || normalized.contains("讲义") || normalized.contains("课件")) {
            return "COURSE_PACK";
        }
        if (normalized.contains("REVIEW") || normalized.contains("复习")) {
            return "REVIEW_PACK";
        }
        return "TEXTBOOK";
    }

    private static Integer normalizeYear(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        int maxYear = Year.now().getValue() + 1;
        if (node.isNumber()) {
            int value = node.asInt();
            return value >= 1900 && value <= maxYear ? value : null;
        }
        String text = node.asText("");
        Matcher matcher = YEAR_PATTERN.matcher(text);
        if (matcher.find()) {
            int value = Integer.parseInt(matcher.group(1));
            return value >= 1900 && value <= maxYear ? value : null;
        }
        return null;
    }

    private static String normalizeIsbn(String raw) {
        String cleaned = cleanOptionalFact(raw, 40);
        if (cleaned == null) {
            return null;
        }
        String compact = cleaned.replaceAll("[^0-9xX]", "").toUpperCase(Locale.ROOT);
        if (ISBN_13_PATTERN.matcher(compact).matches()) {
            return compact;
        }
        if (ISBN_10_PATTERN.matcher(compact).matches()) {
            return compact;
        }
        return null;
    }

    private static String normalizeKnowledgePoints(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isArray()) {
            LinkedHashSet<String> items = new LinkedHashSet<>();
            for (JsonNode elem : node) {
                String text = cleanOptionalFact(elem.asText(""), 60);
                if (text != null) {
                    items.add(text);
                    if (items.size() >= 8) break;
                }
            }
            return items.isEmpty() ? null : truncate(String.join(", ", items), 500);
        }
        return normalizeKnowledgePointsFromString(node.asText(""));
    }

    private static String normalizeKnowledgePointsFromString(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String[] parts = raw.split("[,，、;；\\n]+");
        LinkedHashSet<String> items = new LinkedHashSet<>();
        for (String part : parts) {
            String cleaned = cleanOptionalFact(part, 60);
            if (cleaned != null) {
                items.add(cleaned);
                if (items.size() >= 8) break;
            }
        }
        return items.isEmpty() ? null : truncate(String.join(", ", items), 500);
    }

    private static String cleanSummary(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.replaceAll("\\s+", " ").trim();
        return cleaned.isEmpty() ? null : truncate(cleaned, 500);
    }

    private static int normalizeDifficulty(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return 3;
        }
        int level;
        if (node.isNumber()) {
            level = node.asInt(3);
        } else {
            try {
                level = Integer.parseInt(node.asText("3").replaceAll("[^0-9]", ""));
            } catch (NumberFormatException ex) {
                level = 3;
            }
        }
        return Math.max(1, Math.min(5, level));
    }

    private static String inferFallbackTitle(AdminResourceAutofillRequest request) {
        String existing = cleanText(request.getExistingTitle(), 200);
        if (existing != null) {
            return existing;
        }
        String pdfTitle = cleanOptionalFact(request.getPdfTitle(), 200);
        if (pdfTitle != null) {
            return pdfTitle;
        }
        if (StringUtils.hasText(request.getFileName())) {
            String base = request.getFileName().trim()
                    .replaceFirst("(?i)\\.(pdf|txt|md)$", "")
                    .replace('_', ' ')
                    .trim();
            return cleanText(base, 200);
        }
        return null;
    }

    private static String extractIsbnFromText(String sample) {
        if (!StringUtils.hasText(sample)) {
            return null;
        }
        Matcher matcher = ISBN_TEXT_PATTERN.matcher(sample);
        if (matcher.find()) {
            return normalizeIsbn(matcher.group(1));
        }
        return null;
    }

    private static String guessSubjectByKeywords(String text) {
        if (!StringUtils.hasText(text)) {
            return "计算机";
        }
        for (String standard : STANDARD_SUBJECTS) {
            if (text.contains(standard)) {
                return standard;
            }
        }
        for (Map.Entry<String, String> entry : SUBJECT_ALIASES.entrySet()) {
            if (text.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return "计算机";
    }

    private static String guessKindByKeywords(String text) {
        if (!StringUtils.hasText(text)) {
            return "TEXTBOOK";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (text.contains("习题") || text.contains("题集") || text.contains("题库") || text.contains("真题")
                || text.contains("试卷") || text.contains("模拟卷") || text.contains("模拟题")
                || text.contains("练习题") || text.contains("练习册") || text.contains("课后题")
                || text.contains("样卷") || lower.contains("exercise") || lower.contains("problem set")) {
            return "EXERCISE_SET";
        }
        if (text.contains("复习") || text.contains("考研") || text.contains("速查")) {
            return "REVIEW_PACK";
        }
        if (text.contains("讲义") || text.contains("课件") || text.contains("实验指导") || text.contains("课程")) {
            return "COURSE_PACK";
        }
        return "TEXTBOOK";
    }

    private static String buildRuleSummary(String title, String subject, Integer pageCount, String sample) {
        String cleanSample = sample == null ? "" : sample.replaceAll("\\s+", " ").trim();
        if (cleanSample.length() >= 30) {
            return truncate(cleanSample, 220);
        }
        String baseTitle = title != null ? title : "该资料";
        String pagePart = pageCount != null && pageCount > 0 ? "（共 " + pageCount + " 页）" : "";
        return truncate("《" + baseTitle + "》" + pagePart + "，属于" + subject + "方向学习资料。", 500);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen);
    }
}
