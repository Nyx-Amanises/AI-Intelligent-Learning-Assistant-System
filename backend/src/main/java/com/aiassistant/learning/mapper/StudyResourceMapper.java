package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.StudyResource;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface StudyResourceMapper {
    String COLUMNS = "SELECT r.id, r.title, r.summary, r.subject, r.knowledge_points, r.difficulty_level, "
            + "r.estimated_minutes, r.resource_type, r.source_name, r.source_url, r.author, "
            + "r.resource_kind, r.language_code, r.coverage_note, r.download_url, r.cover_url, "
            + "r.document_url, r.page_count, r.full_char_count, r.ocr_status, r.ocr_message, r.view_count, "
            + "COALESCE(r.full_char_count, CHAR_LENGTH(r.content_text)) AS content_length, "
            + "r.access_mode, r.isbn, r.publisher, r.education_level, r.publication_year, "
            + "r.license_code, r.license_url, r.license_note, r.status FROM study_resource r ";
    String FILTERS = """
            <where>
              <if test="status != null">AND r.status = #{status}</if>
              <if test="keyword != null">
                AND (INSTR(LOWER(r.title), LOWER(#{keyword})) &gt; 0
                  OR INSTR(LOWER(r.knowledge_points), LOWER(#{keyword})) &gt; 0
                  OR INSTR(LOWER(r.summary), LOWER(#{keyword})) &gt; 0
                  OR INSTR(LOWER(r.isbn), LOWER(#{keyword})) &gt; 0
                  OR INSTR(LOWER(r.author), LOWER(#{keyword})) &gt; 0
                  OR INSTR(LOWER(r.publisher), LOWER(#{keyword})) &gt; 0)
              </if>
              <if test="subject != null">AND r.subject = #{subject}</if>
              <if test="resourceKind != null">AND r.resource_kind = #{resourceKind}</if>
              <if test="accessMode != null">AND r.access_mode = #{accessMode}</if>
              <if test="bookmarkedOnly">
                AND EXISTS (SELECT 1 FROM study_resource_user u WHERE u.resource_id = r.id
                  AND u.user_id = #{userId} AND u.bookmarked = TRUE)
              </if>
            </where>
            """;

    @Select("<script>" + COLUMNS + FILTERS + """
             ORDER BY <choose><when test="admin">r.id DESC</when>
               <otherwise>CASE WHEN r.document_url LIKE '%/book.pdf' THEN 0
                 WHEN r.document_url LIKE '%/full.txt' THEN 1 ELSE 2 END ASC,
                 CASE WHEN r.resource_kind = 'KNOWLEDGE_CARD' THEN 1 ELSE 0 END ASC,
                 CASE WHEN LOWER(r.language_code) LIKE 'zh%' THEN 0 ELSE 1 END ASC, r.id ASC</otherwise></choose>
             LIMIT #{size} OFFSET #{offset}</script>
            """)
    List<StudyResource> findPage(@Param("userId") Long userId, @Param("status") String status,
            @Param("keyword") String keyword, @Param("subject") String subject,
            @Param("bookmarkedOnly") boolean bookmarkedOnly, @Param("offset") long offset,
            @Param("size") long size, @Param("admin") boolean admin, @Param("resourceKind") String resourceKind,
            @Param("accessMode") String accessMode);

    @Select("<script>" + COLUMNS + FILTERS + """
             ORDER BY <choose><when test="admin">r.id DESC</when>
               <when test="sortBy == 'VIEWS'">COALESCE(r.view_count, 0) DESC, r.id DESC</when>
               <when test="sortBy == 'BOOKMARKS'">
                 (SELECT COUNT(*) FROM study_resource_user u2 WHERE u2.resource_id = r.id AND u2.bookmarked = TRUE) DESC,
                 COALESCE(r.view_count, 0) DESC, r.id DESC
               </when>
               <when test="sortBy == 'LATEST'">r.id DESC</when>
               <otherwise>CASE WHEN r.document_url LIKE '%/book.pdf' THEN 0
                 WHEN r.document_url LIKE '%/full.txt' THEN 1 ELSE 2 END ASC,
                 CASE WHEN r.resource_kind = 'KNOWLEDGE_CARD' THEN 1 ELSE 0 END ASC,
                 CASE WHEN LOWER(r.language_code) LIKE 'zh%' THEN 0 ELSE 1 END ASC, r.id ASC</otherwise></choose>
             LIMIT #{size} OFFSET #{offset}</script>
            """)
    List<StudyResource> findPageSorted(@Param("userId") Long userId, @Param("status") String status,
            @Param("keyword") String keyword, @Param("subject") String subject,
            @Param("bookmarkedOnly") boolean bookmarkedOnly, @Param("offset") long offset,
            @Param("size") long size, @Param("admin") boolean admin, @Param("resourceKind") String resourceKind,
            @Param("accessMode") String accessMode, @Param("sortBy") String sortBy);

    @Select("<script>SELECT COUNT(*) FROM study_resource r " + FILTERS + "</script>")
    long countPage(@Param("userId") Long userId, @Param("status") String status,
            @Param("keyword") String keyword, @Param("subject") String subject,
            @Param("bookmarkedOnly") boolean bookmarkedOnly, @Param("resourceKind") String resourceKind,
            @Param("accessMode") String accessMode);

    @Select("SELECT * FROM study_resource WHERE id = #{id} AND status = 'PUBLISHED'")
    StudyResource findPublishedById(@Param("id") Long id);

    @Select(COLUMNS + "WHERE r.id = #{id} AND r.status = 'PUBLISHED'")
    StudyResource findPublishedMetadata(@Param("id") Long id);

    @Select("SELECT * FROM study_resource WHERE id = #{id}")
    StudyResource findById(@Param("id") Long id);

    @Select("""
            SELECT status FROM study_resource
            WHERE document_url LIKE CONCAT('/api/resources/files/', #{slug}, '/%')
               OR cover_url LIKE CONCAT('/api/resources/files/', #{slug}, '/%')
            ORDER BY CASE WHEN status = 'PUBLISHED' THEN 0 ELSE 1 END ASC, id DESC
            LIMIT 1
            """)
    String findStatusByHostedSlug(@Param("slug") String slug);

    @Select("SELECT * FROM study_resource WHERE id = #{id} FOR UPDATE")
    StudyResource lockById(@Param("id") Long id);

    @Select("<script>" + COLUMNS + """
            WHERE r.status = 'PUBLISHED'
              <if test="terms != null and !terms.isEmpty()">
                AND <foreach collection="terms" item="term" open="(" close=")" separator=" OR ">
                  (INSTR(LOWER(r.knowledge_points), LOWER(#{term})) &gt; 0
                    OR INSTR(LOWER(r.title), LOWER(#{term})) &gt; 0)
                </foreach>
              </if>
            ORDER BY
              CASE WHEN r.document_url IS NOT NULL AND r.document_url &lt;&gt; '' THEN 0 ELSE 1 END ASC,
              CASE WHEN r.resource_kind = 'KNOWLEDGE_CARD' THEN 1 ELSE 0 END ASC,
              CASE WHEN LOWER(r.language_code) LIKE 'zh%' THEN 0 ELSE 1 END ASC,
              <if test="terms != null and !terms.isEmpty()">
                (0 <foreach collection="terms" item="term">
                  + CASE WHEN LOCATE(CONCAT(',', LOWER(#{term}), ','),
                      CONCAT(',', LOWER(REPLACE(r.knowledge_points, ', ', ',')), ',')) &gt; 0
                      THEN 20 ELSE 0 END
                  + CASE WHEN INSTR(LOWER(r.knowledge_points), LOWER(#{term})) &gt; 0 THEN 10 ELSE 0 END
                  + CASE WHEN INSTR(LOWER(r.title), LOWER(#{term})) &gt; 0 THEN 5 ELSE 0 END
                </foreach>) DESC,
              </if>
              r.id ASC LIMIT #{limit}
            </script>
            """)
    List<StudyResource> findRecommendations(@Param("terms") List<String> terms, @Param("limit") int limit);

    @Update("""
            UPDATE study_resource SET status = #{status}, review_note = #{reviewNote},
              reviewed_by = #{reviewedBy}, reviewed_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateStatus(@Param("id") Long id, @Param("status") String status,
            @Param("reviewNote") String reviewNote, @Param("reviewedBy") Long reviewedBy);

    @Update("UPDATE study_resource SET view_count = view_count + 1 WHERE id = #{id}")
    int incrementViewCount(@Param("id") Long id);

    // 也用于上传事务提交后的队列拒绝回调，必须单独提交。
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Update("""
            UPDATE study_resource
            SET ocr_status = #{ocrStatus},
                ocr_message = #{ocrMessage},
                ocr_updated_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND ocr_status = #{expectedStatus}
            """)
    int updateOcrStatus(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
            @Param("ocrStatus") String ocrStatus,
            @Param("ocrMessage") String ocrMessage);

    @Update("""
            UPDATE study_resource
            SET content_text = #{contentText},
                full_char_count = #{fullCharCount},
                summary = COALESCE(#{summary}, summary),
                ocr_status = #{ocrStatus},
                ocr_message = #{ocrMessage},
                ocr_updated_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND ocr_status = 'PROCESSING'
            """)
    int applyOcrResult(@Param("id") Long id, @Param("contentText") String contentText,
            @Param("fullCharCount") Integer fullCharCount, @Param("summary") String summary,
            @Param("ocrStatus") String ocrStatus, @Param("ocrMessage") String ocrMessage);

    @Update("""
            UPDATE study_resource
            SET ocr_status = 'FAILED',
                ocr_message = #{message},
                ocr_updated_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE ocr_status IN ('PENDING', 'PROCESSING')
            """)
    int recoverInterruptedOcrTasks(@Param("message") String message);

    @Delete("DELETE FROM study_resource WHERE id = #{id}")
    int deleteById(@Param("id") Long id);

    @Update("""
            UPDATE study_resource
            SET title = #{title},
                summary = #{summary},
                subject = #{subject},
                knowledge_points = #{knowledgePoints},
                difficulty_level = #{difficultyLevel},
                estimated_minutes = #{estimatedMinutes},
                resource_kind = #{resourceKind},
                isbn = #{isbn},
                publisher = #{publisher},
                education_level = #{educationLevel},
                publication_year = #{publicationYear},
                language_code = #{languageCode},
                coverage_note = #{coverageNote},
                source_name = #{sourceName},
                author = #{author},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateMetadata(StudyResource resource);

    @Insert("""
            INSERT INTO study_resource (
              title, summary, subject, knowledge_points, difficulty_level, estimated_minutes,
              resource_type, resource_kind, access_mode, isbn, publisher, education_level,
              publication_year, language_code, coverage_note, download_url, cover_url,
              document_url, page_count, full_char_count, ocr_status, ocr_message, ocr_updated_at,
              view_count, source_name, source_url,
              author, license_code, license_url, license_note, content_text, status,
              review_note, reviewed_by, reviewed_at
            ) VALUES (
              #{title}, #{summary}, #{subject}, #{knowledgePoints}, #{difficultyLevel}, #{estimatedMinutes},
              #{resourceType}, #{resourceKind}, #{accessMode}, #{isbn}, #{publisher}, #{educationLevel},
              #{publicationYear}, #{languageCode}, #{coverageNote}, #{downloadUrl}, #{coverUrl},
              #{documentUrl}, #{pageCount}, #{fullCharCount}, #{ocrStatus}, #{ocrMessage}, #{ocrUpdatedAt},
              #{viewCount}, #{sourceName}, #{sourceUrl},
              #{author}, #{licenseCode}, #{licenseUrl}, #{licenseNote}, #{contentText}, #{status},
              #{reviewNote}, #{reviewedBy}, #{reviewedAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertResource(StudyResource resource);
}
