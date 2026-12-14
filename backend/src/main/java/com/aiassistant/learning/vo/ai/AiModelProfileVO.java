package com.aiassistant.learning.vo.ai;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * AI 模型/API Key 档案视图对象（严禁包含明文 API Key，只展示首尾字符脱敏预览）。
 */
@Data
@Builder
public class AiModelProfileVO {
    private Long id;
    private String name;
    private String profileType;
    private String providerType;
    private String baseUrl;
    private String apiPath;
    private String modelName;
    private String apiKeyPreview;
    private Boolean enabled;
    private Boolean active;
    private BigDecimal inputPricePerMillion;
    private BigDecimal outputPricePerMillion;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
