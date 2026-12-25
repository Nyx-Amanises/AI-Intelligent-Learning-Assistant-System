package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.AiUsageLogMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class AiUsageAnalyticsServiceImplTest {

    private final AiUsageLogMapper usageLogMapper = mock(AiUsageLogMapper.class);
    private final SysUserMapper userMapper = mock(SysUserMapper.class);
    private final AiUsageAnalyticsServiceImpl service = new AiUsageAnalyticsServiceImpl(usageLogMapper, userMapper);

    @Test
    void getOverviewBuildsSummaryAndBreakdownsFromSqlAggregates() {
        when(usageLogMapper.selectDistinctModelsInWindow(any(), any())).thenReturn(List.of("gpt-4o-mini"));

        AiUsageLogMapper.UsageAggregateRow summary = new AiUsageLogMapper.UsageAggregateRow();
        summary.setCalls(10L);
        summary.setSuccessCalls(9L);
        summary.setInputTokens(4000L);
        summary.setOutputTokens(1000L);
        summary.setCachedTokens(500L);
        summary.setTotalTokens(5000L);
        summary.setLatencySum(12000L);
        summary.setEstimatedCost(new BigDecimal("0.015000"));
        when(usageLogMapper.aggregateSummary(any(), any(), any(), any(), any(), any())).thenReturn(summary);
        when(usageLogMapper.aggregateByTimeBucket(any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of());

        AiUsageLogMapper.UsageAggregateRow modelRow = new AiUsageLogMapper.UsageAggregateRow();
        modelRow.setGroupKey("gpt-4o-mini");
        modelRow.setExtraKey("CHAT");
        modelRow.setCalls(10L);
        modelRow.setSuccessCalls(9L);
        modelRow.setTotalTokens(5000L);
        modelRow.setInputTokens(4000L);
        modelRow.setOutputTokens(1000L);
        modelRow.setLatencySum(12000L);
        modelRow.setEstimatedCost(new BigDecimal("0.015000"));
        when(usageLogMapper.aggregateByModel(any(), any(), any(), any(), any(), any())).thenReturn(List.of(modelRow));

        AiUsageLogMapper.UsageAggregateRow sceneRow = new AiUsageLogMapper.UsageAggregateRow();
        sceneRow.setGroupKey("SUMMARY");
        sceneRow.setCalls(10L);
        sceneRow.setSuccessCalls(9L);
        sceneRow.setTotalTokens(5000L);
        sceneRow.setLatencySum(12000L);
        sceneRow.setEstimatedCost(new BigDecimal("0.015000"));
        when(usageLogMapper.aggregateByScene(any(), any(), any(), any(), any(), any())).thenReturn(List.of(sceneRow));

        var overview = service.getOverview(7, null, null, null, null, null, null);
        assertEquals(10L, overview.getTotalCalls());
        assertEquals(9L, overview.getSuccessCalls());
        assertEquals(1L, overview.getFailedCalls());
        assertEquals(90.0, overview.getSuccessRate());
        assertEquals(5000L, overview.getTotalTokens());
        assertEquals(1, overview.getByModel().size());
        assertEquals("gpt-4o-mini", overview.getByModel().get(0).getModelName());
        assertEquals(1, overview.getByScene().size());
        assertEquals("SUMMARY", overview.getByScene().get(0).getBizScene());
    }

    @Test
    void pageUserUsageResolvesTopModelTopSceneAndUserInfoFromSqlAggregates() {
        AiUsageLogMapper.UserUsageAggregateRow row = new AiUsageLogMapper.UserUsageAggregateRow();
        row.setUserId(7L);
        row.setCalls(5L);
        row.setSuccessCalls(5L);
        row.setTotalTokens(3200L);
        row.setInputTokens(2000L);
        row.setOutputTokens(1200L);
        row.setLatencySum(5000L);
        row.setEstimatedCost(new BigDecimal("0.008000"));
        row.setLastCallAt(LocalDateTime.of(2026, 12, 25, 18, 0));
        when(usageLogMapper.aggregateByUser(any(), any(), any(), any(), any(), any())).thenReturn(List.of(row));

        AiUsageLogMapper.UserDimensionWeightRow m = new AiUsageLogMapper.UserDimensionWeightRow();
        m.setUserId(7L);
        m.setGroupKey("deepseek-chat");
        m.setWeight(3200L);
        when(usageLogMapper.aggregateUserModelWeights(any(), any(), any(), any(), any(), any())).thenReturn(List.of(m));

        AiUsageLogMapper.UserDimensionWeightRow s = new AiUsageLogMapper.UserDimensionWeightRow();
        s.setUserId(7L);
        s.setGroupKey("ASSISTANT_CHAT");
        s.setWeight(5L);
        when(usageLogMapper.aggregateUserSceneWeights(any(), any(), any(), any(), any(), any())).thenReturn(List.of(s));

        SysUser user = new SysUser();
        user.setId(7L);
        user.setUsername("bob");
        user.setNickname("Bob");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user));

        var page = service.pageUserUsage(1, 15, 7, null, null, null, null, null, null, null, "tokens");
        assertEquals(1, page.getRecords().size());
        assertEquals("bob", page.getRecords().get(0).getUsername());
        assertEquals("deepseek-chat", page.getRecords().get(0).getTopModel());
        assertEquals("ASSISTANT_CHAT", page.getRecords().get(0).getTopScene());
    }
}
