package com.aiassistant.learning.vo.user;

import lombok.Builder;
import lombok.Data;

/**
 * 管理员用户统计概览。
 */
@Data
@Builder
public class AdminUserStatsVO {

    private long totalUsers;

    private long activeUsers;

    private long disabledUsers;

    private long adminUsers;
}
