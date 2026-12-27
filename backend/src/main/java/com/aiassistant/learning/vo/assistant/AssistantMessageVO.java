package com.aiassistant.learning.vo.assistant;

import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 助手会话消息展示对象。
 */
@Data
@Builder
public class AssistantMessageVO {

    /** 消息 ID。 */
    private Long id;

    /** 该回复对应的用户消息，用于正确展示交错回复的调用过程。 */
    private Long replyToMessageId;

    /** 消息角色：USER、ASSISTANT、SYSTEM 等。 */
    private String role;

    /** 消息类型：普通文本、工具结果等。 */
    private String messageType;

    /** 消息正文。 */
    private String contentText;

    /** 重新生成时使用的原始输入，缺少可信快照时为空。 */
    private AssistantMessageReplayVO replay;

    /** 推理信息 JSON，便于后续调试助手行为。 */
    private String reasoningJson;

    /** 工具计划 JSON，记录助手准备调用哪些工具。 */
    private String toolPlanJson;

    /** 生成该消息使用的模型。 */
    private String modelName;

    /** 输入 token 数估算或统计值。 */
    private Integer tokenInput;

    /** 输出 token 数估算或统计值。 */
    private Integer tokenOutput;

    /** 用户反馈：UP（点赞）、DOWN（点踩）。 */
    private String feedback;

    /** 用户反馈时间。 */
    private LocalDateTime feedbackAt;

    /** 消息创建时间。 */
    private LocalDateTime createdAt;
}
