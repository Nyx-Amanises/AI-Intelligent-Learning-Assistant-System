package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.vo.resource.ResourceVO;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 单项写入：预览时冻结正文和目标，确认时重新校验。模型和普通聊天入口不能直接调用写工具。 */
@Component
public class AssistantWritePreview {
    private static final Set<String> TYPES = Set.of("SAVE_NOTE", "CHECKIN", "IMPORT", "BOOKMARK", "UNBOOKMARK");
    private final AssistantToolRegistry tools;
    private final StudyResourceService resources;

    public AssistantWritePreview(AssistantToolRegistry tools, StudyResourceService resources) {
        this.tools = tools;
        this.resources = resources;
    }

    static boolean independent(AssistantPlannedTask task) {
        return task != null && task.getTaskType() != null && TYPES.contains(task.getTaskType());
    }

    AssistantPlannedTask snapshot(Long userId, AssistantStructuredIntent intent, List<ChatMessage> history) {
        var task = AssistantPlannedTask.builder();
        if ("SAVE".equals(intent.getNoteAction())) {
            String body = intent.getNoteContent();
            if (!StringUtils.hasText(body) && !history.isEmpty()) {
                ChatMessage previous = history.get(history.size() - 1);
                if ("assistant".equals(previous.role())) body = previous.content();
            }
            if (!StringUtils.hasText(body) || body.endsWith(AssistantConversationHistory.TRUNCATED_MARKER)
                    || body.length() > 16000) throw new BusinessException("请提供要保存的完整笔记内容，最多 16000 字。");
            return task.taskType("SAVE_NOTE").noteContent(body.trim()).noteTitle(StringUtils.hasText(intent.getNoteTitle())
                    ? intent.getNoteTitle().trim() : "AI 讲解笔记").build();
        }
        if ("CHECKIN".equals(intent.getCheckinAction())) {
            return task.taskType("CHECKIN").moodTag(StringUtils.hasText(intent.getCheckinMoodTag())
                    ? intent.getCheckinMoodTag() : "专注").studyNote(intent.getCheckinNote()).build();
        }
        if (intent.getResourceAction() == null || !TYPES.contains(intent.getResourceAction()))
            throw new BusinessException("请明确要执行的资源操作。");
        ResourceVO resource = null;
        if (intent.getResourceId() != null) {
            resource = resources.detail(userId, intent.getResourceId(), false, false);
        } else if (StringUtils.hasText(intent.getResourceKeyword())) {
            ResourcePageQuery query = new ResourcePageQuery();
            query.setKeyword(intent.getResourceKeyword());
            query.setCurrent(1L);
            query.setSize(2L);
            var page = resources.page(userId, query);
            if (page != null && page.getRecords() != null && page.getRecords().size() == 1) resource = page.getRecords().get(0);
        }
        if (resource == null) throw new BusinessException("请指定要操作的唯一资源编号或完整书名。");
        return task.taskType(intent.getResourceAction()).resourceId(resource.getId()).resourceTitle(resource.getTitle()).build();
    }

    static void validate(AssistantPlannedTask task) {
        boolean valid = switch (task.getTaskType()) {
            case "SAVE_NOTE" -> StringUtils.hasText(task.getNoteTitle()) && task.getNoteTitle().length() <= 120
                    && StringUtils.hasText(task.getNoteContent()) && task.getNoteContent().length() <= 16000;
            case "CHECKIN" -> Set.of("专注", "复习", "刷题", "整理").contains(String.valueOf(task.getMoodTag()))
                    && (task.getStudyNote() == null || task.getStudyNote().length() <= 200);
            case "IMPORT", "BOOKMARK", "UNBOOKMARK" -> task.getResourceId() != null && task.getResourceId() > 0
                    && StringUtils.hasText(task.getResourceTitle());
            default -> false;
        };
        if (!valid) throw new BusinessException("请核对操作目标、正文长度或打卡标签。");
    }

    String executeConfirmed(Long userId, AssistantPlannedTask task) {
        validate(task);
        var params = AssistantStructuredIntent.builder();
        String name = switch (task.getTaskType()) {
            case "SAVE_NOTE" -> {
                params.noteAction("SAVE").noteTitle(task.getNoteTitle()).noteContent(task.getNoteContent());
                yield "note.personal";
            }
            case "CHECKIN" -> {
                params.checkinAction("CHECKIN").checkinMoodTag(task.getMoodTag()).checkinNote(task.getStudyNote());
                yield "study_checkin.manage";
            }
            default -> {
                params.resourceAction(task.getTaskType()).resourceId(task.getResourceId());
                yield "study_resource.action";
            }
        };
        AssistantTool tool = tools.findTool(name);
        if (tool == null) throw new BusinessException("操作工具暂时不可用。");
        var result = tool.execute(new AssistantTool.ToolContext(userId, new AssistantSession(), "", null, params.build()));
        if (result == null || !"SUCCESS".equals(result.status()))
            throw new BusinessException(result == null ? "操作未完成。" : result.errorMessage());
        return result.summaryText();
    }
}
