package com.aiassistant.learning.dto.resource;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AdminResourceAutofillRequest {

    @Size(max = 260, message = "文件名长度不能超过260个字符")
    private String fileName;

    @Size(max = 20, message = "文件类型长度不能超过20个字符")
    private String fileType;

    @Min(value = 1, message = "页数至少为1")
    @Max(value = 20000, message = "页数超出允许范围")
    private Integer pageCount;

    @Size(max = 300, message = "文档标题元数据不能超过300个字符")
    private String pdfTitle;

    @Size(max = 200, message = "文档作者元数据不能超过200个字符")
    private String pdfAuthor;

    @Size(max = 300, message = "文档主题元数据不能超过300个字符")
    private String pdfSubject;

    @Size(max = 400, message = "文档关键词元数据不能超过400个字符")
    private String pdfKeywords;

    @Size(max = 20000, message = "样本正文不能超过20000个字符")
    private String sampleText;

    @Size(max = 200, message = "已有书名不能超过200个字符")
    private String existingTitle;
}
