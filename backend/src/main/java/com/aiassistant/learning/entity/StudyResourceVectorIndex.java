package com.aiassistant.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 公共学习资源共享向量索引元数据，对应表 {@code study_resource_vector_index}。
 *
 * <p>同一本公共教材被多个用户收藏或导入时，全站只在 Qdrant 公共命名空间
 * （{@code userId=0, materialId=resourceId}）保存一份向量，后续用户直接复用指针，
 * 避免重复调用 Embedding 模型和冗余存储。</p>
 */
@Data
@TableName("study_resource_vector_index")
public class StudyResourceVectorIndex implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.INPUT)
    private Long resourceId;

    private String contentHash;

    private String chunkStrategy;

    private Integer chunkSize;

    private Integer chunkOverlap;

    private Integer segmentCount;

    private String embeddingModel;

    private String embeddingMode;

    private String embeddingStatus;

    private LocalDateTime vectorUpdatedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
