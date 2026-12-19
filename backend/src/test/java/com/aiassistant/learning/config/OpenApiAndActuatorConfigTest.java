package com.aiassistant.learning.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.aiassistant.learning.common.exception.GlobalExceptionHandler;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.controller.AdminSystemController;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.interceptor.AuthInterceptor;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.util.JwtTokenUtil;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.models.OpenAPI;
import java.net.InetSocketAddress;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * OpenAPI (Swagger) 与 Spring Boot Actuator 健康探针配置测试。
 */
class OpenApiAndActuatorConfigTest {

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void openApiConfigRegistersMetadataBearerAuthAndFiveGroups() {
        OpenApiConfig config = new OpenApiConfig();
        OpenAPI openApi = config.learningAssistantOpenAPI();

        assertNotNull(openApi.getInfo());
        assertTrue(openApi.getInfo().getTitle().contains("星阅"));
        assertNotNull(openApi.getComponents().getSecuritySchemes().get(OpenApiConfig.BEARER_SCHEME_NAME));
        assertEquals("bearer", openApi.getComponents().getSecuritySchemes()
                .get(OpenApiConfig.BEARER_SCHEME_NAME).getScheme());

        List<GroupedOpenApi> groups = List.of(
                config.allApisGroup(),
                config.authAndUserApisGroup(),
                config.learningCoreApisGroup(),
                config.ragAndAgentApisGroup(),
                config.adminGovernanceApisGroup()
        );
        assertEquals(5, groups.size());
        assertTrue(groups.stream().allMatch(g -> g.getGroup() != null && !g.getPathsToMatch().isEmpty()));
    }

    @Test
    void qdrantHealthIndicatorHandlesDisabledHealthyAndUnhealthyStatesWithoutLeakingApiKey() throws Exception {
        QdrantProperties props = new QdrantProperties();
        props.setEnabled(false);
        QdrantHealthIndicator disabledIndicator = new QdrantHealthIndicator(props);
        Health disabledHealth = disabledIndicator.health();
        assertEquals(Status.UP, disabledHealth.getStatus());
        assertEquals(false, disabledHealth.getDetails().get("enabled"));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/healthz", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            props.setEnabled(true);
            props.setBaseUrl("http://127.0.0.1:" + port);
            props.setApiKey("super-secret-qdrant-key");
            props.setCollectionName("material_segment_vectors");

            Health up = new QdrantHealthIndicator(props).health();
            assertEquals(Status.UP, up.getStatus());
            assertEquals("material_segment_vectors", up.getDetails().get("collection"));
            assertEquals(200, up.getDetails().get("httpStatus"));
            assertFalse(up.getDetails().toString().contains("super-secret-qdrant-key"));
        } finally {
            server.stop(0);
        }

        // 服务器停止后再探测应返回 DOWN，且不泄露密钥
        Health down = new QdrantHealthIndicator(props).health();
        assertEquals(Status.DOWN, down.getStatus());
        assertFalse(down.getDetails().toString().contains("super-secret-qdrant-key"));
    }

    @Test
    void adminSystemHealthEndpointIsGuardedByRequireAdminAndReturnsJvmAndActuatorStatus() throws Exception {
        HealthEndpoint healthEndpoint = mock(HealthEndpoint.class);
        when(healthEndpoint.health()).thenReturn(Health.up().withDetail("db", "UP").build());

        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        SysUserMapper users = mock(SysUserMapper.class);
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("7");
        when(jwt.parseToken("token")).thenReturn(claims);

        SysUser user = new SysUser();
        user.setId(7L);
        user.setStatus(1);
        user.setRoleCode("USER");
        when(users.selectById(7L)).thenReturn(user);

        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AdminSystemController(healthEndpoint))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new AuthInterceptor(jwt, users))
                .build();

        mvc.perform(get("/api/admin/system/health")).andExpect(jsonPath("$.code").value(401));
        mvc.perform(get("/api/admin/system/health").header("Authorization", "Bearer token"))
                .andExpect(jsonPath("$.code").value(403));

        user.setRoleCode("ADMIN");
        mvc.perform(get("/api/admin/system/health").header("Authorization", "Bearer token"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.jvm.availableProcessors").isNumber());
    }
}
