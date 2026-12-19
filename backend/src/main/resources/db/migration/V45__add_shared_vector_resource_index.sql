ALTER TABLE study_material
    ADD COLUMN shared_vector_resource_id BIGINT NULL COMMENT '共享公共资源向量索引ID（指向 study_resource.id，Qdrant 以 userId=0, materialId=resourceId 存储共享向量；重新分块后置空退回私有索引）',
    ADD INDEX idx_study_material_shared_vector_resource_id (shared_vector_resource_id);

CREATE TABLE IF NOT EXISTS study_resource_vector_index (
    resource_id BIGINT NOT NULL PRIMARY KEY COMMENT '公共学习资源 ID（对应 study_resource.id）',
    content_hash VARCHAR(64) NOT NULL COMMENT '文本内容 SHA-256 指纹',
    chunk_strategy VARCHAR(40) NOT NULL COMMENT '分块策略',
    chunk_size INT NOT NULL COMMENT '分块字符大小',
    chunk_overlap INT NOT NULL COMMENT '分块重叠字符数',
    segment_count INT NOT NULL DEFAULT 0 COMMENT '共享向量分段总数',
    embedding_model VARCHAR(120) NOT NULL COMMENT '生成共享向量的模型名',
    embedding_mode VARCHAR(20) NOT NULL COMMENT '生成来源：LIVE / MOCK',
    embedding_status VARCHAR(20) NOT NULL DEFAULT 'SUCCESS' COMMENT '索引状态：SUCCESS / FAILED',
    vector_updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '共享向量更新时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公共学习资源共享向量索引元数据';
