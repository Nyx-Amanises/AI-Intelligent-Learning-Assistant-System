package com.aiassistant.learning.entity;

import com.aiassistant.learning.common.entity.BaseLogicEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serial;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 个性化学习计划每日任务实体。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("study_plan_task")
public class StudyPlanTask extends BaseLogicEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    private Long userId;

    private Integer weekNo;

    private LocalDate planDate;

    private Integer sortOrder;

    /** READ_CHAPTER / WRONG_REVIEW / FLASHCARD_REVIEW / TOPIC_QUIZ / SUMMARY_REVIEW */
    private String taskType;

    private String title;

    private String detail;

    private Integer estimatedMinutes;

    private Long materialId;

    private String knowledgePoint;

    private String targetRoute;

    /** PENDING / COMPLETED / SKIPPED */
    private String status;

    private LocalDateTime completedAt;
}
