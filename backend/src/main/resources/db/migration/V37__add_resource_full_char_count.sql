-- Record exact full character count for hosted full-text books (e.g. /open-books/<slug>/full.txt)
-- so list cards display accurate volume without transferring full book bodies over SQL.
ALTER TABLE study_resource
    ADD COLUMN full_char_count INT NULL AFTER page_count;
