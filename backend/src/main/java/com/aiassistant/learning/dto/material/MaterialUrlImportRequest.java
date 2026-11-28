package com.aiassistant.learning.dto.material;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 网页 URL 导入学习资料请求。
 */
@Data
public class MaterialUrlImportRequest {

    @NotBlank(message = "请输入要导入的网页链接")
    @Size(max = 1000, message = "网页链接长度不能超过 1000 个字符")
    private String url;

    @Size(max = 200, message = "资料标题不能超过 200 个字符")
    private String title;

    @Size(max = 255, message = "标签长度不能超过 255 个字符")
    private String tags;

    @Min(value = 1, message = "难度范围为 1-5")
    @Max(value = 5, message = "难度范围为 1-5")
    private Integer difficultyLevel = 3;

    @Size(max = 500, message = "说明长度不能超过 500 个字符")
    private String description;
}
