package com.aiassistant.learning.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 错题本的计数、分页和知识点统计使用同一组可见性与筛选条件。 */
public interface WrongQuestionMapper {
    record Filter(Long userId, Long materialId, String questionType, String keyword, List<String> rawPoints) {
        public Filter withRawPoints(List<String> points) {
            return new Filter(userId, materialId, questionType, keyword, points);
        }
    }

    record RawPoint(String rawPoint, long wrongCount) {}

    // 与 PracticeQuestions.forStats 一致。有快照但当时未标知识点的题，不能套用后来补上的标签。
    String POINT = "COALESCE(CASE WHEN a.score_snapshot IS NOT NULL THEN a.knowledge_point_snapshot "
            + "ELSE q.knowledge_point END, '')";
    String TYPE = "UPPER(TRIM(CASE WHEN a.score_snapshot IS NOT NULL THEN a.question_type_snapshot "
            + "ELSE q.question_type END))";

    // 只在有关键词时查历史题干，不能误匹配同一试卷中的其他题或答案解析。
    String SNAPSHOT_STEM_MATCH = """
            EXISTS (
                SELECT 1 FROM JSON_TABLE(s.question_snapshot_json, '$[*]' COLUMNS (
                    question_id BIGINT PATH '$.id',
                    stem_text LONGTEXT PATH '$.stemText'
                )) AS original
                WHERE original.question_id = a.question_id
                  AND LOCATE(#{filter.keyword}, LOWER(original.stem_text)) > 0
            )
            """;

    // 两个知识点字段均为 VARCHAR(200)，用 utf8mb4 的最大字节数做二进制比较，
    // 避免默认不区分大小写的排序规则将不同标签合并。
    String POINT_KEY = "CAST(" + POINT + " AS BINARY(800))";

    String SCOPE = """
            FROM practice_session s
            JOIN practice_answer a ON a.session_id = s.id AND a.marked_wrong = 1
            LEFT JOIN question_item q ON a.score_snapshot IS NULL AND q.id = a.question_id
            <if test="filter.keyword != null">
                LEFT JOIN question_set qs ON qs.id = s.question_set_id AND qs.user_id = s.user_id AND qs.deleted = 0
                LEFT JOIN study_material m ON m.id = s.material_id AND m.user_id = s.user_id AND m.deleted = 0
            </if>
            WHERE s.user_id = #{filter.userId} AND s.session_status = 'SUBMITTED'
              AND (a.score_snapshot IS NOT NULL OR q.id IS NOT NULL)
            <if test="filter.materialId != null">
                AND s.material_id = #{filter.materialId}
            </if>
            <if test="filter.questionType != null">
                AND
            """ + TYPE + """
                IN (#{filter.questionType}
                    <if test="filter.questionType == 'MULTIPLE'">, 'MULTI'</if>
                    <if test="filter.questionType == 'SHORT_ANSWER'">, 'SHORT'</if>
                )
            </if>
            <if test="filter.rawPoints != null">
                <choose>
                    <when test="filter.rawPoints.isEmpty()">AND 1 = 0</when>
                    <otherwise>
                        AND
            """ + POINT_KEY + """
                        IN
                        <foreach collection="filter.rawPoints" item="point" open="(" separator="," close=")">
                            CAST(#{point} AS BINARY(800))
                        </foreach>
                    </otherwise>
                </choose>
            </if>
            <if test="filter.keyword != null">
                AND (
                    LOCATE(#{filter.keyword}, LOWER(s.session_name)) > 0
                    OR LOCATE(#{filter.keyword}, LOWER(qs.title)) > 0
                    OR LOCATE(#{filter.keyword}, LOWER(m.title)) > 0
                    OR LOCATE(#{filter.keyword}, LOWER(
            """ + POINT + """
                    )) > 0
                    OR LOCATE(#{filter.keyword}, LOWER(q.stem_text)) > 0
                    OR (a.score_snapshot IS NOT NULL AND
            """ + SNAPSHOT_STEM_MATCH + """
                    )
                )
            </if>
            """;

    @Select("<script>SELECT COUNT(*) " + SCOPE + "</script>")
    long count(@Param("filter") Filter filter);

    @Select("<script>SELECT a.id " + SCOPE + """
            ORDER BY a.answer_time DESC, a.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Long> selectPageIds(@Param("filter") Filter filter, @Param("limit") long limit, @Param("offset") long offset);

    /** 同一原始串只回传一次，由业务层按通用标签拆分规则合并计数。 */
    @Select("<script>SELECT MIN(" + POINT + ") AS raw_point, COUNT(*) AS wrong_count "
            + SCOPE + " GROUP BY " + POINT_KEY + "</script>")
    List<RawPoint> countPoints(@Param("filter") Filter filter);
}
