package com.aiassistant.learning.dto.rag;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * RAG 生成端质量抽检（类 RAGAs）请求参数。
 */
@Data
public class RagGenerationEvalRequest {

    /** 抽检样本数上限（默认 10，范围 1–20）。 */
    @Min(value = 1, message = "抽检样本数最少为 1")
    @Max(value = 20, message = "单次抽检样本数最多为 20")
    private Integer sampleLimit;
}
