package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.AssistantMessage;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 助手消息 Mapper。
 */
public interface AssistantMessageMapper extends BaseMapper<AssistantMessage> {
    /** 复用 (user_id, session_id, id) 索引，每个会话只读取最新消息的摘要。 */
    @Select("""
            <script>
            SELECT s.id AS session_id,
                   (SELECT SUBSTRING(m.content_text, 1, 320) FROM assistant_message m
                    WHERE m.user_id = s.user_id AND m.session_id = s.id
                    ORDER BY m.id DESC LIMIT 1) AS content_text
            FROM assistant_session s
            WHERE s.user_id = #{userId} AND s.id IN
              <foreach collection="ids" item="id" open="(" close=")" separator=",">#{id}</foreach>
            </script>
            """)
    List<AssistantMessage> selectLatestPreviews(@Param("userId") Long userId, @Param("ids") List<Long> ids);
}
