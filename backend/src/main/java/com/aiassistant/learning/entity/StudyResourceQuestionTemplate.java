package com.aiassistant.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 公共习题集原题提取共享模板缓存实体。
 */
@Data
@TableName("study_resource_question_template")
public class StudyResourceQuestionTemplate {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long resourceId;
    private String scopeKey;
    private String scopeLabel;
    private String title;
    private Integer questionCount;
    private Integer totalScore;
    private Integer difficultyLevel;
    private String generationMode;
    private String questionsJson;
    private String sourceSegmentsJson;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
