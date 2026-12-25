package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.StudyResourceQuestionTemplate;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 公共习题集共享缓存模板 Mapper。
 */
public interface StudyResourceQuestionTemplateMapper extends BaseMapper<StudyResourceQuestionTemplate> {

    @Select("""
            SELECT * FROM study_resource_question_template
            WHERE resource_id = #{resourceId} AND scope_key = #{scopeKey}
            LIMIT 1
            """)
    StudyResourceQuestionTemplate findByResourceAndScope(@Param("resourceId") Long resourceId, @Param("scopeKey") String scopeKey);

    @Select("""
            SELECT resource_id FROM study_resource_user
            WHERE user_id = #{userId} AND material_id = #{materialId}
            ORDER BY id ASC LIMIT 1
            """)
    Long findLinkedResourceId(@Param("userId") Long userId, @Param("materialId") Long materialId);

    @Select("""
            SELECT questions_json FROM study_resource_question_template
            WHERE questions_json LIKE '%/api/question-images/%'
            """)
    java.util.List<String> selectTemplateJsonsReferencingQuestionImages();

    @org.apache.ibatis.annotations.Delete("""
            DELETE FROM study_resource_question_template
            WHERE resource_id = #{resourceId}
            """)
    int deleteByResourceId(@Param("resourceId") Long resourceId);

    @Select("""
            SELECT COUNT(1) FROM study_resource_question_template
            WHERE resource_id = #{resourceId}
            """)
    long countByResourceId(@Param("resourceId") Long resourceId);
}
