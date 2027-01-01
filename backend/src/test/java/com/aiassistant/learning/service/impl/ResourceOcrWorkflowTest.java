package com.aiassistant.learning.service.impl;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.entity.StudyResource;
import com.aiassistant.learning.mapper.StudyResourceMapper;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ResourceOcrWorkflowTest {
    private final StudyResourceMapper resources = mock(StudyResourceMapper.class);
    private final LocalPdfOcrService engine = mock(LocalPdfOcrService.class);
    private final ResourceOcrWorkflow workflow = new ResourceOcrWorkflow(
            resources, null, engine, null, null, null, null, null);

    @Test
    void uploadDefersDispatchUntilCommitAndMarksRejectedJobFailed() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            workflow.queueAfterUpload(7L, resource("PENDING"), Path.of("book.pdf"));
            verifyNoInteractions(engine, resources);
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(engine).submitAsync(any(Runnable.class));
            verify(resources).updateOcrStatus(eq(11L), eq("PENDING"), eq("FAILED"), contains("队列已满"));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "PROCESSING"})
    void retryDoesNotRequeueActiveJob(String status) {
        when(engine.isAvailable()).thenReturn(true);
        workflow.manualRetry(7L, resource(status), Path.of("book.pdf"));
        verifyNoInteractions(resources);
        verify(engine, never()).submitAsync(any());
    }

    @Test
    void retrySkipsDispatchWhenAnotherRequestAlreadyChangedStatus() {
        when(engine.isAvailable()).thenReturn(true);
        workflow.manualRetry(7L, resource("FAILED"), Path.of("book.pdf"));
        verify(resources).updateOcrStatus(eq(11L), eq("FAILED"), eq("PENDING"), anyString());
        verify(engine, never()).submitAsync(any());
    }

    private StudyResource resource(String status) {
        StudyResource resource = new StudyResource();
        resource.setId(11L);
        resource.setOcrStatus(status);
        return resource;
    }
}
