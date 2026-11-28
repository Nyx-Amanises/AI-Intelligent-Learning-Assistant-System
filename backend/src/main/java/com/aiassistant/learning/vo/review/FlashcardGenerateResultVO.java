package com.aiassistant.learning.vo.review;

import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 一键从总结/笔记生成闪卡的结果。
 */
@Data
@Builder
public class FlashcardGenerateResultVO {
    private String sourceType;
    private Long sourceId;
    private String generationMode;
    private Integer createdCount;
    private List<ReviewCardVO> cards;
}
