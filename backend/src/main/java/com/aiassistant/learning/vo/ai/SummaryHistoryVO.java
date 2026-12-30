package com.aiassistant.learning.vo.ai;

import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 摘要历史记录返回对象。
 */
@Data
@Builder
public class SummaryHistoryVO {

    /** 生成时固定的内容来源：MOCK（模拟数据）、LIVE（真实模型）、UNKNOWN（历史来源未知）。 */
    private String generationMode;

    /**
     * AI 生成记录 ID。
     */
    private Long recordId;

    /** 与当前生成记录匹配的等待中或运行中的任务，可用于取消。 */
    private Long taskId;

    /**
     * 资料 ID。
     */
    private Long materialId;

    /**
     * 资料标题。
     */
    private String materialTitle;

    /**
     * 关联笔记 ID。
     */
    private Long noteId;

    /**
     * 模型名称。
     */
    private String modelName;

    /**
     * 摘要类型。
     */
    private String summaryType;

    /**
     * 总结状态：GENERATING、SUCCESS、FAILED 或 CANCELLED。
     */
    private String status;

    /**
     * 生成失败时的错误信息。
     */
    private String errorMessage;

    /**
     * 摘要正文。
     */
    private String summaryText;

    /**
     * 生成摘要时参考的资料片段。
     */
    private List<RetrievedSegmentVO> sourceSegments;

    /**
     * 创建时间。
     */
    private LocalDateTime createdAt;
}
