package com.aiassistant.learning.service;

import com.aiassistant.learning.dto.plan.StudyPlanGenerateRequest;
import com.aiassistant.learning.dto.plan.StudyPlanTaskStatusRequest;
import com.aiassistant.learning.vo.plan.StudyPlanDetailVO;
import com.aiassistant.learning.vo.plan.StudyPlanSummaryVO;
import com.aiassistant.learning.vo.plan.StudyPlanTaskVO;
import com.aiassistant.learning.vo.plan.StudyPlanTodayOverviewVO;
import java.time.LocalDate;
import java.util.List;

/**
 * AI 驱动的个性化学习计划服务接口。
 */
public interface StudyPlanService {

    /**
     * 基于目标考试日期、资料章节大纲、薄弱知识点与错题记录生成按周/按天拆解的学习计划。
     */
    StudyPlanDetailVO generatePlan(Long userId, StudyPlanGenerateRequest request);

    /**
     * 查询当前用户的所有学习计划摘要（活跃计划置顶）。
     */
    List<StudyPlanSummaryVO> listPlans(Long userId);

    /**
     * 获取单个学习计划的完整按周/按天拆解详情。
     */
    StudyPlanDetailVO getPlanDetail(Long userId, Long planId);

    /**
     * 获取首页与日历联动所需的今日学习任务及指定日期区间的日历打卡状态。
     */
    StudyPlanTodayOverviewVO getTodayOverview(Long userId, LocalDate startDate, LocalDate endDate);

    /**
     * 更新单条计划任务的打卡状态（PENDING / COMPLETED / SKIPPED）。
     */
    StudyPlanTaskVO updateTaskStatus(Long userId, Long taskId, StudyPlanTaskStatusRequest request);

    /**
     * 归档或删除学习计划。
     */
    void deletePlan(Long userId, Long planId);
}
