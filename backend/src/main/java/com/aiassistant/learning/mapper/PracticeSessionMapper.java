package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.PracticeSession;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 练习会话表数据库访问接口。
 */
public interface PracticeSessionMapper extends BaseMapper<PracticeSession> {

    @Select("SELECT COUNT(*) FROM practice_answer WHERE session_id = #{sessionId} AND review_mode = 'AI_PENDING'")
    long countPendingAnswers(@Param("sessionId") Long sessionId);

    record PendingReview(Long sessionId, long pendingCount, Long taskId, String taskStatus) {
        public boolean retryable() {
            return !"PENDING".equals(taskStatus) && !"RUNNING".equals(taskStatus);
        }
    }

    /** 按页统计待评答案。升级前未记录任务 ID 的练习优先查找仍在执行的任务。 */
    @Select("""
            <script>
            SELECT s.id AS session_id, COUNT(*) AS pending_count, t.id AS task_id, t.status AS task_status
            FROM practice_session s
            JOIN practice_answer a ON a.session_id = s.id AND a.review_mode = 'AI_PENDING'
            LEFT JOIN ai_task t ON t.id = COALESCE(s.review_task_id, (
                SELECT old_task.id FROM ai_task old_task
                WHERE old_task.user_id = s.user_id AND old_task.biz_type = 'PRACTICE_SESSION'
                  AND old_task.biz_id = s.id AND old_task.task_type = 'PRACTICE_REVIEW'
                ORDER BY CASE WHEN old_task.status IN ('PENDING', 'RUNNING') THEN 0 ELSE 1 END, old_task.id DESC
                LIMIT 1
            )) AND t.user_id = s.user_id AND t.biz_id = s.id
               AND t.biz_type = 'PRACTICE_SESSION' AND t.task_type = 'PRACTICE_REVIEW'
            WHERE s.user_id = #{userId} AND s.session_status = 'SUBMITTED' AND s.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY s.id, t.id, t.status
            </script>
            """)
    List<PendingReview> selectPendingReviews(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);

    /** 只批量读取含错题的练习，避免加载所有历史试卷。 */
    @Select("""
            <script>
            SELECT id, question_set_id, question_snapshot_json FROM practice_session
            WHERE user_id = #{userId} AND question_snapshot_json IS NOT NULL AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<PracticeSession> selectQuestionSnapshots(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);
}
