package com.aiassistant.learning.dto.resource;

import lombok.Data;

@Data
public class AdminResourceUploadRequest {
    private String title;
    private String author;
    private String subject;
    private String resourceKind;
    private String summary;
    private String knowledgePoints;
    private String publisher;
    private Integer publicationYear;
    private String isbn;
    private String educationLevel;
    private String languageCode;
    private String coverageNote;
    private String sourceName;
    private Integer difficultyLevel;
    private Integer estimatedMinutes;
    private Boolean publishNow;
}
