package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.AssistantSession;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 助手会话 Mapper。
 */
public interface AssistantSessionMapper extends BaseMapper<AssistantSession> {
    /** 只读查找当前账号的单书对话。公共教材使用已有的个人副本关联，不在打开面板时触发导入。 */
    @Select("""
            <script>
            SELECT s.*
            FROM assistant_session s
            JOIN study_material m ON m.id = s.current_material_id AND m.user_id = s.user_id AND m.deleted = 0
            <if test="resourceId != null">
                JOIN study_resource_user r ON r.user_id = s.user_id AND r.material_id = m.id AND r.resource_id = #{resourceId}
            </if>
            WHERE s.user_id = #{userId} AND s.status = 'ACTIVE' AND s.current_context_type = 'MATERIAL'
              AND s.last_message_at IS NOT NULL
            <if test="materialId != null">
              AND s.current_material_id = #{materialId}
            </if>
            ORDER BY s.last_message_at DESC, s.id DESC LIMIT 1
            </script>
            """)
    AssistantSession selectLatestReaderSession(@Param("userId") Long userId, @Param("materialId") Long materialId,
                                                @Param("resourceId") Long resourceId);
}
