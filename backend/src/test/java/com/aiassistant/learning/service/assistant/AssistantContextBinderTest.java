package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.StudyResourceService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class AssistantContextBinderTest {
    private final PracticeSessionMapper practices = mock(PracticeSessionMapper.class);
    private final QuestionSetMapper sets = mock(QuestionSetMapper.class);
    private final StudyMaterialMapper materials = mock(StudyMaterialMapper.class);
    private final AssistantContextBinder binder = new AssistantContextBinder(practices, sets, materials);

    @BeforeAll
    static void metadata() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "assistant-context-test");
        TableInfoHelper.initTableInfo(assistant, PracticeSession.class);
        TableInfoHelper.initTableInfo(assistant, QuestionSet.class);
        TableInfoHelper.initTableInfo(assistant, StudyMaterial.class);
    }

    @Test
    void generalIsAnExplicitMessageOnlyResetOfBindingsAndPendingActions() {
        var session = oldSession();
        session.setCurrentMaterialIds("83,42");
        var request = new AssistantMessageSendRequest();
        binder.bindMessage(session, request);
        assertEquals("PRACTICE_SESSION", session.getCurrentContextType());
        assertEquals("QUESTION_CONFIG", session.getPendingActionType());
        assertThrows(BusinessException.class, () -> binder.bind(session, "GENERAL", null, null, null, null));

        request.setContextType("GENERAL");
        assertTrue(binder.bindMessage(session, request).isEmpty());
        assertNull(session.getCurrentContextType());
        assertNull(session.getCurrentContextId());
        assertNull(session.getCurrentMaterialId());
        assertNull(session.getCurrentMaterialIds());
        assertNull(session.getCurrentQuestionSetId());
        assertNull(session.getCurrentPracticeSessionId());
        assertNull(session.getPendingActionType());
        assertNull(session.getPendingActionPayloadJson());
        verifyNoInteractions(practices, sets, materials);
    }

    @ParameterizedTest
    @ValueSource(strings = {"materialIds", "contextId", "materialId", "questionSetId", "practiceSessionId", "resourceId"})
    void conflictingGeneralReplayDoesNotClearTheCurrentContext(String field) {
        var session = oldSession();
        var request = new AssistantMessageSendRequest();
        request.setContextType("GENERAL");
        switch (field) {
            case "materialIds" -> request.setMaterialIds(List.of(83L));
            case "contextId" -> request.setContextId(83L);
            case "materialId" -> request.setMaterialId(83L);
            case "questionSetId" -> request.setQuestionSetId(83L);
            case "practiceSessionId" -> request.setPracticeSessionId(83L);
            case "resourceId" -> request.setResourceId(83L);
        }
        assertThrows(BusinessException.class, () -> binder.bindMessage(session, request));
        assertEquals(oldSession(), session);
        verifyNoInteractions(practices, sets, materials);
    }

    @Test
    void genericContextIdReplacesOldPracticeAndDerivesRelatedRecords() {
        var session = oldSession();
        var practice = new PracticeSession();
        practice.setId(22L); practice.setUserId(7L); practice.setQuestionSetId(91L); practice.setMaterialId(42L);
        when(practices.selectOne(any())).thenReturn(practice);

        binder.bind(session, "PRACTICE_SESSION", 22L, null, null, null);

        assertEquals(22L, session.getCurrentContextId());
        assertEquals(22L, session.getCurrentPracticeSessionId());
        assertEquals(91L, session.getCurrentQuestionSetId());
        assertEquals(42L, session.getCurrentMaterialId());
        assertNull(session.getPendingActionType());
        @SuppressWarnings("unchecked") ArgumentCaptor<LambdaQueryWrapper<PracticeSession>> query = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(practices).selectOne(query.capture());
        assertTrue(query.getValue().getSqlSegment().contains("user_id ="));
        assertTrue(query.getValue().getParamNameValuePairs().values().containsAll(List.of(22L, 7L)));
    }

    @Test
    void switchingToMaterialClearsStalePracticeAndQuestionSet() {
        var session = oldSession();
        var material = new StudyMaterial(); material.setId(42L); material.setUserId(7L);
        when(materials.selectOne(any())).thenReturn(material);
        binder.bind(session, "MATERIAL", null, 42L, null, null);
        assertEquals("MATERIAL", session.getCurrentContextType());
        assertEquals(42L, session.getCurrentMaterialId());
        assertNull(session.getCurrentPracticeSessionId());
        assertNull(session.getCurrentQuestionSetId());
    }

    @Test
    void forbiddenOrMissingPracticeDoesNotMutateSession() {
        var session = oldSession();
        assertThrows(BusinessException.class, () -> binder.bind(session, "PRACTICE_SESSION", 23L, null, null, null));
        assertEquals(11L, session.getCurrentPracticeSessionId());
        assertEquals("QUESTION_CONFIG", session.getPendingActionType());
    }

    @Test
    void conflictingIdsAndNonpositiveIdsFailBeforeQuerying() {
        var session = oldSession();
        assertThrows(BusinessException.class, () -> binder.bind(session, "PRACTICE_SESSION", 22L, null, null, 23L));
        assertThrows(BusinessException.class, () -> binder.bind(session, "PRACTICE_SESSION", -2L, null, null, null));
        assertThrows(BusinessException.class, () -> binder.bind(session, "MATERIAL", 42L, null, null, 22L));
        verifyNoInteractions(practices, sets, materials);
    }

    @Test
    void unrelatedMaterialIsRejectedInsteadOfMixingRecords() {
        var session = oldSession();
        var practice = new PracticeSession(); practice.setId(22L); practice.setMaterialId(42L); practice.setQuestionSetId(91L);
        when(practices.selectOne(any())).thenReturn(practice);
        assertThrows(BusinessException.class, () -> binder.bind(session, "PRACTICE_SESSION", 22L, 43L, 91L, null));
        assertEquals(11L, session.getCurrentPracticeSessionId());
    }

    @Test
    void questionSetBindsItsOwnMaterialAndNormalFollowupKeepsContext() {
        var session = oldSession();
        var set = new QuestionSet(); set.setId(91L); set.setMaterialId(42L);
        when(sets.selectOne(any())).thenReturn(set);
        binder.bind(session, null, null, null, 91L, null);
        assertEquals(42L, session.getCurrentMaterialId());
        assertNull(session.getCurrentPracticeSessionId());
        session.setPendingActionType("QUESTION_CONFIG");
        binder.bind(session, null, null, null, null, null);
        assertEquals(91L, session.getCurrentQuestionSetId());
        assertEquals("QUESTION_CONFIG", session.getPendingActionType());
    }

    @Test
    void resourceContextAutoImportsAndBindsOwnedMaterial() {
        StudyResourceService resourceService = mock(StudyResourceService.class);
        AssistantContextBinder resourceBinder = new AssistantContextBinder(practices, sets, materials, resourceService);
        var session = oldSession();
        var material = new StudyMaterial();
        material.setId(88L);
        material.setUserId(7L);
        when(resourceService.importMaterial(7L, 501L)).thenReturn(88L);
        when(materials.selectOne(any())).thenReturn(material);

        resourceBinder.bind(session, "RESOURCE", 501L, null, null, null, 501L);

        verify(resourceService).importMaterial(7L, 501L);
        assertEquals("MATERIAL", session.getCurrentContextType());
        assertEquals(88L, session.getCurrentContextId());
        assertEquals(88L, session.getCurrentMaterialId());
        assertNull(session.getCurrentPracticeSessionId());
        assertNull(session.getCurrentQuestionSetId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void validatesAttachmentsInOneOwnerScopedQueryAndKeepsSelectionOrder() {
        var session = oldSession();
        var request = attachments(83L, 42L, 83L);
        request.setContextType("MATERIALS");
        when(materials.selectList(any())).thenReturn(List.of(material(42L, "SUCCESS"), material(83L, "SUCCESS")));

        binder.bindAttachments(session, request);

        ArgumentCaptor<LambdaQueryWrapper<StudyMaterial>> query = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(materials).selectList(query.capture());
        verifyNoMoreInteractions(materials);
        String where = query.getValue().getSqlSegment();
        assertTrue(where.contains("user_id =") && where.contains("id IN"));
        var values = query.getValue().getParamNameValuePairs().values();
        assertEquals(3, values.size());
        assertEquals(Set.of(7L, 42L, 83L), Set.copyOf(values));
        assertEquals("MATERIALS", session.getCurrentContextType());
        assertEquals(List.of(83L, 42L), session.boundMaterialIds());
        assertNull(session.getCurrentContextId());
        assertNull(session.getCurrentMaterialId());
        assertNull(session.getCurrentPracticeSessionId());
        assertNull(session.getCurrentQuestionSetId());
        assertNull(session.getPendingActionType());
        assertNull(session.getPendingActionPayloadJson());

        binder.bind(session, null, null, null, null, null);
        assertEquals(List.of(83L, 42L), session.boundMaterialIds());
        var set = new QuestionSet();
        set.setId(99L);
        set.setMaterialId(30L);
        when(sets.selectOne(any())).thenReturn(set);
        binder.bind(session, "QUESTION_SET", 99L, null, null, null);
        assertEquals(99L, session.getCurrentQuestionSetId());
        assertEquals(30L, session.getCurrentMaterialId());
        assertNull(session.getCurrentMaterialIds());
        assertTrue(session.boundMaterialIds().isEmpty());
    }

    @Test
    void aSingleDistinctAttachmentUsesTheExistingSingleMaterialContext() {
        var session = oldSession();
        session.setCurrentMaterialIds("83,42");
        var request = attachments(30L, 30L);
        request.setMaterialId(30L);
        request.setContextId(30L);
        when(materials.selectList(any())).thenReturn(List.of(material(30L, "SUCCESS")));
        binder.bindAttachments(session, request);
        assertEquals("MATERIAL", session.getCurrentContextType());
        assertEquals(30L, session.getCurrentContextId());
        assertEquals(30L, session.getCurrentMaterialId());
        assertNull(session.getCurrentMaterialIds());
        assertNull(session.getCurrentPracticeSessionId());
        assertNull(session.getCurrentQuestionSetId());
    }

    @Test
    void missingOrUnownedAttachmentRejectsTheWholeGroupWithoutChangingContext() {
        var session = oldSession();
        when(materials.selectList(any())).thenReturn(List.of(material(42L, "SUCCESS")));
        assertEquals(404, assertThrows(BusinessException.class,
                () -> binder.bindAttachments(session, attachments(42L, 83L))).getCode());
        assertEquals(oldSession(), session);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "PROCESSING", "FAILED"})
    void everyAttachmentMustHaveFinishedParsing(String state) {
        var session = oldSession();
        when(materials.selectList(any())).thenReturn(List.of(material(42L, "SUCCESS"), material(83L, state)));
        assertThrows(BusinessException.class, () -> binder.bindAttachments(session, attachments(42L, 83L)));
        assertEquals(oldSession(), session);
    }

    @Test
    void rejectsMixedContextsAndConflictingIdsBeforeReadingMaterials() {
        var session = oldSession();
        var request = attachments(42L, 83L);
        request.setPracticeSessionId(11L);
        assertThrows(BusinessException.class, () -> binder.bindAttachments(session, request));
        request.setPracticeSessionId(null);
        request.setQuestionSetId(80L);
        assertThrows(BusinessException.class, () -> binder.bindAttachments(session, request));
        request.setQuestionSetId(null);
        request.setResourceId(501L);
        assertThrows(BusinessException.class, () -> binder.bindAttachments(session, request));
        request.setResourceId(null);
        request.setContextType("PRACTICE_SESSION");
        assertThrows(BusinessException.class, () -> binder.bindAttachments(session, request));
        request.setContextType(null);
        request.setMaterialId(99L);
        assertThrows(BusinessException.class, () -> binder.bindAttachments(session, request));
        request.setMaterialId(null);
        request.setContextId(99L);
        assertThrows(BusinessException.class, () -> binder.bindAttachments(session, request));
        assertEquals(oldSession(), session);
        verifyNoInteractions(materials, practices, sets);
    }

    @Test
    void invalidOrUnboundedAttachmentListsNeverReachTheDatabase() {
        var session = oldSession();
        for (var request : List.of(attachments(), attachments(0L), attachments(42L, null),
                attachments(1L, 2L, 3L, 4L, 5L, 6L))) {
            assertThrows(BusinessException.class, () -> binder.bindAttachments(session, request));
        }
        verifyNoInteractions(materials);
    }

    private AssistantMessageSendRequest attachments(Long... ids) {
        var request = new AssistantMessageSendRequest();
        request.setMaterialIds(java.util.Arrays.asList(ids));
        return request;
    }

    private StudyMaterial material(long id, String parseStatus) {
        var material = new StudyMaterial();
        material.setId(id);
        material.setParseStatus(parseStatus);
        return material;
    }

    private AssistantSession oldSession() {
        var session = new AssistantSession(); session.setUserId(7L);
        session.setCurrentContextType("PRACTICE_SESSION"); session.setCurrentContextId(11L);
        session.setCurrentPracticeSessionId(11L); session.setCurrentQuestionSetId(80L); session.setCurrentMaterialId(30L);
        session.setPendingActionType("QUESTION_CONFIG"); session.setPendingActionPayloadJson("{}");
        return session;
    }
}
