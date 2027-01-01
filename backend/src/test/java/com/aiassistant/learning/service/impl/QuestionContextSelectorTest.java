package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.RetrievalService.RetrievalHit;
import com.aiassistant.learning.service.RetrievalService.RetrievalResult;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class QuestionContextSelectorTest {

    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final QuestionSetMapper questionSets = mock(QuestionSetMapper.class);
    private final QuestionContextSelector selector = new QuestionContextSelector(retrieval, questionSets, new ObjectMapper());
    private final StudyMaterial material = new StudyMaterial();

    @Test
    void retrievedHitsStayWithinScopeAndAreSortedByPageAfterDeduplication() {
        material.setId(42L);
        List<MaterialSegment> scope = List.of(segment(2), segment(4), segment(6));
        when(retrieval.retrieveMaterialSegments(eq(7L), eq(42L), anyString(), eq(14)))
                .thenReturn(List.of(hit(99), hit(6), hit(2), hit(6)));

        List<MaterialSegment> selected = selector.select(7L, material, scope, 2, List.of(), List.of(), false);

        assertEquals(List.of(2L, 6L), selected.stream().map(MaterialSegment::getId).toList());
        verifyNoInteractions(questionSets);
    }

    @Test
    void unavailableRetrievalFallsBackToScopedSegmentsOnly() {
        material.setId(42L);
        List<MaterialSegment> scope = List.of(segment(7), segment(3));
        when(retrieval.retrieveMaterialSegments(eq(7L), eq(42L), anyString(), eq(14)))
                .thenThrow(new IllegalStateException("unavailable"));

        List<MaterialSegment> selected = selector.select(7L, material, scope, 1, List.of(), List.of(), false);

        assertEquals(List.of(3L, 7L), selected.stream().map(MaterialSegment::getId).toList());
        verify(retrieval).retrieveMaterialSegments(eq(7L), eq(42L), anyString(), eq(14));
    }

    @Test
    void hybridSearchAddsOneNewInScopeSegmentToExactMatchWithoutMutatingTheSource() {
        material.setId(42L);
        List<MaterialSegment> scope = IntStream.rangeClosed(1, 21).mapToObj(this::segment).toList();
        scope.get(0).setContentText("链表通过指针连接结点。");
        List<RetrievalHit> hits = List.of(99, 1, 7, 8).stream()
                .map(id -> new RetrievalHit(hit(id), 0.9, 1.0, 1.0))
                .toList();
        when(retrieval.retrieve(7L, 42L, "链表", 4, RetrievalService.STRATEGY_HYBRID_RRF))
                .thenReturn(new RetrievalResult(42L, "算法", RetrievalService.MODE_VECTOR, false, null, false, hits));

        List<MaterialSegment> selected = selector.select(7L, material, scope, 2, List.of(), List.of("链表"), false);

        assertEquals(List.of(1L, 7L), selected.stream().map(MaterialSegment::getId).toList());
        assertEquals("链表", selected.get(1).getKeywords());
        assertEquals(scope.get(6).getContentText(), selected.get(1).getContentText());
        assertNull(scope.get(6).getKeywords());
        verifyNoInteractions(questionSets);
    }

    private MaterialSegment segment(int id) {
        MaterialSegment segment = new MaterialSegment();
        segment.setId((long) id);
        segment.setMaterialId(42L);
        segment.setSegmentNo(id);
        segment.setPageNo(id);
        segment.setContentText("第 " + id + " 页的核心概念、定义和应用场景。");
        return segment;
    }

    private RetrievedSegment hit(int id) {
        return new RetrievedSegment((long) id, id, id, "主题 " + id, "命中片段 " + id, null, 0.9);
    }
}
