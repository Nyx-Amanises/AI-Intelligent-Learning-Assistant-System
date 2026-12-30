package com.aiassistant.learning.dto.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 保存时核对打开编辑器时的版本，防止覆盖另一端刚保存的修改。 */
public record SummaryUpdateRequest(
        @NotNull(message = "缺少原总结内容") String originalText,
        @NotBlank(message = "总结正文不能为空")
        @Size(max = 200000, message = "总结正文不能超过 20 万字") String summaryText
) {}
