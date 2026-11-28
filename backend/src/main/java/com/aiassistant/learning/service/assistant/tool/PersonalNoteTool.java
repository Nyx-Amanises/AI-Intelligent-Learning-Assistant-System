package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.dto.note.PersonalNoteCreateRequest;
import com.aiassistant.learning.dto.note.PersonalNotePageQuery;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.service.PersonalNoteService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.aiassistant.learning.service.assistant.AssistantToolSupport;
import com.aiassistant.learning.vo.note.PersonalNoteVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 个人笔记工具：支持检索/引用用户个人笔记，以及把 AI 讲解写入个人笔记。
 */
@Component
public class PersonalNoteTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "note.personal";
    private static final int MAX_PREVIEW_LENGTH = 260;
    private static final int MAX_SAVE_LENGTH = 16000;
    private static final Pattern QUOTE_TITLE_PATTERN = Pattern.compile("[《“\"]([^》”\"]{2,60})[》”\"]");
    private static final Pattern SEARCH_KEYWORD_PATTERN = Pattern.compile(
            "(?:查一下|查找|搜索|搜一下|查查|找一下|看看|引用|翻一下)?\\s*(?:关于|针对)?\\s*([^，。！？,.]{1,40}?)(?:的)?(?:个人)?笔记"
    );
    private static final List<String> SAVE_ACTION_KEYWORDS = List.of(
            "写入笔记", "存到笔记", "存进笔记", "保存为笔记", "保存到个人笔记", "保存到我的笔记",
            "记到笔记", "记进笔记", "记录到笔记", "整理进笔记", "转成笔记", "转为笔记", "写进笔记", "创建笔记"
    );

    private final PersonalNoteService personalNoteService;
    private final AssistantMessageMapper assistantMessageMapper;

    public PersonalNoteTool(
            PersonalNoteService personalNoteService,
            AssistantMessageMapper assistantMessageMapper,
            ObjectMapper objectMapper
    ) {
        super(objectMapper);
        this.personalNoteService = personalNoteService;
        this.assistantMessageMapper = assistantMessageMapper;
    }

    @Override
    public String name() {
        return TOOL_NAME;
    }

    @Override
    public boolean supports(ToolContext context) {
        return context != null && context.userId() != null;
    }

    @Override
    public ToolExecutionResult execute(ToolContext context) {
        LocalDateTime startedAt = LocalDateTime.now();
        String action = resolveAction(context);
        if ("SAVE".equals(action)) {
            return saveExplanationToNote(context, startedAt);
        }
        return searchPersonalNotes(context, startedAt);
    }

    private ToolExecutionResult searchPersonalNotes(ToolContext context, LocalDateTime startedAt) {
        String keyword = resolveSearchKeyword(context);
        PersonalNotePageQuery query = new PersonalNotePageQuery();
        query.setKeyword(keyword);
        query.setPageNum(1L);
        query.setPageSize(8L);

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("action", "SEARCH");
        if (StringUtils.hasText(keyword)) {
            args.put("keyword", keyword);
        }
        args.put("pageSize", 8);

        try {
            PageVO<PersonalNoteVO> page = personalNoteService.page(context.userId(), query);
            List<PersonalNoteVO> records = page == null || page.getRecords() == null ? List.of() : page.getRecords();
            long total = page == null || page.getTotal() == null ? records.size() : page.getTotal();

            List<Map<String, Object>> compactNotes = new ArrayList<>();
            StringBuilder summary = new StringBuilder();
            if (records.isEmpty()) {
                summary.append(StringUtils.hasText(keyword)
                        ? "在你的个人笔记中没有找到包含「" + keyword + "」的记录。"
                        : "你的个人笔记目前为空。你可以随时让我把某段 AI 讲解写入笔记。");
            } else {
                summary.append("共找到 ").append(total).append(" 篇个人笔记");
                if (StringUtils.hasText(keyword)) {
                    summary.append("（关键词：").append(keyword).append("）");
                }
                summary.append("，本次展示 ").append(records.size()).append(" 篇：\n");
                for (PersonalNoteVO note : records) {
                    String preview = AssistantToolSupport.abbreviate(note.getContentText(), MAX_PREVIEW_LENGTH);
                    summary.append("- 笔记 #").append(note.getId())
                            .append("《").append(StringUtils.hasText(note.getTitle()) ? note.getTitle() : "未命名笔记").append("》");
                    if (StringUtils.hasText(note.getNotebookName())) {
                        summary.append(" [笔记本：").append(note.getNotebookName()).append("]");
                    }
                    if (StringUtils.hasText(note.getSourceTitle())) {
                        summary.append("（来源：").append(note.getSourceTitle()).append("）");
                    }
                    if (StringUtils.hasText(preview)) {
                        summary.append("\n  摘录：").append(preview);
                    }
                    summary.append('\n');

                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", note.getId());
                    item.put("title", note.getTitle());
                    item.put("notebookName", note.getNotebookName());
                    item.put("sourceType", note.getSourceType());
                    item.put("sourceTitle", note.getSourceTitle());
                    item.put("excerpt", preview);
                    item.put("updatedAt", note.getUpdatedAt());
                    compactNotes.add(item);
                }
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("action", "SEARCH");
            result.put("keyword", keyword);
            result.put("total", total);
            result.put("notes", compactNotes);
            return success(name(), args, result, summary.toString().trim(), startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "查询个人笔记失败：" + exception.getMessage(), startedAt);
        }
    }

    private ToolExecutionResult saveExplanationToNote(ToolContext context, LocalDateTime startedAt) {
        AssistantStructuredIntent intent = context.structuredIntent();
        String explicitContent = intent == null ? null : intent.getNoteContent();
        String contentText = StringUtils.hasText(explicitContent)
                ? explicitContent.trim()
                : resolveLatestAssistantMessage(context.userId(), context.session());
        String title = resolveNoteTitle(context, contentText);

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("action", "SAVE");
        args.put("title", title);
        args.put("hasContent", StringUtils.hasText(contentText));

        if (!StringUtils.hasText(contentText)) {
            return failure(name(), args, "当前对话中还没有可保存的 AI 讲解内容，请先让我讲解知识点或直接提供需要记录的笔记正文。", startedAt);
        }

        String boundedContent = contentText.length() > MAX_SAVE_LENGTH
                ? contentText.substring(0, MAX_SAVE_LENGTH)
                : contentText;

        try {
            PersonalNoteCreateRequest request = new PersonalNoteCreateRequest();
            request.setClientKey(UUID.randomUUID().toString());
            request.setTitle(title);
            request.setContentText(boundedContent);
            request.setContentJson(buildTiptapDocumentJson(boundedContent));
            request.setFavorite(false);

            Long materialId = AssistantToolSupport.resolveMaterialId(context.session());
            if (materialId != null && materialId > 0) {
                request.setSourceType("MATERIAL");
                request.setSourceId(materialId);
                request.setSourceTitle("学习资料 #" + materialId);
            } else {
                request.setSourceType("GENERAL");
            }

            PersonalNoteVO created = createWithSourceFallback(context.userId(), request);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("action", "SAVE");
            result.put("note", Map.of(
                    "id", created.getId(),
                    "title", created.getTitle() == null ? title : created.getTitle(),
                    "sourceType", created.getSourceType() == null ? "GENERAL" : created.getSourceType()
            ));
            result.put("notes", List.of(Map.of(
                    "id", created.getId(),
                    "title", created.getTitle() == null ? title : created.getTitle(),
                    "sourceType", created.getSourceType() == null ? "GENERAL" : created.getSourceType(),
                    "excerpt", AssistantToolSupport.abbreviate(boundedContent, 160)
            )));
            String summary = "已将内容写入个人笔记 #" + created.getId() + "《" + created.getTitle()
                    + "》（共 " + boundedContent.length() + " 字），可前往「我的笔记」继续编辑或整理。";
            return success(name(), args, result, summary, startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "写入个人笔记失败：" + exception.getMessage(), startedAt);
        }
    }

    private PersonalNoteVO createWithSourceFallback(Long userId, PersonalNoteCreateRequest request) {
        try {
            return personalNoteService.create(userId, request);
        } catch (Exception exception) {
            if ("MATERIAL".equals(request.getSourceType())) {
                request.setSourceType("GENERAL");
                request.setSourceId(null);
                request.setSourceTitle(null);
                return personalNoteService.create(userId, request);
            }
            throw exception;
        }
    }

    private String resolveLatestAssistantMessage(Long userId, AssistantSession session) {
        if (assistantMessageMapper == null || session == null || session.getId() == null) {
            return null;
        }
        AssistantMessage message = assistantMessageMapper.selectOne(new LambdaQueryWrapper<AssistantMessage>()
                .eq(AssistantMessage::getUserId, userId)
                .eq(AssistantMessage::getSessionId, session.getId())
                .eq(AssistantMessage::getRole, "ASSISTANT")
                .orderByDesc(AssistantMessage::getId)
                .last("limit 1"));
        return message == null ? null : message.getContentText();
    }

    private String resolveAction(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getNoteAction())) {
            String normalized = intent.getNoteAction().trim().toUpperCase();
            if ("SAVE".equals(normalized) || "CREATE".equals(normalized) || "WRITE".equals(normalized)) {
                return "SAVE";
            }
            if ("SEARCH".equals(normalized) || "LIST".equals(normalized) || "QUERY".equals(normalized)) {
                return "SEARCH";
            }
        }
        if (AssistantToolSupport.containsAnyIgnoreCase(context.userMessage(), SAVE_ACTION_KEYWORDS)) {
            return "SAVE";
        }
        return "SEARCH";
    }

    private String resolveSearchKeyword(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getNoteKeyword())) {
            return sanitizeKeyword(intent.getNoteKeyword());
        }
        String message = context.userMessage();
        if (!StringUtils.hasText(message)) {
            return null;
        }
        Matcher quote = QUOTE_TITLE_PATTERN.matcher(message);
        if (quote.find()) {
            return sanitizeKeyword(quote.group(1));
        }
        Matcher matcher = SEARCH_KEYWORD_PATTERN.matcher(message);
        if (matcher.find()) {
            return sanitizeKeyword(matcher.group(1));
        }
        return null;
    }

    private String resolveNoteTitle(ToolContext context, String contentText) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getNoteTitle())) {
            return truncate(intent.getNoteTitle().trim(), 120);
        }
        String message = context.userMessage();
        if (StringUtils.hasText(message)) {
            Matcher quote = QUOTE_TITLE_PATTERN.matcher(message);
            if (quote.find()) {
                return truncate(quote.group(1).trim(), 120);
            }
        }
        if (StringUtils.hasText(contentText)) {
            for (String line : contentText.split("\\R")) {
                String cleaned = line.replaceAll("^[#>*\\-\\d.\\s]+", "").trim();
                if (cleaned.length() >= 4) {
                    return truncate(cleaned, 48);
                }
            }
        }
        return "AI 讲解笔记";
    }

    private String buildTiptapDocumentJson(String contentText) {
        List<Map<String, Object>> paragraphs = new ArrayList<>();
        String normalized = contentText.replace("\r\n", "\n").replace('\r', '\n');
        for (String block : normalized.split("\\n+")) {
            String trimmed = block.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("### ")) {
                paragraphs.add(headingNode(3, trimmed.substring(4).trim()));
            } else if (trimmed.startsWith("## ")) {
                paragraphs.add(headingNode(2, trimmed.substring(3).trim()));
            } else if (trimmed.startsWith("# ")) {
                paragraphs.add(headingNode(1, trimmed.substring(2).trim()));
            } else {
                paragraphs.add(paragraphNode(trimmed));
            }
        }
        if (paragraphs.isEmpty()) {
            paragraphs.add(Map.of("type", "paragraph"));
        }
        return toJson(Map.of("type", "doc", "content", paragraphs));
    }

    private Map<String, Object> headingNode(int level, String text) {
        if (!StringUtils.hasText(text)) {
            return Map.of("type", "paragraph");
        }
        return Map.of(
                "type", "heading",
                "attrs", Map.of("level", level),
                "content", List.of(Map.of("type", "text", "text", text))
        );
    }

    private Map<String, Object> paragraphNode(String text) {
        return Map.of(
                "type", "paragraph",
                "content", List.of(Map.of("type", "text", "text", text))
        );
    }

    private String sanitizeKeyword(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.trim()
                .replaceAll("^(?:帮我|请|麻烦|查一下|查找|搜索|搜一下|查查|找一下|看看|引用|翻一下|关于|针对|我的|全部|所有|最近|最新|个人)+", "")
                .replaceAll("(?:相关|有关|方面|里面|里|中|的)+$", "")
                .trim();
        if (!StringUtils.hasText(cleaned) || List.of("我", "个人", "全部", "所有", "最近", "笔记").contains(cleaned)) {
            return null;
        }
        return truncate(cleaned, 80);
    }

    private String truncate(String value, int limit) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return value.length() <= limit ? value : value.substring(0, limit);
    }
}
