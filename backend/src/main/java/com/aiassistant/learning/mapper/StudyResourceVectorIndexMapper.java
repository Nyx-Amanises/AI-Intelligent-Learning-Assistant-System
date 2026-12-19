package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.StudyResourceVectorIndex;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 公共学习资源共享向量索引元数据 Mapper。
 */
public interface StudyResourceVectorIndexMapper extends BaseMapper<StudyResourceVectorIndex> {

    @Select("SELECT * FROM study_resource_vector_index WHERE resource_id = #{resourceId} FOR UPDATE")
    StudyResourceVectorIndex lockByResourceId(@Param("resourceId") Long resourceId);
}
