-- 旧练习缺少当时的题目和检索证据，保持 NULL，不能用现在的题目伪造历史。
ALTER TABLE practice_session ADD COLUMN question_snapshot_json LONGTEXT NULL;
ALTER TABLE practice_session ADD COLUMN review_task_id BIGINT NULL;
ALTER TABLE practice_answer ADD COLUMN score_snapshot INT NULL;
ALTER TABLE practice_answer ADD COLUMN knowledge_point_snapshot VARCHAR(200) NULL;
ALTER TABLE practice_answer ADD COLUMN question_type_snapshot VARCHAR(20) NULL;
ALTER TABLE practice_answer ADD COLUMN source_segments_json MEDIUMTEXT NULL;
