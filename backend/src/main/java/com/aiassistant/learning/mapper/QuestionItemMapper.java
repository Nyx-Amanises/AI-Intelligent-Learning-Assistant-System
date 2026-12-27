package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.QuestionItem;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Select;

/**
 * 题目表数据库访问接口。
 */
public interface QuestionItemMapper extends BaseMapper<QuestionItem> {

    /**
     * 查询所有引用了题目配图（/api/question-images/）的题干与解析文本，供孤儿配图清理任务比对引用。
     */
    @Select("""
            SELECT stem_text, answer_analysis FROM question_item
            WHERE stem_text LIKE '%/api/question-images/%'
               OR answer_analysis LIKE '%/api/question-images/%'
            UNION ALL
            SELECT question_snapshot_json AS stem_text, NULL AS answer_analysis FROM practice_session
            WHERE question_snapshot_json LIKE '%/api/question-images/%'
            """)
    List<QuestionItem> selectTextsReferencingQuestionImages();
}
