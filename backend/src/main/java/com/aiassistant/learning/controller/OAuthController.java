package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.ClientIpResolver;
import com.aiassistant.learning.common.security.OptionalAuth;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.service.OAuthService;
import com.aiassistant.learning.vo.auth.OAuthProviderVO;
import com.aiassistant.learning.vo.user.UserOAuthBindingVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 第三方 OAuth 登录与账号绑定接口（Google / GitHub）。
 */
@RestController
@RequiredArgsConstructor
public class OAuthController {

    private final OAuthService oauthService;

    @GetMapping("/api/auth/oauth/providers")
    public ApiResponse<List<OAuthProviderVO>> providers() {
        return ApiResponse.success(oauthService.listProviders());
    }

    @OptionalAuth
    @GetMapping("/api/auth/oauth/{provider}/authorize")
    public ApiResponse<Map<String, String>> authorize(
            @PathVariable String provider,
            @RequestParam(defaultValue = "login") String mode,
            @RequestParam(required = false) String redirect,
            HttpServletRequest request
    ) {
        Long userId = UserContext.getCurrentUserId();
        String url = oauthService.buildAuthorizeUrl(provider, mode, userId, redirect, resolveOrigin(request));
        return ApiResponse.success(Map.of("authorizeUrl", url));
    }

    @GetMapping("/api/auth/oauth/{provider}/callback")
    public void callback(
            @PathVariable String provider,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        String target = oauthService.handleCallback(provider, code, state, error, resolveOrigin(request));
        response.sendRedirect(target);
    }

    @GetMapping("/api/user/oauth/bindings")
    public ApiResponse<List<UserOAuthBindingVO>> bindings() {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(oauthService.listUserBindings(userId));
    }

    @DeleteMapping("/api/user/oauth/bindings/{provider}")
    public ApiResponse<Void> unbind(@PathVariable String provider) {
        Long userId = UserContext.getCurrentUserId();
        oauthService.unbind(userId, provider);
        return ApiResponse.success("已解除第三方账号绑定", null);
    }

    static String resolveOrigin(HttpServletRequest request) {
        String scheme = request.getScheme();
        boolean trustProxy = ClientIpResolver.isTrustProxyHeaders()
                && isTrustedProxyAddr(request.getRemoteAddr());
        if (trustProxy) {
            String forwardedProto = request.getHeader("X-Forwarded-Proto");
            if (StringUtils.hasText(forwardedProto)) {
                String candidateProto = forwardedProto.split(",")[0].trim().toLowerCase(java.util.Locale.ROOT);
                if ("http".equals(candidateProto) || "https".equals(candidateProto)) {
                    scheme = candidateProto;
                }
            }
            String forwardedHost = request.getHeader("X-Forwarded-Host");
            if (StringUtils.hasText(forwardedHost)) {
                String candidateHost = forwardedHost.split(",")[0].trim();
                if (isSafeHostToken(candidateHost)) {
                    return scheme + "://" + candidateHost;
                }
            }
        }
        String host = request.getServerName();
        int port = request.getServerPort();
        boolean defaultPort = ("http".equalsIgnoreCase(scheme) && port == 80)
                || ("https".equalsIgnoreCase(scheme) && port == 443);
        return defaultPort ? scheme + "://" + host : scheme + "://" + host + ":" + port;
    }

    private static boolean isTrustedProxyAddr(String remoteAddr) {
        if (!StringUtils.hasText(remoteAddr)) {
            return false;
        }
        try {
            java.net.InetAddress addr = java.net.InetAddress.getByName(remoteAddr.trim());
            return addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isSafeHostToken(String host) {
        return StringUtils.hasText(host)
                && host.length() <= 255
                && !host.contains("@")
                && !host.contains("/")
                && !host.contains("\\")
                && host.matches("^[a-zA-Z0-9.\\-:\\[\\]]+$");
    }
}
