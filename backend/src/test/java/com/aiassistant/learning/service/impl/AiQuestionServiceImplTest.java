package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.QuestionSetSources;
import com.aiassistant.learning.dto.ai.QuestionGenerateRequest;
import com.aiassistant.learning.entity.AiGenerationRecord;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.vo.question.QuestionSetDetailVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class AiQuestionServiceImplTest {

    private final StudyMaterialService materials = mock(StudyMaterialService.class);
    private final MaterialSegmentMapper segments = mock(MaterialSegmentMapper.class);
    private final QuestionSetMapper questionSets = mock(QuestionSetMapper.class);
    private final QuestionItemMapper questionItems = mock(QuestionItemMapper.class);
    private final AiGenerationRecordMapper records = mock(AiGenerationRecordMapper.class);
    private final AiConfigService config = mock(AiConfigService.class);
    private final AiChatService chat = mock(AiChatService.class);
    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final AiQuestionServiceImpl service = new AiQuestionServiceImpl(
            materials, segments, questionSets, questionItems, records, config, chat, retrieval, new ObjectMapper(),
            new TransactionTemplate(mock(PlatformTransactionManager.class)));

    @BeforeAll
    static void initializeTableMetadata() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "question-service-test");
        TableInfoHelper.initTableInfo(assistant, StudyMaterial.class);
        TableInfoHelper.initTableInfo(assistant, QuestionSet.class);
        TableInfoHelper.initTableInfo(assistant, MaterialSegment.class);
    }

    @BeforeEach
    void setUpMaterial() {
        StudyMaterial material = new StudyMaterial();
        material.setId(42L);
        material.setUserId(7L);
        material.setTitle("开发规范");
        when(materials.getOne(any())).thenReturn(material);
    }

    @Test
    void scopeUsesOnlyReadablePagesAndRejectsEmptyIntervalsBeforeCreatingAQuestionSet() {
        StudyMaterial book = new StudyMaterial();
        book.setId(42L);
        book.setUserId(7L);
        book.setTotalPages(320);
        when(materials.getOne(any())).thenReturn(book);
        when(segments.selectList(any())).thenReturn(List.of(
                scopedSegmentWithPage(1L, 301, "例题", "文档后部题目"),
                scopedSegmentWithPage(2L, 4, "第一章", "第一个分段"),
                scopedSegmentWithPage(3L, 4, "第一章", "第二个分段"),
                scopedSegmentWithPage(4L, 22, "空白页", "  "),
                scopedSegmentWithPage(5L, 0, "无效页", "正文"),
                scopedSegment(6L, "无页码", "正文")));

        var metadata = service.getQuestionScopeMetadata(7L, 42L);
        assertEquals(320, metadata.getTotalPages());
        assertEquals(4, metadata.getMinPageNo());
        assertEquals(301, metadata.getMaxPageNo());
        assertEquals(List.of(4, 301), metadata.getAvailablePageNumbers());
        verify(segments).selectList(any());

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(1);
        request.setStartPage(22);
        request.setEndPage(22);
        assertThrows(BusinessException.class, () -> service.createGeneratingQuestionSet(7L, 42L, request));
        verifyNoInteractions(questionSets, chat, retrieval);
    }

    @Test
    void placeholderContainsTheRequestedPlanWithoutWaitingForAiOrRetrieval() {
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setTitle(" 自测题集 ");
        request.setSingleCount(2);
        request.setJudgeCount(1);
        request.setShortAnswerCount(0);
        when(questionSets.insert(any(QuestionSet.class))).thenAnswer(invocation -> {
            QuestionSet questionSet = invocation.getArgument(0);
            questionSet.setId(91L);
            return 1;
        });

        QuestionSet result = service.createGeneratingQuestionSet(7L, 42L, request);

        assertEquals(91L, result.getId());
        assertEquals(7L, result.getUserId());
        assertEquals(42L, result.getMaterialId());
        assertEquals("自测题集", result.getTitle());
        assertEquals("GENERATING", result.getStatus());
        assertEquals(3, result.getQuestionCount());
        assertEquals(0, result.getTotalScore());
        verifyNoInteractions(segments, questionItems, config, chat, retrieval, records);
    }

    @Test
    void invalidQuestionPlanDoesNotLeaveAPlaceholder() {
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(0);
        request.setJudgeCount(0);
        request.setShortAnswerCount(0);

        assertThrows(BusinessException.class, () -> service.createGeneratingQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets, chat, retrieval);
    }

    @Test
    void cannotCreateAPlaceholderForAnUnownedMaterial() {
        when(materials.getOne(any())).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> service.createGeneratingQuestionSet(7L, 42L, new QuestionGenerateRequest()));

        verifyNoInteractions(questionSets, chat, retrieval);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void completionPublishesTheExistingRecordAndSavesEveryQuestionUnderItsId() {
        configureGeneration(true);
        when(questionSets.selectOne(any())).thenReturn(pendingSet());
        when(questionSets.update(any(), any())).thenReturn(1);

        QuestionSetDetailVO result = service.generateQuestionSet(7L, 42L, new QuestionGenerateRequest(), 91L);

        assertEquals(91L, result.getId());
        assertEquals("PUBLISHED", result.getStatus());
        assertEquals(5, result.getQuestionCount());
        assertEquals(5, result.getQuestions().size());
        assertTrue(result.getTotalScore() > 0);
        verify(questionSets, never()).insert(any(QuestionSet.class));
        ArgumentCaptor<QuestionItem> items = ArgumentCaptor.forClass(QuestionItem.class);
        verify(questionItems, times(5)).insert(items.capture());
        assertTrue(items.getAllValues().stream().allMatch(item -> item.getQuestionSetId().equals(91L)));
        ArgumentCaptor<LambdaUpdateWrapper<QuestionSet>> update = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(questionSets).update(any(), update.capture());
        assertTrue(update.getValue().getSqlSegment().contains("status ="));
        assertTrue(update.getValue().getParamNameValuePairs().containsValue("GENERATING"));
        assertTrue(update.getValue().getParamNameValuePairs().containsValue("PUBLISHED"));
        assertEquals("GENERATION_SNAPSHOT", result.getSourceMode());
        assertEquals("MOCK", result.getGenerationMode());
        assertTrue(update.getValue().getSqlSet().contains("generation_mode="));
        assertTrue(update.getValue().getParamNameValuePairs().containsValue("MOCK"));
        String snapshot = update.getValue().getParamNameValuePairs().values().stream()
                .filter(value -> value instanceof String text && text.startsWith("[{\"segmentId\""))
                .map(Object::toString).findFirst().orElseThrow();
        assertEquals(result.getSourceSegments(), QuestionSetSources.decode(new ObjectMapper(), snapshot));
    }

    @Test
    void aFailedAiCallDoesNotCreateOrPublishAnotherQuestionSet() {
        configureGeneration(false);
        QuestionSet pending = pendingSet();
        when(questionSets.selectOne(any())).thenReturn(pending);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenThrow(new BusinessException("生成失败"));

        assertThrows(BusinessException.class,
                () -> service.generateQuestionSet(7L, 42L, new QuestionGenerateRequest(), 91L));

        assertEquals("GENERATING", pending.getStatus());
        verify(questionSets, never()).insert(any(QuestionSet.class));
        verify(questionSets, never()).update(any(), any());
        verifyNoInteractions(questionItems, records);
    }

    @Test
    void cancelledOrDeletedPlaceholderCannotReceiveLateGenerationResults() {
        configureGeneration(true);
        when(questionSets.selectOne(any())).thenReturn(pendingSet());
        when(questionSets.update(any(), any())).thenReturn(0);

        assertThrows(BusinessException.class,
                () -> service.generateQuestionSet(7L, 42L, new QuestionGenerateRequest(), 91L));

        verifyNoInteractions(questionItems, records);
        verify(questionSets, never()).insert(any(QuestionSet.class));
    }

    @Test
    void theSynchronousEntryPointStillCreatesACompleteQuestionSet() {
        configureGeneration(true);
        when(questionSets.insert(any(QuestionSet.class))).thenAnswer(invocation -> {
            QuestionSet questionSet = invocation.getArgument(0);
            questionSet.setId(99L);
            return 1;
        });

        QuestionSetDetailVO result = service.generateQuestionSet(7L, 42L, new QuestionGenerateRequest());

        assertEquals(99L, result.getId());
        assertEquals("PUBLISHED", result.getStatus());
        assertEquals(5, result.getQuestions().size());
        verify(questionSets).insert(any(QuestionSet.class));
        ArgumentCaptor<QuestionSet> inserted = ArgumentCaptor.forClass(QuestionSet.class);
        verify(questionSets).insert(inserted.capture());
        assertEquals(result.getSourceSegments(), QuestionSetSources.decode(new ObjectMapper(), inserted.getValue().getSourceSegmentsJson()));
        assertEquals("MOCK", inserted.getValue().getGenerationMode());
        ArgumentCaptor<AiGenerationRecord> generationRecord = ArgumentCaptor.forClass(AiGenerationRecord.class);
        verify(records).insert(generationRecord.capture());
        assertEquals("MOCK", generationRecord.getValue().getGenerationMode());
        QuestionGenerateRequest savedSettings;
        try {
            savedSettings = new ObjectMapper().readValue(inserted.getValue().getGenerationRequestJson(), QuestionGenerateRequest.class);
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
        assertEquals("test-model", savedSettings.getModelName());
        assertEquals(5, savedSettings.getQuestionCount());
        assertEquals(List.of(), savedSettings.getKnowledgePoints());
    }

    @Test
    void multipleOnlyPlanAndMockGenerationProduceUsableQuestions() {
        configureGeneration(true);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(3);

        QuestionSet placeholder = service.createGeneratingQuestionSet(7L, 42L, request);
        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals(3, placeholder.getQuestionCount());
        assertEquals(3, detail.getQuestionCount());
        assertEquals(15, detail.getTotalScore());
        assertTrue(detail.getQuestions().stream().allMatch(question ->
                "MULTIPLE".equals(question.getQuestionType()) && "A,B".equals(question.getCorrectAnswer())
                        && question.getOptionD() != null));
        verifyNoInteractions(chat);
    }

    @Test
    void realGenerationHonorsMultipleCountAndNormalizesAnswers() {
        configureGeneration(false);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(1);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(multipleQuestionJson("c、a", "选项D"));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals("MULTIPLE", detail.getQuestions().get(0).getQuestionType());
        assertEquals("LIVE", detail.getGenerationMode());
        assertEquals("test-model", detail.getModelName());
        assertEquals("A,C", detail.getQuestions().get(0).getCorrectAnswer());
        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(chat).chat(systemPrompt.capture(), userPrompt.capture(), anyString(), anyDouble());
        assertTrue(systemPrompt.getValue().contains("MULTIPLE"));
        assertTrue(userPrompt.getValue().contains("多选题 1 道"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "A", "A,A", "A,E", "答案为 A,C", "A,", "A,C<script>"})
    void invalidModelMultipleAnswersNeverPublishAQuestionSet(String answer) {
        configureGeneration(false);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(1);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(multipleQuestionJson(answer, "选项D"));

        assertThrows(BusinessException.class, () -> service.generateQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets, questionItems, records);
    }

    @Test
    void incompleteMultipleOptionsNeverPublishAQuestionSet() {
        configureGeneration(false);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(1);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(multipleQuestionJson("A,C", ""));

        assertThrows(BusinessException.class, () -> service.generateQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets, questionItems, records);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "B|B", "b|B", "Answer: B|B", "Correct answer: D|D", "答案为 C|C",
            "正确答案：B|B", "参考答案是 D|D", "(A)|A", "【Ｂ】|B", "B.|B"
    })
    void singleAnswerUsesTheWholeMarkerInsteadOfLettersInThePrefix(String answer, String expected) {
        configureGeneration(false);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(modelQuestionJson("SINGLE", answer, null));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, requestForType("SINGLE"));

        assertEquals(expected, detail.getQuestions().get(0).getCorrectAnswer());
        ArgumentCaptor<QuestionItem> saved = ArgumentCaptor.forClass(QuestionItem.class);
        verify(questionItems).insert(saved.capture());
        assertEquals(expected, saved.getValue().getCorrectAnswer());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "不正确|错误", "False|错误", "FALSE|错误", "Answer: False|错误", "正确答案：不正确|错误",
            "错误|错误", "否|错误", "不对|错误", "Incorrect|错误", "0|错误", "×|错误",
            "正确|正确", "True|正确", "答案是正确|正确", "是|正确", "1|正确", "√|正确"
    })
    void judgeAnswerRecognizesExplicitPositiveAndNegativeAliases(String answer, String expected) {
        configureGeneration(false);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(modelQuestionJson("JUDGE", answer, null));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, requestForType("JUDGE"));

        assertEquals(expected, detail.getQuestions().get(0).getCorrectAnswer());
        ArgumentCaptor<QuestionItem> saved = ArgumentCaptor.forClass(QuestionItem.class);
        verify(questionItems).insert(saved.capture());
        assertEquals(expected, saved.getValue().getCorrectAnswer());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "Answer", "E", "AB", "A,C", "A 或 B", "不是A", "Answer: B, not A", "B（或C）", "B<script>"})
    void missingAmbiguousOrUnknownSingleAnswerIsRejectedWithoutPublishing(String answer) {
        assertModelAnswerRejected("SINGLE", answer);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "unknown", "无法确定", "不一定正确", "正确或错误", "True/False", "false true", "False（正确）", "错误，但答案是正确", "A"})
    void missingAmbiguousOrUnknownJudgeAnswerIsRejectedWithoutPublishing(String answer) {
        assertModelAnswerRejected("JUDGE", answer);
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "B", "C", "D"})
    void singleAnswerCannotReferToAMissingOption(String answer) {
        configureGeneration(false);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(modelQuestionJson("SINGLE", "Answer: " + answer, "option" + answer));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.generateQuestionSet(7L, 42L, requestForType("SINGLE")));

        assertTrue(exception.getMessage().contains("对应选项不存在"));
        verifyNoInteractions(questionSets, questionItems, records);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void missingShortAnswerIsRejectedInsteadOfInventingAPlaceholder(String answer) {
        assertModelAnswerRejected("SHORT_ANSWER", answer);
    }

    @Test
    void eachRequestedTypeKeepsItsQuotaDespiteSurplusQuestionsBeforeAndBetweenOtherTypes() {
        configureGeneration(false);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(2); request.setMultipleCount(1); request.setJudgeCount(1); request.setShortAnswerCount(2);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble())).thenReturn(questionBatch(
                typedQuestion("SINGLE", "单选一"), typedQuestion("SINGLE", "单选二"),
                typedQuestion("SINGLE", "超额单选"), typedQuestion("MULTI", "多选一"),
                typedQuestion("SINGLE", "超额错误答案单选").put("correctAnswer", "A或B"),
                typedQuestion("MULTI", "超额缺项多选").putNull("optionD"),
                typedQuestion("SHORT", "简答一"), typedQuestion("SHORT_ANSWER", "简答二"),
                typedQuestion("SHORT", "超额无答案简答").putNull("correctAnswer"),
                typedQuestion("JUDGE", "最后返回的判断")));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals(6, detail.getQuestionCount());
        assertEquals(List.of("SINGLE", "SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER", "SHORT_ANSWER"),
                detail.getQuestions().stream().map(question -> question.getQuestionType()).toList());
        assertEquals(List.of("单选一", "单选二", "多选一", "最后返回的判断", "简答一", "简答二"),
                detail.getQuestions().stream().map(question -> question.getStemText()).toList());
        assertEquals(List.of("B", "B", "A,C", "错误", "参考答案", "参考答案"),
                detail.getQuestions().stream().map(question -> question.getCorrectAnswer()).toList());
        ArgumentCaptor<QuestionItem> saved = ArgumentCaptor.forClass(QuestionItem.class);
        verify(questionItems, times(6)).insert(saved.capture());
        assertEquals(List.of(1, 2, 3, 4, 5, 6), saved.getAllValues().stream().map(QuestionItem::getSortNo).toList());
        assertEquals(detail.getQuestions().stream().map(question -> question.getStemText()).toList(),
                saved.getAllValues().stream().map(QuestionItem::getStemText).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER"})
    void invalidSurplusOfAFullTypeIsIgnoredWhileOtherTypesAreStillNeeded(String fullType) {
        configureGeneration(false);
        List<ObjectNode> returned = new ArrayList<>();
        returned.add(typedQuestion(fullType, "保留题目"));
        returned.add(typedQuestion(fullType, "无效超额题目").putNull("correctAnswer"));
        for (String type : List.of("SHORT_ANSWER", "JUDGE", "MULTIPLE", "SINGLE")) {
            if (!type.equals(fullType)) returned.add(typedQuestion(type, type));
        }
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(questionBatch(returned.toArray(ObjectNode[]::new)));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, oneOfEveryType());

        assertEquals(List.of("SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER"),
                detail.getQuestions().stream().map(question -> question.getQuestionType()).toList());
        assertTrue(detail.getQuestions().stream().noneMatch(question -> question.getStemText().equals("无效超额题目")));
        verify(questionItems, times(4)).insert(any(QuestionItem.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MULTI", "JUDGE", "SHORT", "UNREQUESTED"})
    void invalidUnrequestedTypesDoNotConsumeSlotsOrTriggerAnswerValidation(String extraType) {
        configureGeneration(false);
        QuestionGenerateRequest request = requestForType("SINGLE");
        request.setSingleCount(2);
        ObjectNode invalidExtra = typedQuestion(extraType, "未请求的题目").putNull("correctAnswer").putNull("optionD");
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble())).thenReturn(questionBatch(
                invalidExtra, typedQuestion("SINGLE", "单选一"), invalidExtra, typedQuestion("SINGLE", "单选二")));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals(List.of("单选一", "单选二"), detail.getQuestions().stream().map(question -> question.getStemText()).toList());
        verify(questionItems, times(2)).insert(any(QuestionItem.class));
    }

    @ParameterizedTest
    @CsvSource({"SINGLE,单选题", "MULTIPLE,多选题", "JUDGE,判断题", "SHORT_ANSWER,简答题"})
    void surplusOfOtherTypesCannotHideAGenuinelyMissingRequestedType(String missingType, String label) {
        configureGeneration(false);
        List<ObjectNode> returned = new ArrayList<>();
        for (String type : List.of("SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER")) {
            if (!type.equals(missingType)) {
                returned.add(typedQuestion(type, "保留" + type));
                returned.add(typedQuestion(type, "超额" + type));
            }
        }
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(questionBatch(returned.toArray(ObjectNode[]::new)));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.generateQuestionSet(7L, 42L, oneOfEveryType()));

        assertTrue(exception.getMessage().contains("足够的" + label));
        verifyNoInteractions(questionSets, questionItems, records);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER"})
    void invalidAnswerInAnUnfilledRequestedTypeIsNotSkippedForALaterReplacement(String invalidType) {
        configureGeneration(false);
        List<ObjectNode> returned = new ArrayList<>();
        for (String type : List.of("SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER")) {
            if (!type.equals(invalidType)) returned.add(typedQuestion(type, type));
        }
        returned.add(typedQuestion(invalidType, "所需题目但答案无效").putNull("correctAnswer"));
        returned.add(typedQuestion(invalidType, "不能用于掩盖前题错误的替代题"));
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(questionBatch(returned.toArray(ObjectNode[]::new)));

        assertThrows(BusinessException.class, () -> service.generateQuestionSet(7L, 42L, oneOfEveryType()));

        verifyNoInteractions(questionSets, questionItems, records);
    }

    private QuestionGenerateRequest oneOfEveryType() {
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(1); request.setMultipleCount(1); request.setJudgeCount(1); request.setShortAnswerCount(1);
        return request;
    }

    private ObjectNode typedQuestion(String type, String stem) {
        String answer = switch (type) {
            case "SINGLE" -> "Answer: B";
            case "MULTIPLE", "MULTI" -> "C,A";
            case "JUDGE" -> "False";
            default -> "参考答案";
        };
        return new ObjectMapper().createObjectNode().put("questionType", type).put("stemText", stem)
                .put("optionA", "选项A").put("optionB", "选项B").put("optionC", "选项C").put("optionD", "选项D")
                .put("correctAnswer", answer).put("score", 5);
    }

    private String questionBatch(ObjectNode... questions) {
        ObjectNode root = new ObjectMapper().createObjectNode();
        var items = root.putArray("questions");
        for (ObjectNode question : questions) items.add(question);
        return root.toString();
    }

    private void assertModelAnswerRejected(String type, String answer) {
        configureGeneration(false);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(modelQuestionJson(type, answer, null));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.generateQuestionSet(7L, 42L, requestForType(type)));

        assertTrue(exception.getMessage().contains("答案"));
        verifyNoInteractions(questionSets, questionItems, records);
    }

    private QuestionGenerateRequest requestForType(String type) {
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setQuestionCount(1);
        request.setSingleCount("SINGLE".equals(type) ? 1 : 0);
        request.setMultipleCount(0);
        request.setJudgeCount("JUDGE".equals(type) ? 1 : 0);
        request.setShortAnswerCount("SHORT_ANSWER".equals(type) ? 1 : 0);
        return request;
    }

    private String modelQuestionJson(String type, String answer, String missingOption) {
        var mapper = new ObjectMapper();
        var item = mapper.createObjectNode();
        item.put("questionType", type).put("stemText", "测试题干").put("correctAnswer", answer);
        item.put("optionA", "JUDGE".equals(type) ? "正确" : "选项A");
        item.put("optionB", "JUDGE".equals(type) ? "错误" : "选项B");
        if ("SINGLE".equals(type)) item.put("optionC", "选项C").put("optionD", "选项D");
        if (missingOption != null) item.putNull(missingOption);
        var root = mapper.createObjectNode();
        root.putArray("questions").add(item);
        return root.toString();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 51, Integer.MAX_VALUE})
    void invalidMultipleCountsDoNotCreatePlaceholders(int count) {
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(count);

        assertThrows(BusinessException.class, () -> service.createGeneratingQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets);
    }

    @Test
    void combinedCountsCannotExceedFifty() {
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(30);
        request.setMultipleCount(21);

        assertThrows(BusinessException.class, () -> service.createGeneratingQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets);
    }

    @Test
    void knowledgeCandidatesRequireOwnershipBeforeReadingSegments() {
        when(materials.getOne(any())).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.listKnowledgePoints(7L, 42L));

        verifyNoInteractions(segments);
    }

    @Test
    void knowledgeCandidatesComeFromTheOwnedMaterial() {
        configureScopedMaterial(true);

        assertEquals(List.of("封装", "继承", "无关章节"), service.listKnowledgePoints(7L, 42L));

        verifyNoInteractions(chat, retrieval, questionItems, questionSets);
    }

    @Test
    void scopeValidationRejectsMissingEvidenceBeforeCreatingAPlaceholder() {
        configureScopedMaterial(true);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setKnowledgePoints(List.of("不存在的知识点"));

        assertThrows(BusinessException.class, () -> service.createGeneratingQuestionSet(7L, 42L, request));
        assertThrows(BusinessException.class, () -> service.generateQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets, questionItems, chat, retrieval, records);
    }

    @Test
    void scopedPlaceholderNormalizesLabelsAndRequiresEnoughQuestions() {
        configureScopedMaterial(true);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(1);
        request.setKnowledgePoints(List.of("封装", "继承"));

        assertThrows(BusinessException.class, () -> service.createGeneratingQuestionSet(7L, 42L, request));
        verifyNoInteractions(questionSets);
        request.setKnowledgePoints(List.of(" 封装 ", "封装"));

        service.createGeneratingQuestionSet(7L, 42L, request);

        assertEquals(List.of("封装"), request.getKnowledgePoints());
    }

    @Test
    void selectedScopeControlsTheActualPromptAndSavedGenerationRecord() {
        configureScopedMaterial(false);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(1);
        request.setKnowledgePoints(List.of("封装"));
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(multipleQuestionJson("A,C", "选项D").replace("开发规范", "封装"));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals("封装", detail.getQuestions().get(0).getKnowledgePoint());
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(chat).chat(anyString(), prompt.capture(), anyString(), anyDouble());
        assertTrue(prompt.getValue().contains("出题范围仅限以下知识点（每个至少出一道题）: 封装"));
        assertTrue(prompt.getValue().contains("封装通过访问控制隐藏内部实现"));
        assertFalse(prompt.getValue().contains("继承支持复用已有行为"));
        assertFalse(prompt.getValue().contains("UNRELATED_MARKER"));
        ArgumentCaptor<AiGenerationRecord> record = ArgumentCaptor.forClass(AiGenerationRecord.class);
        verify(records).insert(record.capture());
        assertEquals(prompt.getValue(), record.getValue().getInputText());
        verifyNoInteractions(retrieval);
    }

    @Test
    void scopedMockQuestionsCoverEachPointWithItsOwnEvidenceAcrossQuestionTypes() {
        configureScopedMaterial(true);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(1);
        request.setMultipleCount(1);
        request.setJudgeCount(1);
        request.setShortAnswerCount(1);
        request.setKnowledgePoints(List.of("封装", "继承"));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals(List.of("封装", "继承", "封装", "继承"),
                detail.getQuestions().stream().map(question -> question.getKnowledgePoint()).toList());
        assertTrue(detail.getQuestions().get(0).getOptionA().contains("访问控制"));
        assertTrue(detail.getQuestions().get(1).getOptionA().contains("复用已有行为"));
        assertTrue(detail.getQuestions().get(2).getStemText().contains("访问控制"));
        assertTrue(detail.getQuestions().get(3).getCorrectAnswer().contains("复用已有行为"));
        assertTrue(detail.getQuestions().stream().allMatch(question ->
                question.getAnswerAnalysis().contains(question.getKnowledgePoint())));
        verifyNoInteractions(retrieval, chat);
    }

    @Test
    void modelCannotPublishQuestionsOutsideTheSelectedScope() {
        configureScopedMaterial(false);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(1);
        request.setKnowledgePoints(List.of("封装"));
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(multipleQuestionJson("A,C", "选项D"));

        assertThrows(BusinessException.class, () -> service.generateQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets, questionItems, records);
    }

    @Test
    void modelCannotSilentlyOmitOneOfTheSelectedPoints() {
        configureScopedMaterial(false);
        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setMultipleCount(2);
        request.setKnowledgePoints(List.of("封装", "继承"));
        String oneQuestion = multipleQuestionJson("A,C", "选项D").replace("开发规范", "封装");
        String question = oneQuestion.substring(oneQuestion.indexOf('[') + 1, oneQuestion.lastIndexOf(']'));
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("{\"questions\":[" + question + "," + question + "]}");

        assertThrows(BusinessException.class, () -> service.generateQuestionSet(7L, 42L, request));

        verifyNoInteractions(questionSets, questionItems, records);
    }

    @Test
    void allowsUpToFiftyQuestionsAndRejectsFiftyOne() {
        configureGeneration(true);
        when(questionSets.insert(any(QuestionSet.class))).thenAnswer(invocation -> {
            QuestionSet questionSet = invocation.getArgument(0);
            questionSet.setId(101L);
            return 1;
        });

        QuestionGenerateRequest fifty = new QuestionGenerateRequest();
        fifty.setSingleCount(50);
        QuestionSetDetailVO result = service.generateQuestionSet(7L, 42L, fifty);
        assertEquals(50, result.getQuestionCount());
        assertEquals(50, result.getQuestions().size());

        QuestionGenerateRequest fiftyOne = new QuestionGenerateRequest();
        fiftyOne.setSingleCount(51);
        assertThrows(BusinessException.class, () -> service.generateQuestionSet(7L, 42L, fiftyOne));
    }

    @Test
    void liveModeBatchesLargeQuestionSetsAndPassesDedupHint() {
        configureGeneration(false);
        when(questionSets.insert(any(QuestionSet.class))).thenAnswer(invocation -> {
            QuestionSet questionSet = invocation.getArgument(0);
            questionSet.setId(102L);
            return 1;
        });
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(singleQuestionsJson(1, 20), singleQuestionsJson(21, 20));

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(40);
        QuestionSetDetailVO result = service.generateQuestionSet(7L, 42L, request);

        assertEquals(40, result.getQuestionCount());
        assertEquals(40, result.getQuestions().size());
        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(chat, times(2)).chat(anyString(), prompts.capture(), anyString(), anyDouble());
        assertFalse(prompts.getAllValues().get(0).contains("以下题干已在前面批次生成"));
        assertTrue(prompts.getAllValues().get(1).contains("以下题干已在前面批次生成"));
        assertTrue(prompts.getAllValues().get(1).contains("题干1"));
    }

    private String singleQuestionsJson(int startIndex, int count) {
        List<String> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int n = startIndex + i;
            items.add("""
                    {"questionType":"SINGLE","stemText":"题干%d","optionA":"A","optionB":"B","optionC":"C","optionD":"D","correctAnswer":"A","answerAnalysis":"解析","knowledgePoint":"核心概念","score":2}
                    """.formatted(n).trim());
        }
        return "{\"questions\":[" + String.join(",", items) + "]}";
    }

    @Test
    void longMaterialStratifiedSamplingCoversBookAndPenalizesRecentlyUsedSegments() {
        configureGeneration(false);
        List<MaterialSegment> bookSegments = new ArrayList<>();
        for (int i = 1; i <= 60; i++) {
            MaterialSegment seg = new MaterialSegment();
            seg.setId((long) i);
            seg.setMaterialId(42L);
            seg.setSegmentNo(i);
            seg.setPageNo(i);
            seg.setSectionTitle("第" + i + "页 · 第1段 · 第" + i + "章 核心原理");
            seg.setContentText("核心概念与原理定义：第" + i + "章详细说明系统结构、特点与应用场景。1. 要点一 2. 要点二。");
            bookSegments.add(seg);
        }
        when(segments.selectList(any())).thenReturn(bookSegments);

        // 模拟历史题集已经用过第 1、15、30、45 段
        QuestionSet history = new QuestionSet();
        history.setSourceSegmentsJson(
                "[{\"segmentId\":1,\"contentText\":\"历史片段1\"},{\"segmentId\":15,\"contentText\":\"历史片段15\"},"
                        + "{\"segmentId\":30,\"contentText\":\"历史片段30\"},{\"segmentId\":45,\"contentText\":\"历史片段45\"}]");
        when(questionSets.selectList(any())).thenReturn(List.of(history));

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(5);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble())).thenReturn(questionBatch(
                typedQuestion("SINGLE", "题1"), typedQuestion("SINGLE", "题2"), typedQuestion("SINGLE", "题3"),
                typedQuestion("SINGLE", "题4"), typedQuestion("SINGLE", "题5")));

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals(5, detail.getQuestionCount());
        List<Integer> pages = detail.getSourceSegments().stream().map(seg -> seg.getPageNo()).toList();
        assertTrue(pages.stream().anyMatch(p -> p <= 15), "应覆盖前半本书");
        assertTrue(pages.stream().anyMatch(p -> p >= 45), "应覆盖后半本书");
        List<Long> usedIds = detail.getSourceSegments().stream().map(seg -> seg.getSegmentId()).toList();
        assertFalse(usedIds.contains(1L), "近期已出题片段应被降权避开");
        assertFalse(usedIds.contains(15L), "近期已出题片段应被降权避开");
    }

    @Test
    void pageRangeScopeFiltersContextSegmentsAndPersistsScopeInRequestSnapshot() {
        configureGeneration(false);
        List<MaterialSegment> bookSegments = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            MaterialSegment seg = new MaterialSegment();
            seg.setId((long) i);
            seg.setMaterialId(42L);
            seg.setSegmentNo(i);
            seg.setPageNo(i);
            seg.setSectionTitle("第" + i + "页 · 第1段 · 第" + i + "章");
            seg.setContentText("核心概念：第" + i + "页内容。");
            bookSegments.add(seg);
        }
        when(segments.selectList(any())).thenReturn(bookSegments);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(modelQuestionJson("SINGLE", "A", null));

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(1);
        request.setStartPage(10);
        request.setEndPage(12);

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertTrue(detail.getSourceSegments().stream().allMatch(s -> s.getPageNo() >= 10 && s.getPageNo() <= 12));
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(chat).chat(anyString(), prompt.capture(), anyString(), anyDouble());
        assertTrue(prompt.getValue().contains("出题页码范围: 第 10 页至第 12 页"));
    }

    @Test
    void largeQuestionCountTriggersMapReduceConcurrentBatches() {
        configureGeneration(false);
        List<MaterialSegment> bookSegments = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            MaterialSegment seg = new MaterialSegment();
            seg.setId((long) i);
            seg.setMaterialId(42L);
            seg.setSegmentNo(i);
            seg.setPageNo(i);
            seg.setSectionTitle("第" + i + "页 · 第1段 · 第" + i + "章 核心机制");
            seg.setContentText("核心原理与步骤：第" + i + "章详细解析关键流程与最佳实践。1. 阶段一 2. 阶段二。");
            bookSegments.add(seg);
        }
        when(segments.selectList(any())).thenReturn(bookSegments);
        when(questionSets.selectList(any())).thenReturn(List.of());
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble())).thenAnswer(invocation -> {
            String userPrompt = invocation.getArgument(1);
            java.util.regex.Matcher singleM = java.util.regex.Pattern.compile("单选题 (\\d+) 道").matcher(userPrompt);
            java.util.regex.Matcher judgeM = java.util.regex.Pattern.compile("判断题 (\\d+) 道").matcher(userPrompt);
            int sc = singleM.find() ? Integer.parseInt(singleM.group(1)) : 0;
            int jc = judgeM.find() ? Integer.parseInt(judgeM.group(1)) : 0;
            List<ObjectNode> nodes = new ArrayList<>();
            for (int i = 0; i < sc; i++) nodes.add(typedQuestion("SINGLE", "并发单选" + i));
            for (int i = 0; i < jc; i++) nodes.add(typedQuestion("JUDGE", "并发判断" + i));
            return questionBatch(nodes.toArray(ObjectNode[]::new));
        });

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setSingleCount(8);
        request.setJudgeCount(4);

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals(12, detail.getQuestionCount());
        // 12 题会拆分为 3 个并发批次调用模型
        verify(chat, times(3)).chat(anyString(), anyString(), anyString(), anyDouble());
    }

    @Test
    void extractModeExtractsOriginalQuestionsWithResourceExtractSourceType() {
        configureGeneration(false);
        List<MaterialSegment> exerciseSegments = List.of(
                scopedSegmentWithPage(1L, 1, "第一章 习题", "1. 下列关于 TCP 的说法正确的是？ A. 面向连接 B. 无连接 C. 不可靠 D. 无流量控制"),
                scopedSegmentWithPage(2L, 2, "第一章 习题", "2. 简述三次握手的过程。"),
                scopedSegmentWithPage(3L, 5, "参考答案", "【答案】1. A  2. SYN -> SYN-ACK -> ACK"));
        when(segments.selectList(any())).thenReturn(exerciseSegments);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble())).thenReturn(questionBatch(
                typedQuestion("SINGLE", "下列关于 TCP 的说法正确的是？"),
                typedQuestion("SHORT_ANSWER", "简述三次握手的过程。")));

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setExtractMode(true);
        request.setQuestionCount(10);

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals("RESOURCE_EXTRACT", detail.getSourceType());
        assertEquals(2, detail.getQuestionCount());
        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(chat).chat(systemPrompt.capture(), userPrompt.capture(), anyString(), anyDouble());
        assertTrue(systemPrompt.getValue().contains("习题结构化提取助手"));
        assertTrue(userPrompt.getValue().contains("参考答案"));
    }

    @Test
    void extractModeKeepsAllThirtyShortSegmentsAcrossPagesAndFindsForwardAnswerKey() {
        configureGeneration(false);
        List<MaterialSegment> allSegments = new ArrayList<>();
        // 第 1–4 页共 24 个短题段，第 5 页再加 6 个题段（合计 30 段，总字数远低于 32,000）
        for (int i = 1; i <= 24; i++) {
            int page = ((i - 1) / 6) + 1;
            allSegments.add(scopedSegmentWithPage((long) i, page, "2009年真题", i + ". 题目内容第" + i + "题 A.1 B.2 C.3 D.4"));
        }
        for (int i = 25; i <= 30; i++) {
            allSegments.add(scopedSegmentWithPage((long) i, 5, "2009年真题", i + ". 第五页综合题" + i + "内容说明。"));
        }
        // 紧跟第 5 页后的 2009 参考答案（第 7 页），中间夹一个新试卷分隔（第 18 页），末尾另有 2022 答案（第 220 页）
        allSegments.add(scopedSegmentWithPage(31L, 7, "参考答案", "参考答案 1. B 2. C 3. D 4. B 5. C 2009答案标记"));
        allSegments.add(scopedSegmentWithPage(32L, 18, "2010年真题", "2010年全国硕士研究生入学统一考试试题"));
        allSegments.add(scopedSegmentWithPage(33L, 220, "参考答案", "参考答案 1. A 2. A 3. A 4. A 2022答案标记"));
        when(segments.selectList(any())).thenReturn(allSegments);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble())).thenReturn(questionBatch(
                typedQuestion("SINGLE", "23. 单处理机系统中，可并行的是______。"),
                typedQuestion("SINGLE", "1.5 倍速率下传输时间为多少？"),
                typedQuestion("SHORT_ANSWER", "（10 分）带权图最短路径问题。")));

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setExtractMode(true);
        request.setStartPage(1);
        request.setEndPage(5);
        request.setQuestionCount(50);

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(chat, org.mockito.Mockito.atLeastOnce()).chat(anyString(), userPrompt.capture(), anyString(), anyDouble());
        String combinedPrompts = String.join("\n", userPrompt.getAllValues());
        assertTrue(combinedPrompts.contains("第五页综合题30"));
        assertTrue(combinedPrompts.contains("2009答案标记"));
        assertFalse(combinedPrompts.contains("2022答案标记"));
        assertEquals("单处理机系统中，可并行的是______。", detail.getQuestions().get(0).getStemText());
        assertEquals("1.5 倍速率下传输时间为多少？", detail.getQuestions().get(1).getStemText());
        assertEquals("（10 分）带权图最短路径问题。", detail.getQuestions().get(2).getStemText());
    }

    @Test
    void sharedTemplateCacheSkipsLlmAndClonesQuestionsInZeroTokens() {
        var templateMapper = mock(com.aiassistant.learning.mapper.StudyResourceQuestionTemplateMapper.class);
        AiQuestionServiceImpl cachedService = new AiQuestionServiceImpl(
                materials, segments, questionSets, questionItems, records, config, chat, retrieval,
                new ObjectMapper(), new TransactionTemplate(mock(PlatformTransactionManager.class)),
                Runnable::run, null, templateMapper);

        configureGeneration(false);
        StudyMaterial sharedMaterial = new StudyMaterial();
        sharedMaterial.setId(42L);
        sharedMaterial.setUserId(7L);
        sharedMaterial.setTitle("高数 1000 题");
        sharedMaterial.setSharedVectorResourceId(888L);
        when(materials.getOne(any())).thenReturn(sharedMaterial);

        var cachedTemplate = new com.aiassistant.learning.entity.StudyResourceQuestionTemplate();
        cachedTemplate.setResourceId(888L);
        cachedTemplate.setGenerationMode("LIVE");
        cachedTemplate.setQuestionsJson("""
                [{"questionType":"SINGLE","stemText":"缓存原题1","optionA":"A","optionB":"B","optionC":"C","optionD":"D","correctAnswer":"A","answerAnalysis":"原卷解析","knowledgePoint":"极限","score":5}]
                """);
        cachedTemplate.setSourceSegmentsJson("[{\"segmentId\":1,\"pageNo\":1,\"contentText\":\"原文\"}]");
        when(templateMapper.findByResourceAndScope(org.mockito.ArgumentMatchers.eq(888L), anyString()))
                .thenReturn(cachedTemplate);

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setExtractMode(true);
        request.setQuestionCount(10);

        QuestionSetDetailVO detail = cachedService.generateQuestionSet(7L, 42L, request);

        assertEquals(1, detail.getQuestionCount());
        assertEquals("缓存原题1", detail.getQuestions().get(0).getStemText());
        assertEquals(Boolean.TRUE, detail.getReusedTemplate());
        org.junit.jupiter.api.Assertions.assertNull(detail.getModelName());
        assertEquals("RESOURCE_EXTRACT", detail.getSourceType());
        verifyNoInteractions(chat);
    }

    @Test
    void separateAnswerMaterialIsPairedIntoExtractPrompt() {
        configureGeneration(false);
        StudyMaterial exerciseMat = new StudyMaterial();
        exerciseMat.setId(42L);
        exerciseMat.setUserId(7L);
        exerciseMat.setTitle("线代习题集");
        StudyMaterial answerMat = new StudyMaterial();
        answerMat.setId(99L);
        answerMat.setUserId(7L);
        answerMat.setTitle("线代习题集参考答案");
        when(materials.getOne(any())).thenReturn(exerciseMat, answerMat);
        when(segments.selectList(any())).thenReturn(
                List.of(scopedSegmentWithPage(1L, 1, "第一章 习题", "1. 求矩阵 A 的秩。")),
                List.of(scopedSegmentWithPage(10L, 1, "答案", "1. 矩阵 A 的秩为 2。")));
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(questionBatch(typedQuestion("SHORT_ANSWER", "求矩阵 A 的秩。")));

        QuestionGenerateRequest request = new QuestionGenerateRequest();
        request.setExtractMode(true);
        request.setQuestionCount(5);
        request.setAnswerMaterialId(99L);

        QuestionSetDetailVO detail = service.generateQuestionSet(7L, 42L, request);

        assertEquals(1, detail.getQuestionCount());
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(chat).chat(anyString(), userPrompt.capture(), anyString(), anyDouble());
        assertTrue(userPrompt.getValue().contains("【参考答案与解析对照区】"));
        assertTrue(userPrompt.getValue().contains("矩阵 A 的秩为 2"));
    }

    private MaterialSegment scopedSegmentWithPage(Long id, int pageNo, String title, String content) {
        MaterialSegment seg = scopedSegment(id, title, content);
        seg.setPageNo(pageNo);
        return seg;
    }

    private void configureScopedMaterial(boolean mockMode) {
        configureGeneration(mockMode);
        when(segments.selectList(any())).thenReturn(List.of(
                scopedSegment(1L, "封装", "封装通过访问控制隐藏内部实现。"),
                scopedSegment(2L, "继承", "继承支持复用已有行为。"),
                scopedSegment(3L, "无关章节", "UNRELATED_MARKER 与本次考点无关。")));
    }

    private MaterialSegment scopedSegment(Long id, String title, String content) {
        MaterialSegment segment = new MaterialSegment();
        segment.setId(id);
        segment.setMaterialId(42L);
        segment.setSegmentNo(id.intValue());
        segment.setSectionTitle(title);
        segment.setContentText(content);
        return segment;
    }

    private String multipleQuestionJson(String answer, String optionD) {
        return """
                {"questions":[{"questionType":"MULTIPLE","stemText":"哪些选项正确？",
                "optionA":"选项A","optionB":"选项B","optionC":"选项C","optionD":"%s",
                "correctAnswer":"%s","answerAnalysis":"A和C正确","knowledgePoint":"开发规范","score":5}]}
                """.formatted(optionD, answer);
    }

    private void configureGeneration(boolean mockMode) {
        MaterialSegment segment = new MaterialSegment();
        segment.setId(1L);
        segment.setMaterialId(42L);
        segment.setSegmentNo(1);
        segment.setSectionTitle("核心概念");
        segment.setContentText("核心概念：开发前先明确需求，完成实现后验证核心流程。");
        when(segments.selectList(any())).thenReturn(List.of(segment));
        when(config.getResolvedConfig()).thenReturn(new AiConfigService.ResolvedAiConfig(
                true, mockMode, null, null, null, null, null, null, null, null, "test-model", null));
    }

    private QuestionSet pendingSet() {
        QuestionSet questionSet = new QuestionSet();
        questionSet.setId(91L);
        questionSet.setUserId(7L);
        questionSet.setMaterialId(42L);
        questionSet.setTitle("开发规范 - AI练习题");
        questionSet.setStatus("GENERATING");
        return questionSet;
    }
}
