package com.aiassistant.learning.dto.review;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 手动新建闪卡请求。
 */
@Data
public class ReviewCardCreateRequest {

    @NotBlank(message = "请填写卡片正面内容")
    @Size(max = 1000, message = "卡片正面不能超过 1000 字")
    private String frontText;

    @NotBlank(message = "请填写卡片背面答案或要点")
    @Size(max = 4000, message = "卡片背面不能超过 4000 字")
    private String backText;

    @Size(max = 500, message = "提示不能超过 500 字")
    private String hintText;

    private Long materialId;

    @Size(max = 120, message = "知识点不能超过 120 字")
    private String knowledgePoint;
}
