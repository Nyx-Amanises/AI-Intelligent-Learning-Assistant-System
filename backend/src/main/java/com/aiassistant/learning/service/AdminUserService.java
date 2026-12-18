package com.aiassistant.learning.service;

import com.aiassistant.learning.dto.user.AdminUserStatusRequest;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.user.AdminUserStatsVO;
import com.aiassistant.learning.vo.user.AdminUserVO;

/**
 * 管理员用户治理服务接口。
 */
public interface AdminUserService {

    PageVO<AdminUserVO> pageUsers(long current, long size, String keyword, String roleCode, Integer status);

    AdminUserStatsVO getStats();

    AdminUserVO updateUserStatus(Long operatorId, Long targetUserId, AdminUserStatusRequest request);

    void forceLogout(Long operatorId, Long targetUserId);
}
