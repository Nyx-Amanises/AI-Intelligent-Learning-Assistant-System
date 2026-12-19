package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.util.ApiKeyMasker;
import com.aiassistant.learning.entity.AiUsageLog;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.AiUsageLogMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.vo.ai.AiUsageLogVO;
import com.aiassistant.learning.vo.ai.AiUsageOverviewVO;
import com.aiassistant.learning.vo.ai.AiUserUsageVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AiModelProfileAndUsageTest {

    @BeforeAll
    static void initMeta() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "ai-usage-test"), AiUsageLog.class);
    }

    @Test
    void apiKeyMaskerShowsHeadAndTailWithoutExposingPlaintextOrAllStars() {
        String key = "sk-12ab34567890abcdef89cd";
        String masked = ApiKeyMasker.mask(key);
        assertEquals("sk-12ab••••••89cd", masked);
        assertFalse(masked.contains("34567890"));
        assertFalse(masked.matches("[*•]+"));

        String shortKey = "ab1234cd";
        String maskedShort = ApiKeyMasker.mask(shortKey);
        assertEquals("ab••••cd", maskedShort);

        assertEquals("", ApiKeyMasker.mask("   "));
    }

    @Test
    void usageAnalyticsComputesKpisModelAndSceneBreakdown() {
        AiUsageLogMapper mapper = mock(AiUsageLogMapper.class);
        AiUsageAnalyticsServiceImpl service = new AiUsageAnalyticsServiceImpl(mapper);

        LocalDateTime now = LocalDateTime.now();
        AiUsageLog log1 = entry(1L, "CHAT", AiUsageContext.SCENE_ASSISTANT_CHAT, "deepseek-chat", "SUCCESS",
                1200, 800, 300, new BigDecimal("0.001200"), 900, now.minusHours(2));
        AiUsageLog log2 = entry(2L, "CHAT", AiUsageContext.SCENE_SUMMARY, "deepseek-chat", "FAILED",
                500, 0, 0, BigDecimal.ZERO, 300, now.minusHours(1));
        AiUsageLog log3 = entry(3L, "EMBEDDING", AiUsageContext.SCENE_EMBEDDING, "text-embedding-3-small", "SUCCESS",
                4000, 0, 0, new BigDecimal("0.000080"), 150, now.minusMinutes(10));

        when(mapper.selectList(any())).thenReturn(List.of(log1, log2, log3));

        AiUsageOverviewVO overview = service.getOverview(7, null, null, null, null, null, null);
        assertEquals(3L, overview.getTotalCalls());
        assertEquals(2L, overview.getSuccessCalls());
        assertEquals(1L, overview.getFailedCalls());
        assertEquals(66.67, overview.getSuccessRate());
        assertEquals(6500L, overview.getTotalTokens());
        assertEquals(5700L, overview.getInputTokens());
        assertEquals(800L, overview.getOutputTokens());
        assertEquals(300L, overview.getCachedTokens());
        assertEquals(0, new BigDecimal("0.001280").compareTo(overview.getEstimatedCost()));
        assertEquals(450.0, overview.getAvgLatencyMs());
        assertEquals(2, overview.getByModel().size());
        assertEquals("text-embedding-3-small", overview.getByModel().get(0).getModelName());
        assertEquals(3, overview.getByScene().size());
        assertTrue(overview.getBuckets().size() >= 7);
    }

    @Test
    void userUsageAnalyticsAggregatesSortsFiltersAndEnrichesLogsByUser() {
        AiUsageLogMapper usageMapper = mock(AiUsageLogMapper.class);
        SysUserMapper userMapper = mock(SysUserMapper.class);
        AiUsageAnalyticsServiceImpl service = new AiUsageAnalyticsServiceImpl(usageMapper, userMapper);

        LocalDateTime now = LocalDateTime.now();
        AiUsageLog u1a = entry(1L, "CHAT", AiUsageContext.SCENE_ASSISTANT_CHAT, "deepseek-chat", "SUCCESS",
                2000, 1000, 400, new BigDecimal("0.002000"), 1000, now.minusHours(3));
        u1a.setUserId(10L);
        AiUsageLog u1b = entry(2L, "CHAT", AiUsageContext.SCENE_SUMMARY, "deepseek-chat", "SUCCESS",
                3000, 1500, 200, new BigDecimal("0.003000"), 800, now.minusHours(1));
        u1b.setUserId(10L);
        AiUsageLog u2a = entry(3L, "EMBEDDING", AiUsageContext.SCENE_EMBEDDING, "text-embedding-3-small", "SUCCESS",
                12000, 0, 0, new BigDecimal("0.000240"), 200, now.minusMinutes(20));
        u2a.setUserId(20L);
        when(usageMapper.selectList(any())).thenReturn(List.of(u1a, u1b, u2a));

        SysUser alice = new SysUser();
        alice.setId(10L);
        alice.setUsername("alice");
        alice.setNickname("爱丽丝");
        alice.setEmail("alice@edu.cn");
        alice.setRoleCode("USER");
        alice.setStatus(1);

        SysUser bob = new SysUser();
        bob.setId(20L);
        bob.setUsername("bob");
        bob.setNickname("鲍勃");
        bob.setEmail("bob@edu.cn");
        bob.setRoleCode("USER");
        bob.setStatus(1);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(alice, bob));

        // 1. 按 Token 降序：bob(12000) 排在 alice(7500) 前面
        PageVO<AiUserUsageVO> byTokens = service.pageUserUsage(
                1, 10, 7, null, null, null, null, null, null, null, "tokens");
        assertEquals(2L, byTokens.getTotal());
        assertEquals("bob", byTokens.getRecords().get(0).getUsername());
        assertEquals(12000L, byTokens.getRecords().get(0).getTotalTokens());
        assertEquals("alice", byTokens.getRecords().get(1).getUsername());
        assertEquals(7500L, byTokens.getRecords().get(1).getTotalTokens());
        assertEquals(600L, byTokens.getRecords().get(1).getCachedTokens());

        // 2. 按费用降序：alice($0.005) 排在 bob($0.00024) 前面
        PageVO<AiUserUsageVO> byCost = service.pageUserUsage(
                1, 10, 7, null, null, null, null, null, null, null, "cost");
        assertEquals("alice", byCost.getRecords().get(0).getUsername());
        assertEquals(0, new BigDecimal("0.005000").compareTo(byCost.getRecords().get(0).getEstimatedCost()));

        // 3. 按关键词搜索昵称仅返回匹配用户
        PageVO<AiUserUsageVO> filtered = service.pageUserUsage(
                1, 10, 7, null, null, null, null, null, null, "爱丽丝", "tokens");
        assertEquals(1L, filtered.getTotal());
        assertEquals(10L, filtered.getRecords().get(0).getUserId());

        // 4. 分页日志回填用户名与昵称
        Page<AiUsageLog> mockPage = new Page<>(1, 15, 1);
        mockPage.setRecords(List.of(u1a));
        when(usageMapper.selectPage(any(), any())).thenReturn(mockPage);
        PageVO<AiUsageLogVO> logs = service.pageLogs(
                1, 15, 7, null, null, null, null, null, null, null, 10L);
        assertEquals(1, logs.getRecords().size());
        assertEquals("alice", logs.getRecords().get(0).getUsername());
        assertEquals("爱丽丝", logs.getRecords().get(0).getNickname());
    }

    private AiUsageLog entry(
            Long id, String callType, String scene, String model, String status,
            int inTok, int outTok, int cached, BigDecimal cost, int latency, LocalDateTime at
    ) {
        AiUsageLog l = new AiUsageLog();
        l.setId(id);
        l.setCallType(callType);
        l.setBizScene(scene);
        l.setModelName(model);
        l.setStatus(status);
        l.setInputTokens(inTok);
        l.setOutputTokens(outTok);
        l.setCachedTokens(cached);
        l.setTotalTokens(inTok + outTok);
        l.setEstimatedCost(cost);
        l.setLatencyMs(latency);
        l.setCreatedAt(at);
        return l;
    }
}
