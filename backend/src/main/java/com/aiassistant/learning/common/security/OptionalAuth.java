package com.aiassistant.learning.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记接口支持游客访问（可选登录）。
 *
 * <p>拦截器在遇到标注了该注解的接口时：如果请求携带有效 Bearer Token，则正常解析并注入
 * {@link com.aiassistant.learning.context.UserContext}；如果未携带或 Token 已失效，
 * 不阻断请求，按游客（userId 为 null）放行。</p>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OptionalAuth {
}
