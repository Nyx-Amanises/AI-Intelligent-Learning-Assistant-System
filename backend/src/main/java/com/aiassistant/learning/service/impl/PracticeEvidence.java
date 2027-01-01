package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 只在简答题评阅时召回资料，查询与重排使用同一组关键词。 */
final class PracticeEvidence {
    private static final int SHORT_ANSWER_SOURCE_LIMIT = 2;
    private static final int SHORT_ANSWER_SOURCE_CANDIDATE_LIMIT = 8;
    private static final Set<String> SHORT_ANSWER_LOW_SIGNAL_MARKERS = Set.of(
            "参考文档", "参考链接", "参考资料", "附录", "目录", "模板", "资源", "官网", "官方文档", "mdpress"
    );
    private final RetrievalService retrievalService;

    PracticeEvidence(RetrievalService retrievalService) {
        this.retrievalService = retrievalService;
    }

    List<RetrievedSegmentVO> retrieve(Long userId, Long materialId, QuestionItem question) {
        if (userId == null || materialId == null || question == null) {
            return List.of();
        }
        try {
            List<String> keywords = focusKeywords(question);
            List<RetrievedSegment> hits = retrievalService.retrieveMaterialSegments(
                    userId, materialId, query(question, keywords), SHORT_ANSWER_SOURCE_CANDIDATE_LIMIT);
            String knowledgePoint = PracticeAnswerText.normalizeText(question.getKnowledgePoint());
            List<String> normalizedKeywords = keywords.stream()
                    .map(PracticeAnswerText::normalizeText)
                    .filter(StringUtils::hasText)
                    .toList();
            // 有序流的稳定排序保留同分片段的原始召回顺序。
            return fromSegments(hits).stream()
                    .map(segment -> new RankedSource(segment, score(knowledgePoint, segment, normalizedKeywords)))
                    .sorted(Comparator.comparingDouble(RankedSource::score).reversed())
                    .limit(SHORT_ANSWER_SOURCE_LIMIT)
                    .map(RankedSource::segment)
                    .toList();
        } catch (Exception exception) {
            // 资料暂不可用时仍可按题目和参考答案评分。
            return List.of();
        }
    }

    private static List<RetrievedSegmentVO> fromSegments(List<RetrievedSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        return segments.stream()
                .map(segment -> RetrievedSegmentVO.builder()
                        .segmentId(segment.segmentId())
                        .segmentNo(segment.segmentNo())
                        .pageNo(segment.pageNo())
                        .sectionTitle(segment.sectionTitle())
                        .contentText(segment.contentText())
                        .keywords(segment.keywords())
                        .score(segment.score())
                        .build())
                .toList();
    }

    private String query(QuestionItem question, List<String> keywords) {
        StringBuilder builder = new StringBuilder();
        builder.append(trimForQuery(question.getStemText(), 80)).append(" ");
        if (StringUtils.hasText(question.getKnowledgePoint())) {
            builder.append(question.getKnowledgePoint().trim()).append(" ");
        }
        for (String keyword : keywords) {
            builder.append(trimForQuery(keyword, 24)).append(" ");
        }
        if (StringUtils.hasText(question.getAnswerAnalysis())) {
            builder.append(trimForQuery(question.getAnswerAnalysis(), 60)).append(" ");
        }
        builder.append("核心知识点 关键要点 定义 特点 作用 原理");
        return builder.toString().trim();
    }

    private List<String> focusKeywords(QuestionItem question) {
        LinkedHashSet<String> keywords = new LinkedHashSet<>();
        keywords.addAll(PracticeAnswerText.extractKeywords(trimForQuery(question.getStemText(), 80)));
        if (StringUtils.hasText(question.getKnowledgePoint())) {
            keywords.addAll(PracticeAnswerText.extractKeywords(question.getKnowledgePoint()));
        }
        if (StringUtils.hasText(question.getCorrectAnswer())) {
            keywords.addAll(PracticeAnswerText.extractKeywords(trimForQuery(question.getCorrectAnswer(), 120)));
        }
        if (StringUtils.hasText(question.getAnswerAnalysis())) {
            keywords.addAll(PracticeAnswerText.extractKeywords(trimForQuery(question.getAnswerAnalysis(), 60)));
        }
        return keywords.stream().limit(10).toList();
    }

    private double score(String normalizedKnowledgePoint, RetrievedSegmentVO segment, List<String> focusKeywords) {
        String title = PracticeAnswerText.trimToNull(segment.getSectionTitle());
        String content = PracticeAnswerText.trimToNull(segment.getContentText());
        String normalizedTitle = PracticeAnswerText.normalizeText(title);
        String normalizedContent = PracticeAnswerText.normalizeText(content);
        double semanticScore = segment.getScore() == null ? 0D : segment.getScore();
        double keywordScore = keywordCoverage(focusKeywords, normalizedTitle, normalizedContent);
        double score = semanticScore * 0.78D + keywordScore * 0.98D;

        if (StringUtils.hasText(normalizedKnowledgePoint) && normalizedTitle.contains(normalizedKnowledgePoint)) {
            score += 0.22D;
        }
        if (StringUtils.hasText(normalizedKnowledgePoint) && normalizedContent.contains(normalizedKnowledgePoint)) {
            score += 0.12D;
        }
        if (containsLowSignalSourceMarker(title)) {
            score -= 0.32D;
        }
        if (containsLowSignalSourceMarker(content)) {
            score -= 0.16D;
        }

        int contentLength = content == null ? 0 : content.length();
        if (contentLength >= 60 && contentLength <= 420) {
            score += 0.08D;
        } else if (contentLength > 900) {
            score -= 0.08D;
        }
        return score;
    }

    private double keywordCoverage(
            List<String> keywords,
            String normalizedTitle,
            String normalizedContent
    ) {
        if (keywords.isEmpty()
                || (!StringUtils.hasText(normalizedTitle) && !StringUtils.hasText(normalizedContent))) {
            return 0D;
        }

        double totalWeight = 0D;
        double matchedWeight = 0D;
        for (String normalizedKeyword : keywords) {
            double weight = Math.max(1D, Math.min(3.2D, normalizedKeyword.length() * 0.4D));
            totalWeight += weight;
            if (normalizedTitle.contains(normalizedKeyword)) {
                matchedWeight += weight * 1.15D;
                continue;
            }
            if (normalizedContent.contains(normalizedKeyword)) {
                matchedWeight += weight;
            }
        }
        return totalWeight <= 0 ? 0D : matchedWeight / totalWeight;
    }

    private boolean containsLowSignalSourceMarker(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        for (String marker : SHORT_ANSWER_LOW_SIGNAL_MARKERS) {
            if (normalized.contains(marker)) {
                return true;
            }
        }
        return normalized.contains("http://") || normalized.contains("https://") || normalized.contains("www.");
    }

    private String trimForQuery(String value, int maxLength) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
    }

    private record RankedSource(RetrievedSegmentVO segment, double score) {}
}
