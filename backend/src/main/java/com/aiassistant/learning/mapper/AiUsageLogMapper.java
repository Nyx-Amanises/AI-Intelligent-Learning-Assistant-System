package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.AiUsageLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiUsageLogMapper extends BaseMapper<AiUsageLog> {

    String BASE_WHERE = """
            WHERE created_at &gt;= #{start} AND created_at &lt;= #{end}
            <if test="modelName != null and modelName != ''"> AND model_name = #{modelName}</if>
            <if test="bizScene != null and bizScene != ''"> AND biz_scene = #{bizScene}</if>
            <if test="callType != null and callType != ''"> AND call_type = #{callType}</if>
            <if test="status != null and status != ''"> AND status = #{status}</if>
            """;

    String AGG_COLUMNS = """
            COUNT(1) AS calls,
            SUM(CASE WHEN UPPER(status) = 'SUCCESS' THEN 1 ELSE 0 END) AS successCalls,
            SUM(CASE WHEN input_tokens &gt; 0 THEN input_tokens ELSE 0 END) AS inputTokens,
            SUM(CASE WHEN output_tokens &gt; 0 THEN output_tokens ELSE 0 END) AS outputTokens,
            SUM(CASE WHEN cached_tokens &gt; 0 THEN cached_tokens ELSE 0 END) AS cachedTokens,
            SUM(CASE WHEN total_tokens &gt; 0 THEN total_tokens
                     ELSE (CASE WHEN input_tokens &gt; 0 THEN input_tokens ELSE 0 END)
                        + (CASE WHEN output_tokens &gt; 0 THEN output_tokens ELSE 0 END) END) AS totalTokens,
            SUM(CASE WHEN latency_ms &gt; 0 THEN latency_ms ELSE 0 END) AS latencySum,
            COALESCE(SUM(estimated_cost), 0) AS estimatedCost
            """;

    @Select("""
            SELECT DISTINCT model_name
            FROM ai_usage_log
            WHERE created_at >= #{start} AND created_at <= #{end}
              AND model_name IS NOT NULL AND model_name <> ''
            ORDER BY model_name ASC
            """)
    List<String> selectDistinctModelsInWindow(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end
    );

    @Select("<script>SELECT " + AGG_COLUMNS + " FROM ai_usage_log " + BASE_WHERE + "</script>")
    UsageAggregateRow aggregateSummary(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("modelName") String modelName,
            @Param("bizScene") String bizScene,
            @Param("callType") String callType,
            @Param("status") String status
    );

    @Select("<script>SELECT DATE_FORMAT(created_at, #{dateFormat}) AS groupKey, " + AGG_COLUMNS
            + " FROM ai_usage_log " + BASE_WHERE
            + " GROUP BY DATE_FORMAT(created_at, #{dateFormat})</script>")
    List<UsageAggregateRow> aggregateByTimeBucket(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("modelName") String modelName,
            @Param("bizScene") String bizScene,
            @Param("callType") String callType,
            @Param("status") String status,
            @Param("dateFormat") String dateFormat
    );

    @Select("<script>SELECT COALESCE(NULLIF(model_name, ''), 'unknown') AS groupKey, "
            + "MAX(call_type) AS extraKey, " + AGG_COLUMNS
            + " FROM ai_usage_log " + BASE_WHERE
            + " GROUP BY COALESCE(NULLIF(model_name, ''), 'unknown')</script>")
    List<UsageAggregateRow> aggregateByModel(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("modelName") String modelName,
            @Param("bizScene") String bizScene,
            @Param("callType") String callType,
            @Param("status") String status
    );

    @Select("<script>SELECT COALESCE(NULLIF(biz_scene, ''), 'OTHER') AS groupKey, " + AGG_COLUMNS
            + " FROM ai_usage_log " + BASE_WHERE
            + " GROUP BY COALESCE(NULLIF(biz_scene, ''), 'OTHER')</script>")
    List<UsageAggregateRow> aggregateByScene(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("modelName") String modelName,
            @Param("bizScene") String bizScene,
            @Param("callType") String callType,
            @Param("status") String status
    );

    @Select("<script>SELECT user_id AS userId, MAX(created_at) AS lastCallAt, " + AGG_COLUMNS
            + " FROM ai_usage_log " + BASE_WHERE
            + " GROUP BY user_id</script>")
    List<UserUsageAggregateRow> aggregateByUser(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("modelName") String modelName,
            @Param("bizScene") String bizScene,
            @Param("callType") String callType,
            @Param("status") String status
    );

    @Select("<script>SELECT user_id AS userId, model_name AS groupKey, "
            + "SUM(CASE WHEN total_tokens &gt; 0 THEN total_tokens "
            + "         WHEN input_tokens + output_tokens &gt; 0 THEN input_tokens + output_tokens "
            + "         ELSE 1 END) AS weight "
            + "FROM ai_usage_log " + BASE_WHERE
            + " AND model_name IS NOT NULL AND model_name &lt;&gt; '' "
            + "GROUP BY user_id, model_name</script>")
    List<UserDimensionWeightRow> aggregateUserModelWeights(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("modelName") String modelName,
            @Param("bizScene") String bizScene,
            @Param("callType") String callType,
            @Param("status") String status
    );

    @Select("<script>SELECT user_id AS userId, COALESCE(NULLIF(biz_scene, ''), 'OTHER') AS groupKey, "
            + "COUNT(1) AS weight "
            + "FROM ai_usage_log " + BASE_WHERE
            + " GROUP BY user_id, COALESCE(NULLIF(biz_scene, ''), 'OTHER')</script>")
    List<UserDimensionWeightRow> aggregateUserSceneWeights(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("modelName") String modelName,
            @Param("bizScene") String bizScene,
            @Param("callType") String callType,
            @Param("status") String status
    );

    @Select("""
            <script>
            SELECT user_id AS userId,
                   COUNT(1) AS calls,
                   SUM(CASE WHEN total_tokens &gt; 0 THEN total_tokens
                            ELSE (CASE WHEN input_tokens &gt; 0 THEN input_tokens ELSE 0 END)
                               + (CASE WHEN output_tokens &gt; 0 THEN output_tokens ELSE 0 END) END) AS totalTokens,
                   COALESCE(SUM(estimated_cost), 0) AS estimatedCost
            FROM ai_usage_log
            WHERE user_id IN
            <foreach collection="userIds" item="uid" open="(" separator="," close=")">
                #{uid}
            </foreach>
            GROUP BY user_id
            </script>
            """)
    List<UserTotalUsageRow> aggregateTotalsByUserIds(@Param("userIds") List<Long> userIds);

    @Data
    class UsageAggregateRow {
        private String groupKey;
        private String extraKey;
        private Long calls;
        private Long successCalls;
        private Long inputTokens;
        private Long outputTokens;
        private Long cachedTokens;
        private Long totalTokens;
        private Long latencySum;
        private BigDecimal estimatedCost;
    }

    @Data
    class UserUsageAggregateRow {
        private Long userId;
        private LocalDateTime lastCallAt;
        private Long calls;
        private Long successCalls;
        private Long inputTokens;
        private Long outputTokens;
        private Long cachedTokens;
        private Long totalTokens;
        private Long latencySum;
        private BigDecimal estimatedCost;
    }

    @Data
    class UserDimensionWeightRow {
        private Long userId;
        private String groupKey;
        private Long weight;
    }

    @Data
    class UserTotalUsageRow {
        private Long userId;
        private Long calls;
        private Long totalTokens;
        private BigDecimal estimatedCost;
    }
}
