package com.aiassistant.learning.vo.assistant;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** 重新发送仍使用普通消息接口，资料归属和可用性须在发送时重新校验。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AssistantMessageReplayVO(
        String contentText,
        String contextType,
        Long contextId,
        List<Long> materialIds
) {}
