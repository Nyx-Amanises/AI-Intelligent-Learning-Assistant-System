package com.aiassistant.learning.dto.assistant;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 提交或取消助手消息点赞/点踩反馈的请求参数。
 */
@Data
public class AssistantMessageFeedbackRequest {

    /** 反馈类型：UP（点赞）、DOWN（点踩），为 null 或空字符串时表示取消反馈。 */
    @Size(max = 16, message = "反馈类型长度不能超过16个字符")
    private String feedback;
}
