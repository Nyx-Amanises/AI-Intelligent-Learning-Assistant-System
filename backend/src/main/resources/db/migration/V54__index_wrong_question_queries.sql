-- 按用户和已提交状态定位练习，支持进一步按资料筛选。
CREATE INDEX idx_practice_session_user_status_material
    ON practice_session (user_id, session_status, material_id);

-- 每次练习只读取仍在错题本中的答案，保留原有的会话与题目唯一约束。
CREATE INDEX idx_practice_answer_session_wrong
    ON practice_answer (session_id, marked_wrong);
