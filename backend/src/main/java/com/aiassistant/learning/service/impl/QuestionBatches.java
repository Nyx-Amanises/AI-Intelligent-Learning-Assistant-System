package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.QuestionPlan;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 生成和原题提取共用的分批规则，保持片段顺序和各题型的总配额。 */
final class QuestionBatches {

    /** 单次大模型调用最大出题数，超过后自动分批生成避免输出截断。 */
    static final int MAX_QUESTIONS_PER_BATCH = 20;
    /** 触发 Map-Reduce 分批并发出题的最小题量。 */
    static final int MAP_REDUCE_MIN_QUESTIONS = 8;
    /** 触发 Map-Reduce 分批并发出题的最小上下文片段数。 */
    private static final int MAP_REDUCE_MIN_SEGMENTS = 6;

    private QuestionBatches() {
    }

    static boolean shouldUseMapReduce(
            QuestionPlan questionPlan,
            List<MaterialSegment> segments,
            List<String> knowledgePoints
    ) {
        if (questionPlan.totalCount() < MAP_REDUCE_MIN_QUESTIONS || segments.size() < MAP_REDUCE_MIN_SEGMENTS) {
            return false;
        }
        return knowledgePoints.isEmpty() || knowledgePoints.size() >= 2;
    }

    static List<QuestionPlan> splitByBatchCount(QuestionPlan plan, int batchCount) {
        int[] singles = distributeCount(plan.singleCount(), batchCount, 0);
        int[] multiples = distributeCount(plan.multipleCount(), batchCount, 1);
        int[] judges = distributeCount(plan.judgeCount(), batchCount, 2);
        int[] shorts = distributeCount(plan.shortAnswerCount(), batchCount, 3);
        List<QuestionPlan> result = new ArrayList<>(batchCount);
        for (int i = 0; i < batchCount; i++) {
            int total = singles[i] + multiples[i] + judges[i] + shorts[i];
            if (total > 0) {
                result.add(new QuestionPlan(singles[i], multiples[i], judges[i], shorts[i], total));
            }
        }
        return result;
    }

    static int[] distributeCount(int total, int buckets, int offset) {
        int[] counts = new int[buckets];
        if (total <= 0 || buckets <= 0) {
            return counts;
        }
        int base = total / buckets;
        int rem = total % buckets;
        for (int i = 0; i < buckets; i++) {
            counts[i] = base;
        }
        for (int i = 0; i < rem; i++) {
            counts[(i + offset) % buckets]++;
        }
        return counts;
    }

    static <T> List<List<T>> partition(List<T> items, int parts) {
        int actualParts = Math.max(1, Math.min(parts, items.size()));
        List<List<T>> result = new ArrayList<>(actualParts);
        int size = items.size();
        for (int i = 0; i < actualParts; i++) {
            int from = (int) Math.floor((double) i * size / actualParts);
            int to = (int) Math.floor((double) (i + 1) * size / actualParts);
            if (to <= from) {
                to = Math.min(size, from + 1);
            }
            result.add(items.subList(from, to));
        }
        return result;
    }

    static List<List<MaterialSegment>> buildScopedBatchSegments(
            List<MaterialSegment> allScopedSegments,
            List<List<String>> batchKnowledgePoints
    ) {
        List<List<MaterialSegment>> result = new ArrayList<>(batchKnowledgePoints.size());
        for (List<String> points : batchKnowledgePoints) {
            Set<String> pointSet = new HashSet<>(points);
            List<MaterialSegment> matched = allScopedSegments.stream()
                    .filter(seg -> seg != null && pointSet.contains(seg.getKeywords()))
                    .toList();
            result.add(matched.isEmpty() ? allScopedSegments : matched);
        }
        return result;
    }

    /** 将超过单批上限的出题计划均衡拆分，确保各批题型合计严格等于原计划。 */
    static List<QuestionPlan> splitBySize(QuestionPlan plan) {
        int total = plan.totalCount();
        if (total <= MAX_QUESTIONS_PER_BATCH) {
            return List.of(plan);
        }
        int batchCount = (total + MAX_QUESTIONS_PER_BATCH - 1) / MAX_QUESTIONS_PER_BATCH;
        int[] remaining = {plan.singleCount(), plan.multipleCount(), plan.judgeCount(), plan.shortAnswerCount()};
        int[][] batches = new int[batchCount][4];
        int[] targets = new int[batchCount];
        int base = total / batchCount;
        int extra = total % batchCount;
        for (int i = 0; i < batchCount; i++) {
            targets[i] = base + (i < extra ? 1 : 0);
        }
        int cursor = 0;
        for (int typeIdx = 0; typeIdx < 4; typeIdx++) {
            while (remaining[typeIdx] > 0) {
                if (sumRow(batches[cursor]) < targets[cursor]) {
                    batches[cursor][typeIdx]++;
                    remaining[typeIdx]--;
                }
                cursor = (cursor + 1) % batchCount;
            }
        }
        List<QuestionPlan> plans = new ArrayList<>(batchCount);
        for (int i = 0; i < batchCount; i++) {
            int bTotal = sumRow(batches[i]);
            if (bTotal > 0) {
                plans.add(new QuestionPlan(batches[i][0], batches[i][1], batches[i][2], batches[i][3], bTotal));
            }
        }
        return plans;
    }

    private static int sumRow(int[] row) {
        return row[0] + row[1] + row[2] + row[3];
    }
}
