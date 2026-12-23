package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantToolSupport;
import com.aiassistant.learning.vo.material.MaterialDetailVO;
import com.aiassistant.learning.vo.material.MaterialSegmentVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 资料详情助手工具。
 */
@Component
public class MaterialDetailAssistantTool extends AbstractAssistantTool {

    /** 学习资料服务。 */
    private final StudyMaterialService studyMaterialService;

    public MaterialDetailAssistantTool(StudyMaterialService studyMaterialService, ObjectMapper objectMapper) {
        super(objectMapper);
        this.studyMaterialService = studyMaterialService;
    }

    /**
     * 工具名称。
     */
    @Override
    public String name() {
        return "material.detail";
    }

    /**
     * 当前会话绑定了资料时支持查看详情。
     */
    @Override
    public boolean supports(ToolContext context) {
        return AssistantToolSupport.resolveMaterialId(context.session()) != null;
    }

    /**
     * 查询当前资料详情。
     */
    @Override
    public ToolExecutionResult execute(ToolContext context) {
        LocalDateTime startedAt = LocalDateTime.now();
        Long materialId = AssistantToolSupport.resolveMaterialId(context.session());
        Map<String, Object> args = Map.of("materialId", materialId);
        try {
            MaterialDetailVO detail = studyMaterialService.getMaterialDetail(context.userId(), materialId);
            StringBuilder summary = new StringBuilder("""
                    当前资料：%s
                    类型：%s，解析状态：%s，总页数：%s，总字符数：%s。
                    Embedding：%s。
                    """.formatted(
                    detail.getTitle(),
                    detail.getMaterialType(),
                    detail.getParseStatus(),
                    detail.getTotalPages() == null ? "--" : detail.getTotalPages(),
                    detail.getTotalCharacters() == null ? "--" : detail.getTotalCharacters(),
                    formatEmbeddingSummary(detail)
            ).trim());
            if (StringUtils.hasText(detail.getTags())) {
                summary.append(System.lineSeparator()).append("主题标签：").append(detail.getTags().trim());
            }
            if (StringUtils.hasText(detail.getDescription())) {
                summary.append(System.lineSeparator()).append("资料简介：")
                        .append(AssistantToolSupport.abbreviate(detail.getDescription().trim(), 240));
            }
            List<String> outline = extractSectionOutline(detail.getSegments());
            if (!outline.isEmpty()) {
                summary.append(System.lineSeparator()).append("全书主要章节/目录结构：")
                        .append(String.join("；", outline));
            }
            String openingExcerpt = extractOpeningExcerpt(detail.getSegments());
            if (StringUtils.hasText(openingExcerpt)) {
                summary.append(System.lineSeparator()).append("开篇内容导览：").append(openingExcerpt);
            }
            return success(name(), args, detail, summary.toString(), startedAt);
        } catch (Exception exception) {
            return failure(name(), args, exception.getMessage(), startedAt);
        }
    }

    private List<String> extractSectionOutline(List<MaterialSegmentVO> segments) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        Set<String> titles = new LinkedHashSet<>();
        for (MaterialSegmentVO segment : segments) {
            if (segment == null || !StringUtils.hasText(segment.getSectionTitle())) {
                continue;
            }
            String title = segment.getSectionTitle().trim();
            if (title.matches("^第\\s*\\d+\\s*[页段](?:\\s*·\\s*第\\s*\\d+\\s*[页段])?$")) {
                continue;
            }
            titles.add(title);
            if (titles.size() >= 30) {
                break;
            }
        }
        return new ArrayList<>(titles);
    }

    private String extractOpeningExcerpt(List<MaterialSegmentVO> segments) {
        if (segments == null || segments.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        int count = 0;
        for (MaterialSegmentVO segment : segments) {
            if (segment == null || !StringUtils.hasText(segment.getContentText())) {
                continue;
            }
            if (count > 0) {
                builder.append(" | ");
            }
            builder.append(AssistantToolSupport.abbreviate(segment.getContentText().replaceAll("\\s+", " ").trim(), 180));
            count++;
            if (count >= 2) {
                break;
            }
        }
        return builder.toString();
    }

    /**
     * 格式化资料 Embedding 状态。
     */
    private String formatEmbeddingSummary(MaterialDetailVO detail) {
        if (detail == null) {
            return "未知";
        }
        String statusText = switch ((detail.getEmbeddingStatus() == null ? "" : detail.getEmbeddingStatus().trim().toUpperCase())) {
            case "SUCCESS" -> "已完成";
            case "PARTIAL" -> "部分完成";
            case "PARTIAL_FAILED" -> "部分失败";
            case "RUNNING" -> "生成中";
            case "FAILED" -> "失败";
            case "PENDING" -> "未生成";
            case "PARSING" -> "资料解析中";
            case "PARSE_FAILED" -> "资料解析失败";
            case "NOT_READY" -> "资料未就绪";
            default -> "待处理";
        };
        int embedded = detail.getEmbeddedSegmentCount() == null ? 0 : detail.getEmbeddedSegmentCount();
        int total = detail.getTotalSegmentCount() == null ? 0 : detail.getTotalSegmentCount();
        return total > 0 ? statusText + "（" + embedded + "/" + total + "）" : statusText;
    }
}
