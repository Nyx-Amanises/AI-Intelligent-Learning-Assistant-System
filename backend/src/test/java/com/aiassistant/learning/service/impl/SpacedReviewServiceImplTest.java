package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.dto.review.FlashcardGenerateRequest;
import com.aiassistant.learning.dto.review.ReviewCardRateRequest;
import com.aiassistant.learning.entity.AiGenerationRecord;
import com.aiassistant.learning.entity.PersonalNote;
import com.aiassistant.learning.entity.SpacedReviewCard;
import com.aiassistant.learning.entity.SpacedReviewLog;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.PersonalNoteMapper;
import com.aiassistant.learning.mapper.SpacedReviewCardMapper;
import com.aiassistant.learning.mapper.SpacedReviewLogMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.vo.ai.AiConfigVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.review.FlashcardGenerateResultVO;
import com.aiassistant.learning.vo.review.ReviewCardVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SpacedReviewServiceImplTest {

    @Mock
    private SpacedReviewCardMapper cardMapper;
    @Mock
    private SpacedReviewLogMapper logMapper;
    @Mock
    private WrongQuestionService wrongQuestionService;
    @Mock
    private KnowledgeMasteryService knowledgeMasteryService;
    @Mock
    private StudyMaterialService studyMaterialService;
    @Mock
    private AiGenerationRecordMapper aiGenerationRecordMapper;
    @Mock
    private PersonalNoteMapper personalNoteMapper;
    @Mock
    private AiConfigService aiConfigService;
    @Mock
    private AiChatService aiChatService;

    private SpacedReviewServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new SpacedReviewServiceImpl(
                cardMapper,
                logMapper,
                wrongQuestionService,
                knowledgeMasteryService,
                studyMaterialService,
                aiGenerationRecordMapper,
                personalNoteMapper,
                aiConfigService,
                aiChatService,
                new ObjectMapper()
        );
    }

    @Test
    void syncFromLearningRecordsImportsWrongQuestionsAndWeakPointsIdempotently() {
        when(cardMapper.selectList(any())).thenReturn(List.of());

        WrongQuestionVO wrong = WrongQuestionVO.builder()
                .answerId(101L)
                .materialId(10L)
                .materialTitle("数据结构")
                .knowledgePoint("红黑树")
                .stemText("红黑树插入后的旋转次数最多为几次？")
                .optionA("1 次")
                .optionB("2 次")
                .correctAnswer("B")
                .answerAnalysis("插入最多旋转 2 次即可恢复平衡。")
                .build();
        when(wrongQuestionService.pageWrongQuestions(eq(7L), any()))
                .thenReturn(PageVO.<WrongQuestionVO>builder().records(List.of(wrong)).total(1L).build());

        KnowledgeMasteryItemVO weakKp = KnowledgeMasteryItemVO.builder()
                .materialId(10L)
                .materialTitle("数据结构")
                .knowledgePoint("动态规划")
                .masteryPercent(52)
                .attemptCount(4)
                .wrongCount(2)
                .suggestion("重点复习状态转移方程")
                .build();
        when(knowledgeMasteryService.overview(eq(7L), any()))
                .thenReturn(KnowledgeMasteryOverviewVO.builder()
                        .page(PageVO.<KnowledgeMasteryItemVO>builder().records(List.of(weakKp)).total(1L).build())
                        .build());

        int synced = service.syncFromLearningRecords(7L);

        assertEquals(2, synced);
        verify(cardMapper, times(2)).insert(any(SpacedReviewCard.class));
    }

    @Test
    void rateCardUpdatesSm2StateAndWritesLog() {
        SpacedReviewCard card = new SpacedReviewCard();
        card.setId(55L);
        card.setUserId(7L);
        card.setSourceType(SpacedReviewServiceImpl.SOURCE_MANUAL);
        card.setFrontText("TCP 三次握手目的");
        card.setBackText("确认双方收发能力正常");
        card.setEaseFactor(new BigDecimal("2.50"));
        card.setIntervalDays(1);
        card.setRepetitions(1);
        card.setLapses(0);
        card.setStatus(SpacedReviewServiceImpl.STATUS_ACTIVE);
        card.setNextReviewAt(LocalDateTime.now().minusHours(1));

        when(cardMapper.selectOne(any())).thenReturn(card);

        ReviewCardRateRequest req = new ReviewCardRateRequest();
        req.setQuality(3);
        ReviewCardVO updated = service.rateCard(7L, 55L, req);

        assertEquals(6, updated.getIntervalDays());
        assertEquals(2, updated.getRepetitions());
        assertEquals(3, updated.getLastQuality());
        verify(cardMapper).updateById(any(SpacedReviewCard.class));
        verify(logMapper).insert(any(SpacedReviewLog.class));
    }

    @Test
    void generateFromSummaryFallsBackToStructuredRulesInMockMode() {
        AiGenerationRecord summary = new AiGenerationRecord();
        summary.setId(88L);
        summary.setUserId(7L);
        summary.setMaterialId(10L);
        summary.setOutputText("""
                ## 进程与线程的区别
                进程是资源分配的基本单位，线程是 CPU 调度的基本单位，同进程内线程共享地址空间。
                ## 死锁四个必要条件
                互斥条件、请求与保持、不剥夺条件、循环等待条件。
                """);
        when(aiGenerationRecordMapper.selectOne(any())).thenReturn(summary);
        when(studyMaterialService.getOne(any())).thenReturn(null);
        when(aiConfigService.getConfig(7L)).thenReturn(AiConfigVO.builder().enabled(true).mockMode(true).build());
        when(cardMapper.selectList(any())).thenReturn(List.of());
        AtomicLong ids = new AtomicLong(1);
        when(cardMapper.insert(any(SpacedReviewCard.class))).thenAnswer(inv -> {
            SpacedReviewCard c = inv.getArgument(0);
            c.setId(ids.getAndIncrement());
            return 1;
        });

        FlashcardGenerateRequest req = new FlashcardGenerateRequest();
        req.setMaxCards(6);
        FlashcardGenerateResultVO result = service.generateFromSummary(7L, 88L, req);

        assertEquals("MOCK", result.getGenerationMode());
        assertEquals(2, result.getCreatedCount());
        assertEquals(2, result.getCards().size());
        verify(aiChatService, never()).chat(anyString(), anyString(), any(), any());
    }

    @Test
    void generateFromNoteParsesAiJsonFlashcardsWhenLiveEnabled() {
        PersonalNote note = new PersonalNote();
        note.setId(66L);
        note.setUserId(7L);
        note.setTitle("计算机网络笔记");
        note.setContentText("滑动窗口用于流量控制，拥塞窗口用于拥塞控制。");
        when(personalNoteMapper.findOwned(7L, 66L)).thenReturn(note);
        when(aiConfigService.getConfig(7L))
                .thenReturn(AiConfigVO.builder().enabled(true).mockMode(false).defaultModel("deepseek-chat").build());
        when(aiChatService.chat(anyString(), anyString(), eq("deepseek-chat"), any()))
                .thenReturn("""
                        [
                          {"front": "TCP 滑动窗口的主要作用是什么？", "back": "用于接收端流量控制", "knowledgePoint": "TCP 流量控制", "hint": "区分拥塞控制"}
                        ]
                        """);
        when(cardMapper.selectList(any())).thenReturn(List.of());
        when(cardMapper.insert(any(SpacedReviewCard.class))).thenAnswer(inv -> {
            SpacedReviewCard c = inv.getArgument(0);
            c.setId(901L);
            return 1;
        });

        FlashcardGenerateResultVO result = service.generateFromNote(7L, 66L, new FlashcardGenerateRequest());

        assertEquals("LIVE", result.getGenerationMode());
        assertEquals(1, result.getCreatedCount());
        assertEquals("TCP 滑动窗口的主要作用是什么？", result.getCards().get(0).getFrontText());
    }
}
