package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.AiTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.Set;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * AI 任务表数据库访问接口。
 */
public interface AiTaskMapper extends BaseMapper<AiTask> {
    /** 任务中的公共教材入口与资源详情页使用同一发布条件。 */
    @Select("""
            <script>
            SELECT id FROM study_resource WHERE status = 'PUBLISHED' AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    Set<Long> publishedResourceIds(@Param("ids") Set<Long> ids);

    /** 仅回收本次中断任务仍占用的分段，不覆盖已提交的结果或后续任务。 */
    @Update("""
            UPDATE material_segment SET embedding_status = 'FAILED', embedding_attempt_id = NULL
            WHERE embedding_task_id = #{taskId} AND embedding_status = 'QUEUED'
            """)
    int failInterruptedSegments(@Param("taskId") Long taskId);
}
