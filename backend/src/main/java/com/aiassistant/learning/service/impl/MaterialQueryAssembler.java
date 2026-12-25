package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.MaterialCoverFiles;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.vo.material.MaterialPageVO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.util.StringUtils;

/**
 * 资料查询组装与助手检索打分协作者：负责批量向量进度聚合、公共资源来源元数据映射、VO 转换与关键词匹配排序。
 */
final class MaterialQueryAssembler {

    private final MaterialSegmentMapper materialSegmentMapper;

    MaterialQueryAssembler(MaterialSegmentMapper materialSegmentMapper) {
        this.materialSegmentMapper = materialSegmentMapper;
    }

    List<MaterialPageVO> buildMaterialPageRecords(StudyMaterialMapper materialMapper, List<StudyMaterial> materials) {
        if (materials == null || materials.isEmpty()) {
            return List.of();
        }
        List<Long> materialIds = materials.stream()
                .map(StudyMaterial::getId)
                .toList();
        Map<Long, EmbeddingStats> embeddingStatsMap = buildEmbeddingStatsMap(materialIds);
        Map<Long, SourceResourceMeta> sourceMetaMap = buildSourceResourceMetaMap(materialMapper, materialIds);
        return materials.stream()
                .map(item -> {
                    EmbeddingStats stats = embeddingStatsMap.getOrDefault(item.getId(), EmbeddingStats.empty());
                    SourceResourceMeta sourceMeta = sourceMetaMap.get(item.getId());
                    return MaterialPageVO.builder()
                            .id(item.getId())
                            .coverUrl(resolveEffectiveCoverUrl(item, sourceMeta == null ? null : sourceMeta.coverUrl()))
                            .title(item.getTitle())
                            .materialType(resolveEffectiveMaterialType(
                                    item.getMaterialType(),
                                    sourceMeta == null ? null : sourceMeta.documentUrl()))
                            .parseStatus(item.getParseStatus())
                            .parseErrorMessage(item.getParseErrorMessage())
                            .summaryStatus(item.getSummaryStatus())
                            .summaryGenerationMode(GenerationModes.normalize(item.getSummaryGenerationMode()))
                            .chunkStrategy(normalizeChunkStrategy(item.getChunkStrategy()))
                            .chunkSize(item.getChunkSize())
                            .chunkOverlap(item.getChunkOverlap())
                            .contentHash(item.getContentHash())
                            .difficultyLevel(item.getDifficultyLevel())
                            .tags(item.getTags())
                            .description(item.getDescription())
                            .totalCharacters(item.getTotalCharacters())
                            .embeddingStatus(resolveEmbeddingStatus(item.getParseStatus(), stats))
                            .embeddedSegmentCount(stats.embeddedSegments())
                            .totalSegmentCount(stats.totalSegments())
                            .lastStudyTime(item.getLastStudyTime())
                            .createdAt(item.getCreatedAt())
                            .build();
                })
                .toList();
    }

