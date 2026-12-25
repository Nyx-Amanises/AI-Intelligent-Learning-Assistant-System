package com.aiassistant.learning.vo.question;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 资料出题范围元数据（总页数、页码区间与章节目录）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuestionScopeMetadataVO {

    private Long materialId;
    private Integer totalPages;
    private Integer minPageNo;
    private Integer maxPageNo;
    private Integer totalSegments;
    private List<ChapterScopeVO> chapters;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChapterScopeVO {
        private String title;
        private Integer startPage;
        private Integer endPage;
        private Integer segmentCount;
    }
}
