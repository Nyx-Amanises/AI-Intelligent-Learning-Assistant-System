package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.user.AdminUserStatusRequest;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.AiUsageLogMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.security.SecurityAuditService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AdminUserServiceImplTest {

    private final SysUserMapper userMapper = mock(SysUserMapper.class);
    private final SecurityAuditService auditService = mock(SecurityAuditService.class);
    private final AiUsageLogMapper usageLogMapper = mock(AiUsageLogMapper.class);
    private final AdminUserServiceImpl service = new AdminUserServiceImpl(userMapper, auditService, usageLogMapper);

    @BeforeAll
    static void metadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "admin-user-test"), SysUser.class);
    }

    @Test
    void pageUsersUsesSqlAggregatedAiUsageTotals() {
        SysUser u1 = new SysUser();
        u1.setId(11L);
        u1.setUsername("alice");
        u1.setRoleCode("USER");
        u1.setStatus(1);
        Page<SysUser> page = new Page<>(1, 15, 1);
        page.setRecords(List.of(u1));
        when(userMapper.selectPage(any(), any())).thenReturn(page);

        AiUsageLogMapper.UserTotalUsageRow row = new AiUsageLogMapper.UserTotalUsageRow();
        row.setUserId(11L);
        row.setCalls(8L);
        row.setTotalTokens(12500L);
        row.setEstimatedCost(new BigDecimal("0.042500"));
        when(usageLogMapper.aggregateTotalsByUserIds(anyList())).thenReturn(List.of(row));

        var result = service.pageUsers(1, 15, null, null, null);
        assertEquals(1, result.getRecords().size());
        assertEquals(8L, result.getRecords().get(0).getTotalAiCalls());
        assertEquals(12500L, result.getRecords().get(0).getTotalTokens());
        assertEquals(new BigDecimal("0.042500"), result.getRecords().get(0).getEstimatedAiCost());
        verify(usageLogMapper).aggregateTotalsByUserIds(List.of(11L));
    }

    @Test
    void blocksDisablingSelfOrLastActiveAdmin() {
        SysUser self = new SysUser();
        self.setId(1L);
        self.setUsername("admin");
        self.setRoleCode("ADMIN");
        self.setStatus(1);
        when(userMapper.selectById(1L)).thenReturn(self);

        AdminUserStatusRequest disableReq = new AdminUserStatusRequest();
        disableReq.setStatus(0);
        assertThrows(BusinessException.class, () -> service.updateUserStatus(1L, 1L, disableReq));

        SysUser otherAdmin = new SysUser();
        otherAdmin.setId(2L);
        otherAdmin.setUsername("admin2");
        otherAdmin.setRoleCode("ADMIN");
        otherAdmin.setStatus(1);
        when(userMapper.selectById(2L)).thenReturn(otherAdmin);
        when(userMapper.selectCount(any())).thenReturn(1L);

        assertThrows(BusinessException.class, () -> service.updateUserStatus(1L, 2L, disableReq));
    }
}
