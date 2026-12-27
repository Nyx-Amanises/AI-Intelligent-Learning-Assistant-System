package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.vo.assistant.AssistantMessageReplayVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.util.StringUtils;

/** 快照只记录这一轮的输入，不包含工具执行后变更的上下文或待确认动作。 */
final class AssistantMessageReplay {
    private AssistantMessageReplay() {}

    static String capture(ObjectMapper json, AssistantSession session, String contentText, boolean attached) {
        String type = session.getCurrentContextType();
        Long id = session.getCurrentContextId();
        if (!StringUtils.hasText(type)) {
            // 兼容只保存了具体关联字段的历史会话。
            if (session.getCurrentPracticeSessionId() != null) {
                type = "PRACTICE_SESSION";
                id = session.getCurrentPracticeSessionId();
            } else if (session.getCurrentQuestionSetId() != null) {
                type = "QUESTION_SET";
                id = session.getCurrentQuestionSetId();
            } else if (session.getCurrentMaterialId() != null) {
                type = "MATERIAL";
                id = session.getCurrentMaterialId();
            } else {
                type = "GENERAL";
            }
        }
        List<Long> ids = null;
        if ("MATERIALS".equals(type)) {
            ids = session.boundMaterialIds();
        } else if (attached && "MATERIAL".equals(type) && id != null) {
            ids = List.of(id);
        }
        try {
            return json.writeValueAsString(new AssistantMessageReplayVO(contentText, type, id, ids));
        } catch (JsonProcessingException exception) {
            throw new BusinessException(500, "无法保存本轮消息的上下文");
        }
    }

    static AssistantMessageReplayVO read(ObjectMapper json, AssistantMessage message) {
        if (!"USER".equals(message.getRole()) || !StringUtils.hasText(message.getReplayJson())) return null;
        try {
            AssistantMessageReplayVO replay = json.readerFor(AssistantMessageReplayVO.class)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                    .readValue(message.getReplayJson());
            return valid(replay) ? replay : null;
        } catch (JsonProcessingException exception) {
            // 旧记录仍可展示，不能用当前会话或附件标题猜测原始范围。
            return null;
        }
    }

    private static boolean valid(AssistantMessageReplayVO replay) {
        if (replay == null || !StringUtils.hasText(replay.contentText()) || replay.contentText().length() > 4000
                || !StringUtils.hasText(replay.contextType())) return false;
        Long id = replay.contextId();
        List<Long> ids = replay.materialIds();
        if ("GENERAL".equals(replay.contextType())) return id == null && ids == null;
        if ("MATERIALS".equals(replay.contextType())) {
            return id == null && ids != null && ids.size() >= 2 && ids.size() <= 5
                    && ids.stream().allMatch(value -> value != null && value > 0)
                    && ids.stream().distinct().count() == ids.size();
        }
        // 保留 AI_TASK 等暂不支持重新发送的上下文类型，供客户端明确拦截。
        return id != null && id > 0
                && (ids == null || ("MATERIAL".equals(replay.contextType()) && ids.equals(List.of(id))));
    }
}
