package com.aiassistant.learning.service;

import com.aiassistant.learning.common.exception.BusinessException;
import java.util.List;

/**
 * 向量存储服务接口。
 *
 * <p>当前实现通常会对接 Qdrant 之类的向量数据库。</p>
 */
public interface VectorStoreService {

    /**
     * 写入或更新学习资料切片向量。
     */
    void upsertMaterialSegments(List<MaterialSegmentVector> segmentVectors);

    /** 只读查询。未启用或尚未创建集合时返回 null，无法确认已有集合维度时抛出异常。 */
    Integer existingCollectionVectorSize();

    /** 仅允许初始化缺失的集合，已有集合的维度不匹配时必须拒绝写入。 */
    void ensureCollectionCompatible(int vectorSize);

    static void checkDimensions(int existingSize, int modelSize) {
        if (existingSize != modelSize) {
            throw new BusinessException(409, "向量维度不匹配，当前 Qdrant 集合为 " + existingSize
                    + " 维，模型返回 " + modelSize + " 维。请切回原模型，或请管理员为新模型配置独立集合并迁移索引。");
        }
    }

    /** 确定尚未发出点写入请求，失败补偿可保留本批原有索引。 */
    final class WriteRejectedException extends BusinessException {
        public WriteRejectedException(BusinessException cause) {
            super(cause.getCode(), cause.getMessage());
            initCause(cause);
        }
    }

    /**
     * 检查当前配置的向量集合是否已存在（供共享索引复用前做轻量健康校验）。
     */
    default boolean isCollectionPresent() {
        return true;
    }

    /**
     * 删除某份资料的所有切片向量。
     */
    void deleteMaterialSegments(Long userId, Long materialId);

    /** 只删除指定片段；attemptId 非空时还需匹配本次执行，不能清除后来重试写入的向量。 */
    void deleteSegmentVectors(Long userId, Long materialId, List<Long> segmentIds, String attemptId);

    /**
     * 根据查询向量召回相似资料切片。
     */
    List<RetrievedSegment> searchMaterialSegments(Long userId, Long materialId, List<Double> queryVector, int limit);

    /**
     * 跨多份资料联合召回相似资料切片（materialIds 为空时检索当前用户全库）。
     */
    default List<RetrievedSegment> searchAcrossMaterials(
            Long userId,
            List<Long> materialIds,
            List<Double> queryVector,
            int limit
    ) {
        if (materialIds != null && materialIds.size() == 1) {
            return searchMaterialSegments(userId, materialIds.get(0), queryVector, limit);
        }
        return List.of();
    }

    /**
     * 写入向量库时使用的资料切片向量。
     */
    record MaterialSegmentVector(
            /** 切片 ID。 */
            Long segmentId,
            /** 用户 ID，用于隔离不同用户的数据（公共共享向量命名空间使用 0L）。 */
            Long userId,
            /** 学习资料 ID（公共共享向量命名空间使用 study_resource.id）。 */
            Long materialId,
            /** 切片序号。 */
            Integer segmentNo,
            /** 页码，可能为空。 */
            Integer pageNo,
            /** 章节标题，帮助检索结果展示上下文。 */
            String sectionTitle,
            /** 切片正文。 */
            String contentText,
            /** 切片关键词。 */
            String keywords,
            /** 生成向量所用模型。 */
            String modelName,
            /** 本次写入的唯一执行标识，用于跨数据库失败补偿。 */
            String attemptId,
            /** 文本向量。 */
            List<Double> vector,
            /** 可选 Qdrant 点位 ID（共享公共向量使用确定性 UUID，私有分段为 null 时沿用 segmentId）。 */
            String pointId
    ) {
        /** 兼容历史 11 参构造。 */
        public MaterialSegmentVector(
                Long segmentId,
                Long userId,
                Long materialId,
                Integer segmentNo,
                Integer pageNo,
                String sectionTitle,
                String contentText,
                String keywords,
                String modelName,
                String attemptId,
                List<Double> vector
        ) {
            this(segmentId, userId, materialId, segmentNo, pageNo, sectionTitle, contentText, keywords,
                    modelName, attemptId, vector, null);
        }
    }

    /**
     * 从向量库召回的相似切片。
     */
    record RetrievedSegment(
            /** 切片 ID。 */
            Long segmentId,
            /** 所属资料 ID（单资料检索时可为空，跨资料检索时用于区分出处）。 */
            Long materialId,
            /** 切片序号。 */
            Integer segmentNo,
            /** 页码。 */
            Integer pageNo,
            /** 章节标题。 */
            String sectionTitle,
            /** 切片正文。 */
            String contentText,
            /** 关键词。 */
            String keywords,
            /** 相似度分数，越高通常表示越相关。 */
            Double score
    ) {
        /** 兼容历史 7 参构造。 */
        public RetrievedSegment(
                Long segmentId,
                Integer segmentNo,
                Integer pageNo,
                String sectionTitle,
                String contentText,
                String keywords,
                Double score
        ) {
            this(segmentId, null, segmentNo, pageNo, sectionTitle, contentText, keywords, score);
        }
    }
}
