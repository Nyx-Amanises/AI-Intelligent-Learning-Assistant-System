package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.checkin.DailyCheckinRequest;
import com.aiassistant.learning.service.StudyCheckinService;
import com.aiassistant.learning.vo.checkin.DailyCheckinOverviewVO;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 首页每日学习打卡接口。
 */
@Validated
@RestController
@RequestMapping("/api/checkin")
public class StudyCheckinController {

    private final StudyCheckinService studyCheckinService;

    public StudyCheckinController(StudyCheckinService studyCheckinService) {
        this.studyCheckinService = studyCheckinService;
    }

    @GetMapping("/overview")
    public ApiResponse<DailyCheckinOverviewVO> overview() {
        return ApiResponse.success(studyCheckinService.getOverview(UserContext.getCurrentUserId()));
    }

    @RateLimit(key = "study:daily-checkin", maxRequests = 20, windowSeconds = 60, scope = RateLimit.Scope.USER,
            message = "打卡操作过于频繁，请稍后再试")
    @PostMapping("/today")
    public ApiResponse<DailyCheckinOverviewVO> checkInToday(@Valid @RequestBody(required = false) DailyCheckinRequest request) {
        return ApiResponse.success("今日打卡成功", studyCheckinService.checkInToday(UserContext.getCurrentUserId(), request));
    }
}
