package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.note.PersonalNoteUpdateRequest;
import com.aiassistant.learning.entity.PersonalNote;
import com.aiassistant.learning.mapper.NoteNotebookMapper;
import com.aiassistant.learning.mapper.PersonalNoteMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

class PersonalNoteServiceImplTest {

    private final PersonalNoteMapper noteMapper = mock(PersonalNoteMapper.class);
    private final NoteNotebookMapper notebookMapper = mock(NoteNotebookMapper.class);
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private final PersonalNoteServiceImpl service = new PersonalNoteServiceImpl(noteMapper, notebookMapper, validator);

    @Test
    void updateRejectsStaleOptimisticLockVersionWith409() {
        PersonalNote existing = new PersonalNote();
        existing.setId(5L);
        existing.setUserId(7L);
        existing.setVersion(3);
        existing.setSourceType("GENERAL");
        when(noteMapper.findOwned(7L, 5L)).thenReturn(existing);

        PersonalNoteUpdateRequest req = new PersonalNoteUpdateRequest();
        req.setVersion(2);
        req.setTitle("新标题");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.update(7L, 5L, req));
        assertEquals(409, ex.getCode());
    }

    @Test
    void updateRejectsMalformedTipTapJsonAndAllowsValidVersionedSave() {
        PersonalNote existing = new PersonalNote();
        existing.setId(5L);
        existing.setUserId(7L);
        existing.setVersion(1);
        existing.setSourceType("GENERAL");
        PersonalNote afterSave = new PersonalNote();
        afterSave.setId(5L);
        afterSave.setUserId(7L);
        afterSave.setTitle("更新标题");
        afterSave.setVersion(2);
        afterSave.setSourceType("GENERAL");
        when(noteMapper.findOwned(7L, 5L)).thenReturn(existing, existing, afterSave);
        when(noteMapper.updateVersioned(any())).thenReturn(1);

        PersonalNoteUpdateRequest badDoc = new PersonalNoteUpdateRequest();
        badDoc.setVersion(1);
        badDoc.setContentJson("{\"type\":\"not-doc\"}");
        badDoc.setContentText("abc");
        assertThrows(BusinessException.class, () -> service.update(7L, 5L, badDoc));

        PersonalNoteUpdateRequest goodReq = new PersonalNoteUpdateRequest();
        goodReq.setVersion(1);
        goodReq.setTitle("  更新标题  ");
        goodReq.setContentJson("{\"type\":\"doc\",\"content\":[]}");
        goodReq.setContentText("正文");

        var saved = service.update(7L, 5L, goodReq);
        assertEquals("更新标题", saved.getTitle());
        assertEquals(2, saved.getVersion());
        verify(noteMapper).updateVersioned(existing);
    }
}
