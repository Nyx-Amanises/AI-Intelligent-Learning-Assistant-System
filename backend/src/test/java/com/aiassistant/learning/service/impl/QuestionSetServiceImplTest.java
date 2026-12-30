package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.question.QuestionItemUpdateRequest;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.mapper.PracticeAnswerMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.vo.question.QuestionItemVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class QuestionSetServiceImplTest {

    private final QuestionSetMapper setMapper = mock(QuestionSetMapper.class);
    private final QuestionItemMapper itemMapper = mock(QuestionItemMapper.class);
    private final PracticeSessionMapper practiceSessionMapper = mock(PracticeSessionMapper.class);
    private final PracticeAnswerMapper practiceAnswerMapper = mock(PracticeAnswerMapper.class);
    private final ActiveGenerationTasks generationTasks = mock(ActiveGenerationTasks.class);
    private final QuestionSetServiceImpl service = new QuestionSetServiceImpl(
            itemMapper, practiceSessionMapper, practiceAnswerMapper, new ObjectMapper(),
            mock(PracticeAssistantCleanup.class), generationTasks);

    @BeforeAll
    static void initMetadata() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "qset-test");
        TableInfoHelper.initTableInfo(assistant, QuestionSet.class);
        TableInfoHelper.initTableInfo(assistant, QuestionItem.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", setMapper);
    }

    @Test
    void pageLinksOnlyTheActiveSetEvenWhenTheSameMaterialHasOtherSets() {
        QuestionSet active = new QuestionSet();
        active.setId(21L);
        active.setMaterialId(9L);
        active.setStatus("GENERATING");
        QuestionSet ready = new QuestionSet();
        ready.setId(22L);
        ready.setMaterialId(9L);
        ready.setStatus("PUBLISHED");
        Page<QuestionSet> page = new Page<>(1, 10, 2);
        page.setRecords(List.of(active, ready));
        when(setMapper.selectPage(org.mockito.ArgumentMatchers.<Page<QuestionSet>>any(), any())).thenReturn(page);
        when(generationTasks.find(7L, "QUESTION_GENERATE", "questionSetId", Map.of(21L, 9L)))
                .thenReturn(Map.of(21L, 201L));

        var rows = service.pageQuestionSets(7L, 1L, 10L, null, null, null).getRecords();
        assertEquals(201L, rows.get(0).getTaskId());
        org.junit.jupiter.api.Assertions.assertNull(rows.get(1).getTaskId());
    }

    @Test
    void updateQuestionItemValidatesChoicesAndRecalculatesTotalScore() {
        QuestionSet set = new QuestionSet();
        set.setId(10L);
        set.setUserId(7L);
        set.setStatus("PUBLISHED");
        set.setTotalScore(20);
        when(setMapper.selectOne(any(), any(Boolean.class))).thenReturn(set);

        QuestionItem item = new QuestionItem();
        item.setId(101L);
        item.setQuestionSetId(10L);
        item.setQuestionType("SINGLE");
        item.setScore(5);
        when(itemMapper.selectOne(any())).thenReturn(item);

        QuestionItemUpdateRequest req = new QuestionItemUpdateRequest();
        req.setStemText("修正后的题干");
        req.setOptionA("选项A");
        req.setOptionB("选项B");
        req.setOptionC("选项C");
        req.setOptionD("选项D");
        req.setCorrectAnswer("b");
        req.setAnswerAnalysis("详细解析");
        req.setKnowledgePoint("栈与队列");
        req.setScore(10);

        QuestionItemVO vo = service.updateQuestionItem(7L, 10L, 101L, req);

        assertEquals("B", vo.getCorrectAnswer());
        assertEquals(10, vo.getScore());
        assertEquals(25, set.getTotalScore());
        verify(itemMapper).updateById(item);
        verify(setMapper).updateById(set);
    }

    @Test
    void updateQuestionItemRejectsMissingAnswerOptionAndGeneratingSet() {
        QuestionSet generating = new QuestionSet();
        generating.setId(10L);
        generating.setUserId(7L);
        generating.setStatus("GENERATING");
        when(setMapper.selectOne(any(), any(Boolean.class))).thenReturn(generating);

        QuestionItemUpdateRequest req = new QuestionItemUpdateRequest();
        req.setStemText("题干");
        req.setCorrectAnswer("A");

        assertThrows(BusinessException.class, () -> service.updateQuestionItem(7L, 10L, 101L, req));

        generating.setStatus("PUBLISHED");
        QuestionItem single = new QuestionItem();
        single.setId(101L);
        single.setQuestionSetId(10L);
        single.setQuestionType("SINGLE");
        when(itemMapper.selectOne(any())).thenReturn(single);

        req.setOptionA("选项A");
        req.setOptionB(null);
        req.setCorrectAnswer("B");
        assertThrows(BusinessException.class, () -> service.updateQuestionItem(7L, 10L, 101L, req));
    }

    @Test
    void updateQuestionItemNormalizesJudgeAndMultipleChoiceAnswers() {
        QuestionSet set = new QuestionSet();
        set.setId(10L);
        set.setUserId(7L);
        set.setStatus("PUBLISHED");
        set.setTotalScore(10);
        when(setMapper.selectOne(any(), any(Boolean.class))).thenReturn(set);

        QuestionItem judge = new QuestionItem();
        judge.setId(102L);
        judge.setQuestionSetId(10L);
        judge.setQuestionType("JUDGE");
        judge.setScore(5);
        when(itemMapper.selectOne(any())).thenReturn(judge);

        QuestionItemUpdateRequest judgeReq = new QuestionItemUpdateRequest();
        judgeReq.setStemText("判断题干");
        judgeReq.setCorrectAnswer("true");
        QuestionItemVO judgeVo = service.updateQuestionItem(7L, 10L, 102L, judgeReq);
        assertEquals("正确", judgeVo.getCorrectAnswer());

        QuestionItem multi = new QuestionItem();
        multi.setId(103L);
        multi.setQuestionSetId(10L);
        multi.setQuestionType("MULTIPLE");
        multi.setScore(5);
        when(itemMapper.selectOne(any())).thenReturn(multi);

        QuestionItemUpdateRequest multiReq = new QuestionItemUpdateRequest();
        multiReq.setStemText("多选题干");
        multiReq.setOptionA("A1");
        multiReq.setOptionB("B1");
        multiReq.setOptionC("C1");
        multiReq.setOptionD("D1");
        multiReq.setCorrectAnswer("c,a");
        QuestionItemVO multiVo = service.updateQuestionItem(7L, 10L, 103L, multiReq);
        assertEquals("A,C", multiVo.getCorrectAnswer());
    }
}
