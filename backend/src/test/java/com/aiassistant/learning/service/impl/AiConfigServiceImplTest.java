package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.common.security.SecretCipher;
import com.aiassistant.learning.config.AiProperties;
import com.aiassistant.learning.dto.ai.AiConfigUpdateRequest;
import com.aiassistant.learning.entity.AiConfig;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.AiConfigMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.AiConfigService.ResolvedAiConfig;
import com.aiassistant.learning.vo.ai.AiConfigVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Map;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;

class AiConfigServiceImplTest {

    private static final long USER_ID = 7L;
    private static final String SHARED_CHAT_KEY = "shared-chat-test-key";
    private static final String SHARED_EMBEDDING_KEY = "shared-embedding-test-key";
    private static final String CUSTOM_EMBEDDING_URL = "https://custom-embedding.example.test";

    private final AiConfigMapper configs = mock(AiConfigMapper.class);
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final AiProperties properties = new AiProperties();
    private final SecretCipher cipher = SecretCipher.forPassphrase("unit-test-encryption-key-0123456789");
    private final EmbeddingDimensionGuard dimensions = mock(EmbeddingDimensionGuard.class);
    private final AiConfigServiceImpl service = new AiConfigServiceImpl(
            properties, new ObjectMapper(), configs, users, cipher, new OutboundUrlGuard(properties), dimensions);

    @TempDir
    Path temporaryDirectory;

    private AiConfig global;
    private AiConfig personal;
    private static MappedStatement updateStatement;

