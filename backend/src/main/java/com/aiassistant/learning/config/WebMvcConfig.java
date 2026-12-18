package com.aiassistant.learning.config;

import com.aiassistant.learning.interceptor.AuthInterceptor;
import com.aiassistant.learning.interceptor.RateLimitInterceptor;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Spring MVC 配置类。
 *
 * <p>注册 CORS、登录鉴权拦截器以及基于 Redis 的接口限流拦截器。</p>
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;
    private final String corsAllowedOrigins;

    public WebMvcConfig(
            AuthInterceptor authInterceptor,
            String corsAllowedOrigins
    ) {
        this(authInterceptor, null, corsAllowedOrigins);
    }

    @Autowired
    public WebMvcConfig(
            AuthInterceptor authInterceptor,
            RateLimitInterceptor rateLimitInterceptor,
            @Value("${app.cors.allowed-origins:}") String corsAllowedOrigins
    ) {
        this.authInterceptor = authInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.corsAllowedOrigins = corsAllowedOrigins;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] allowedOrigins = Arrays.stream(corsAllowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);

        if (allowedOrigins.length == 0) {
            return;
        }

        registry.addMapping("/api/**")
                .allowedOriginPatterns(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("Authorization", "Retry-After")
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        "/api/auth/register",
                        "/api/auth/register/email/send-code",
                        "/api/auth/register/email",
                        "/api/auth/login",
                        "/api/auth/login/email/send-code",
                        "/api/auth/login/email",
                        "/api/auth/password-reset/send-code",
                        "/api/auth/password-reset/confirm",
                        "/api/auth/oauth/providers",
                        "/api/auth/oauth/*/callback",
                        "/api/user/avatar/files/**",
                        "/api/resources/files/**",
                        "/api/health",
                        "/api/health/**"
                )
                .order(1);
        if (rateLimitInterceptor != null) {
            registry.addInterceptor(rateLimitInterceptor)
                    .addPathPatterns("/api/**")
                    .order(2);
        }
    }
}
