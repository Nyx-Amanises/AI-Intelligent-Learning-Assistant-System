package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.GeneratedQuestion;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.QuestionPlan;
import com.aiassistant.learning.service.impl.QuestionResponseParser.ExtractedQuestionEntry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuestionResponseParserTest {

    private final QuestionResponseParser parser = new QuestionResponseParser(new ObjectMapper());

    @Test
    void generatedQuestionsHonorQuotasBeforeValidatingSurplusAnswers() {
        String reply = """
                ```json
                {"questions":[
                  {"questionType":"SHORT","stemText":"第2题：根据资料，简述出栈过程","correctAnswer":" 删除栈顶 "},
                  {"questionType":"SHORT","stemText":"多余的简答题","correctAnswer":""},
                  {"questionType":"SINGLE","stemText":"栈的特点","optionA":"后进先出","correctAnswer":"答案为（Ａ）"}
                ]}
                ```
                """;

        List<GeneratedQuestion> result = parser.parseGenerated(reply, new QuestionPlan(1, 0, 0, 1, 2));

        assertEquals(List.of("SINGLE", "SHORT_ANSWER"), result.stream().map(GeneratedQuestion::questionType).toList());
        assertEquals("A", result.get(0).correctAnswer());
        assertEquals("简述出栈过程", result.get(1).stemText());
        assertEquals("删除栈顶", result.get(1).correctAnswer());
        assertEquals(5, result.get(1).score());
    }

    @Test
    void invalidRequestedAnswerRejectsGenerationButExtractionKeepsValidEntriesAndTheirPages() {
        String reply = """
                {"questions":[
                  {"questionType":"SINGLE","stemText":"选出正确项","optionA":"甲","correctAnswer":"B"},
                  {"questionType":"JUDGE","pageNo":3,"stemText":"队列先进先出？","correctAnswer":"true","optionD":"无关"},
                  {"questionType":"SHORT","pageNo":4,"stemText":"简述入队过程","correctAnswer":"插入队尾"},
                  {"questionType":"SHORT","pageNo":5,"stemText":"简述出队过程","correctAnswer":"移除队首"}
                ]}
                """;

        BusinessException failure = assertThrows(BusinessException.class,
                () -> parser.parseGenerated(reply, new QuestionPlan(1, 0, 0, 0, 1)));
        assertTrue(failure.getMessage().contains("答案对应选项不存在"));
        List<ExtractedQuestionEntry> extracted = parser.parseExtracted(reply, 2, true);
        assertEquals(List.of(3, 4), extracted.stream().map(ExtractedQuestionEntry::pageNo).toList());
        GeneratedQuestion judge = extracted.get(0).question();
        assertEquals("队列先进先出。", judge.stemText());
        assertEquals("正确", judge.optionA());
        assertEquals("错误", judge.optionB());
        assertNull(judge.optionD());
        assertEquals("正确", judge.correctAnswer());
        assertEquals(10, extracted.get(1).question().score());
    }

    @Test
    void onlyAnIndividualExtractionBatchMayHaveNoValidItems() {
        String incomplete = """
                {"questions":[{"questionType":"MULTI","stemText":"选出所有正确项","correctAnswer":"A,B"}]}
                """;
        assertTrue(parser.parseExtracted(incomplete, 3, false).isEmpty());
        assertThrows(BusinessException.class, () -> parser.parseExtracted(incomplete, 3, true));
    }
}