    Map<Long, SourceResourceMeta> buildSourceResourceMetaMap(StudyMaterialMapper materialMapper, List<Long> materialIds) {
        if (materialIds == null || materialIds.isEmpty() || materialMapper == null) {
            return Map.of();
        }
        List<Map<String, Object>> rows = materialMapper.findPublishedSourceResourcesByMaterialIds(materialIds);
        if (rows == null || rows.isEmpty()) {
            return Map.of();
        }
        Map<Long, SourceResourceMeta> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Long materialId = toLong(readIgnoreCase(row, "material_id"));
            if (materialId == null || map.containsKey(materialId)) {
                continue;
            }
            Object rawCover = readIgnoreCase(row, "cover_url");
            Object rawDoc = readIgnoreCase(row, "document_url");
            String coverUrl = rawCover == null ? null : trimToNull(String.valueOf(rawCover));
            String documentUrl = rawDoc == null ? null : trimToNull(String.valueOf(rawDoc));
            map.put(materialId, new SourceResourceMeta(coverUrl, documentUrl));
        }
        return map;
    }

    Map<Long, EmbeddingStats> buildEmbeddingStatsMap(List<Long> materialIds) {
        if (materialIds == null || materialIds.isEmpty()) {
            return Map.of();
        }
        List<Map<String, Object>> rows = materialSegmentMapper.selectMaps(new QueryWrapper<MaterialSegment>()
                .select(
                        "material_id AS material_id",
                        "COUNT(*) AS total_segments",
                        "SUM(CASE WHEN embedding_status = 'SUCCESS' AND vector_id IS NOT NULL AND vector_id <> '' THEN 1 ELSE 0 END) AS embedded_segments",
                        "SUM(CASE WHEN embedding_status = 'FAILED' THEN 1 ELSE 0 END) AS failed_segments",
                        "SUM(CASE WHEN embedding_status = 'QUEUED' THEN 1 ELSE 0 END) AS queued_segments"
                )
                .in("material_id", materialIds)
                .groupBy("material_id"));

        Map<Long, EmbeddingStats> statsMap = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Long materialId = toLong(readIgnoreCase(row, "material_id"));
            if (materialId == null) {
                continue;
            }
            statsMap.put(materialId, new EmbeddingStats(
                    toInt(readIgnoreCase(row, "total_segments")),
                    toInt(readIgnoreCase(row, "embedded_segments")),
                    toInt(readIgnoreCase(row, "failed_segments")),
                    toInt(readIgnoreCase(row, "queued_segments"))
            ));
        }
        return statsMap;
    }

    String resolveEffectiveCoverUrl(StudyMaterial material, String sourceCoverUrl) {
        String privateCover = MaterialCoverFiles.publicUrl(material.getId(), material.getCoverUrl());
        if (StringUtils.hasText(privateCover)) {
            return privateCover;
        }
        return StringUtils.hasText(sourceCoverUrl) ? sourceCoverUrl.trim() : MaterialCoverFiles.defaultPdfUrl(material);
    }

    String resolveEffectiveMaterialType(String storedType, String sourceDocumentUrl) {
        String normalized = storedType == null ? "" : storedType.trim().toUpperCase(Locale.ROOT);
        if ((normalized.isEmpty() || "TEXT".equals(normalized) || "TXT".equals(normalized))
                && StringUtils.hasText(sourceDocumentUrl)
                && sourceDocumentUrl.trim().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            return "PDF";
        }
        return storedType;
    }

    String resolveEmbeddingStatus(String parseStatus, EmbeddingStats stats) {
        String normalizedParseStatus = normalizeStatus(parseStatus);
        if (!"SUCCESS".equals(normalizedParseStatus)) {
            return switch (normalizedParseStatus) {
                case "PROCESSING" -> "PARSING";
                case "FAILED" -> "PARSE_FAILED";
                default -> "NOT_READY";
            };
        }
        if (stats.totalSegments() <= 0) {
            return "NOT_READY";
        }
        if (stats.queuedSegments() > 0) {
            return stats.embeddedSegments() > 0 ? "PARTIAL" : "RUNNING";
        }
        if (stats.failedSegments() > 0) {
            return stats.embeddedSegments() > 0 ? "PARTIAL_FAILED" : "FAILED";
        }
        if (stats.embeddedSegments() >= stats.totalSegments()) {
            return "SUCCESS";
        }
        if (stats.embeddedSegments() > 0) {
            return "PARTIAL";
        }
        return "PENDING";
    }

    String normalizeChunkStrategy(String strategy) {
        return StringUtils.hasText(strategy) ? strategy : "UNKNOWN";
    }

    boolean materialMatchesKeyword(StudyMaterial material, String keyword, String normalizedKeyword) {
        if (material == null || !StringUtils.hasText(keyword)) {
            return false;
        }
        String title = material.getTitle();
        String tags = material.getTags();
        String normalizedTitle = normalizeMaterialSearchText(title);
        String normalizedTags = normalizeMaterialSearchText(tags);
        String lowerKeyword = keyword.toLowerCase(Locale.ROOT);
        String lowerTitle = StringUtils.hasText(title) ? title.toLowerCase(Locale.ROOT) : "";
        String lowerTags = StringUtils.hasText(tags) ? tags.toLowerCase(Locale.ROOT) : "";
        return lowerTitle.contains(lowerKeyword)
                || lowerTags.contains(lowerKeyword)
                || (StringUtils.hasText(normalizedKeyword) && normalizedTitle.contains(normalizedKeyword))
                || (StringUtils.hasText(normalizedKeyword) && normalizedKeyword.contains(normalizedTitle))
                || (StringUtils.hasText(normalizedKeyword) && normalizedTags.contains(normalizedKeyword));
    }

    int computeMaterialSearchScore(StudyMaterial material, String keyword, String normalizedKeyword) {
        if (material == null || !StringUtils.hasText(keyword)) {
            return 0;
        }
        String title = material.getTitle();
        String tags = material.getTags();
        String lowerKeyword = keyword.toLowerCase(Locale.ROOT);
        String lowerTitle = StringUtils.hasText(title) ? title.toLowerCase(Locale.ROOT) : "";
        String lowerTags = StringUtils.hasText(tags) ? tags.toLowerCase(Locale.ROOT) : "";
        String normalizedTitle = normalizeMaterialSearchText(title);
        String normalizedTags = normalizeMaterialSearchText(tags);
        if (lowerTitle.equals(lowerKeyword)) return 100;
        if (StringUtils.hasText(normalizedKeyword) && normalizedTitle.equals(normalizedKeyword)) return 98;
        if (lowerTitle.contains(lowerKeyword)) return 92;
        if (StringUtils.hasText(normalizedKeyword) && normalizedTitle.contains(normalizedKeyword)) return 88;
        if (StringUtils.hasText(normalizedKeyword) && normalizedKeyword.contains(normalizedTitle)) return 84;
        if (lowerTags.contains(lowerKeyword)) return 76;
        if (StringUtils.hasText(normalizedKeyword) && normalizedTags.contains(normalizedKeyword)) return 72;
        return 50;
    }

    String normalizeMaterialSearchText(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        text.trim().toLowerCase(Locale.ROOT).codePoints()
                .filter(Character::isLetterOrDigit)
                .forEach(builder::appendCodePoint);
        return builder.toString();
    }

    private String normalizeStatus(String value) {
        return StringUtils.hasText(value) ? value.trim().toUpperCase(Locale.ROOT) : "";
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private Object readIgnoreCase(Map<String, Object> source, String key) {
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (key.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && StringUtils.hasText(text)) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Integer toInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && StringUtils.hasText(text)) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    record SourceResourceMeta(String coverUrl, String documentUrl) {
    }

    record EmbeddingStats(
            int totalSegments,
            int embeddedSegments,
            int failedSegments,
            int queuedSegments
    ) {
        static EmbeddingStats empty() {
            return new EmbeddingStats(0, 0, 0, 0);
        }
    }
}
