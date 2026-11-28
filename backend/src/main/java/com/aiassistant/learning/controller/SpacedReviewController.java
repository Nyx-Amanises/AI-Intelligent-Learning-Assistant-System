package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.review.FlashcardGenerateRequest;
import com.aiassistant.learning.dto.review.ReviewCardCreateRequest;
import com.aiassistant.learning.dto.review.ReviewCardPageQuery;
import com.aiassistant.learning.dto.review.ReviewCardRateRequest;
import com.aiassistant.learning.service.SpacedReviewService;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.review.FlashcardGenerateResultVO;
import com.aiassistant.learning.vo.review.ReviewCardVO;
import com.aiassistant.learning.vo.review.ReviewTodayOverviewVO;
import jakarta.validation.Valid;
import java.util.Map;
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
 * 间隔重复复习与记忆闪卡接口（SM-2 艾宾浩斯遗忘曲线）。
 */
@Validated
@RestController
@RequestMapping("/api/review")
public class SpacedReviewController {

    private final SpacedReviewService spacedReviewService;

    public SpacedReviewController(SpacedReviewService spacedReviewService) {
        this.spacedReviewService = spacedReviewService;
    }

    @GetMapping("/today")
    public ApiResponse<ReviewTodayOverviewVO> today(@RequestParam(defaultValue = "20") int limit) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(spacedReviewService.getTodayOverview(userId, limit));
    }

    @GetMapping("/cards/page")
    public ApiResponse<PageVO<ReviewCardVO>> page(@Valid ReviewCardPageQuery query) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(spacedReviewService.pageCards(userId, query));
    }

    @PostMapping("/cards")
    public ApiResponse<ReviewCardVO> create(@Valid @RequestBody ReviewCardCreateRequest request) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("闪卡已创建", spacedReviewService.createCard(userId, request));
    }

    @PostMapping("/cards/{cardId}/rate")
    public ApiResponse<ReviewCardVO> rate(
            @PathVariable Long cardId,
            @Valid @RequestBody ReviewCardRateRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("复习进度已更新", spacedReviewService.rateCard(userId, cardId, request));
    }

    @PutMapping("/cards/{cardId}/status")
    public ApiResponse<ReviewCardVO> updateStatus(
            @PathVariable Long cardId,
            @RequestParam String status
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("卡片状态已更新", spacedReviewService.updateCardStatus(userId, cardId, status));
    }

    @DeleteMapping("/cards/{cardId}")
    public ApiResponse<Void> delete(@PathVariable Long cardId) {
        Long userId = UserContext.getCurrentUserId();
        spacedReviewService.deleteCard(userId, cardId);
        return ApiResponse.success("卡片已删除", null);
    }

    @PostMapping("/sync")
    public ApiResponse<Map<String, Integer>> sync() {
        Long userId = UserContext.getCurrentUserId();
        int synced = spacedReviewService.syncFromLearningRecords(userId);
        return ApiResponse.success("同步完成", Map.of("syncedCount", synced));
    }

    @RateLimit(key = "review-flashcard-gen", maxRequests = 12, windowSeconds = 60, scope = RateLimit.Scope.USER,
            message = "闪卡生成过于频繁")
    @PostMapping("/flashcards/from-summary/{summaryRecordId}")
    public ApiResponse<FlashcardGenerateResultVO> generateFromSummary(
            @PathVariable Long summaryRecordId,
            @Valid @RequestBody(required = false) FlashcardGenerateRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("已生成记忆闪卡",
                spacedReviewService.generateFromSummary(userId, summaryRecordId, request));
    }

    @RateLimit(key = "review-flashcard-gen", maxRequests = 12, windowSeconds = 60, scope = RateLimit.Scope.USER,
            message = "闪卡生成过于频繁")
    @PostMapping("/flashcards/from-note/{noteId}")
    public ApiResponse<FlashcardGenerateResultVO> generateFromNote(
            @PathVariable Long noteId,
            @Valid @RequestBody(required = false) FlashcardGenerateRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("已生成记忆闪卡",
                spacedReviewService.generateFromNote(userId, noteId, request));
    }
}
