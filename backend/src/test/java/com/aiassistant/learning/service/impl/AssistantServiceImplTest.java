package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.entity.AssistantMessage;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.entity.AssistantToolCall;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.aiassistant.learning.mapper.AssistantToolCallMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.assistant.AssistantActionService;
import com.aiassistant.learning.service.assistant.AssistantAgentOrchestrator;
import com.aiassistant.learning.service.assistant.AssistantContextBinder;
import com.aiassistant.learning.service.assistant.AssistantConversationHistory;
import com.aiassistant.learning.vo.assistant.AssistantMessageReplayVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AssistantServiceImplTest {
    private final AssistantSessionMapper sessions = mock(AssistantSessionMapper.class);
    private final AssistantMessageMapper messages = mock(AssistantMessageMapper.class);
    private final StudyMaterialMapper materials = mock(StudyMaterialMapper.class);
    private final AssistantAgentOrchestrator agent = mock(AssistantAgentOrchestrator.class);
    private final AssistantConversationHistory history = mock(AssistantConversationHistory.class);
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final List<Runnable> pending = new ArrayList<>();
    private final AssistantServiceImpl service = new AssistantServiceImpl(
            sessions, messages, mock(AssistantToolCallMapper.class), mock(AiChatService.class), agent,
            history, new AssistantContextBinder(null, null, materials),
            mock(AssistantActionService.class), json, pending::add);
    private final AssistantSession session = session();

    @BeforeAll
    static void metadata() {
        var builder = new MapperBuilderAssistant(new MybatisConfiguration(), "assistant-attachments");
        TableInfoHelper.initTableInfo(builder, AssistantSession.class);
        TableInfoHelper.initTableInfo(builder, AssistantMessage.class);
        TableInfoHelper.initTableInfo(builder, AssistantToolCall.class);
        TableInfoHelper.initTableInfo(builder, StudyMaterial.class);
    }

    @BeforeEach
    void prepare() {
        when(sessions.selectOne(any())).thenReturn(session);
        when(materials.selectList(any())).thenReturn(List.of(ready(42L), ready(83L)));
        when(messages.insert(any(AssistantMessage.class))).thenAnswer(invocation -> {
            AssistantMessage message = invocation.getArgument(0);
            message.setId("USER".equals(message.getRole()) ? 101L : 102L);
            return 1;
        });
    }

    @Test
    void regenerationChecksSnapshotBeforeBindingAndCutsHistoryBeforeTheOriginalQuestion() {
        var retry = request();
        retry.setContextType("MATERIALS");
        retry.setRegenerateFromMessageId(32L);
        assertThrows(BusinessException.class, () -> service.streamMessage(7L, 9L, retry));
        var original = new AssistantMessage();
        original.setRole("USER");
        original.setId(32L);
        original.setSessionId(9L);
        original.setUserId(7L);
        var originalSession = session();
        originalSession.setCurrentContextType("MATERIALS");
        originalSession.setCurrentMaterialIds("83,42");
        original.setReplayJson(AssistantMessageReplay.capture(json, originalSession, retry.getContentText(), true));
        when(messages.selectOne(any())).thenReturn(original);
        retry.setMaterialIds(List.of(42L, 83L));
        assertThrows(BusinessException.class, () -> service.streamMessage(7L, 9L, retry));
        verifyNoInteractions(materials, history);
        assertNull(session.getCurrentContextType());
        retry.setMaterialIds(List.of(83L, 42L));
        service.streamMessage(7L, 9L, retry);
        verify(messages, never()).insert(any(AssistantMessage.class));
        verify(history).loadBefore(7L, 9L, 32L);
        assertEquals(List.of(83L, 42L), session.boundMaterialIds());
    }

    @Test
    void streamingPersistsTheGroupBeforeDispatchAndReturnsOrderedIdsInSessionDetails() {
        assertNotNull(service.streamMessage(7L, 9L, request()));
        verify(sessions).updateById(session);
        var sent = org.mockito.ArgumentCaptor.forClass(AssistantMessage.class);
        verify(messages).insert(sent.capture());
        assertEquals("[附件：《讲义83》、《讲义42》]\n对比两份讲义", sent.getValue().getContentText());
        assertEquals(1, pending.size());
        verifyNoInteractions(agent);
        when(messages.selectList(any())).thenReturn(List.of(sent.getValue()));
        var detail = service.getSessionDetail(7L, 9L, 20);
        var replay = detail.getMessages().get(0).getReplay();
        assertEquals(new AssistantMessageReplayVO("对比两份讲义", "MATERIALS", null, List.of(83L, 42L)), replay);
        assertEquals("MATERIALS", detail.getCurrentContextType());
        assertNull(detail.getCurrentMaterialId());
        assertNull(detail.getCurrentContextId());
        assertEquals(List.of(83L, 42L), detail.getCurrentMaterialIds());
        assertEquals("[83,42]", json.valueToTree(detail).path("currentMaterialIds").toString());

        session.setCurrentMaterialIds("60,70");
        assertEquals(replay, service.getSessionDetail(7L, 9L, 20).getMessages().get(0).getReplay());
        when(materials.selectList(any())).thenReturn(List.of(ready(42L)));
        var retry = json.convertValue(replay, AssistantMessageSendRequest.class);
        when(messages.selectOne(any())).thenReturn(sent.getValue());
        retry.setRegenerateFromMessageId(sent.getValue().getId());
        assertThrows(BusinessException.class, () -> service.streamMessage(7L, 9L, retry));
        assertEquals(List.of(60L, 70L), session.boundMaterialIds());
        assertEquals(1, pending.size());
    }

    @Test
    void singleAttachmentKeepsInputSeparateFromDisplayTextAndIsCheckedAgainOnReplay() {
        when(materials.selectList(any())).thenReturn(List.of(ready(83L)));
        var input = request();
        input.setMaterialIds(List.of(83L, 83L));
        input.setContentText("  [附件：《原文中的书名》]\n帮我解释  ");
        when(agent.respond(eq(7L), same(session), eq(input.getContentText().trim()), isNull(), anyList()))
                .thenReturn(new AssistantAgentOrchestrator.AssistantAgentResult("解释", "{}", "{}", "m", List.of(), List.of()));
        var reply = service.sendMessage(7L, 9L, input);
        var replay = reply.getUserMessage().getReplay();
        assertEquals(new AssistantMessageReplayVO(input.getContentText(), "MATERIAL", 83L, List.of(83L)), replay);
        assertNull(reply.getAssistantMessage().getReplay());
        var retry = json.convertValue(replay, AssistantMessageSendRequest.class);
        var second = service.sendMessage(7L, 9L, retry);
        assertEquals("[附件：《讲义83》]\n" + input.getContentText().trim(), second.getUserMessage().getContentText());
        var failed = ready(83L);
        failed.setParseStatus("FAILED");
        when(materials.selectList(any())).thenReturn(List.of(failed));
        assertThrows(BusinessException.class, () -> service.sendMessage(7L, 9L, retry));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MATERIAL", "MATERIALS", "QUESTION_SET", "PRACTICE_SESSION", "AI_TASK", "GENERAL"})
    void followupsKeepTheirOwnScopeEvenIfTheAgentSwitchesContext(String type) {
        boolean group = "MATERIALS".equals(type);
        Long id = group || "GENERAL".equals(type) ? null : 83L;
        if (!"GENERAL".equals(type)) session.setCurrentContextType(type);
        session.setCurrentContextId(id);
        if (group) session.setCurrentMaterialIds("83,42");
        var input = new AssistantMessageSendRequest();
        input.setContentText("再详细一点");
        when(agent.respond(eq(7L), same(session), eq(input.getContentText()), isNull(), anyList()))
                .thenAnswer(invocation -> {
                    session.setCurrentContextType("MATERIAL");
                    session.setCurrentContextId(91L);
                    return new AssistantAgentOrchestrator.AssistantAgentResult("解释", "{}", "{}", "m", List.of(), List.of());
                });

        var user = service.sendMessage(7L, 9L, input).getUserMessage();
        assertEquals(input.getContentText(), user.getContentText());
        assertEquals(new AssistantMessageReplayVO(input.getContentText(), type, id, group ? List.of(83L, 42L) : null),
                user.getReplay());
    }

    @Test
    void legacyCorruptAndNonUserMessagesStillDisplayWithoutReplay() {
        List<AssistantMessage> rows = new ArrayList<>();
        for (String snapshot : new String[] { null, "{", "{}", "null",
                "{\"contentText\":\"问题\",\"contextType\":\"MATERIALS\",\"materialIds\":[83,null]}",
                "{\"contentText\":\"问题\",\"contextType\":\"GENERAL\",\"contextId\":83}",
                "{\"contentText\":\"问题\",\"contextType\":\"MATERIAL\"}",
                "{\"contentText\":\"问题\",\"contextType\":\"GENERAL\"} trailing" }) {
            var row = new AssistantMessage();
            row.setId((long) rows.size() + 1);
            row.setRole("USER");
            row.setContentText("[附件：《原讲义》]\n问题");
            row.setReplayJson(snapshot);
            rows.add(row);
        }
        var assistant = new AssistantMessage();
        assistant.setId(100L);
        assistant.setRole("ASSISTANT");
        assistant.setReplayJson("{\"contentText\":\"问题\",\"contextType\":\"GENERAL\"}");
        rows.add(assistant);
        when(messages.selectList(any())).thenReturn(rows);
        var detail = service.getSessionDetail(7L, 9L, 20);
        assertEquals(rows.size(), detail.getMessages().size());
        assertEquals(rows.get(0).getContentText(), detail.getMessages().get(0).getContentText());
        detail.getMessages().forEach(row -> assertNull(row.getReplay()));
    }

    @Test
    void lateStreamingTurnCannotRestoreAGroupReplacedByAnotherTurn() {
        AssistantSession fresh = session();
        fresh.setCurrentContextType("MATERIALS");
        fresh.setCurrentMaterialIds("60,70");
        when(sessions.selectOne(any())).thenReturn(session, fresh);
        when(agent.prepare(eq(7L), same(session), eq("对比两份讲义"), isNull(), anyList(), any()))
                .thenReturn(new AssistantAgentOrchestrator.AssistantPreparedResult(
                        false, "system", "对比两份讲义", "已对比", "{}", "{}", "test-model", List.of(), List.of()));

        service.streamMessage(7L, 9L, request());
        pending.get(0).run();

        verify(sessions).updateById(same(fresh));
        assertEquals(List.of(83L, 42L), session.boundMaterialIds());
        assertEquals(List.of(60L, 70L), fresh.boundMaterialIds());
    }

    @Test
    void unavailableAttachmentStopsBothEntryPointsBeforeSavingAMessage() {
        when(materials.selectList(any())).thenReturn(List.of(ready(42L)));
        assertThrows(BusinessException.class, () -> service.streamMessage(7L, 9L, request()));
        assertThrows(BusinessException.class, () -> service.sendMessage(7L, 9L, request()));
        assertEquals(0, pending.size());
        verifyNoInteractions(messages, agent);
        verify(sessions, never()).updateById(any(AssistantSession.class));
    }

    private static AssistantMessageSendRequest request() {
        var request = new AssistantMessageSendRequest();
        request.setContentText("对比两份讲义");
        request.setMaterialIds(List.of(83L, 42L));
        return request;
    }

    private static AssistantSession session() {
        var value = new AssistantSession();
        value.setId(9L);
        value.setUserId(7L);
        return value;
    }

    private static StudyMaterial ready(long id) {
        var material = new StudyMaterial();
        material.setId(id);
        material.setTitle("讲义" + id);
        material.setParseStatus("SUCCESS");
        return material;
    }
}
