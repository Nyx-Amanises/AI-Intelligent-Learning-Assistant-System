ALTER TABLE study_resource
    ADD COLUMN ocr_status VARCHAR(24) NOT NULL DEFAULT 'NOT_NEEDED' COMMENT 'OCR状态: NOT_NEEDED / PENDING / PROCESSING / COMPLETED / FAILED';

ALTER TABLE study_resource
    ADD COLUMN ocr_message VARCHAR(500) NULL COMMENT 'OCR状态说明或失败原因';

ALTER TABLE study_resource
    ADD COLUMN ocr_updated_at DATETIME NULL COMMENT 'OCR最近更新时间';

CREATE INDEX idx_study_resource_ocr_status ON study_resource (ocr_status);
