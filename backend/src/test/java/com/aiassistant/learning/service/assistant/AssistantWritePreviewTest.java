package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.checkin.DailyCheckinRequest;
import com.aiassistant.learning.dto.note.PersonalNoteCreateRequest;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.mapper.AssistantMessageMapper;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import com.aiassistant.learning.service.PersonalNoteService;
import com.aiassistant.learning.service.StudyCheckinService;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.service.assistant.tool.PersonalNoteTool;
import com.aiassistant.learning.service.assistant.tool.StudyCheckinTool;
import com.aiassistant.learning.service.assistant.tool.StudyResourceActionTool;
import com.aiassistant.learning.vo.checkin.DailyCheckinOverviewVO;
import com.aiassistant.learning.vo.note.PersonalNoteVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

class AssistantWritePreviewTest {
    private final PersonalNoteService notes = mock(PersonalNoteService.class);
    private final AssistantMessageMapper messages = mock(AssistantMessageMapper.class);
    private final StudyCheckinService checkins = mock(StudyCheckinService.class);
    private final StudyResourceService resources = mock(StudyResourceService.class);
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final AssistantWritePreview writes = new AssistantWritePreview(new AssistantToolRegistry(List.of(
            new PersonalNoteTool(notes, messages, json),
            new StudyCheckinTool(checkins, json),
            new StudyResourceActionTool(resources, json))), resources);
    private final ResourceVO resource = ResourceVO.builder().id(12L).title("算法").build();

    @Test void confirmationSavesThePreviewedExplanationEvenAfterAnotherReply() {
        String explanation = "## 二分查找\n先确定搜索区间。";
        var history = new ArrayList<>(List.of(new ChatMessage("assistant", explanation)));
        var intent = AssistantStructuredIntent.builder().noteAction("SAVE").noteTitle("复习").build();
        var task = writes.snapshot(7L, intent, history);
        assertEquals("SAVE_NOTE", task.getTaskType());
        assertEquals(explanation, task.getNoteContent());
        verifyNoInteractions(notes, messages);

        history.add(new ChatMessage("assistant", "请确认是否保存笔记。"));
        var created = new PersonalNoteVO();
        created.setId(23L);
        created.setTitle("复习");
        when(notes.create(eq(7L), any())).thenReturn(created);
        assertTrue(writes.executeConfirmed(7L, task).contains("#23"));
        var request = ArgumentCaptor.forClass(PersonalNoteCreateRequest.class);
        verify(notes).create(eq(7L), request.capture());
        assertEquals("复习", request.getValue().getTitle());
        assertEquals(explanation, request.getValue().getContentText());
        verifyNoInteractions(messages);
    }

    @Test void explicitNoteBodyTakesPrecedenceOverHistory() {
        var intent = AssistantStructuredIntent.builder().noteAction("SAVE").noteContent("指定正文").build();
        var task = writes.snapshot(7L, intent, List.of(new ChatMessage("assistant", "之前的回答")));
        assertEquals("指定正文", task.getNoteContent());
        verifyNoInteractions(notes, messages);
    }

    @Test void notePreviewRequiresCompleteContentFromTheImmediatelyPrecedingReply() {
        var intent = AssistantStructuredIntent.builder().noteAction("SAVE").build();
        assertThrows(BusinessException.class, () -> writes.snapshot(7L, intent, List.of()));
        assertThrows(BusinessException.class, () -> writes.snapshot(7L, intent, List.of(
                new ChatMessage("assistant", "较早的回答"), new ChatMessage("user", "新的问题"))));
        assertThrows(BusinessException.class, () -> writes.snapshot(7L, intent, List.of(
                new ChatMessage("assistant", "部分正文" + AssistantConversationHistory.TRUNCATED_MARKER))));
        assertThrows(BusinessException.class, () -> writes.snapshot(7L,
                intent.toBuilder().noteContent("文".repeat(16001)).build(), List.of()));
        verifyNoInteractions(notes, messages);
    }

