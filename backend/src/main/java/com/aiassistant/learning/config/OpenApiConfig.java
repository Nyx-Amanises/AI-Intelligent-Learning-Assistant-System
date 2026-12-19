package com.aiassistant.learning.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 / Swagger UI 文档配置。
 *
 * <p>为全站 REST API 自动生成标准化文档，内置 JWT Bearer 鉴权调试入口，
 * 并按业务域提供 5 个清晰分组，便于联调测试与毕业论文接口附录整理。</p>
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER_SCHEME_NAME = "bearerAuth";

    @Bean
    public OpenAPI learningAssistantOpenAPI() {
        SecurityScheme bearerScheme = new SecurityScheme()
                .name(BEARER_SCHEME_NAME)
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("在此填入登录接口返回的 JWT 令牌（无需手动加 Bearer 前缀）");

        return new OpenAPI()
                .info(new Info()
                        .title("星阅 · AI 智能学习助手系统 API")
                        .version("1.0.0")
                        .description("基于 Spring Boot 3.3、Qdrant RAG 与 Agent 工具编排的全栈智能学习助手系统接口文档。")
                        .contact(new Contact().name("XingYue Project").email("3111471949@qq.com"))
                        .license(new License().name("Educational & Graduation Project Use")))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME_NAME, bearerScheme))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME_NAME));
    }

    @Bean
    public GroupedOpenApi allApisGroup() {
        return GroupedOpenApi.builder()
                .group("01-all")
                .displayName("全部接口")
                .pathsToMatch("/api/**")
                .build();
    }

    @Bean
    public GroupedOpenApi authAndUserApisGroup() {
        return GroupedOpenApi.builder()
                .group("02-auth-user")
                .displayName("认证与个人中心")
                .pathsToMatch("/api/auth/**", "/api/user/**", "/api/health/**")
                .build();
    }

    @Bean
    public GroupedOpenApi learningCoreApisGroup() {
        return GroupedOpenApi.builder()
                .group("03-learning-core")
                .displayName("资料、笔记、练习与统计")
                .pathsToMatch(
                        "/api/resources/**",
                        "/api/material/**",
                        "/api/notes/**",
                        "/api/question-sets/**",
                        "/api/practice/**",
                        "/api/wrong-questions/**",
                        "/api/knowledge-mastery/**",
                        "/api/learning-analytics/**",
                        "/api/checkin/**"
                )
                .build();
    }

    @Bean
    public GroupedOpenApi ragAndAgentApisGroup() {
        return GroupedOpenApi.builder()
                .group("04-rag-agent")
                .displayName("RAG 检索评测、AI 与 Agent")
                .pathsToMatch("/api/rag/**", "/api/ai/**", "/api/assistant/**")
                .pathsToExclude("/api/ai/admin/**")
                .build();
    }

    @Bean
    public GroupedOpenApi adminGovernanceApisGroup() {
        return GroupedOpenApi.builder()
                .group("05-admin-governance")
                .displayName("管理员治理与安全审计")
                .pathsToMatch("/api/admin/**", "/api/ai/admin/**", "/api/resources/admin/**")
                .build();
    }
}
