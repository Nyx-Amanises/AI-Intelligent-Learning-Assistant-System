package com.aiassistant.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 管理员维护的 AI 模型与 API Key 档案实体。
 */
@Data
@TableName("ai_model_profile")
public class AiModelProfile {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private String profileType;

    private String providerType;

    private String baseUrl;

    private String apiPath;

    private String modelName;

    private String apiKeyEncrypted;

    private String apiKeyPreview;

    private Boolean enabled;

    private Boolean isActive;

    private BigDecimal inputPricePerMillion;

    private BigDecimal outputPricePerMillion;

    private String remark;

    private Long createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
