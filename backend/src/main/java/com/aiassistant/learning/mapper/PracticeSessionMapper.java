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
