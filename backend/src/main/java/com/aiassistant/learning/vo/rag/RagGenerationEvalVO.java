package com.aiassistant.learning.vo.rag;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * RAG 生成端质量抽检结果（借鉴 RAGAs 维度：忠实度、回答相关性、引用支持度、无答案拒答率）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RagGenerationEvalVO {

    /** 本次抽检样本总数。 */
    private int evaluatedCount;

    /** 抽检中无答案负样本数。 */
    private int unanswerableCount;

    /** 是否在 Mock 演示模式下执行（true 时仅用于流程演示，不可作为论文真实生成质量依据）。 */
    private boolean mockMode;

    /** 实际用于生成与评审的模型名称。 */
    private String judgeModel;

    /** 执行时间（ISO 字符串）。 */
    private String evaluatedAt;

    /** 平均忠实度 Faithfulness（0-1）。 */
    private Double avgFaithfulness;

    /** 平均回答相关性 Answer Relevance（0-1）。 */
    private Double avgAnswerRelevance;

    /** 平均引用支持率 Citation Grounding（0-1）。 */
    private Double avgCitationSupport;

    /** 无答案样本正确触发拒答/依据不足提示的比例（0-1）；无负样本时为 null。 */
    private Double unanswerableAbstentionRate;

    /** 逐样本生成与评分明细。 */
    private List<Item> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private Long sampleId;
        private String queryText;
        private boolean answerable;
        private String generatedAnswer;
        private Double faithfulness;
        private Double answerRelevance;
        private Double citationSupport;
        private boolean abstained;
        private String rationale;
    }
}