    @Test void checkinSubmitsThePreviewedMoodAndStudyNoteOnlyAfterConfirmation() {
        var intent = AssistantStructuredIntent.builder().checkinAction("CHECKIN")
                .checkinMoodTag("复习").checkinNote("重做了两道错题").build();
        var task = writes.snapshot(7L, intent, List.of());
        assertEquals("CHECKIN", task.getTaskType());
        verifyNoInteractions(checkins);

        when(checkins.checkInToday(eq(7L), any())).thenReturn(DailyCheckinOverviewVO.builder()
                .checkedInToday(true).currentStreak(2).totalDays(2).build());
        writes.executeConfirmed(7L, task);
        var request = ArgumentCaptor.forClass(DailyCheckinRequest.class);
        verify(checkins).checkInToday(eq(7L), request.capture());
        assertEquals("复习", request.getValue().getMoodTag());
        assertEquals("重做了两道错题", request.getValue().getStudyNote());
    }

    @Test void confirmationRevalidatesCheckinBeforeSubmitting() {
        var task = AssistantPlannedTask.builder().taskType("CHECKIN").moodTag("无效标签").build();
        assertThrows(BusinessException.class, () -> writes.executeConfirmed(7L, task));
        task.setMoodTag("专注");
        task.setStudyNote("文".repeat(201));
        assertThrows(BusinessException.class, () -> writes.executeConfirmed(7L, task));
        verifyNoInteractions(checkins);
    }

    @Test void uniqueKeywordIsResolvedOnceAndConfirmationImportsThePreviewedId() {
        var intent = AssistantStructuredIntent.builder().resourceAction("IMPORT").resourceKeyword("算法").build();
        when(resources.page(eq(7L), any())).thenReturn(PageVO.<ResourceVO>builder()
                .records(List.of(resource)).total(1L).build());
        var task = writes.snapshot(7L, intent, List.of());
        assertEquals(12L, task.getResourceId());
        assertEquals("算法", task.getResourceTitle());
        var query = ArgumentCaptor.forClass(ResourcePageQuery.class);
        verify(resources).page(eq(7L), query.capture());
        assertEquals("算法", query.getValue().getKeyword());
        verifyNoMoreInteractions(resources);

        when(resources.detail(7L, 12L, false, false)).thenReturn(resource);
        when(resources.importMaterial(7L, 12L)).thenReturn(91L);
        assertTrue(writes.executeConfirmed(7L, task).contains("#91"));
        verify(resources).detail(7L, 12L, false, false);
        verify(resources).importMaterial(7L, 12L);
        verifyNoMoreInteractions(resources);
    }

    @Test void ambiguousResourceDoesNotSilentlySelectTheFirstMatch() {
        var intent = AssistantStructuredIntent.builder().resourceAction("IMPORT").resourceKeyword("算法").build();
        var other = ResourceVO.builder().id(13L).title("算法导论").build();
        when(resources.page(eq(7L), any())).thenReturn(PageVO.<ResourceVO>builder()
                .records(List.of(resource, other)).total(2L).build());
        assertThrows(BusinessException.class, () -> writes.snapshot(7L, intent, List.of()));
        verify(resources).page(eq(7L), any());
        verifyNoMoreInteractions(resources);
    }

    @Test void resourceWithdrawnAfterPreviewCannotBeImported() {
        var intent = AssistantStructuredIntent.builder().resourceAction("IMPORT").resourceId(12L).build();
        when(resources.detail(7L, 12L, false, false)).thenReturn(resource)
                .thenThrow(new BusinessException("资源已下架"));
        var task = writes.snapshot(7L, intent, List.of());
        assertThrows(BusinessException.class, () -> writes.executeConfirmed(7L, task));
        verify(resources, times(2)).detail(7L, 12L, false, false);
        verifyNoMoreInteractions(resources);
    }

    @ParameterizedTest
    @CsvSource({"BOOKMARK, true", "UNBOOKMARK, false"})
    void bookmarkPreviewDoesNotRecordAViewOrChangeTheBookmark(String action, boolean bookmarked) {
        var intent = AssistantStructuredIntent.builder().resourceAction(action).resourceId(12L).build();
        when(resources.detail(7L, 12L, false, false)).thenReturn(resource);
        var task = writes.snapshot(7L, intent, List.of());
        verify(resources).detail(7L, 12L, false, false);
        verifyNoMoreInteractions(resources);

        writes.executeConfirmed(7L, task);
        verify(resources, times(2)).detail(7L, 12L, false, false);
        verify(resources).bookmark(7L, 12L, bookmarked);
        verifyNoMoreInteractions(resources);
    }
}
