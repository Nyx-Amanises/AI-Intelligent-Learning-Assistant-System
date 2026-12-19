package com.aiassistant.learning.vo.resource;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminResourceAutofillVO {
    private String title;
    private String subject;
    private String resourceKind;
    private String author;
    private String publisher;
    private Integer publicationYear;
    private String isbn;
    private String knowledgePoints;
    private String summary;
    private Integer difficultyLevel;
    private String modelName;
    private Boolean mockFallback;
    private String note;
}
