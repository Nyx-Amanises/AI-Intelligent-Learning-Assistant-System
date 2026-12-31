package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.AiGenerationRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * AI 生成记录表数据库访问接口。
 */
public interface AiGenerationRecordMapper extends BaseMapper<AiGenerationRecord> {
    /** 旧任务的题集可能已删除。按生成记录保存的精确产物标识查询，避免按时间或资料猜测。 */
    @Select("""
            <script>
            SELECT material_id, output_text, model_name,
                   CASE WHEN LOCATE('[SHARED_TEMPLATE_CACHE]', input_text) = 1 THEN 1 ELSE 0 END AS reused_template
            FROM ai_generation_record
            WHERE user_id = #{userId} AND task_type = 'QUESTION_GENERATE'
              AND status = 'SUCCESS' AND generation_mode = 'LIVE' AND material_id IN
              <foreach collection="materials" item="id" open="(" separator="," close=")">#{id}</foreach>
              AND output_text IN
              <foreach collection="outputs" item="output" open="(" separator="," close=")">#{output}</foreach>
            </script>
            """)
    List<QuestionGeneration> findQuestionGenerations(@Param("userId") Long userId,
            @Param("materials") Set<Long> materialIds, @Param("outputs") Set<String> outputs);

    record QuestionGeneration(Long materialId, String outputText, String modelName, boolean reusedTemplate) {}
}
