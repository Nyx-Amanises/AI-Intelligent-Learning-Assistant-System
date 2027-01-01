package com.aiassistant.learning.service.assistant;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 资料候选项。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssistantMaterialCandidate {

    /** 和资料卡片相同，读取候选时兼容 materialId，写回统一使用 id。 */
    @JsonAlias("materialId")
    private Long id;

    /** 资料标题。 */
    private String title;

    /** 资料封面地址（可能为公开资源封面或私有鉴权封面路径）。 */
    private String coverUrl;

    /** 资料说明。 */
    private String description;

    /** 资料类型。 */
    private String materialType;

    /** 解析状态。 */
    private String parseStatus;

    /** 难度等级。 */
    private Integer difficultyLevel;

    /** 文本总字符数。 */
    private Integer totalCharacters;

    /** 标签。 */
    private String tags;

    /** 与用户查询的匹配分数。 */
    private Integer matchScore;
}
