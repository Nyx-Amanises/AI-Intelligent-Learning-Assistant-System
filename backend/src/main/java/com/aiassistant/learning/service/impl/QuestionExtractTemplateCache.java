package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.QuestionSetSources;
import com.aiassistant.learning.dto.ai.QuestionGenerateRequest;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResourceQuestionTemplate;
import com.aiassistant.learning.mapper.StudyResourceQuestionTemplateMapper;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.GeneratedQuestion;
import com.aiassistant.learning.vo.rag.RetrievedSegmentVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import org.springframework.util.StringUtils;

/**
 * 公共习题集原题提取的共享模板缓存协作者：支持按（公共资源 ID + 范围指纹）0 Token 秒级克隆复用。
 */
final class QuestionExtractTemplateCache {

    private final StudyResourceQuestionTemplateMapper questionTemplateMapper;
    private final ObjectMapper objectMapper;

    QuestionExtractTemplateCache(
            StudyResourceQuestionTemplateMapper questionTemplateMapper,
            ObjectMapper objectMapper
    ) {
        this.questionTemplateMapper = questionTemplateMapper;
        this.objectMapper = objectMapper;
    }

    Long resolveLinkedResourceId(Long userId, StudyMaterial material) {
        if (material == null) {
            return null;
        }
        if (material.getSharedVectorResourceId() != null && material.getSharedVectorResourceId() > 0) {
            return material.getSharedVectorResourceId();
        }
        if (questionTemplateMapper == null || userId == null || material.getId() == null) {
            return null;
        }
        try {
            return questionTemplateMapper.findLinkedResourceId(userId, material.getId());
        } catch (Exception ignored) {
            return null;
        }
    }

    String buildScopeKey(QuestionGenerateRequest request, List<String> chapterTitles, int targetCount, String contentHash) {
        String raw = "extract|p=" + (request.getStartPage() == null ? "*" : request.getStartPage())
                + "-" + (request.getEndPage() == null ? "*" : request.getEndPage())
                + "|c=" + (chapterTitles == null ? "" : String.join(",", chapterTitles))
                + "|n=" + targetCount + (contentHash == null ? "" : "|source=" + contentHash);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 32);
        } catch (Exception ex) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    CachedExtractHit tryLoad(Long resourceId, String scopeKey) {
        if (questionTemplateMapper == null || resourceId == null || !StringUtils.hasText(scopeKey)) {
            return null;
        }
        try {
            StudyResourceQuestionTemplate template = questionTemplateMapper.findByResourceAndScope(resourceId, scopeKey);
            if (template == null || !StringUtils.hasText(template.getQuestionsJson())) {
                return null;
            }
            List<GeneratedQuestion> questions = objectMapper.readValue(
                    template.getQuestionsJson(),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, GeneratedQuestion.class));
            if (questions == null || questions.isEmpty()) {
                return null;
            }
            List<RetrievedSegmentVO> decodedSources = QuestionSetSources.decode(objectMapper, template.getSourceSegmentsJson());
            List<MaterialSegment> segments = decodedSources.stream().map(src -> {
                MaterialSegment seg = new MaterialSegment();
                seg.setId(src.getSegmentId());
                seg.setSegmentNo(src.getSegmentNo());
                seg.setPageNo(src.getPageNo());
                seg.setSectionTitle(src.getSectionTitle());
                seg.setContentText(src.getContentText());
                seg.setKeywords(src.getKeywords());
                return seg;
            }).toList();
            String mode = GenerationModes.normalize(template.getGenerationMode());
            return new CachedExtractHit(questions, segments, GenerationModes.UNKNOWN.equals(mode) ? GenerationModes.LIVE : mode);
        } catch (Exception ignored) {
            return null;
        }
    }

    void saveQuietly(
            Long resourceId,
            String scopeKey,
            QuestionGenerateRequest request,
            List<String> chapterTitles,
            String title,
            List<GeneratedQuestion> questions,
            List<RetrievedSegmentVO> sourceSegmentVos,
            int difficultyLevel,
            Long userId
    ) {
        if (questionTemplateMapper == null || resourceId == null || !StringUtils.hasText(scopeKey)
                || questions == null || questions.isEmpty()) {
            return;
        }
        try {
            String questionsJson = objectMapper.writeValueAsString(questions);
            String sourcesJson = QuestionSetSources.encode(objectMapper, sourceSegmentVos);
            String scopeLabel = buildScopeLabel(request, chapterTitles);
            int totalScore = questions.stream().mapToInt(GeneratedQuestion::score).sum();

            StudyResourceQuestionTemplate existing = questionTemplateMapper.findByResourceAndScope(resourceId, scopeKey);
            if (existing != null) {
                existing.setTitle(title);
                existing.setScopeLabel(scopeLabel);
                existing.setQuestionCount(questions.size());
                existing.setTotalScore(totalScore);
                existing.setDifficultyLevel(difficultyLevel);
                existing.setGenerationMode(GenerationModes.LIVE);
                existing.setQuestionsJson(questionsJson);
                existing.setSourceSegmentsJson(sourcesJson);
                existing.setUpdatedAt(LocalDateTime.now());
                questionTemplateMapper.updateById(existing);
            } else {
                StudyResourceQuestionTemplate created = new StudyResourceQuestionTemplate();
                created.setResourceId(resourceId);
                created.setScopeKey(scopeKey);
                created.setScopeLabel(scopeLabel);
                created.setTitle(title);
                created.setQuestionCount(questions.size());
                created.setTotalScore(totalScore);
                created.setDifficultyLevel(difficultyLevel);
                created.setGenerationMode(GenerationModes.LIVE);
                created.setQuestionsJson(questionsJson);
                created.setSourceSegmentsJson(sourcesJson);
                created.setCreatedBy(userId);
                questionTemplateMapper.insert(created);
            }
        } catch (Exception ignored) {
            // 共享缓存写入失败不影响用户本次题集发布。
        }
    }

    private static String buildScopeLabel(QuestionGenerateRequest request, List<String> chapterTitles) {
        if (chapterTitles != null && !chapterTitles.isEmpty()) {
            return "章节：" + String.join("、", chapterTitles);
        }
        if (request.getStartPage() != null || request.getEndPage() != null) {
            return "第 " + (request.getStartPage() == null ? 1 : request.getStartPage())
                    + "-" + (request.getEndPage() == null ? "末" : request.getEndPage()) + " 页";
        }
        return "整份习题集";
    }

    record CachedExtractHit(
            List<GeneratedQuestion> questions,
            List<MaterialSegment> sourceSegments,
            String generationMode
    ) {
    }
}
