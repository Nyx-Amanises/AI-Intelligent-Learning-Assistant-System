package com.aiassistant.learning.entity;

import com.aiassistant.learning.common.entity.BaseLogicEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serial;
import java.time.LocalDate;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 个性化学习计划实体。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("study_plan")
public class StudyPlan extends BaseLogicEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String title;

    private String goalDescription;

    private Long materialId;

    private String materialTitle;

    private LocalDate targetExamDate;

    private LocalDate startDate;

    private Integer dailyMinutes;

    private String generationMode;

    private String strategySummary;

    /** ACTIVE / COMPLETED / ARCHIVED */
    private String status;
}
