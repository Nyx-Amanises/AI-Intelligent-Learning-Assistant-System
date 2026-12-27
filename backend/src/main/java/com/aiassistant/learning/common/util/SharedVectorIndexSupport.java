package com.aiassistant.learning.common.util;

import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyResourceVectorIndex;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import org.springframework.util.StringUtils;

/**
 * 公共学习资源共享向量索引约定工具。
 *
 * <p>公共资源在 Qdrant 中写入保留命名空间 {@code userId = 0L}，按资源及分页版本区分。
 * 点位 ID 采用由 {@code (vectorMaterialId, segmentNo)} 派生的确定性 UUID，既不会与任意私有用户分段的自增 ID 冲突，
 * 也能在单用户删除个人资料副本时保障其他用户的共享检索不受影响。</p>
 */
public final class SharedVectorIndexSupport {

    /** Qdrant 公共共享向量命名空间保留用户 ID（真实 sys_user.id 从 1 开始）。 */
    public static final long SHARED_NAMESPACE_USER_ID = 0L;

    public static final String STATUS_SUCCESS = "SUCCESS";

    private SharedVectorIndexSupport() {
    }

    /** 分页副本可能和旧纯文本副本并存。用负数区分分页版本，数据库关联仍使用真实资源 ID。 */
    public static Long vectorMaterialId(StudyMaterial material) {
        Long id = material.getSharedVectorResourceId();
        if (id == null || material.getTotalPages() == null || !StringUtils.hasText(material.getContentHash())) {
            return id;
        }
        String version = id + ":pdf:" + material.getContentHash();
        return UUID.nameUUIDFromBytes(version.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits() | Long.MIN_VALUE;
    }

    /**
     * 生成确定性 Qdrant UUID 点位 ID（与私有分段的数值 ID 空间彻底隔离）。
     */
    public static String sharedPointId(Long resourceId, Integer segmentNo) {
        String key = "shared-resource:" + resourceId + ":" + segmentNo;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    /**
     * 写入 {@code material_segment.vector_id} 的可读共享指针标识。
     */
    public static String sharedVectorIdLabel(Long resourceId, Integer segmentNo) {
        return "shared:" + resourceId + ":" + segmentNo;
    }

    /**
     * 校验已存在的共享向量索引是否与目标资料的原文指纹、分块参数、分段数量以及当前向量模型完全一致。
     */
    public static boolean matches(
            StudyResourceVectorIndex index,
            StudyMaterial material,
            int segmentCount,
            String embeddingModel,
            String embeddingMode
    ) {
        if (index == null || material == null || segmentCount <= 0) {
            return false;
        }
        if (!STATUS_SUCCESS.equalsIgnoreCase(index.getEmbeddingStatus())) {
            return false;
        }
        if (!StringUtils.hasText(material.getContentHash())
                || !StringUtils.hasText(embeddingModel)
                || !StringUtils.hasText(embeddingMode)) {
            return false;
        }
        return Objects.equals(index.getContentHash(), material.getContentHash())
                && Objects.equals(index.getChunkStrategy(), material.getChunkStrategy())
                && Objects.equals(index.getChunkSize(), material.getChunkSize())
                && Objects.equals(index.getChunkOverlap(), material.getChunkOverlap())
                && Objects.equals(index.getSegmentCount(), segmentCount)
                && Objects.equals(index.getEmbeddingModel(), embeddingModel)
                && Objects.equals(index.getEmbeddingMode(), embeddingMode);
    }
}
