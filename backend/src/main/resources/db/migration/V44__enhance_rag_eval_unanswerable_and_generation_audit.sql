ALTER TABLE rag_eval_sample
    ADD COLUMN answerable TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否为有答案样本（0 表示无答案负样本，用于依据不足拒答测试）';

ALTER TABLE rag_eval_run
    ADD COLUMN unanswerable_samples INT NOT NULL DEFAULT 0 COMMENT '无答案样本数',
    ADD COLUMN insufficient_evidence_rate DOUBLE NULL COMMENT '无答案样本的依据不足提示触发率',
    ADD COLUMN generation_eval_json LONGTEXT NULL COMMENT '生成端质量抽检结果快照（忠实度/相关性/引用支持/拒答率）';

ALTER TABLE rag_eval_run_item
    ADD COLUMN answerable TINYINT(1) NOT NULL DEFAULT 1 COMMENT '本条样本评测时是否为有答案样本',
    ADD COLUMN sufficient_evidence TINYINT(1) NULL COMMENT '检索依据是否充分（用于核对无答案样本拒答率）',
    ADD COLUMN top_score DOUBLE NULL COMMENT 'Top-1 最高综合相关性分数';
