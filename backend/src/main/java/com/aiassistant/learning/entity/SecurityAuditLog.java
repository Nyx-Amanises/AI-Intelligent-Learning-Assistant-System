package com.aiassistant.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 安全审计日志实体，对应表 {@code security_audit_log}。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("security_audit_log")
public class SecurityAuditLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private String eventType;

    private Long userId;

    private String username;

    private String clientIp;

    private String requestPath;

    private String result;

    private String detail;

    private LocalDateTime createdAt;
}
