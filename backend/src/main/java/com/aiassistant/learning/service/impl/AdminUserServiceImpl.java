package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.UserRoles;
import com.aiassistant.learning.dto.user.AdminUserStatusRequest;
import com.aiassistant.learning.entity.AiUsageLog;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.AiUsageLogMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.AdminUserService;
import com.aiassistant.learning.service.security.SecurityAuditService;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.user.AdminUserStatsVO;
import com.aiassistant.learning.vo.user.AdminUserVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 管理员用户治理服务实现：提供用户分页检索、统计概览、账号启停与强制下线能力，并全量写入安全审计日志。
 */
@Service
public class AdminUserServiceImpl implements AdminUserService {

    private static final int STATUS_ACTIVE = 1;
    private static final int STATUS_DISABLED = 0;
    private static final Set<String> VALID_ROLES = Set.of("USER", "ADMIN");

    private final SysUserMapper sysUserMapper;
    private final SecurityAuditService securityAuditService;
    private final AiUsageLogMapper aiUsageLogMapper;

    public AdminUserServiceImpl(
            SysUserMapper sysUserMapper,
            SecurityAuditService securityAuditService
    ) {
        this(sysUserMapper, securityAuditService, null);
    }

    @Autowired
    public AdminUserServiceImpl(
            SysUserMapper sysUserMapper,
            @Autowired(required = false) SecurityAuditService securityAuditService,
            @Autowired(required = false) AiUsageLogMapper aiUsageLogMapper
    ) {
        this.sysUserMapper = sysUserMapper;
        this.securityAuditService = securityAuditService;
        this.aiUsageLogMapper = aiUsageLogMapper;
    }

