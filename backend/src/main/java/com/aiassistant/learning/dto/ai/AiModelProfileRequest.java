package com.aiassistant.learning.dto.ai;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import lombok.Data;

/**
 * 新增或编辑 AI 模型/API Key 配置档案请求。
 */
@Data
public class AiModelProfileRequest {

    @NotBlank(message = "请填写配置名称")
    @Size(max = 100, message = "配置名称不能超过 100 个字符")
    private String name;

    /** CHAT 或 EMBEDDING */
    @NotBlank(message = "请选择模型类型")
    private String profileType;

    /** OPENAI_COMPATIBLE / DEEPSEEK / DOUBAO_ARK / ARK_MULTIMODAL_TEXT */
    @NotBlank(message = "请选择服务提供方")
    private String providerType;

    @NotBlank(message = "请填写服务地址")
    @Size(max = 500, message = "服务地址不能超过 500 个字符")
    private String baseUrl;

    @Size(max = 200, message = "接口路径不能超过 200 个字符")
    private String apiPath;

    @NotBlank(message = "请填写模型名称")
    @Size(max = 120, message = "模型名称不能超过 120 个字符")
    private String modelName;

    /** 新增时必填；编辑时留空则保留原加密密钥。 */
    @Size(max = 512, message = "API Key 过长")
    private String apiKey;

    private Boolean enabled;

    private Boolean setActive;

    @DecimalMin(value = "0", message = "输入单价不能为负数")
    private BigDecimal inputPricePerMillion;

    @DecimalMin(value = "0", message = "输出单价不能为负数")
    private BigDecimal outputPricePerMillion;

    @Size(max = 255, message = "备注不能超过 255 个字符")
    private String remark;
}
