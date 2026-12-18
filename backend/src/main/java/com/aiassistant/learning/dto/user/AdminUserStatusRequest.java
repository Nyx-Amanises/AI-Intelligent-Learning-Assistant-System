package com.aiassistant.learning.dto.user;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理员修改用户启停状态请求体。
 */
@Data
public class AdminUserStatusRequest {

    @NotNull(message = "请选择账号状态")
    @Min(value = 0, message = "状态值只能为 0（禁用）或 1（启用）")
    @Max(value = 1, message = "状态值只能为 0（禁用）或 1（启用）")
    private Integer status;

    @Size(max = 200, message = "操作备注最多 200 个字符")
    private String reason;
}
