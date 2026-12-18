package com.aiassistant.learning.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.exception.GlobalExceptionHandler;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.user.AdminUserStatusRequest;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.interceptor.AuthInterceptor;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.AdminUserService;
import com.aiassistant.learning.service.impl.AdminUserServiceImpl;
import com.aiassistant.learning.service.security.SecurityAuditService;
import com.aiassistant.learning.util.JwtTokenUtil;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.user.AdminUserStatsVO;
import com.aiassistant.learning.vo.user.AdminUserVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import io.jsonwebtoken.Claims;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 管理员用户治理与安全审计接口及业务规则测试。
 */
class AdminUserAndAuditControllerTest {

    @BeforeAll
    static void initTableMetadata() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "admin-user-test");
        TableInfoHelper.initTableInfo(assistant, SysUser.class);
    }

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void adminEndpointsRejectAnonymousAndRegularUsersViaRealAuthInterceptor() throws Exception {
        AdminUserService adminUserService = mock(AdminUserService.class);
        SecurityAuditService auditService = mock(SecurityAuditService.class);
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        SysUserMapper users = mock(SysUserMapper.class);

        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("2");
        when(jwt.parseToken("user-token")).thenReturn(claims);

        SysUser regularUser = user(2L, "student", "USER", 1, 0);
        when(users.selectById(2L)).thenReturn(regularUser);

        MockMvc mvc = MockMvcBuilders
                .standaloneSetup(new AdminUserController(adminUserService), new SecurityAuditController(auditService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new AuthInterceptor(jwt, users))
                .build();

        mvc.perform(get("/api/admin/users/page")).andExpect(jsonPath("$.code").value(401));
        mvc.perform(get("/api/admin/security-audit/page")).andExpect(jsonPath("$.code").value(401));

        mvc.perform(get("/api/admin/users/page").header("Authorization", "Bearer user-token"))
                .andExpect(jsonPath("$.code").value(403));
        mvc.perform(get("/api/admin/users/stats").header("Authorization", "Bearer user-token"))
                .andExpect(jsonPath("$.code").value(403));
        mvc.perform(put("/api/admin/users/3/status").header("Authorization", "Bearer user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":0}"))
                .andExpect(jsonPath("$.code").value(403));
        mvc.perform(post("/api/admin/users/3/force-logout").header("Authorization", "Bearer user-token"))
                .andExpect(jsonPath("$.code").value(403));
        mvc.perform(get("/api/admin/security-audit/page").header("Authorization", "Bearer user-token"))
                .andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(adminUserService, auditService);

        regularUser.setRoleCode("ADMIN");
        when(adminUserService.getStats()).thenReturn(AdminUserStatsVO.builder()
                .totalUsers(5).activeUsers(4).disabledUsers(1).adminUsers(1).build());
        when(auditService.pageLogs(1L, 20L, "LOGIN_FAILURE", "FAILURE", "127.0.0.1"))
                .thenReturn(PageVO.<com.aiassistant.learning.entity.SecurityAuditLog>builder()
                        .current(1L).size(20L).total(0L).pages(0L).records(List.of()).build());

        mvc.perform(get("/api/admin/users/stats").header("Authorization", "Bearer user-token"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalUsers").value(5));
        mvc.perform(get("/api/admin/security-audit/page")
                        .param("eventType", "LOGIN_FAILURE")
                        .param("result", "FAILURE")
                        .param("keyword", "127.0.0.1")
                        .header("Authorization", "Bearer user-token"))
                .andExpect(jsonPath("$.code").value(200));
        verify(auditService).pageLogs(1L, 20L, "LOGIN_FAILURE", "FAILURE", "127.0.0.1");
    }

    @Test
    void disableUserProtectsSelfAndLastAdminAndRevokesTokensWithAuditLog() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SecurityAuditService auditService = mock(SecurityAuditService.class);
        AdminUserServiceImpl service = new AdminUserServiceImpl(userMapper, auditService);

        SysUser admin1 = user(1L, "admin", "ADMIN", 1, 2);
        SysUser admin2 = user(9L, "admin2", "ADMIN", 1, 0);
        SysUser student = user(5L, "alice", "USER", 1, 3);
        when(userMapper.selectById(1L)).thenReturn(admin1);
        when(userMapper.selectById(9L)).thenReturn(admin2);
        when(userMapper.selectById(5L)).thenReturn(student);

        AdminUserStatusRequest disableReq = new AdminUserStatusRequest();
        disableReq.setStatus(0);
        disableReq.setReason("异常刷接口");

        // 1. 禁止管理员禁用自己
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateUserStatus(1L, 1L, disableReq)).getCode());

        // 2. 禁止禁用最后一个启用的管理员
        when(userMapper.selectCount(any())).thenReturn(1L);
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.updateUserStatus(1L, 9L, disableReq)).getCode());
        verify(userMapper, never()).update(isNull(), any());

        // 3. 禁用普通用户：更新状态、递增 tokenVersion 并记录安全审计日志
        AdminUserVO disabled = service.updateUserStatus(1L, 5L, disableReq);
        assertEquals(0, disabled.getStatus());
        assertEquals("alice", disabled.getUsername());
        verify(userMapper).update(isNull(), any());
        verify(auditService).record(
                eq(SecurityAuditService.EVENT_ADMIN_USER_STATUS_UPDATED),
                eq(1L),
                eq("admin"),
                eq(SecurityAuditService.RESULT_SUCCESS),
                contains("targetUsername=alice")
        );

        // 4. 强制下线不能针对自己，对他人会递增 tokenVersion 并写审计日志
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.forceLogout(1L, 1L)).getCode());
        service.forceLogout(1L, 5L);
        verify(auditService).record(
                eq(SecurityAuditService.EVENT_ADMIN_USER_TOKENS_REVOKED),
                eq(1L),
                eq("admin"),
                eq(SecurityAuditService.RESULT_SUCCESS),
                contains("targetUsername=alice")
        );
    }

    private static SysUser user(Long id, String username, String roleCode, int status, int tokenVersion) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername(username);
        user.setNickname(username);
        user.setRoleCode(roleCode);
        user.setStatus(status);
        user.setTokenVersion(tokenVersion);
        user.setPasswordInitialized(true);
        return user;
    }
}
