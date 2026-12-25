package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.RagEvalDataset;
import com.aiassistant.learning.entity.RagEvalRun;
import com.aiassistant.learning.entity.RagEvalRunItem;
import com.aiassistant.learning.entity.RagEvalSample;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.vo.rag.RagEvalDatasetVO;
import com.aiassistant.learning.vo.rag.RagEvalRunItemVO;
import com.aiassistant.learning.vo.rag.RagEvalRunVO;
import com.aiassistant.learning.vo.rag.RagEvalSampleVO;
import com.aiassistant.learning.vo.rag.RagGenerationEvalVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.util.StringUtils;

/**
 * RAG 评测 VO 转换、JSON 序列化与指纹协作者。
 */
final class RagEvalViewMapper {

    private final StudyMaterialService studyMaterialService;
    private final ObjectMapper objectMapper;

    RagEvalViewMapper(StudyMaterialService studyMaterialService, ObjectMapper objectMapper) {
        this.studyMaterialService = studyMaterialService;
        this.objectMapper = objectMapper;
    }

    Map<Long, String> buildMaterialTitleMap(List<RagEvalDataset> datasets) {
        if (datasets == null || datasets.isEmpty()) {
            return Map.of();
        }
        Set<Long> materialIds = new LinkedHashSet<>();
        for (RagEvalDataset dataset : datasets) {
            if (dataset.getMaterialId() != null) {
                materialIds.add(dataset.getMaterialId());
            }
        }
        if (materialIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> titleMap = new HashMap<>();
        studyMaterialService.listByIds(materialIds)
                .forEach(material -> titleMap.put(material.getId(), material.getTitle()));
        return titleMap;
    }

    RagEvalDatasetVO toDatasetVO(RagEvalDataset dataset, Map<Long, String> titleMap) {
        return RagEvalDatasetVO.builder()
                .id(dataset.getId())
                .materialId(dataset.getMaterialId())
                .materialTitle(titleMap.get(dataset.getMaterialId()))
                .name(dataset.getName())
                .description(dataset.getDescription())
                .status(dataset.getStatus())
                .sampleCount(dataset.getSampleCount())
                .lastRunId(dataset.getLastRunId())
                .lastRunAt(dataset.getLastRunAt())
                .createdAt(dataset.getCreatedAt())
                .build();
    }

    RagEvalSampleVO toSampleVO(RagEvalSample sample) {
        StudyMaterial material = studyMaterialService.getById(sample.getMaterialId());
        return RagEvalSampleVO.builder()
                .id(sample.getId())
                .datasetId(sample.getDatasetId())
                .materialId(sample.getMaterialId())
                .materialTitle(material == null ? null : material.getTitle())
                .queryText(sample.getQueryText())
                .expectedSegmentIds(parseLongList(sample.getExpectedSegmentIds()))
                .expectedPageNos(parseIntList(sample.getExpectedPageNos()))
                .expectedKeywords(sample.getExpectedKeywords())
                .tag(sample.getTag())
                .difficulty(sample.getDifficulty())
                .sourceType(sample.getSourceType())
                .note(sample.getNote())
                .answerable(!Boolean.FALSE.equals(sample.getAnswerable()))
                .createdAt(sample.getCreatedAt())
                .build();
    }

    RagEvalRunVO toRunVO(RagEvalRun run, List<RagEvalRunItem> items) {
        return RagEvalRunVO.builder()
                .id(run.getId())
                .datasetId(run.getDatasetId())
                .materialId(run.getMaterialId())
                .status(run.getStatus())
                .retrievalLimit(run.getRetrievalLimit())
                .name(run.getName())
                .strategy(run.getStrategy())
                .parameterSnapshot(parseObject(run.getParameterSnapshotJson()))
                .actualStrategies(parseStrings(run.getActualStrategiesJson()))
                .mockEmbedding(run.getMockEmbedding())
                .degradedSamples(run.getDegradedSamples())
                .totalSamples(run.getTotalSamples())
                .evaluatedSamples(run.getEvaluatedSamples())
                .failedSamples(run.getFailedSamples())
                .hitAt1(run.getHitAt1())
                .hitAt3(run.getHitAt3())
                .hitAt5(run.getHitAt5())
                .recallAt1(run.getRecallAt1())
                .recallAt3(run.getRecallAt3())
                .recallAt5(run.getRecallAt5())
                .mrr(run.getMrr())
                .avgLatencyMs(run.getAvgLatencyMs())
                .unanswerableSamples(run.getUnanswerableSamples())
                .insufficientEvidenceRate(run.getInsufficientEvidenceRate())
                .generationEval(parseGenerationEval(run.getGenerationEvalJson()))
                .errorMessage(run.getErrorMessage())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .items(items.stream().map(this::toRunItemVO).toList())
                .build();
    }

    RagEvalRunItemVO toRunItemVO(RagEvalRunItem item) {
        return RagEvalRunItemVO.builder()
                .id(item.getId())
                .sampleId(item.getSampleId())
                .materialId(item.getMaterialId())
                .queryText(item.getQueryText())
                .actualStrategy(item.getActualStrategy())
                .mockEmbedding(item.getMockEmbedding())
                .queryEmbeddingModel(item.getQueryEmbeddingModel())
                .degradeReason(item.getDegradeReason())
                .retrievedSnapshot(parseTree(item.getRetrievedSnapshotJson()))
                .expectedSegmentIds(parseLongList(item.getExpectedSegmentIds()))
                .expectedPageNos(parseIntList(item.getExpectedPageNos()))
                .retrievedSegmentIds(parseLongList(item.getRetrievedSegmentIds()))
                .retrievedPageNos(parseIntList(item.getRetrievedPageNos()))
                .hitRank(item.getHitRank())
                .reciprocalRank(item.getReciprocalRank())
                .recallAt1(item.getRecallAt1())
                .recallAt3(item.getRecallAt3())
                .recallAt5(item.getRecallAt5())
                .latencyMs(item.getLatencyMs())
                .errorMessage(item.getErrorMessage())
                .answerable(!Boolean.FALSE.equals(item.getAnswerable()))
                .sufficientEvidence(item.getSufficientEvidence())
                .topScore(item.getTopScore())
                .build();
    }

    RagGenerationEvalVO parseGenerationEval(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, RagGenerationEvalVO.class);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    Map<String, Object> parseObject(String json) {
        if (!StringUtils.hasText(json)) return null;
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    List<String> parseStrings(String json) {
        if (!StringUtils.hasText(json)) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() { });
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    JsonNode parseTree(String json) {
        if (!StringUtils.hasText(json)) return null;
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    String writeJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("JSON序列化失败");
        }
    }

    List<Long> parseLongList(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception exception) {
            return List.of();
        }
    }

    List<Integer> parseIntList(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception exception) {
            return List.of();
        }
    }

    String fingerprint(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                            .writeValueAsBytes(value)));
        } catch (NoSuchAlgorithmException | JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    static String normalizeSourceType(String sourceType) {
        return StringUtils.hasText(sourceType) ? sourceType.trim().toUpperCase() : "HUMAN";
    }

    static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