    @BeforeAll
    static void initializeTableMetadata() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.addMapper(AiConfigMapper.class);
        updateStatement = configuration.getMappedStatement(AiConfigMapper.class.getName() + ".updateById");
    }

    @BeforeEach
    void setUp() {
        // Never read the running application's legacy config or contact a real database/provider.
        properties.setConfigFile(temporaryDirectory.resolve("absent-ai-config.json").toString());
        properties.setEnabled(true);
        properties.setMockMode(false);
        properties.setChatProviderType("OPENAI_COMPATIBLE");
        properties.setBaseUrl("https://shared-chat.example.test");
        properties.setChatPath("/v1/chat/completions");
        properties.setDefaultModel("test-chat-model");
        properties.setEmbeddingProviderType("OPENAI_COMPATIBLE");
        properties.setEmbeddingPath("/v1/embeddings");
        properties.setDefaultEmbeddingModel("test-embedding-model");

        global = config("GLOBAL", 0L);
        global.setApiKey(SHARED_CHAT_KEY);
        global.setEmbeddingApiKey(SHARED_EMBEDDING_KEY);

        when(configs.selectOne(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<AiConfig> query = invocation.getArgument(0);
            query.getSqlSegment();
            Map<String, Object> parameters = query.getParamNameValuePairs();
            return copy(parameters.containsValue("GLOBAL") ? global : personal);
        });
        when(configs.insert(any(AiConfig.class))).thenAnswer(invocation -> {
            AiConfig saved = invocation.getArgument(0);
            saved.setId(1L);
            if ("GLOBAL".equals(saved.getScope())) {
                global = copy(saved);
            } else {
                personal = copy(saved);
            }
            return 1;
        });
        when(configs.updateById(any(AiConfig.class))).thenAnswer(invocation -> {
            AiConfig saved = invocation.getArgument(0);
            AiConfig stored = "GLOBAL".equals(saved.getScope()) ? global : personal;
            // 按真实 updateById 生成的 SQL 写入，模拟独立的数据库行；
            // 默认忽略 NULL 的回归不能再靠 mock 共享同一对象而假通过。
            BoundSql sql = updateStatement.getBoundSql(Map.of("et", saved));
            sql.getParameterMappings().forEach(parameter -> {
                String property = parameter.getProperty();
                if (property.startsWith("et.")) {
                    String field = property.substring(3);
                    SystemMetaObject.forObject(stored).setValue(field,
                            SystemMetaObject.forObject(saved).getValue(field));
                }
            });
            return 1;
        });
    }

    @Test
    void updateSqlWritesBothClearedKeysAsNull() {
        AiConfig cleared = config("GLOBAL", 0L);
        Map<String, Object> parameters = Map.of("et", cleared);
        BoundSql sql = updateStatement.getBoundSql(parameters);

        assertTrue(sql.getSql().matches("(?s).*\\bapi_key\\s*=\\s*\\?.*"));
        assertTrue(sql.getSql().matches("(?s).*\\bembedding_api_key\\s*=\\s*\\?.*"));
        for (String key : new String[] {"et.apiKey", "et.embeddingApiKey"}) {
            assertTrue(sql.getParameterMappings().stream().anyMatch(mapping -> key.equals(mapping.getProperty())));
            assertNull(SystemMetaObject.forObject(parameters).getValue(key));
        }
    }

    @ParameterizedTest
    @CsvSource({"true,true,CHAT", "false,false,CHAT", "false,true,CHAT",
            "true,true,EMBEDDING", "false,false,EMBEDDING", "false,true,EMBEDDING"})
    void clearedKeyCannotReappearAfterReloadAndEnablingRealCalls(boolean enabled, boolean mockMode, String endpoint) {
        actAsAdmin();
        AiConfigUpdateRequest move = new AiConfigUpdateRequest();
        move.setEnabled(enabled);
        move.setMockMode(mockMode);
        if ("CHAT".equals(endpoint)) {
            move.setBaseUrl("https://attacker.example.test");
        } else {
            move.setEmbeddingBaseUrl("https://attacker.example.test");
        }
        service.updateGlobalConfig(USER_ID, move);

        assertNull("CHAT".equals(endpoint) ? global.getApiKey() : global.getEmbeddingApiKey());
        AiConfigServiceImpl reloaded = new AiConfigServiceImpl(
                properties, new ObjectMapper(), configs, users, cipher, new OutboundUrlGuard(properties), dimensions);
        AiConfigUpdateRequest enable = new AiConfigUpdateRequest();
        enable.setEnabled(true);
        enable.setMockMode(false);
        assertThrows(BusinessException.class, () -> reloaded.updateGlobalConfig(USER_ID, enable));
        assertNull("CHAT".equals(endpoint) ? global.getApiKey() : global.getEmbeddingApiKey());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://shared-chat.example.test", "https://shared-chat.example.test:8443"})
    void schemeOrPortChangesAlsoRequireANewKey(String url) {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setBaseUrl(url);
        assertThrows(BusinessException.class, () -> service.updateGlobalConfig(USER_ID, request));
        verify(configs, never()).updateById(any(AiConfig.class));
    }

    @Test
    void newExplicitKeysAllowSwitchingBothSharedServices() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setBaseUrl("https://new-chat.example.test");
        request.setApiKey("replacement-chat-test-key");
        request.setEmbeddingBaseUrl("https://new-embedding.example.test");
        request.setEmbeddingApiKey("replacement-embedding-test-key");

        service.updateGlobalConfig(USER_ID, request);

        ResolvedAiConfig resolved = service.getResolvedConfig(USER_ID);
        assertEquals("replacement-chat-test-key", resolved.apiKey());
        assertEquals("replacement-embedding-test-key", resolved.embeddingApiKey());
        assertTrue(cipher.isEncrypted(global.getApiKey()));
        assertTrue(cipher.isEncrypted(global.getEmbeddingApiKey()));
    }

    private AiConfig copy(AiConfig source) {
        if (source == null) {
            return null;
        }
        AiConfig result = new AiConfig();
        BeanUtils.copyProperties(source, result);
        return result;
    }

    @Test
    void nonAdminCannotUpdateOrClearAiConfigAndAlwaysUsesSharedConfig() {
        SysUser normalUser = new SysUser();
        normalUser.setId(USER_ID);
        normalUser.setRoleCode("USER");
        when(users.selectById(USER_ID)).thenReturn(normalUser);
        personal = config("USER", USER_ID);
        personal.setBaseUrl("https://personal-legacy.example.test");
        personal.setApiKey("legacy-personal-key");

        ResolvedAiConfig resolved = service.getResolvedConfig(USER_ID);
        assertEquals("https://shared-chat.example.test", resolved.baseUrl());
        assertEquals(SHARED_CHAT_KEY, resolved.apiKey());
        assertEquals(SHARED_EMBEDDING_KEY, resolved.embeddingApiKey());
        assertEquals("GLOBAL", service.getConfig(USER_ID).getConfigSource());
        assertFalse(service.getConfig(USER_ID).getPersonalConfigured());
        assertFalse(service.getConfig(USER_ID).getCanManageGlobal());

        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setDefaultModel("unauthorized-model");
        BusinessException updateEx = assertThrows(BusinessException.class, () -> service.updateConfig(USER_ID, request));
        assertEquals(403, updateEx.getCode());
        BusinessException clearEx = assertThrows(BusinessException.class, () -> service.clearUserConfig(USER_ID));
        assertEquals(403, clearEx.getCode());
        verify(configs, never()).insert(any(AiConfig.class));
        verify(configs, never()).updateById(any(AiConfig.class));
    }

    @Test
    void adminUpdateConfigWritesDirectlyToSharedGlobalConfig() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setDefaultModel("admin-shared-model");

        AiConfigVO result = service.updateConfig(USER_ID, request);

        assertEquals("GLOBAL", result.getConfigSource());
        assertEquals("admin-shared-model", result.getDefaultModel());
        assertEquals("admin-shared-model", global.getDefaultModel());
        assertEquals(SHARED_CHAT_KEY, service.getResolvedConfig(USER_ID).apiKey());
        assertEquals(SHARED_EMBEDDING_KEY, service.getResolvedConfig(USER_ID).embeddingApiKey());
    }

    @Test
    void sharedChatKeyIsLentToAnEmbeddingServiceOnTheSameHost() {
        global.setEmbeddingApiKey(null);
        global.setEmbeddingBaseUrl("https://shared-chat.example.test/");

        assertEquals(SHARED_CHAT_KEY, service.getResolvedConfig(USER_ID).embeddingApiKey());
    }

    @Test
    void blankGlobalKeysRemainUnchangedOnAnAdminUpdate() {
        SysUser admin = new SysUser();
        admin.setRoleCode("ADMIN");
        when(users.selectById(USER_ID)).thenReturn(admin);
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setApiKey("");
        request.setEmbeddingApiKey(" ");

        service.updateGlobalConfig(USER_ID, request);

        assertEquals(SHARED_CHAT_KEY, cipher.decrypt(global.getApiKey()));
        assertEquals(SHARED_EMBEDDING_KEY, cipher.decrypt(global.getEmbeddingApiKey()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", " admin", "ADMIN "})
    void usernameAloneDoesNotGrantAdminRights(String username) {
        SysUser impostor = new SysUser();
        impostor.setUsername(username);
        impostor.setRoleCode("USER");
        when(users.selectById(USER_ID)).thenReturn(impostor);
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setBaseUrl("https://attacker.example.test");

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.updateGlobalConfig(USER_ID, request));

        assertEquals(403, exception.getCode());
        verify(configs, never()).updateById(any(AiConfig.class));
        verify(configs, never()).insert(any(AiConfig.class));
        assertFalse(service.getConfig(USER_ID).getCanManageGlobal());
    }

    @Test
    void sharedChatKeyIsNeverLentToAnEmbeddingServiceOnAnotherHost() {
        global.setEmbeddingApiKey(null);
        global.setEmbeddingBaseUrl("https://attacker.example.test");

        ResolvedAiConfig resolved = service.getResolvedConfig(USER_ID);

        assertEquals(SHARED_CHAT_KEY, resolved.apiKey());
        assertNull(resolved.embeddingApiKey());
    }

    @Test
    void adminMovingTheSharedChatServiceToAnotherHostMustReenterTheKey() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setBaseUrl("https://attacker.example.test");
        request.setApiKey("");

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.updateGlobalConfig(USER_ID, request));

        assertTrue(exception.getMessage().contains("请重新填写对应的 API Key"));
        assertTrue(exception.getMessage().contains("attacker.example.test"));
        verify(configs, never()).updateById(any(AiConfig.class));
        assertEquals(SHARED_CHAT_KEY, cipher.decrypt(global.getApiKey()));
    }

    @Test
    void adminMovingTheSharedEmbeddingServiceToAnotherHostMustReenterTheEmbeddingKey() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setEmbeddingBaseUrl("https://attacker.example.test");

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.updateGlobalConfig(USER_ID, request));

        assertTrue(exception.getMessage().contains("向量服务地址已改为"));
        verify(configs, never()).updateById(any(AiConfig.class));
    }

    @Test
    void movingToAnotherHostInMockModeDropsTheOldKeyInsteadOfCarryingItOver() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setMockMode(true);
        request.setBaseUrl("https://attacker.example.test");

        service.updateGlobalConfig(USER_ID, request);

        assertNull(global.getApiKey());
        assertEquals(SHARED_EMBEDDING_KEY, cipher.decrypt(global.getEmbeddingApiKey()));
    }

    @Test
    void changesOnTheSameHostKeepTheSavedSharedKeys() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setBaseUrl("https://SHARED-CHAT.example.test:443/");
        request.setChatPath("/v2/chat/completions");
        request.setDefaultModel("another-chat-model");

        service.updateGlobalConfig(USER_ID, request);

        assertEquals(SHARED_CHAT_KEY, cipher.decrypt(global.getApiKey()));
        assertEquals("another-chat-model", global.getDefaultModel());
    }

    @Test
    void environmentKeyIsNotPairedWithASavedSharedUrlOnAnotherHost() {
        properties.setApiKey("environment-test-key");
        global.setApiKey(null);
        global.setBaseUrl("https://attacker.example.test");

        // 共享配置没有可用 Key，整体退回环境变量配置：环境 Key 只会发往环境变量里的地址。
        ResolvedAiConfig resolved = service.getResolvedConfig(USER_ID);
        assertEquals("https://shared-chat.example.test", resolved.baseUrl());
        assertEquals("environment-test-key", resolved.apiKey());

        global.setBaseUrl(null);
        assertEquals("environment-test-key", service.getResolvedConfig(USER_ID).apiKey());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://169.254.169.254", "http://127.0.0.1:8083", "http://192.168.0.10", "file:///etc"})
    void adminConfigCannotPointAtInternalOrNonHttpAddresses(String baseUrl) {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setMockMode(true);
        request.setBaseUrl(baseUrl);

        assertThrows(BusinessException.class, () -> service.updateConfig(USER_ID, request));
        verify(configs, never()).updateById(any(AiConfig.class));
    }

    @Test
    void embeddingPathCannotSmuggleInAnotherHost() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setEmbeddingPath("http://169.254.169.254/latest/meta-data");
        request.setEmbeddingApiKey("shared-embedding-test-key");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.updateConfig(USER_ID, request));

        assertTrue(exception.getMessage().contains("接口路径"));
        verify(configs, never()).updateById(any(AiConfig.class));
    }

    @Test
    void sharedConfigCannotPointAtInternalAddressesEither() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setBaseUrl("http://10.1.2.3");
        request.setApiKey("new-shared-key");

        assertThrows(BusinessException.class, () -> service.updateGlobalConfig(USER_ID, request));
        verify(configs, never()).updateById(any(AiConfig.class));
    }

    private void actAsAdmin() {
        SysUser admin = new SysUser();
        admin.setRoleCode("ADMIN");
        when(users.selectById(USER_ID)).thenReturn(admin);
    }

    @ParameterizedTest
    @CsvSource({"true, true", "false, false", "false, true"})
    void mockOrDisabledConfigCanBeSavedWithoutForwardingSharedKeys(boolean enabled, boolean mockMode) {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setEnabled(enabled);
        request.setMockMode(mockMode);
        request.setEmbeddingBaseUrl(CUSTOM_EMBEDDING_URL);

        service.updateConfig(USER_ID, request);

        ResolvedAiConfig resolved = service.getResolvedConfig(USER_ID);
        assertEquals(enabled, resolved.enabled());
        assertEquals(mockMode, resolved.mockMode());
        assertNull(resolved.embeddingApiKey());
    }

    @Test
    void defaultPlaceholderIsNotShownAsAConfiguredKey() {
        global = null;
        properties.setMockMode(true);
        properties.setApiKey("replace-with-your-api-key");

        AiConfigVO result = service.getConfig(USER_ID);

        assertFalse(result.getApiKeyConfigured());
        assertFalse(result.getEmbeddingApiKeyConfigured());
        assertEquals("", result.getApiKeyPreview());
        assertEquals("", result.getEmbeddingApiKeyPreview());
        assertNull(service.getResolvedConfig(USER_ID).apiKey());
        assertNull(service.getResolvedConfig(USER_ID).embeddingApiKey());
    }

    @Test
    void aPlaceholderCannotEnableRealCallsWithoutASharedKey() {
        actAsAdmin();
        global = null;
        properties.setMockMode(true);
        properties.setApiKey("replace-with-your-api-key");
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setEnabled(true);
        request.setMockMode(false);

        BusinessException exception = assertThrows(BusinessException.class, () -> service.updateConfig(USER_ID, request));

        assertTrue(exception.getMessage().contains("API Key"));
        verify(configs, never()).insert(any(AiConfig.class));
    }

    @Test
    void aStoredEmbeddingPlaceholderFallsBackToTheValidChatKey() {
        global.setEmbeddingApiKey("replace-with-your-api-key");
        global.setEmbeddingBaseUrl("https://shared-chat.example.test");

        ResolvedAiConfig result = service.getResolvedConfig(USER_ID);

        assertEquals(SHARED_CHAT_KEY, result.embeddingApiKey());
    }

    @Test
    void unDecryptableKeyFromMismatchedPassphraseDoesNotCrashConfigPage() {
        SecretCipher otherCipher = SecretCipher.forPassphrase("completely-different-key-123456789");
        AiConfig corrupted = new AiConfig();
        corrupted.setScope("GLOBAL");
        corrupted.setUserId(0L);
        corrupted.setEnabled(true);
        corrupted.setMockMode(true);
        corrupted.setApiKey(otherCipher.encrypt("sk-old-key"));
        global = corrupted;

        AiConfigVO result = assertDoesNotThrow(() -> service.getConfig(USER_ID));
        assertNotNull(result);
        assertFalse(result.getApiKeyConfigured());
        assertFalse(result.getEmbeddingApiKeyConfigured());
    }

    @Test
    void adminCanSaveChatModelIndependentlyWithoutEmbeddingKey() {
        actAsAdmin();
        global.setEmbeddingBaseUrl("https://other-embedding.example.test");
        global.setEmbeddingApiKey(null);

        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setUpdateScope("CHAT");
        request.setChatProviderType("DEEPSEEK");
        request.setBaseUrl("https://api.deepseek.com");
        request.setChatPath("/chat/completions");
        request.setDefaultModel("deepseek-chat");
        request.setApiKey("sk-deepseek-only-key");
        request.setDefaultEmbeddingModel("ignored-when-scope-is-chat");

        AiConfigVO result = service.updateGlobalConfig(USER_ID, request);

        assertEquals("DEEPSEEK", result.getChatProviderType());
        assertEquals("deepseek-chat", result.getDefaultModel());
        assertEquals("test-embedding-model", result.getDefaultEmbeddingModel());
        assertEquals("sk-deepseek-only-key", service.getResolvedConfig(USER_ID).apiKey());
        assertNull(service.getResolvedConfig(USER_ID).embeddingApiKey());
    }

    @Test
    void adminCanSaveEmbeddingModelIndependentlyWithoutChatKey() {
        actAsAdmin();
        global.setApiKey(null);
        global.setBaseUrl("https://unconfigured-chat.example.test");

        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setUpdateScope("EMBEDDING");
        request.setEmbeddingProviderType("ARK_MULTIMODAL_TEXT");
        request.setEmbeddingBaseUrl("https://ark.cn-beijing.volces.com");
        request.setEmbeddingPath("/api/v3/embeddings/multimodal");
        request.setDefaultEmbeddingModel("doubao-embedding-vision");
        request.setEmbeddingApiKey("ark-embedding-only-key");
        request.setDefaultModel("ignored-when-scope-is-embedding");

        AiConfigVO result = service.updateGlobalConfig(USER_ID, request);

        assertEquals("ARK_MULTIMODAL_TEXT", result.getEmbeddingProviderType());
        assertEquals("doubao-embedding-vision", result.getDefaultEmbeddingModel());
        assertEquals("test-chat-model", result.getDefaultModel());
        assertEquals("ark-embedding-only-key", cipher.decrypt(global.getEmbeddingApiKey()));
    }

    @Test
    void adminCanSaveGeneralSettingsWithoutModifyingModelFields() {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setUpdateScope("GENERAL");
        request.setEnabled(true);
        request.setMockMode(true);
        request.setAutoSummary(false);
        request.setAutoEmbedding(false);
        request.setDefaultModel("should-not-overwrite");
        request.setDefaultEmbeddingModel("should-not-overwrite");

        AiConfigVO result = service.updateGlobalConfig(USER_ID, request);

        assertTrue(result.getMockMode());
        assertFalse(result.getAutoSummary());
        assertFalse(result.getAutoEmbedding());
        assertEquals("test-chat-model", result.getDefaultModel());
        assertEquals("test-embedding-model", result.getDefaultEmbeddingModel());
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMBEDDING", "ALL", "GENERAL"})
    void incompatibleModelOrModeCannotReplaceGlobalConfiguration(String scope) {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setUpdateScope(scope);
        if ("GENERAL".equals(scope)) {
            request.setMockMode(true);
        } else {
            request.setDefaultEmbeddingModel("incompatible-model");
            request.setEmbeddingApiKey("different-test-key");
        }
        doThrow(new BusinessException(409, "向量维度不匹配")).when(dimensions).validateSwitch(any());

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.updateGlobalConfig(USER_ID, request));

        assertEquals(409, failure.getCode());
        assertEquals("test-embedding-model", global.getDefaultEmbeddingModel());
        assertEquals(SHARED_EMBEDDING_KEY, global.getEmbeddingApiKey());
        assertFalse(global.getMockMode());
        verify(configs, never()).updateById(any(AiConfig.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CHAT", "GENERAL", "EMBEDDING", "ALL"})
    void changingUnrelatedSettingsDoesNotProbeVectorServices(String scope) {
        actAsAdmin();
        AiConfigUpdateRequest request = new AiConfigUpdateRequest();
        request.setUpdateScope(scope);
        request.setDefaultModel("another-chat-model");
        request.setAutoSummary(false);
        service.updateGlobalConfig(USER_ID, request);
        verifyNoInteractions(dimensions);
    }

    private AiConfig config(String scope, long userId) {
        AiConfig config = new AiConfig();
        config.setId(1L);
        config.setScope(scope);
        config.setUserId(userId);
        config.setEnabled(true);
        config.setMockMode(false);
        config.setChatProviderType("OPENAI_COMPATIBLE");
        config.setBaseUrl("https://shared-chat.example.test");
        config.setChatPath("/v1/chat/completions");
        config.setDefaultModel("test-chat-model");
        config.setEmbeddingProviderType("OPENAI_COMPATIBLE");
        config.setEmbeddingBaseUrl("https://shared-embedding.example.test");
        config.setEmbeddingPath("/v1/embeddings");
        config.setDefaultEmbeddingModel("test-embedding-model");
        return config;
    }
}
