ALTER TABLE study_resource
    ADD COLUMN view_count BIGINT NOT NULL DEFAULT 0 COMMENT '资料浏览量';

CREATE INDEX idx_study_resource_user_res_bm ON study_resource_user (resource_id, bookmarked);