    @Override
    public PageVO<AdminUserVO> pageUsers(long current, long size, String keyword, String roleCode, Integer status) {
        String normalizedRole = normalizeRole(roleCode);
        if (status != null && status != STATUS_DISABLED && status != STATUS_ACTIVE) {
            throw new BusinessException(400, "账号状态筛选值无效");
        }
        String trimmedKeyword = StringUtils.hasText(keyword) ? keyword.trim() : null;

        Page<SysUser> page = new Page<>(Math.max(1L, current), Math.min(100L, Math.max(1L, size)));
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .eq(normalizedRole != null, SysUser::getRoleCode, normalizedRole)
                .eq(status != null, SysUser::getStatus, status)
                .and(trimmedKeyword != null, q -> q
                        .like(SysUser::getUsername, trimmedKeyword)
                        .or()
                        .like(SysUser::getNickname, trimmedKeyword)
                        .or()
                        .like(SysUser::getEmail, trimmedKeyword))
                .orderByDesc(SysUser::getId);

        Page<SysUser> result = sysUserMapper.selectPage(page, wrapper);
        List<Long> pageUserIds = result.getRecords().stream()
                .map(SysUser::getId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, UserAiTotals> usageTotalsMap = loadUserAiTotals(pageUserIds);
        return PageVO.<AdminUserVO>builder()
                .current(result.getCurrent())
                .size(result.getSize())
                .total(result.getTotal())
                .pages(result.getPages())
                .records(result.getRecords().stream()
                        .map(user -> toVO(user, usageTotalsMap.get(user.getId())))
                        .toList())
                .build();
    }

    @Override
    public AdminUserStatsVO getStats() {
        long total = sysUserMapper.selectCount(new LambdaQueryWrapper<>());
        long active = sysUserMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getStatus, STATUS_ACTIVE));
        long disabled = sysUserMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getStatus, STATUS_DISABLED));
        long admins = sysUserMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRoleCode, UserRoles.ADMIN));
        return AdminUserStatsVO.builder()
                .totalUsers(total)
                .activeUsers(active)
                .disabledUsers(disabled)
                .adminUsers(admins)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AdminUserVO updateUserStatus(Long operatorId, Long targetUserId, AdminUserStatusRequest request) {
        if (targetUserId == null || targetUserId <= 0) {
            throw new BusinessException(400, "无效的用户 ID");
        }
        if (request == null || request.getStatus() == null
                || (request.getStatus() != STATUS_DISABLED && request.getStatus() != STATUS_ACTIVE)) {
            throw new BusinessException(400, "账号状态只能为启用(1)或禁用(0)");
        }
        int targetStatus = request.getStatus();
        if (operatorId != null && operatorId.equals(targetUserId) && targetStatus == STATUS_DISABLED) {
            throw new BusinessException(400, "不能禁用当前登录的管理员账号");
        }

        SysUser target = sysUserMapper.selectById(targetUserId);
        if (target == null) {
            throw new BusinessException(404, "目标用户不存在");
        }

        if (targetStatus == STATUS_DISABLED && UserRoles.isAdmin(target)
                && Integer.valueOf(STATUS_ACTIVE).equals(target.getStatus())) {
            long activeAdmins = sysUserMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getRoleCode, UserRoles.ADMIN)
                    .eq(SysUser::getStatus, STATUS_ACTIVE));
            if (activeAdmins <= 1) {
                throw new BusinessException(400, "系统至少需要保留一个启用状态的管理员账号");
            }
        }

        int currentTokenVersion = target.getTokenVersion() == null ? 0 : target.getTokenVersion();
        int nextTokenVersion = targetStatus == STATUS_DISABLED ? currentTokenVersion + 1 : currentTokenVersion;

        LambdaUpdateWrapper<SysUser> updateWrapper = new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, targetUserId)
                .set(SysUser::getStatus, targetStatus)
                .set(targetStatus == STATUS_DISABLED, SysUser::getTokenVersion, nextTokenVersion);
        sysUserMapper.update(null, updateWrapper);

        target.setStatus(targetStatus);
        target.setTokenVersion(nextTokenVersion);

        if (securityAuditService != null) {
            String actionLabel = targetStatus == STATUS_DISABLED ? "禁用账号并吊销令牌" : "启用账号";
            String reason = StringUtils.hasText(request.getReason()) ? " 原因=" + request.getReason().trim() : "";
            securityAuditService.record(
                    SecurityAuditService.EVENT_ADMIN_USER_STATUS_UPDATED,
                    operatorId,
                    resolveOperatorLabel(operatorId),
                    SecurityAuditService.RESULT_SUCCESS,
                    actionLabel + " targetUserId=" + target.getId()
                            + " targetUsername=" + target.getUsername() + reason
            );
        }

        return toVO(target);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void forceLogout(Long operatorId, Long targetUserId) {
        if (targetUserId == null || targetUserId <= 0) {
            throw new BusinessException(400, "无效的用户 ID");
        }
        if (operatorId != null && operatorId.equals(targetUserId)) {
            throw new BusinessException(400, "请使用右上角菜单退出当前登录账号");
        }

        SysUser target = sysUserMapper.selectById(targetUserId);
        if (target == null) {
            throw new BusinessException(404, "目标用户不存在");
        }

        int nextTokenVersion = (target.getTokenVersion() == null ? 0 : target.getTokenVersion()) + 1;
        sysUserMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, targetUserId)
                .set(SysUser::getTokenVersion, nextTokenVersion));

        if (securityAuditService != null) {
            securityAuditService.record(
                    SecurityAuditService.EVENT_ADMIN_USER_TOKENS_REVOKED,
                    operatorId,
                    resolveOperatorLabel(operatorId),
                    SecurityAuditService.RESULT_SUCCESS,
                    "强制下线并吊销历史令牌 targetUserId=" + target.getId()
                            + " targetUsername=" + target.getUsername()
                            + " tokenVersion=" + nextTokenVersion
            );
        }
    }

    private String resolveOperatorLabel(Long operatorId) {
        if (operatorId == null) {
            return "admin";
        }
        SysUser operator = sysUserMapper.selectById(operatorId);
        return operator != null && StringUtils.hasText(operator.getUsername())
                ? operator.getUsername()
                : "user#" + operatorId;
    }

    private String normalizeRole(String roleCode) {
        if (!StringUtils.hasText(roleCode)) {
            return null;
        }
        String normalized = roleCode.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ROLES.contains(normalized)) {
            throw new BusinessException(400, "不支持的角色筛选值");
        }
        return normalized;
    }

    private AdminUserVO toVO(SysUser user) {
        return toVO(user, null);
    }

    private AdminUserVO toVO(SysUser user, UserAiTotals totals) {
        return AdminUserVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .avatarUrl(user.getAvatarUrl())
                .roleCode(user.getRoleCode())
                .status(user.getStatus())
                .hasPassword(!Boolean.FALSE.equals(user.getPasswordInitialized()))
                .totalAiCalls(totals == null ? 0L : totals.calls)
                .totalTokens(totals == null ? 0L : totals.totalTokens)
                .estimatedAiCost(totals == null
                        ? BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP)
                        : totals.cost.setScale(6, RoundingMode.HALF_UP))
                .lastLoginTime(user.getLastLoginTime())
                .createdAt(user.getCreatedAt())
                .build();
    }

    private Map<Long, UserAiTotals> loadUserAiTotals(List<Long> userIds) {
        if (aiUsageLogMapper == null || userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        List<AiUsageLog> logs = aiUsageLogMapper.selectList(new LambdaQueryWrapper<AiUsageLog>()
                .select(AiUsageLog::getUserId, AiUsageLog::getInputTokens, AiUsageLog::getOutputTokens,
                        AiUsageLog::getTotalTokens, AiUsageLog::getEstimatedCost)
                .in(AiUsageLog::getUserId, userIds));
        Map<Long, UserAiTotals> map = new HashMap<>();
        for (AiUsageLog item : logs) {
            if (item.getUserId() == null) continue;
            UserAiTotals acc = map.computeIfAbsent(item.getUserId(), k -> new UserAiTotals());
            acc.calls++;
            int inTok = item.getInputTokens() == null ? 0 : Math.max(0, item.getInputTokens());
            int outTok = item.getOutputTokens() == null ? 0 : Math.max(0, item.getOutputTokens());
            int totTok = item.getTotalTokens() == null ? 0 : Math.max(0, item.getTotalTokens());
            if (totTok == 0 && (inTok > 0 || outTok > 0)) {
                totTok = inTok + outTok;
            }
            acc.totalTokens += totTok;
            if (item.getEstimatedCost() != null) {
                acc.cost = acc.cost.add(item.getEstimatedCost());
            }
        }
        return map;
    }

    private static class UserAiTotals {
        long calls;
        long totalTokens;
        BigDecimal cost = BigDecimal.ZERO;
    }
}
