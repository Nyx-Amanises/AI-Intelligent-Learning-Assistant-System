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
    void pageLogsAcceptsPageContainingOnlySystemCalls() {
        AiUsageLogMapper mapper = mock(AiUsageLogMapper.class);
        var service = new AiUsageAnalyticsServiceImpl(mapper, mock(SysUserMapper.class));
        Page<AiUsageLog> page = new Page<>(1, 15, 1);
        AiUsageLog call = new AiUsageLog();
        call.setBizScene("EMBEDDING");
        page.setRecords(List.of(call));
        when(mapper.selectPage(any(), any())).thenReturn(page);

        var logs = service.pageLogs(1, 15, 7, null, null, null, null, null, null, null, 0L);

        assertEquals("system", logs.getRecords().get(0).getUsername());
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

        when(mapper.selectDistinctModelsInWindow(any(), any()))
                .thenReturn(List.of("deepseek-chat", "text-embedding-3-small"));
        when(mapper.aggregateSummary(any(), any(), any(), any(), any(), any()))
                .thenReturn(aggRow(null, null, 3, 2, 5700, 800, 300, 6500, 1350, "0.001280"));
        when(mapper.aggregateByTimeBucket(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of());
        when(mapper.aggregateByModel(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(
                        aggRow("deepseek-chat", "CHAT", 2, 1, 1700, 800, 300, 2500, 1200, "0.001200"),
                        aggRow("text-embedding-3-small", "EMBEDDING", 1, 1, 4000, 0, 0, 4000, 150, "0.000080")
                ));
        when(mapper.aggregateByScene(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(
                        aggRow(AiUsageContext.SCENE_ASSISTANT_CHAT, null, 1, 1, 1200, 800, 300, 2000, 900, "0.001200"),
                        aggRow(AiUsageContext.SCENE_SUMMARY, null, 1, 0, 500, 0, 0, 500, 300, "0"),
                        aggRow(AiUsageContext.SCENE_EMBEDDING, null, 1, 1, 4000, 0, 0, 4000, 150, "0.000080")
                ));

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

        when(usageMapper.aggregateByUser(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(
                        userAggRow(10L, 2, 2, 5000, 2500, 600, 7500, 1800, "0.005000", now.minusHours(1)),
                        userAggRow(20L, 1, 1, 12000, 0, 0, 12000, 200, "0.000240", now.minusMinutes(20))
                ));
        when(usageMapper.aggregateUserModelWeights(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(
                        dimRow(10L, "deepseek-chat", 7500L),
                        dimRow(20L, "text-embedding-3-small", 12000L)
                ));
        when(usageMapper.aggregateUserSceneWeights(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(
                        dimRow(10L, AiUsageContext.SCENE_ASSISTANT_CHAT, 1L),
                        dimRow(20L, AiUsageContext.SCENE_EMBEDDING, 1L)
                ));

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

    private static AiUsageLogMapper.UsageAggregateRow aggRow(
            String groupKey, String extraKey, long calls, long successCalls,
            long input, long output, long cached, long total, long latency, String cost
    ) {
        AiUsageLogMapper.UsageAggregateRow row = new AiUsageLogMapper.UsageAggregateRow();
        row.setGroupKey(groupKey);
        row.setExtraKey(extraKey);
        row.setCalls(calls);
        row.setSuccessCalls(successCalls);
        row.setInputTokens(input);
        row.setOutputTokens(output);
        row.setCachedTokens(cached);
        row.setTotalTokens(total);
        row.setLatencySum(latency);
        row.setEstimatedCost(new BigDecimal(cost));
        return row;
    }

    private static AiUsageLogMapper.UserUsageAggregateRow userAggRow(
            Long userId, long calls, long successCalls, long input, long output, long cached,
            long total, long latency, String cost, LocalDateTime lastCallAt
    ) {
        AiUsageLogMapper.UserUsageAggregateRow row = new AiUsageLogMapper.UserUsageAggregateRow();
        row.setUserId(userId);
        row.setCalls(calls);
        row.setSuccessCalls(successCalls);
        row.setInputTokens(input);
        row.setOutputTokens(output);
        row.setCachedTokens(cached);
        row.setTotalTokens(total);
        row.setLatencySum(latency);
        row.setEstimatedCost(new BigDecimal(cost));
        row.setLastCallAt(lastCallAt);
        return row;
    }

    private static AiUsageLogMapper.UserDimensionWeightRow dimRow(Long userId, String groupKey, long weight) {
        AiUsageLogMapper.UserDimensionWeightRow row = new AiUsageLogMapper.UserDimensionWeightRow();
        row.setUserId(userId);
        row.setGroupKey(groupKey);
        row.setWeight(weight);
        return row;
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
