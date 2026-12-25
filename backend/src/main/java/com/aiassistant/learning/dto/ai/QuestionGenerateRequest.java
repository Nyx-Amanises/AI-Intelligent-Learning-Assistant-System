package com.aiassistant.learning.dto.ai;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/**
 * 题集生成请求参数。
 */
@Data
public class QuestionGenerateRequest {

    /**
     * 指定模型名称，空值时使用默认模型。
     */
    private String modelName;

    /**
     * 题集标题。
     */
    @Size(max = 200, message = "题集名称长度不能超过200个字符")
    private String title;

    /** 出题知识点；空值或空列表表示整份资料。 */
    @Size(max = 5, message = "每次最多选择5个知识点")
    private List<@Size(max = 80, message = "单个知识点不能超过80个字符") String> knowledgePoints;

    /** 可选页码范围起始页（从 1 开始，含）。 */
    @Min(value = 1, message = "起始页码不能小于1")
    private Integer startPage;

    /** 可选页码范围结束页（含）。 */
    @Min(value = 1, message = "结束页码不能小于1")
    private Integer endPage;

    /** 可选章节标题范围（最多选择 5 个章节）。 */
    @Size(max = 5, message = "每次最多选择5个章节")
    private List<@Size(max = 120, message = "单个章节名称不能超过120个字符") String> chapterTitles;

    /** 是否为「原题提取模式」（用于将 PDF 习题集忠实提取为可在线作答的题集）。 */
    private Boolean extractMode;

    /** 原题提取模式可选：单独的参考答案资料 ID（当试题与答案分处两个文件时自动配对）。 */
    @Min(value = 1, message = "答案资料 ID 不合法")
    private Long answerMaterialId;

    /** 是否强制重新提取（跳过公共习题集共享缓存模板，供管理员或用户刷新模板）。 */
    private Boolean forceReextract;

    /**
     * 总题目数量。
     */
    @Min(value = 1, message = "题目数量最少为1")
    @Max(value = 50, message = "题目数量最多为50")
    private Integer questionCount = 5;

    /**
     * 单选题数量。
     */
    @Min(value = 0, message = "单选题数量不能小于0")
    @Max(value = 50, message = "单选题数量不能超过50")
    private Integer singleCount;

    /** 多选题数量。 */
    @Min(value = 0, message = "多选题数量不能小于0")
    @Max(value = 50, message = "多选题数量不能超过50")
    private Integer multipleCount;

    /**
     * 判断题数量。
     */
    @Min(value = 0, message = "判断题数量不能小于0")
    @Max(value = 50, message = "判断题数量不能超过50")
    private Integer judgeCount;

    /**
     * 简答题数量。
     */
    @Min(value = 0, message = "简答题数量不能小于0")
    @Max(value = 50, message = "简答题数量不能超过50")
    private Integer shortAnswerCount;

    /**
     * 题目难度等级，范围 1 到 5。
     */
    @Min(value = 1, message = "难度等级最小为1")
    @Max(value = 5, message = "难度等级最大为5")
    private Integer difficultyLevel = 3;
}
