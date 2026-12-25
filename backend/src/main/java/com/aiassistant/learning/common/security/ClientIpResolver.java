package com.aiassistant.learning.common.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import org.springframework.util.StringUtils;

/**
 * 客户端真实 IP 解析工具（兼容 Nginx X-Real-IP / X-Forwarded-For 反向代理头）。
 *
 * <p>为防止客户端通过伪造 {@code X-Forwarded-For} 绕过 IP 限流或污染安全审计日志，
 * 仅在 {@code trustProxyHeaders=true} 且直连来源 {@code remoteAddr} 为本机/内网受信任反向代理时才采信代理头；
 * 优先使用单跳反代覆盖的 {@code X-Real-IP}，其次从 {@code X-Forwarded-For} 右侧向左取首个非受信任代理地址。</p>
 */
public final class ClientIpResolver {

    private static final int MAX_IP_LENGTH = 64;
    private static volatile boolean trustProxyHeaders = true;

    private ClientIpResolver() {
    }

    public static void setTrustProxyHeaders(boolean enabled) {
        trustProxyHeaders = enabled;
    }

    public static boolean isTrustProxyHeaders() {
        return trustProxyHeaders;
    }

    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String remoteAddr = normalizeIp(request.getRemoteAddr());
        if (trustProxyHeaders && isTrustedProxy(remoteAddr)) {
            String realIp = normalizeIp(request.getHeader("X-Real-IP"));
            if (isValidIpToken(realIp)) {
                return truncate(realIp);
            }
            String forwarded = request.getHeader("X-Forwarded-For");
            String resolvedFromXff = resolveFromForwardedFor(forwarded);
            if (resolvedFromXff != null) {
                return truncate(resolvedFromXff);
            }
        }
        return StringUtils.hasText(remoteAddr) ? truncate(remoteAddr) : "unknown";
    }

    /**
     * 从右侧（最近一跳受信任代理写入）向左查找第一个非受信任代理的合法 IP，
     * 避免客户端在请求头左侧前置伪造 IP 绕过限流。
     */
    private static String resolveFromForwardedFor(String forwarded) {
        if (!StringUtils.hasText(forwarded)) {
            return null;
        }
        String[] parts = forwarded.split(",");
        String fallback = null;
        for (int i = parts.length - 1; i >= 0; i--) {
            String candidate = normalizeIp(parts[i]);
            if (!isValidIpToken(candidate)) {
                continue;
            }
            if (fallback == null) {
                fallback = candidate;
            }
            if (!isTrustedProxy(candidate)) {
                return candidate;
            }
        }
        return fallback;
    }

    /**
     * 仅信任来自本机、Docker/内网网段或 CGNAT 内网反向代理的转发头。
     */
    static boolean isTrustedProxy(String ip) {
        if (!isValidIpToken(ip)) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(ip);
            if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()) {
                return true;
            }
            byte[] bytes = address.getAddress();
            if (address instanceof Inet4Address) {
                int first = bytes[0] & 0xff;
                int second = bytes[1] & 0xff;
                return first == 100 && second >= 64 && second <= 127;
            }
            if (address instanceof Inet6Address) {
                // fc00::/7 ULA
                if ((bytes[0] & 0xfe) == 0xfc) {
                    return true;
                }
            }
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String normalizeIp(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length() > 2) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        int zoneIndex = trimmed.indexOf('%');
        if (zoneIndex > 0) {
            trimmed = trimmed.substring(0, zoneIndex);
        }
        return trimmed;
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
