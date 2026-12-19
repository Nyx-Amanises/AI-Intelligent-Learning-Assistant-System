package com.aiassistant.learning.dto.resource;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AdminResourceUpdateRequest {

    @NotBlank(message = "请填写书名")
    @Size(max = 200, message = "书名长度不能超过200个字符")
    private String title;

    @NotBlank(message = "请选择或填写所属学科")
    @Size(max = 100, message = "学科长度不能超过100个字符")
    private String subject;

    @Size(max = 32, message = "资源类别长度不能超过32个字符")
    private String resourceKind;

    @Size(max = 200, message = "作者长度不能超过200个字符")
    private String author;

    @Size(max = 200, message = "出版社长度不能超过200个字符")
    private String publisher;

    @Min(value = 1900, message = "出版年份不正确")
    @Max(value = 2100, message = "出版年份不正确")
    private Integer publicationYear;

    @Size(max = 30, message = "ISBN长度不能超过30个字符")
    private String isbn;

    @Size(max = 500, message = "知识点长度不能超过500个字符")
    private String knowledgePoints;

    @Size(max = 500, message = "简介长度不能超过500个字符")
    private String summary;

    @Min(value = 1, message = "难度等级应为 1 至 5")
    @Max(value = 5, message = "难度等级应为 1 至 5")
    private Integer difficultyLevel;

    @Size(max = 40, message = "教育层次长度不能超过40个字符")
    private String educationLevel;

    @Size(max = 35, message = "资料语言长度不能超过35个字符")
    private String languageCode;

    @Size(max = 1000, message = "课程覆盖范围长度不能超过1000个字符")
    private String coverageNote;

    @Size(max = 200, message = "来源长度不能超过200个字符")
    private String sourceName;

    @Min(value = 1, message = "预计学习时长应为 1 至 10080 分钟")
    @Max(value = 10080, message = "预计学习时长应为 1 至 10080 分钟")
    private Integer estimatedMinutes;
}
