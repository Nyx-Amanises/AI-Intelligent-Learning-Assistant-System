package com.aiassistant.learning.service;

import com.aiassistant.learning.dto.review.FlashcardGenerateRequest;
import com.aiassistant.learning.dto.review.ReviewCardCreateRequest;
import com.aiassistant.learning.dto.review.ReviewCardPageQuery;
import com.aiassistant.learning.dto.review.ReviewCardRateRequest;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.review.FlashcardGenerateResultVO;
import com.aiassistant.learning.vo.review.ReviewCardVO;
import com.aiassistant.learning.vo.review.ReviewTodayOverviewVO;

/**
 * 间隔重复复习与记忆闪卡服务接口（基于 SM-2 艾宾浩斯遗忘曲线）。
 */
public interface SpacedReviewService {

    /**
     * 获取今日待复习总览（自动同步最新错题与薄弱知识点）。
     */
    ReviewTodayOverviewVO getTodayOverview(Long userId, int limit);

    /**
     * 分页查询复习卡片库。
     */
    PageVO<ReviewCardVO> pageCards(Long userId, ReviewCardPageQuery query);

    /**
     * 手动创建记忆闪卡。
     */
    ReviewCardVO createCard(Long userId, ReviewCardCreateRequest request);

    /**
     * 提交记忆自评（1=重来 2=困难 3=一般 4=简单），按 SM-2 更新下次复习时间并写复习日志。
     */
    ReviewCardVO rateCard(Long userId, Long cardId, ReviewCardRateRequest request);

    /**
     * 暂停或恢复复习卡片（ACTIVE / SUSPENDED / MASTERED）。
     */
    ReviewCardVO updateCardStatus(Long userId, Long cardId, String status);

    /**
     * 删除复习卡片（逻辑删除）。
     */
    void deleteCard(Long userId, Long cardId);

    /**
     * 将学习总结一键转成记忆闪卡。
     */
    FlashcardGenerateResultVO generateFromSummary(Long userId, Long summaryRecordId, FlashcardGenerateRequest request);

    /**
     * 将个人笔记一键转成记忆闪卡。
     */
    FlashcardGenerateResultVO generateFromNote(Long userId, Long noteId, FlashcardGenerateRequest request);

    /**
     * 手动触发同步错题本与薄弱知识点到间隔重复队列，返回新增同步张数。
     */
    int syncFromLearningRecords(Long userId);
}
