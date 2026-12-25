package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.OAuthProperties;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.entity.UserOAuthBinding;
import com.aiassistant.learning.mapper.UserOAuthBindingMapper;
import com.aiassistant.learning.service.OAuthService;
import com.aiassistant.learning.service.SysUserService;
import com.aiassistant.learning.util.JwtTokenUtil;
import com.aiassistant.learning.vo.auth.OAuthProviderVO;
import com.aiassistant.learning.vo.user.UserOAuthBindingVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class OAuthServiceImpl implements OAuthService {

    public static final String PROVIDER_GOOGLE = "GOOGLE";
    public static final String PROVIDER_GITHUB = "GITHUB";
    private static final String MODE_LOGIN = "login";
    private static final String MODE_BIND = "bind";
    private static final String STATE_SUBJECT = "oauth-state";

    private static final String GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String GOOGLE_USERINFO_URL = "https://www.googleapis.com/oauth2/v3/userinfo";

    private static final String GITHUB_AUTH_URL = "https://github.com/login/oauth/authorize";
    private static final String GITHUB_TOKEN_URL = "https://github.com/login/oauth/access_token";
    private static final String GITHUB_USER_URL = "https://api.github.com/user";
    private static final String GITHUB_EMAILS_URL = "https://api.github.com/user/emails";

    private final OAuthProperties oauthProperties;
    private final UserOAuthBindingMapper bindingMapper;
    private final SysUserService sysUserService;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenUtil jwtTokenUtil;
    private final ObjectMapper objectMapper;
    private final List<String> allowedOriginPatterns;

    public OAuthServiceImpl(
            OAuthProperties oauthProperties,
            UserOAuthBindingMapper bindingMapper,
            SysUserService sysUserService,
            PasswordEncoder passwordEncoder,
            JwtTokenUtil jwtTokenUtil,
            ObjectMapper objectMapper
    ) {
        this(oauthProperties, bindingMapper, sysUserService, passwordEncoder, jwtTokenUtil, objectMapper,
                "http://localhost:*,http://127.0.0.1:*");
    }

    @Autowired
    public OAuthServiceImpl(
            OAuthProperties oauthProperties,
            UserOAuthBindingMapper bindingMapper,
            SysUserService sysUserService,
            PasswordEncoder passwordEncoder,
            JwtTokenUtil jwtTokenUtil,
            ObjectMapper objectMapper,
            @Value("${app.cors.allowed-origins:http://localhost:*,http://127.0.0.1:*}") String corsAllowedOrigins
    ) {
        this.oauthProperties = oauthProperties;
        this.bindingMapper = bindingMapper;
        this.sysUserService = sysUserService;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenUtil = jwtTokenUtil;
        this.objectMapper = objectMapper;
        this.allowedOriginPatterns = parseOriginPatterns(corsAllowedOrigins);
    }

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public List<OAuthProviderVO> listProviders() {
        return List.of(
                OAuthProviderVO.builder()
                        .provider(PROVIDER_GOOGLE)
                        .label("Google")
                        .configured(oauthProperties.getGoogle().isConfigured())
                        .build(),
                OAuthProviderVO.builder()
                        .provider(PROVIDER_GITHUB)
                        .label("GitHub")
                        .configured(oauthProperties.getGithub().isConfigured())
                        .build()
        );
    }

    @Override
    public String buildAuthorizeUrl(
            String rawProvider,
            String rawMode,
            Long currentUserId,
            String redirect,
            String requestOrigin
    ) {
        String provider = normalizeProvider(rawProvider);
        OAuthProperties.ProviderConfig config = oauthProperties.getProvider(provider);
        if (config == null || !config.isConfigured()) {
            throw new BusinessException(400, providerLabel(provider) + " 登录暂未配置，请联系管理员在服务端设置 OAuth 凭据");
        }

        String mode = MODE_BIND.equalsIgnoreCase(rawMode) ? MODE_BIND : MODE_LOGIN;
        if (MODE_BIND.equals(mode) && (currentUserId == null || currentUserId < 1)) {
            throw new BusinessException(401, "请先登录后再绑定第三方账号");
        }

        String safeRedirect = sanitizeRedirect(redirect, MODE_BIND.equals(mode) ? "/profile?view=account" : "/resources");
        String callbackUrl = resolveCallbackUrl(provider, config, requestOrigin);

        Map<String, Object> stateClaims = new HashMap<>();
        stateClaims.put("provider", provider);
        stateClaims.put("mode", mode);
        stateClaims.put("redirect", safeRedirect);
        stateClaims.put("nonce", UUID.randomUUID().toString());
        if (MODE_BIND.equals(mode)) {
            stateClaims.put("uid", currentUserId);
        }
        String state = jwtTokenUtil.createShortLivedToken(STATE_SUBJECT, stateClaims, 10);

        if (PROVIDER_GOOGLE.equals(provider)) {
            return GOOGLE_AUTH_URL
                    + "?client_id=" + urlEncode(config.getClientId().trim())
                    + "&redirect_uri=" + urlEncode(callbackUrl)
                    + "&response_type=code"
                    + "&scope=" + urlEncode("openid email profile")
                    + "&state=" + urlEncode(state)
                    + "&prompt=select_account";
        }
        return GITHUB_AUTH_URL
                + "?client_id=" + urlEncode(config.getClientId().trim())
                + "&redirect_uri=" + urlEncode(callbackUrl)
                + "&scope=" + urlEncode("read:user user:email")
                + "&state=" + urlEncode(state);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String handleCallback(
            String rawProvider,
            String code,
            String state,
            String error,
            String requestOrigin
    ) {
        String frontendBase = resolveFrontendBase(requestOrigin);
        String provider;
        try {
            provider = normalizeProvider(rawProvider);
        } catch (BusinessException ex) {
            return buildFrontendErrorRedirect(frontendBase, MODE_LOGIN, "/resources", ex.getMessage());
        }

        if (StringUtils.hasText(error)) {
            return buildFrontendErrorRedirect(frontendBase, MODE_LOGIN, "/resources",
                    providerLabel(provider) + " 授权已取消或失败");
        }
        if (!StringUtils.hasText(code) || !StringUtils.hasText(state)) {
            return buildFrontendErrorRedirect(frontendBase, MODE_LOGIN, "/resources", "授权回调参数缺失，请重试");
        }

        Claims claims;
        try {
            claims = jwtTokenUtil.parseToken(state);
        } catch (Exception ex) {
            return buildFrontendErrorRedirect(frontendBase, MODE_LOGIN, "/resources", "授权状态已过期，请重新发起登录");
        }

        if (!STATE_SUBJECT.equals(claims.getSubject()) || !provider.equals(claims.get("provider", String.class))) {
            return buildFrontendErrorRedirect(frontendBase, MODE_LOGIN, "/resources", "授权状态校验失败，请重试");
        }

        String mode = MODE_BIND.equals(claims.get("mode", String.class)) ? MODE_BIND : MODE_LOGIN;
        String safeRedirect = sanitizeRedirect(claims.get("redirect", String.class),
                MODE_BIND.equals(mode) ? "/profile?view=account" : "/resources");

        try {
            OAuthProperties.ProviderConfig config = oauthProperties.getProvider(provider);
            if (config == null || !config.isConfigured()) {
                throw new BusinessException(providerLabel(provider) + " 登录配置不可用");
            }
            String callbackUrl = resolveCallbackUrl(provider, config, requestOrigin);
            ExternalProfile external = fetchExternalProfile(provider, config, code, callbackUrl);

            if (MODE_BIND.equals(mode)) {
                Number uidNum = claims.get("uid", Number.class);
                if (uidNum == null || uidNum.longValue() < 1) {
                    throw new BusinessException("绑定会话已失效，请重新登录");
                }
                bindExternalAccount(uidNum.longValue(), provider, external);
                return frontendBase + "/oauth/callback#mode=bind&provider=" + urlEncode(provider)
                        + "&redirect=" + urlEncode(safeRedirect);
            }

            SysUser user = resolveOrCreateUser(provider, external);
            int tokenVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
            String token = jwtTokenUtil.createToken(user.getId(), user.getUsername(), tokenVersion);
            return frontendBase + "/oauth/callback#mode=login&provider=" + urlEncode(provider)
                    + "&token=" + urlEncode(token)
                    + "&redirect=" + urlEncode(safeRedirect);
        } catch (BusinessException ex) {
            return buildFrontendErrorRedirect(frontendBase, mode, safeRedirect, ex.getMessage());
        } catch (Exception ex) {
            return buildFrontendErrorRedirect(frontendBase, mode, safeRedirect,
                    providerLabel(provider) + " 授权验证失败，请稍后重试");
        }
    }

    @Override
    public List<UserOAuthBindingVO> listUserBindings(Long userId) {
        if (userId == null || userId < 1) {
            throw new BusinessException(401, "请先登录");
        }
        List<UserOAuthBinding> existing = bindingMapper.selectList(
                new LambdaQueryWrapper<UserOAuthBinding>().eq(UserOAuthBinding::getUserId, userId)
        );
        Map<String, UserOAuthBinding> byProvider = existing.stream()
                .collect(Collectors.toMap(UserOAuthBinding::getProvider, Function.identity(), (a, b) -> a));

        return List.of(PROVIDER_GOOGLE, PROVIDER_GITHUB).stream().map(provider -> {
            UserOAuthBinding binding = byProvider.get(provider);
            OAuthProperties.ProviderConfig cfg = oauthProperties.getProvider(provider);
            return UserOAuthBindingVO.builder()
                    .provider(provider)
                    .label(providerLabel(provider))
                    .configured(cfg != null && cfg.isConfigured())
                    .bound(binding != null)
                    .providerUsername(binding == null ? null : binding.getProviderUsername())
                    .providerEmail(binding == null ? null : binding.getProviderEmail())
                    .providerAvatar(binding == null ? null : binding.getProviderAvatar())
                    .boundAt(binding == null ? null : binding.getCreatedAt())
                    .build();
        }).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unbind(Long userId, String rawProvider) {
        if (userId == null || userId < 1) {
            throw new BusinessException(401, "请先登录");
        }
        String provider = normalizeProvider(rawProvider);
        int deleted = bindingMapper.delete(new LambdaQueryWrapper<UserOAuthBinding>()
                .eq(UserOAuthBinding::getUserId, userId)
                .eq(UserOAuthBinding::getProvider, provider));
        if (deleted == 0) {
            throw new BusinessException("当前账号尚未绑定 " + providerLabel(provider));
        }
    }

    protected ExternalProfile fetchExternalProfile(
            String provider,
            OAuthProperties.ProviderConfig config,
            String code,
            String callbackUrl
    ) throws Exception {
        if (PROVIDER_GOOGLE.equals(provider)) {
            String form = "code=" + urlEncode(code)
                    + "&client_id=" + urlEncode(config.getClientId().trim())
                    + "&client_secret=" + urlEncode(config.getClientSecret().trim())
                    + "&redirect_uri=" + urlEncode(callbackUrl)
                    + "&grant_type=authorization_code";
            HttpRequest tokenReq = HttpRequest.newBuilder(URI.create(GOOGLE_TOKEN_URL))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<String> tokenResp = httpClient.send(tokenReq, HttpResponse.BodyHandlers.ofString());
            if (tokenResp.statusCode() >= 400) {
                throw new BusinessException("Google 令牌换取失败");
            }
            JsonNode tokenJson = objectMapper.readTree(tokenResp.body());
            String accessToken = tokenJson.path("access_token").asText("");
            if (!StringUtils.hasText(accessToken)) {
                throw new BusinessException("未能从 Google 获取访问令牌");
            }

            HttpRequest userReq = HttpRequest.newBuilder(URI.create(GOOGLE_USERINFO_URL))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> userResp = httpClient.send(userReq, HttpResponse.BodyHandlers.ofString());
            if (userResp.statusCode() >= 400) {
                throw new BusinessException("读取 Google 用户信息失败");
            }
            JsonNode userJson = objectMapper.readTree(userResp.body());
            String sub = userJson.path("sub").asText("");
            if (!StringUtils.hasText(sub)) {
                throw new BusinessException("Google 未返回有效用户标识");
            }
            String email = textOrNull(userJson.path("email").asText(null));
            boolean emailVerified = userJson.path("email_verified").asBoolean(false);
            String name = textOrNull(userJson.path("name").asText(null));
            String picture = textOrNull(userJson.path("picture").asText(null));
            return new ExternalProfile(sub, name != null ? name : email, email, emailVerified, picture);
        }

        String form = "code=" + urlEncode(code)
                + "&client_id=" + urlEncode(config.getClientId().trim())
                + "&client_secret=" + urlEncode(config.getClientSecret().trim())
                + "&redirect_uri=" + urlEncode(callbackUrl);
        HttpRequest tokenReq = HttpRequest.newBuilder(URI.create(GITHUB_TOKEN_URL))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> tokenResp = httpClient.send(tokenReq, HttpResponse.BodyHandlers.ofString());
        if (tokenResp.statusCode() >= 400) {
            throw new BusinessException("GitHub 令牌换取失败");
        }
        JsonNode tokenJson = objectMapper.readTree(tokenResp.body());
        String accessToken = tokenJson.path("access_token").asText("");
        if (!StringUtils.hasText(accessToken)) {
            throw new BusinessException("未能从 GitHub 获取访问令牌");
        }

        HttpRequest userReq = HttpRequest.newBuilder(URI.create(GITHUB_USER_URL))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AI-Learning-Assistant")
                .GET()
                .build();
        HttpResponse<String> userResp = httpClient.send(userReq, HttpResponse.BodyHandlers.ofString());
        if (userResp.statusCode() >= 400) {
            throw new BusinessException("读取 GitHub 用户信息失败");
        }
        JsonNode userJson = objectMapper.readTree(userResp.body());
        String id = userJson.path("id").asText("");
        if (!StringUtils.hasText(id)) {
            throw new BusinessException("GitHub 未返回有效用户标识");
        }
        String login = textOrNull(userJson.path("login").asText(null));
        String name = textOrNull(userJson.path("name").asText(null));
        String avatar = textOrNull(userJson.path("avatar_url").asText(null));
        String email = textOrNull(userJson.path("email").asText(null));
        boolean emailVerified = false;
        if (email == null) {
            try {
                HttpRequest emailReq = HttpRequest.newBuilder(URI.create(GITHUB_EMAILS_URL))
                        .timeout(Duration.ofSeconds(10))
                        .header("Authorization", "Bearer " + accessToken)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "AI-Learning-Assistant")
                        .GET()
                        .build();
                HttpResponse<String> emailResp = httpClient.send(emailReq, HttpResponse.BodyHandlers.ofString());
                if (emailResp.statusCode() < 400) {
                    JsonNode emails = objectMapper.readTree(emailResp.body());
                    if (emails.isArray()) {
                        for (JsonNode entry : emails) {
                            boolean verified = entry.path("verified").asBoolean(false);
                            boolean primary = entry.path("primary").asBoolean(false);
                            String addr = textOrNull(entry.path("email").asText(null));
                            if (addr != null && verified) {
                                email = addr;
                                emailVerified = true;
                                if (primary) break;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // 邮箱列表非必需，忽略失败。
            }
        }
        return new ExternalProfile(id, name != null ? name : login, email, emailVerified, avatar);
    }

    private void bindExternalAccount(Long userId, String provider, ExternalProfile external) {
        SysUser user = sysUserService.getRequiredById(userId);
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "账号已被禁用");
        }
        UserOAuthBinding conflict = bindingMapper.selectOne(new LambdaQueryWrapper<UserOAuthBinding>()
                .eq(UserOAuthBinding::getProvider, provider)
                .eq(UserOAuthBinding::getProviderUserId, external.providerUserId()));
        if (conflict != null && !userId.equals(conflict.getUserId())) {
            throw new BusinessException(409, "该 " + providerLabel(provider) + " 账号已绑定其他用户");
        }
        UserOAuthBinding existingForUser = bindingMapper.selectOne(new LambdaQueryWrapper<UserOAuthBinding>()
                .eq(UserOAuthBinding::getUserId, userId)
                .eq(UserOAuthBinding::getProvider, provider));
        if (existingForUser != null) {
            existingForUser.setProviderUserId(external.providerUserId());
            existingForUser.setProviderUsername(truncate(external.displayName(), 120));
            existingForUser.setProviderEmail(truncate(external.email(), 150));
            existingForUser.setProviderAvatar(truncate(external.avatarUrl(), 500));
            bindingMapper.updateById(existingForUser);
        } else {
            UserOAuthBinding created = new UserOAuthBinding();
            created.setUserId(userId);
            created.setProvider(provider);
            created.setProviderUserId(external.providerUserId());
            created.setProviderUsername(truncate(external.displayName(), 120));
            created.setProviderEmail(truncate(external.email(), 150));
            created.setProviderAvatar(truncate(external.avatarUrl(), 500));
            bindingMapper.insert(created);
        }
    }

    private SysUser resolveOrCreateUser(String provider, ExternalProfile external) {
        UserOAuthBinding binding = bindingMapper.selectOne(new LambdaQueryWrapper<UserOAuthBinding>()
                .eq(UserOAuthBinding::getProvider, provider)
                .eq(UserOAuthBinding::getProviderUserId, external.providerUserId()));
        SysUser user = null;
        if (binding != null) {
            user = sysUserService.getById(binding.getUserId());
            if (user == null) {
                bindingMapper.deleteById(binding.getId());
                binding = null;
            }
        }
        // 禁止按邮箱静默合并到老账号：未命中已有 OAuth 绑定时始终独立新建普通 USER 账号；
        // 若第三方返回的邮箱已被站内其他账号占用，则留空邮箱以防冲突。
        if (user == null) {
            user = new SysUser();
            user.setUsername(generateUniqueUsername(provider, external.displayName()));
            user.setPasswordHash(passwordEncoder.encode("OAuth!" + UUID.randomUUID()));
            user.setPasswordInitialized(false);
            user.setNickname(resolveNickname(provider, external.displayName()));
            if (StringUtils.hasText(external.email()) && sysUserService.getByEmail(external.email()) == null) {
                user.setEmail(external.email());
            }
            user.setRoleCode("USER");
            user.setStatus(1);
            user.setDeleted(0);
            user.setLastLoginTime(LocalDateTime.now());
            sysUserService.save(user);
        } else {
            if (!Integer.valueOf(1).equals(user.getStatus())) {
                throw new BusinessException(403, "账号已被禁用");
            }
            sysUserService.update(new LambdaUpdateWrapper<SysUser>()
                    .eq(SysUser::getId, user.getId())
                    .set(SysUser::getLastLoginTime, LocalDateTime.now()));
        }

        if (binding == null) {
            bindExternalAccount(user.getId(), provider, external);
        } else {
            binding.setProviderUsername(truncate(external.displayName(), 120));
            binding.setProviderEmail(truncate(external.email(), 150));
            binding.setProviderAvatar(truncate(external.avatarUrl(), 500));
            bindingMapper.updateById(binding);
        }
        return user;
    }

    private String generateUniqueUsername(String provider, String rawName) {
        String prefix = PROVIDER_GOOGLE.equals(provider) ? "gg_" : "gh_";
        String cleaned = rawName == null ? "" : rawName.replaceAll("[^a-zA-Z0-9_]", "").toLowerCase(Locale.ROOT);
        if (cleaned.length() > 10) {
            cleaned = cleaned.substring(0, 10);
        }
        String base = prefix + (cleaned.isEmpty() ? "user" : cleaned);
        String candidate = base;
        for (int i = 0; i < 10; i++) {
            if (sysUserService.getByUsername(candidate) == null) {
                return candidate;
            }
            candidate = base + "_" + UUID.randomUUID().toString().substring(0, 4);
        }
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String resolveNickname(String provider, String rawName) {
        String candidate = textOrNull(rawName);
        if (candidate == null) {
            candidate = providerLabel(provider) + "用户";
        }
        return candidate.length() > 20 ? candidate.substring(0, 20) : candidate;
    }

    private String resolveCallbackUrl(String provider, OAuthProperties.ProviderConfig config, String requestOrigin) {
        if (StringUtils.hasText(config.getRedirectUri())) {
            return config.getRedirectUri().trim();
        }
        String base = resolveFrontendBase(requestOrigin);
        return base + "/api/auth/oauth/" + provider.toLowerCase(Locale.ROOT) + "/callback";
    }

    private String resolveFrontendBase(String requestOrigin) {
        if (StringUtils.hasText(oauthProperties.getFrontendBaseUrl())) {
            return oauthProperties.getFrontendBaseUrl().trim().replaceAll("/+$", "");
        }
        if (StringUtils.hasText(requestOrigin)) {
            String candidate = requestOrigin.trim().replaceAll("/+$", "");
            if (isAllowedOrigin(candidate)) {
                return candidate;
            }
            // 不允许跳转到未在允许列表中的外部域名，回退为同域相对路径防止 Host 头注入劫持 Token。
            return "";
        }
        return "";
    }

    private boolean isAllowedOrigin(String origin) {
        try {
            URI uri = URI.create(origin);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return false;
            }
            if (uri.getRawUserInfo() != null || !StringUtils.hasText(uri.getHost())) {
                return false;
            }
            for (String pattern : allowedOriginPatterns) {
                if (matchesOriginPattern(origin, pattern)) {
                    return true;
                }
            }
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static List<String> parseOriginPatterns(String raw) {
        if (!StringUtils.hasText(raw)) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .map(s -> s.replaceAll("/+$", ""))
                .toList();
    }

    private static boolean matchesOriginPattern(String origin, String pattern) {
        if (pattern.equalsIgnoreCase(origin)) {
            return true;
        }
        if ("*".equals(pattern)) {
            return false;
        }
        // 支持 http://localhost:* 或 https://*.example.com 等 Spring CORS 风格通配模式
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '*') {
                regex.append("[^/@?#]*");
            } else if ("\\.^$|?+()[]{}".indexOf(c) >= 0) {
                regex.append('\\').append(c);
            } else {
                regex.append(c);
            }
        }
        regex.append('$');
        return origin.toLowerCase(Locale.ROOT).matches(regex.toString().toLowerCase(Locale.ROOT));
    }

    private static String buildFrontendErrorRedirect(String frontendBase, String mode, String redirect, String message) {
        return frontendBase + "/oauth/callback#mode=" + urlEncode(mode)
                + "&error=" + urlEncode(message == null ? "第三方登录失败" : message)
                + "&redirect=" + urlEncode(redirect);
    }

    private static String normalizeProvider(String rawProvider) {
        if (PROVIDER_GOOGLE.equalsIgnoreCase(rawProvider)) return PROVIDER_GOOGLE;
        if (PROVIDER_GITHUB.equalsIgnoreCase(rawProvider)) return PROVIDER_GITHUB;
        throw new BusinessException(400, "暂不支持该第三方登录方式");
    }

    private static String providerLabel(String provider) {
        return PROVIDER_GOOGLE.equals(provider) ? "Google" : "GitHub";
    }

    private static String sanitizeRedirect(String redirect, String fallback) {
        if (!StringUtils.hasText(redirect)) return fallback;
        String trimmed = redirect.trim();
        if (!trimmed.startsWith("/") || trimmed.startsWith("//") || trimmed.contains("\r") || trimmed.contains("\n")) {
            return fallback;
        }
        return trimmed;
    }

    private static String textOrNull(String value) {
        if (!StringUtils.hasText(value)) return null;
        return value.trim();
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() > max ? value.substring(0, max) : value;
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    public record ExternalProfile(
            String providerUserId,
            String displayName,
            String email,
            boolean emailVerified,
            String avatarUrl
    ) {
    }
}
