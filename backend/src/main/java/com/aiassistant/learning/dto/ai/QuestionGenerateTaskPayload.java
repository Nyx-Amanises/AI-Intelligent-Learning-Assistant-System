package com.aiassistant.learning.dto.ai;

import lombok.Data;
import java.util.List;

/**
 * 题集生成任务载荷。
 */
@Data
public class QuestionGenerateTaskPayload {

    /**
     * 资料 ID。
     */
    private Long materialId;

    /**
     * 提交任务时创建的题集 ID；旧任务允许为空。
     */
    private Long questionSetId;

    /**
     * 模型名称。
     */
    private String modelName;

    /**
     * 题集标题。
     */
    private String title;

    /** 保留提交任务时选定的知识点，重试时不扩大出题范围。 */
    private List<String> knowledgePoints;

    /** 可选页码范围起始页。 */
    private Integer startPage;

    /** 可选页码范围结束页。 */
    private Integer endPage;

    /** 可选章节标题范围。 */
    private List<String> chapterTitles;

    /** 是否为原题提取模式。 */
    private Boolean extractMode;

    /** 单独的参考答案资料 ID。 */
    private Long answerMaterialId;

    /** 是否跳过共享缓存强制重新提取。 */
    private Boolean forceReextract;

    /**
     * 总题目数量。
     */
    private Integer questionCount;

    /**
     * 单选题数量。
     */
    private Integer singleCount;

    /** 多选题数量，旧任务为空时按 0 处理。 */
    private Integer multipleCount;

    /**
     * 判断题数量。
     */
    private Integer judgeCount;

    /**
     * 简答题数量。
     */
    private Integer shortAnswerCount;

    /**
     * 难度等级。
     */
    private Integer difficultyLevel;

    public QuestionGenerateRequest toRequest() {
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setModelName(modelName);
        request.setTitle(title);
        request.setKnowledgePoints(knowledgePoints);
        request.setStartPage(startPage);
        request.setEndPage(endPage);
        request.setChapterTitles(chapterTitles);
        request.setExtractMode(extractMode);
        request.setAnswerMaterialId(answerMaterialId);
        request.setForceReextract(forceReextract);
        request.setQuestionCount(questionCount);
        request.setSingleCount(singleCount);
        request.setMultipleCount(multipleCount);
        request.setJudgeCount(judgeCount);
        request.setShortAnswerCount(shortAnswerCount);
        request.setDifficultyLevel(difficultyLevel);
        return request;
    }
}
