package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.RagEvalRunItem;
import com.aiassistant.learning.service.RetrievalService.RetrievalResult;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.util.StringUtils;

/**
 * RAG 评测指标计算协作者：负责命中排名、Recall@K、Hit@K、依据充分性判定与运行摘要提示组装。
 */
final class RagEvalMetricsCalculator {

    private static final double MIN_LEXICAL_EVIDENCE = 0.15D;
    private static final double MIN_SEMANTIC_EVIDENCE = 0.45D;

    private RagEvalMetricsCalculator() {
    }

    static boolean hasSufficientEvidence(RetrievalResult retrieval) {
        if (retrieval == null || retrieval.hits() == null || retrieval.hits().isEmpty()) {
            return false;
        }
        return retrieval.hits().stream().anyMatch(hit ->
                hit.lexicalScore() >= MIN_LEXICAL_EVIDENCE
                        || (!retrieval.mockEmbedding()
                                && hit.semanticScore() != null
                                && hit.semanticScore() >= MIN_SEMANTIC_EVIDENCE));
    }

    static Integer findHitRank(
            List<RetrievedSegment> retrieved,
            List<Long> expectedSegmentIds,
            List<Integer> expectedPageNos
    ) {
        Set<Long> expectedSegmentSet = new HashSet<>(expectedSegmentIds);
        Set<Integer> expectedPageSet = new HashSet<>(expectedPageNos);
        for (int index = 0; index < retrieved.size(); index++) {
            RetrievedSegment segment = retrieved.get(index);
            boolean segmentHit = !expectedSegmentSet.isEmpty() && expectedSegmentSet.contains(segment.segmentId());
            boolean pageHit = !expectedPageSet.isEmpty() && expectedPageSet.contains(segment.pageNo());
            if (segmentHit || pageHit) {
                return index + 1;
            }
        }
        return null;
    }

    static Double computeRecallAtK(
            List<RetrievedSegment> retrieved,
            List<Long> expectedSegmentIds,
            List<Integer> expectedPageNos,
            int k
    ) {
        List<RetrievedSegment> topK = retrieved.stream().limit(k).toList();
        Set<Long> expectedSegmentSet = new HashSet<>(expectedSegmentIds);
        if (!expectedSegmentSet.isEmpty()) {
            long hitCount = topK.stream()
                    .map(RetrievedSegment::segmentId)
                    .filter(expectedSegmentSet::contains)
                    .distinct()
                    .count();
            return (double) hitCount / expectedSegmentSet.size();
        }

        Set<Integer> expectedPageSet = new HashSet<>(expectedPageNos);
        expectedPageSet.remove(null);
        if (expectedPageSet.isEmpty()) {
            return 0D;
        }
        // Top K 按检索结果排名截取，同一页的多个分段只贡献一次召回。
        long hitPages = topK.stream()
                .map(RetrievedSegment::pageNo)
                .filter(expectedPageSet::contains)
                .distinct()
                .count();
        return (double) hitPages / expectedPageSet.size();
    }

    static Double computeHitAtK(List<RagEvalRunItem> items, int k) {
        if (items.isEmpty()) {
            return 0D;
        }
        long hitCount = items.stream()
                .filter(item -> item.getHitRank() != null && item.getHitRank() <= k)
                .count();
        return (double) hitCount / items.size();
    }

    static Double average(List<Double> values) {
        List<Double> filtered = values.stream().filter(Objects::nonNull).toList();
        if (filtered.isEmpty()) {
            return 0D;
        }
        return filtered.stream().mapToDouble(Double::doubleValue).average().orElse(0D);
    }

    static String buildRunNotice(int failed, List<EvaluatedSample> evaluatedSamples) {
        List<String> notices = new ArrayList<>();
        if (failed > 0) {
            notices.add("有 " + failed + " 条样本评测失败，请查看运行明细");
        }
        List<String> degradeReasons = evaluatedSamples.stream()
                .map(EvaluatedSample::degradeReason)
                .filter(StringUtils::hasText)
                .toList();
        if (!degradeReasons.isEmpty()) {
            notices.add("有 " + degradeReasons.size() + " 条样本的检索降级为数据库文本检索（"
                    + String.join("；", new LinkedHashSet<>(degradeReasons))
                    + "），本次指标不代表向量检索效果");
        }
        if (evaluatedSamples.stream().anyMatch(EvaluatedSample::mockEmbedding)) {
            notices.add("本次使用 Mock 演示向量，指标只能验证流程，不能作为检索质量的实验依据");
        }
        return notices.isEmpty() ? null : String.join("。", notices);
    }

    record EvaluatedSample(RagEvalRunItem item, String degradeReason, boolean mockEmbedding) {
    }
}
