package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.util.ApiKeyMasker;
import com.aiassistant.learning.entity.AiUsageLog;
import com.aiassistant.learning.mapper.AiUsageLogMapper;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.vo.ai.AiUsageOverviewVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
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
