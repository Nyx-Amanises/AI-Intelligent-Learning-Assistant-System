package com.aiassistant.learning.mapper;

import com.aiassistant.learning.entity.SecurityAuditLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 安全审计日志 Mapper。
 */
@Mapper
public interface SecurityAuditLogMapper extends BaseMapper<SecurityAuditLog> {
}
