package com.aiassistant.learning.dto.review;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 从学习总结或个人笔记一键转成闪卡请求。
 */
@Data
public class FlashcardGenerateRequest {

    @Min(value = 1, message = "至少生成 1 张闪卡")
    @Max(value = 12, message = "单次最多生成 12 张闪卡")
    private Integer maxCards = 6;
}
