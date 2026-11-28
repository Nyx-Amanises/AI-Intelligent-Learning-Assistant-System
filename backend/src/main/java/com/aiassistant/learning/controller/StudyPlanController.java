package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.plan.StudyPlanGenerateRequest;
import com.aiassistant.learning.dto.plan.StudyPlanTaskStatusRequest;
import com.aiassistant.learning.service.StudyPlanService;
import com.aiassistant.learning.vo.plan.StudyPlanDetailVO;
import com.aiassistant.learning.vo.plan.StudyPlanSummaryVO;
import com.aiassistant.learning.vo.plan.StudyPlanTaskVO;
import com.aiassistant.learning.vo.plan.StudyPlanTodayOverviewVO;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 驱动的个性化学习计划接口。
 */
@Validated
@RestController
@RequestMapping("/api/study-plan")
public class StudyPlanController {

    private final StudyPlanService studyPlanService;

    public StudyPlanController(StudyPlanService studyPlanService) {
        this.studyPlanService = studyPlanService;
    }

    @RateLimit(key = "study-plan-generate", maxRequests = 10, windowSeconds = 60, scope = RateLimit.Scope.USER,
            message = "生成学习计划过于频繁")
    @PostMapping("/generate")
    public ApiResponse<StudyPlanDetailVO> generate(@Valid @RequestBody StudyPlanGenerateRequest request) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("个性化学习计划已生成", studyPlanService.generatePlan(userId, request));
    }

    @GetMapping("/list")
    public ApiResponse<List<StudyPlanSummaryVO>> list() {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(studyPlanService.listPlans(userId));
    }

    @GetMapping("/today")
    public ApiResponse<StudyPlanTodayOverviewVO> today(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(studyPlanService.getTodayOverview(userId, startDate, endDate));
    }

    @GetMapping("/{planId}")
    public ApiResponse<StudyPlanDetailVO> detail(@PathVariable Long planId) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(studyPlanService.getPlanDetail(userId, planId));
    }

    @PutMapping("/tasks/{taskId}/status")
    public ApiResponse<StudyPlanTaskVO> updateTaskStatus(
            @PathVariable Long taskId,
            @Valid @RequestBody StudyPlanTaskStatusRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("打卡状态已更新", studyPlanService.updateTaskStatus(userId, taskId, request));
    }

    @DeleteMapping("/{planId}")
    public ApiResponse<Void> delete(@PathVariable Long planId) {
        Long userId = UserContext.getCurrentUserId();
        studyPlanService.deletePlan(userId, planId);
        return ApiResponse.success("学习计划已删除", null);
    }
}
