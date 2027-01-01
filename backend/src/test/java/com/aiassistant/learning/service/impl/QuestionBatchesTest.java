package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.aiassistant.learning.service.impl.QuestionMockGenerator.QuestionPlan;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuestionBatchesTest {

    @Test
    void sequentialAndParallelBatchesPreserveEveryTypeQuota() {
        QuestionPlan plan = new QuestionPlan(23, 11, 9, 7, 50);

        List<QuestionPlan> sequential = QuestionBatches.splitBySize(plan);
        List<QuestionPlan> parallel = QuestionBatches.splitByBatchCount(plan, 4);

        assertEquals(List.of(17, 17, 16), sequential.stream().map(QuestionPlan::totalCount).toList());
        assertEquals(4, parallel.size());
        for (List<QuestionPlan> batches : List.of(sequential, parallel)) {
            assertEquals(plan.singleCount(), batches.stream().mapToInt(QuestionPlan::singleCount).sum());
            assertEquals(plan.multipleCount(), batches.stream().mapToInt(QuestionPlan::multipleCount).sum());
            assertEquals(plan.judgeCount(), batches.stream().mapToInt(QuestionPlan::judgeCount).sum());
            assertEquals(plan.shortAnswerCount(), batches.stream().mapToInt(QuestionPlan::shortAnswerCount).sum());
        }
    }

    @Test
    void unevenPartitionsKeepSourceOrderAndDoNotDropTheLastSegment() {
        List<Integer> segments = List.of(1, 2, 3, 4, 5);

        assertEquals(List.of(List.of(1), List.of(2, 3), List.of(4, 5)), QuestionBatches.partition(segments, 3));
        assertEquals(segments, QuestionBatches.partition(segments, 8).stream().flatMap(List::stream).toList());
    }
}
