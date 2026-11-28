package com.aiassistant.learning.common.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;

/**
 * 客户端真实 IP 解析工具（兼容 Nginx X-Real-IP / X-Forwarded-For 反向代理头）。
 */
public final class ClientIpResolver {

    private static final int MAX_IP_LENGTH = 64;

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            String first = forwarded.split(",")[0].trim();
            if (isValidIpToken(first)) {
                return truncate(first);
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp) && isValidIpToken(realIp.trim())) {
            return truncate(realIp.trim());
        }
        String remoteAddr = request.getRemoteAddr();
        return StringUtils.hasText(remoteAddr) ? truncate(remoteAddr.trim()) : "unknown";
    }

    private static boolean isValidIpToken(String token) {
        if (!StringUtils.hasText(token) || "unknown".equalsIgnoreCase(token)) {
            return false;
        }
        // 仅允许 IPv4 / IPv6 字符，防止伪造头注入 Redis Key 或日志换行
        return token.matches("[0-9a-fA-F:.]{2,64}");
    }

    private static String truncate(String value) {
        return value.length() <= MAX_IP_LENGTH ? value : value.substring(0, MAX_IP_LENGTH);
    }
}
