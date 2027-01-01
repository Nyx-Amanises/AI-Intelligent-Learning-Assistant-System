package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.RetrievalService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ShortAnswerGraderTest {
    private final AiConfigService config = mock(AiConfigService.class);
    private final AiChatService chat = mock(AiChatService.class);
    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final PracticeEvidence evidence = new PracticeEvidence(retrieval);
    private final QuestionItem question = new QuestionItem();

    @BeforeEach
    void setUp() {
        question.setStemText("栈的存取顺序是什么？");
        question.setCorrectAnswer("后进先出");
        when(config.getResolvedConfig()).thenReturn(new AiConfigService.ResolvedAiConfig(
                true, false, null, null, null, null, null, null, "test-key", null, "test-model", null));
    }

    @ParameterizedTest
    @CsvSource({
            "-1, null, 0, false",
            "12, null, 10, true",
            "5, null, 5, false",
            "6, null, 6, true",
            "7, false, 7, false"
    })
    void clampsScoresAndUsesThePassingThresholdOnlyWithoutAVerdict(
            int score, String verdict, int expectedScore, boolean expectedCorrect
    ) {
        var grader = new ShortAnswerGrader(config, chat, evidence, new ObjectMapper());
        when(chat.chat(anyString(), anyString(), eq("test-model"), eq(0.2)))
                .thenReturn("{\"score\":" + score + ",\"correct\":" + verdict + "}");

        var result = grader.grade(7L, null, question, "后进先出", 10);

        assertEquals("AI", result.grade().mode());
        assertEquals(expectedScore, result.grade().score());
        assertEquals(expectedCorrect, result.grade().correct());
        assertEquals("[]", result.sourceSegmentsJson());
        verifyNoInteractions(retrieval);
    }

    @Test
    void snapshotFailureStopsReviewBeforeCallingTheModel() throws Exception {
        ObjectMapper mapper = mock(ObjectMapper.class);
        when(mapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("snapshot") {});
        var grader = new ShortAnswerGrader(config, chat, evidence, mapper);

        var failure = assertThrows(BusinessException.class,
                () -> grader.grade(7L, 42L, question, "后进先出", 10));

        assertEquals("保存简答题评分依据失败", failure.getMessage());
        verifyNoInteractions(chat);
    }
}
