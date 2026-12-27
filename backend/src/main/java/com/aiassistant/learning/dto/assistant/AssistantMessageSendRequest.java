package com.aiassistant.learning.dto.assistant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/**
 * 发送助手消息的请求参数。
 */
@Data
public class AssistantMessageSendRequest {

    /** 用户输入的消息正文。 */
    @NotBlank(message = "消息内容不能为空")
    @Size(max = 4000, message = "消息内容长度不能超过4000个字符")
    private String contentText;

    /** 重新生成时的原始用户消息，仅能引用本账号当前会话内的消息。 */
    @Positive
    private Long regenerateFromMessageId;

    /** 指定使用的大模型名称；为空时使用系统默认模型。 */
    @Size(max = 100, message = "模型名称长度不能超过100个字符")
    private String modelName;

    /** 省略时沿用当前上下文，显式 GENERAL 会清除会话绑定和待确认动作。 */
    @Size(max = 32, message = "上下文类型长度不能超过32个字符")
    private String contextType;

    /** 通用上下文 ID。 */
    private Long contextId;

    /** 关联的学习资料 ID。 */
    private Long materialId;

    /** 本轮上传的资料，按用户选择的顺序排列。 */
    @Size(min = 1, max = 5, message = "每条消息可附带 1 至 5 份资料")
    private List<@NotNull @Positive Long> materialIds;

    /** 关联的公共学习资源 ID（从阅读器发起伴读时自动幂等导入并绑定）。 */
    private Long resourceId;

    /** 关联的题集 ID。 */
    private Long questionSetId;

    /** 关联的练习会话 ID。 */
    private Long practiceSessionId;

    /** 是否开启深度思考展示（默认为 true）。 */
    private Boolean deepThinking;

    /** 思考强度：low / medium / high（默认 high，开启深度思考时生效）。 */
    @Pattern(regexp = "low|medium|high", message = "思考强度仅支持 low、medium 或 high")
    private String thinkingEffort;

    /** 是否开启实时联网搜索（默认为 false）。 */
    private Boolean webSearch;
}
