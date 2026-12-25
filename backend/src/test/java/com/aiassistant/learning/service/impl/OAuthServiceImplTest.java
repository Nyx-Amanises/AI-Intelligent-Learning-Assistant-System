package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.JwtProperties;
import com.aiassistant.learning.config.OAuthProperties;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.entity.UserOAuthBinding;
import com.aiassistant.learning.mapper.UserOAuthBindingMapper;
import com.aiassistant.learning.service.SysUserService;
import com.aiassistant.learning.util.JwtTokenUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class OAuthServiceImplTest {

    private OAuthProperties properties;
    private UserOAuthBindingMapper bindingMapper;
    private SysUserService sysUserService;
    private JwtTokenUtil jwtTokenUtil;
    private OAuthServiceImpl service;

    @BeforeEach
    void setUp() {
        properties = new OAuthProperties();
        properties.setFrontendBaseUrl("https://study.example.com");
        properties.getGoogle().setClientId("google-client-id");
        properties.getGoogle().setClientSecret("google-client-secret");
        properties.getGithub().setClientId("github-client-id");
        properties.getGithub().setClientSecret("github-client-secret");

        bindingMapper = mock(UserOAuthBindingMapper.class);
        sysUserService = mock(SysUserService.class);
        JwtProperties jwtProps = new JwtProperties();
        jwtProps.setSecret("0123456789abcdef0123456789abcdef0123456789abcdef");
        jwtProps.setExpireHours(24L);
        jwtTokenUtil = new JwtTokenUtil(jwtProps);

        service = new OAuthServiceImpl(
                properties,
                bindingMapper,
                sysUserService,
                new BCryptPasswordEncoder(),
                jwtTokenUtil,
                new ObjectMapper()
        ) {
            @Override
            protected ExternalProfile fetchExternalProfile(
                    String provider,
                    OAuthProperties.ProviderConfig config,
                    String code,
                    String callbackUrl
            ) {
                return new ExternalProfile("ext-1001", "Alice", "alice@example.com", true, "https://img/a.png");
            }
        };
    }

    @Test
    void listsProvidersAndBuildsAuthorizeUrls() {
        var providers = service.listProviders();
        assertEquals(2, providers.size());
        assertTrue(providers.stream().allMatch(p -> p.isConfigured()));

        String googleUrl = service.buildAuthorizeUrl("google", "login", null, "/notes", "https://study.example.com");
        assertTrue(googleUrl.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"));
        assertTrue(googleUrl.contains("client_id=google-client-id"));
        assertTrue(googleUrl.contains("state="));

        properties.getGithub().setClientSecret("");
        assertFalse(service.listProviders().get(1).isConfigured());
        assertThrows(BusinessException.class,
                () -> service.buildAuthorizeUrl("github", "login", null, "/resources", "https://study.example.com"));
    }

    @Test
    void callbackCreatesUserAndRedirectsWithFragmentToken() {
        String authUrl = service.buildAuthorizeUrl("google", "login", null, "/notes", "https://study.example.com");
        String state = extractQueryParam(authUrl, "state");

        when(bindingMapper.selectOne(any())).thenReturn(null);
        when(sysUserService.getByEmail("alice@example.com")).thenReturn(null);
        when(sysUserService.getByUsername(any())).thenReturn(null);
        org.mockito.ArgumentCaptor<SysUser> userCaptor = org.mockito.ArgumentCaptor.forClass(SysUser.class);
        when(sysUserService.save(userCaptor.capture())).thenAnswer(inv -> {
            SysUser u = inv.getArgument(0);
            u.setId(42L);
            return true;
        });
        SysUser saved = new SysUser();
        saved.setId(42L);
        saved.setStatus(1);
        when(sysUserService.getRequiredById(42L)).thenReturn(saved);

        String redirect = service.handleCallback("google", "auth-code-123", state, null, "https://study.example.com");
        assertTrue(redirect.startsWith("https://study.example.com/oauth/callback#mode=login&provider=GOOGLE&token="));
        assertTrue(redirect.contains("redirect=%2Fnotes"));
        assertFalse(userCaptor.getValue().getPasswordInitialized());
        assertEquals("alice@example.com", userCaptor.getValue().getEmail());
        verify(bindingMapper).insert(any(UserOAuthBinding.class));
    }

    @Test
    void callbackNeverSilentlyMergesExistingEmailAccountAndLeavesConflictingEmailEmpty() {
        String authUrl = service.buildAuthorizeUrl("google", "login", null, "/resources", "https://study.example.com");
        String state = extractQueryParam(authUrl, "state");

        SysUser existingAdmin = new SysUser();
        existingAdmin.setId(1L);
        existingAdmin.setUsername("admin");
        existingAdmin.setEmail("alice@example.com");
        existingAdmin.setRoleCode("ADMIN");
        existingAdmin.setStatus(1);

        when(bindingMapper.selectOne(any())).thenReturn(null);
        when(sysUserService.getByEmail("alice@example.com")).thenReturn(existingAdmin);
        when(sysUserService.getByUsername(any())).thenReturn(null);
        org.mockito.ArgumentCaptor<SysUser> userCaptor = org.mockito.ArgumentCaptor.forClass(SysUser.class);
        when(sysUserService.save(userCaptor.capture())).thenAnswer(inv -> {
            SysUser u = inv.getArgument(0);
            u.setId(88L);
            return true;
        });
        SysUser newlyCreated = new SysUser();
        newlyCreated.setId(88L);
        newlyCreated.setStatus(1);
        when(sysUserService.getRequiredById(88L)).thenReturn(newlyCreated);

        String redirect = service.handleCallback("google", "auth-code-123", state, null, "https://study.example.com");
        assertTrue(redirect.startsWith("https://study.example.com/oauth/callback#mode=login&provider=GOOGLE&token="));
        SysUser created = userCaptor.getValue();
        assertEquals("USER", created.getRoleCode());
        assertEquals(null, created.getEmail());
        assertFalse(created.getPasswordInitialized());
    }

    @Test
    void listUserBindingsReturnsBothProvidersWithStatus() {
        UserOAuthBinding gh = new UserOAuthBinding();
        gh.setUserId(7L);
        gh.setProvider("GITHUB");
        gh.setProviderUsername("octocat");
        gh.setProviderEmail("octocat@github.com");
        when(bindingMapper.selectList(any())).thenReturn(List.of(gh));

        var list = service.listUserBindings(7L);
        assertEquals(2, list.size());
        assertFalse(list.get(0).isBound());
        assertTrue(list.get(1).isBound());
        assertEquals("octocat", list.get(1).getProviderUsername());
    }

    @Test
    void untrustedOriginIsNeverUsedAsOAuthCallbackRedirectHostWhenFrontendBaseUrlIsBlank() {
        properties.setFrontendBaseUrl("");
        String authUrl = service.buildAuthorizeUrl("google", "login", null, "/notes", "http://localhost:5173");
        String state = extractQueryParam(authUrl, "state");

        when(bindingMapper.selectOne(any())).thenReturn(null);
        when(sysUserService.getByEmail("alice@example.com")).thenReturn(null);
        when(sysUserService.getByUsername(any())).thenReturn(null);
        when(sysUserService.save(any(SysUser.class))).thenAnswer(inv -> {
            SysUser u = inv.getArgument(0);
            u.setId(99L);
            return true;
        });
        SysUser saved = new SysUser();
        saved.setId(99L);
        saved.setStatus(1);
        when(sysUserService.getRequiredById(99L)).thenReturn(saved);

        // 模拟攻击者伪造 X-Forwarded-Host: https://evil.example.com
        String redirect = service.handleCallback("google", "auth-code", state, null, "https://evil.example.com");
        assertTrue(redirect.startsWith("/oauth/callback#mode=login&provider=GOOGLE&token="));
        assertFalse(redirect.contains("evil.example.com"));
    }

    private static String extractQueryParam(String url, String key) {
        String query = url.substring(url.indexOf('?') + 1);
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2 && key.equals(kv[0])) {
                return URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("Missing query param: " + key);
    }
}
