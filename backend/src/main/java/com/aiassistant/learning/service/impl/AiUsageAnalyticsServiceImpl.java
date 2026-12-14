package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.AiUsageLog;
import com.aiassistant.learning.mapper.AiUsageLogMapper;
import com.aiassistant.learning.service.AiUsageAnalyticsService;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.vo.ai.AiUsageLogVO;
import com.aiassistant.learning.vo.ai.AiUsageOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 全站真实 AI 调用用量统计与分页日志查询实现。
 */
@Service
public class AiUsageAnalyticsServiceImpl implements AiUsageAnalyticsService {

    private static final DateTimeFormatter HOUR_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH");
    private static final DateTimeFormatter HOUR_LABEL_FMT = DateTimeFormatter.ofPattern("MM-dd HH:00");
    private static final DateTimeFormatter DAY_KEY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DAY_LABEL_FMT = DateTimeFormatter.ofPattern("MM-dd");

    private final AiUsageLogMapper usageLogMapper;

    public AiUsageAnalyticsServiceImpl(AiUsageLogMapper usageLogMapper) {
        this.usageLogMapper = usageLogMapper;
    }

    @Override
    public AiUsageOverviewVO getOverview(
            Integer days,
            String startDate,
            String endDate,
            String modelName,
            String bizScene,
            String callType,
            String status
    ) {
        TimeWindow window = resolveWindow(days, startDate, endDate);
        boolean hourly = Duration.between(window.start(), window.end()).toHours() <= 48;

        List<AiUsageLog> logs = usageLogMapper.selectList(buildFilterWrapper(
                window, modelName, bizScene, callType, status, null));

        // 收集当前窗口内出现过的全部模型名（不受 modelName 自身过滤影响），供筛选下拉框展示。
        List<String> availableModels = usageLogMapper.selectList(new LambdaQueryWrapper<AiUsageLog>()
                        .select(AiUsageLog::getModelName)
                        .ge(AiUsageLog::getCreatedAt, window.start())
                        .le(AiUsageLog::getCreatedAt, window.end()))
                .stream()
                .map(AiUsageLog::getModelName)
                .filter(StringUtils::hasText)
                .distinct()
                .sorted()
                .toList();

        long totalCalls = logs.size();
        long successCalls = 0;
        long failedCalls = 0;
        long totalTokens = 0;
        long inputTokens = 0;
        long outputTokens = 0;
        long cachedTokens = 0;
        long totalLatency = 0;
        BigDecimal totalCost = BigDecimal.ZERO;

        Map<String, BucketAcc> bucketMap = initBuckets(window, hourly);
        Map<String, GroupAcc> modelMap = new LinkedHashMap<>();
        Map<String, GroupAcc> sceneMap = new LinkedHashMap<>();

        for (AiUsageLog item : logs) {
            boolean ok = "SUCCESS".equalsIgnoreCase(item.getStatus());
            if (ok) successCalls++;
            else failedCalls++;

            int inTok = safeInt(item.getInputTokens());
            int outTok = safeInt(item.getOutputTokens());
            int cached = safeInt(item.getCachedTokens());
            int totTok = safeInt(item.getTotalTokens());
            if (totTok == 0 && (inTok > 0 || outTok > 0)) totTok = inTok + outTok;
            int latency = safeInt(item.getLatencyMs());
            BigDecimal cost = item.getEstimatedCost() == null ? BigDecimal.ZERO : item.getEstimatedCost();

            inputTokens += inTok;
            outputTokens += outTok;
            cachedTokens += cached;
            totalTokens += totTok;
            totalLatency += latency;
            totalCost = totalCost.add(cost);

            if (item.getCreatedAt() != null) {
                String bKey = hourly ? item.getCreatedAt().format(HOUR_KEY_FMT) : item.getCreatedAt().format(DAY_KEY_FMT);
                BucketAcc acc = bucketMap.get(bKey);
                if (acc != null) {
                    acc.add(ok, inTok, outTok, totTok, latency, cost);
                }
            }

            String mKey = StringUtils.hasText(item.getModelName()) ? item.getModelName() : "unknown";
            modelMap.computeIfAbsent(mKey, k -> new GroupAcc(k, item.getCallType()))
                    .add(ok, inTok, outTok, totTok, latency, cost);

            String sKey = StringUtils.hasText(item.getBizScene()) ? item.getBizScene() : AiUsageContext.SCENE_OTHER;
            sceneMap.computeIfAbsent(sKey, k -> new GroupAcc(k, null))
                    .add(ok, inTok, outTok, totTok, latency, cost);
        }

        double minutes = Math.max(1.0, Duration.between(window.start(), window.end()).toMinutes());
        double successRate = totalCalls == 0 ? 100.0 : round2(successCalls * 100.0 / totalCalls);
        double avgLatencyMs = totalCalls == 0 ? 0.0 : round1(totalLatency * 1.0 / totalCalls);
        double avgRpm = round2(totalCalls / minutes);
        double avgTpm = round1(totalTokens / minutes);

        List<AiUsageOverviewVO.TrendBucket> buckets = bucketMap.values().stream()
                .map(BucketAcc::toVO)
                .toList();

        List<AiUsageOverviewVO.ModelBreakdown> byModel = modelMap.values().stream()
                .sorted(Comparator.comparingLong((GroupAcc g) -> g.totalTokens).reversed()
                        .thenComparing(Comparator.comparingLong((GroupAcc g) -> g.calls).reversed()))
                .map(g -> AiUsageOverviewVO.ModelBreakdown.builder()
                        .modelName(g.key)
                        .callType(g.extra == null ? "CHAT" : g.extra)
                        .calls(g.calls)
                        .totalTokens(g.totalTokens)
                        .inputTokens(g.inputTokens)
                        .outputTokens(g.outputTokens)
                        .estimatedCost(g.cost.setScale(6, RoundingMode.HALF_UP))
                        .avgLatencyMs(g.calls == 0 ? 0.0 : round1(g.latencySum * 1.0 / g.calls))
                        .successRate(g.calls == 0 ? 100.0 : round2(g.successCalls * 100.0 / g.calls))
                        .build())
                .toList();

        List<AiUsageOverviewVO.SceneBreakdown> byScene = sceneMap.values().stream()
                .sorted(Comparator.comparingLong((GroupAcc g) -> g.calls).reversed())
                .map(g -> AiUsageOverviewVO.SceneBreakdown.builder()
                        .bizScene(g.key)
                        .sceneLabel(AiUsageContext.labelOf(g.key))
                        .calls(g.calls)
                        .totalTokens(g.totalTokens)
                        .estimatedCost(g.cost.setScale(6, RoundingMode.HALF_UP))
                        .avgLatencyMs(g.calls == 0 ? 0.0 : round1(g.latencySum * 1.0 / g.calls))
                        .successRate(g.calls == 0 ? 100.0 : round2(g.successCalls * 100.0 / g.calls))
                        .build())
                .toList();

        return AiUsageOverviewVO.builder()
                .totalCalls(totalCalls)
                .successCalls(successCalls)
                .failedCalls(failedCalls)
                .successRate(successRate)
                .totalTokens(totalTokens)
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .cachedTokens(cachedTokens)
                .estimatedCost(totalCost.setScale(6, RoundingMode.HALF_UP))
                .avgLatencyMs(avgLatencyMs)
                .avgRpm(avgRpm)
                .avgTpm(avgTpm)
                .granularity(hourly ? "HOUR" : "DAY")
                .buckets(buckets)
                .byModel(byModel)
                .byScene(byScene)
                .availableModels(availableModels)
                .build();
    }

    @Override
    public PageVO<AiUsageLogVO> pageLogs(
            long current,
            long size,
            Integer days,
            String startDate,
            String endDate,
            String modelName,
            String bizScene,
            String callType,
            String status,
            String keyword
    ) {
        long safeCurrent = Math.max(1L, current);
        long safeSize = Math.min(100L, Math.max(1L, size));
        TimeWindow window = resolveWindow(days, startDate, endDate);

        Page<AiUsageLog> page = usageLogMapper.selectPage(
                new Page<>(safeCurrent, safeSize),
                buildFilterWrapper(window, modelName, bizScene, callType, status, keyword)
                        .orderByDesc(AiUsageLog::getCreatedAt)
                        .orderByDesc(AiUsageLog::getId)
        );
        List<AiUsageLogVO> records = page.getRecords().stream().map(this::toLogVO).toList();
        return PageVO.<AiUsageLogVO>builder()
                .current(page.getCurrent())
                .size(page.getSize())
                .total(page.getTotal())
                .pages(page.getPages())
                .records(records)
                .build();
    }

    private LambdaQueryWrapper<AiUsageLog> buildFilterWrapper(
            TimeWindow window,
            String modelName,
            String bizScene,
            String callType,
            String status,
            String keyword
    ) {
        LambdaQueryWrapper<AiUsageLog> wrapper = new LambdaQueryWrapper<AiUsageLog>()
                .ge(AiUsageLog::getCreatedAt, window.start())
                .le(AiUsageLog::getCreatedAt, window.end());
        if (StringUtils.hasText(modelName)) {
            wrapper.eq(AiUsageLog::getModelName, modelName.trim());
        }
        if (StringUtils.hasText(bizScene)) {
            wrapper.eq(AiUsageLog::getBizScene, bizScene.trim().toUpperCase(Locale.ROOT));
        }
        if (StringUtils.hasText(callType)) {
            wrapper.eq(AiUsageLog::getCallType, callType.trim().toUpperCase(Locale.ROOT));
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(AiUsageLog::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(q -> q.like(AiUsageLog::getModelName, kw)
                    .or().like(AiUsageLog::getProfileName, kw)
                    .or().like(AiUsageLog::getErrorMessage, kw));
        }
        return wrapper;
    }

    private AiUsageLogVO toLogVO(AiUsageLog item) {
        return AiUsageLogVO.builder()
                .id(item.getId())
                .userId(item.getUserId())
                .profileId(item.getProfileId())
                .profileName(item.getProfileName())
                .callType(item.getCallType())
                .bizScene(item.getBizScene())
                .sceneLabel(AiUsageContext.labelOf(item.getBizScene()))
                .providerType(item.getProviderType())
                .modelName(item.getModelName())
                .status(item.getStatus())
                .inputTokens(safeInt(item.getInputTokens()))
                .outputTokens(safeInt(item.getOutputTokens()))
                .cachedTokens(safeInt(item.getCachedTokens()))
                .totalTokens(safeInt(item.getTotalTokens()))
                .estimatedCost(item.getEstimatedCost() == null ? BigDecimal.ZERO : item.getEstimatedCost())
                .latencyMs(safeInt(item.getLatencyMs()))
                .httpStatus(item.getHttpStatus())
                .errorMessage(item.getErrorMessage())
                .createdAt(item.getCreatedAt())
                .build();
    }

    private Map<String, BucketAcc> initBuckets(TimeWindow window, boolean hourly) {
        Map<String, BucketAcc> map = new LinkedHashMap<>();
        if (hourly) {
            LocalDateTime cursor = window.start().withMinute(0).withSecond(0).withNano(0);
            LocalDateTime limit = window.end().withMinute(0).withSecond(0).withNano(0);
            while (!cursor.isAfter(limit)) {
                String key = cursor.format(HOUR_KEY_FMT);
                map.put(key, new BucketAcc(key, cursor.format(HOUR_LABEL_FMT)));
                cursor = cursor.plusHours(1);
            }
        } else {
            LocalDate cursor = window.start().toLocalDate();
            LocalDate limit = window.end().toLocalDate();
            while (!cursor.isAfter(limit)) {
                String key = cursor.format(DAY_KEY_FMT);
                map.put(key, new BucketAcc(key, cursor.format(DAY_LABEL_FMT)));
                cursor = cursor.plusDays(1);
            }
        }
        return map;
    }

    private TimeWindow resolveWindow(Integer days, String startDate, String endDate) {
        LocalDateTime now = LocalDateTime.now();
        if (StringUtils.hasText(startDate) && StringUtils.hasText(endDate)) {
            try {
                LocalDate s = LocalDate.parse(startDate.trim());
                LocalDate e = LocalDate.parse(endDate.trim());
                if (!s.isAfter(e)) {
                    return new TimeWindow(s.atStartOfDay(), e.atTime(23, 59, 59));
                }
            } catch (Exception ignored) {
                // fallback to days window
            }
        }
        int safeDays = days == null ? 7 : Math.min(90, Math.max(1, days));
        if (safeDays == 1) {
            return new TimeWindow(now.minusHours(23).withMinute(0).withSecond(0).withNano(0), now);
        }
        LocalDate start = now.toLocalDate().minusDays(safeDays - 1L);
        return new TimeWindow(start.atStartOfDay(), now);
    }

    private static int safeInt(Integer v) {
        return v == null ? 0 : Math.max(0, v);
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private record TimeWindow(LocalDateTime start, LocalDateTime end) {
    }

    private static final class BucketAcc {
        final String key;
        final String label;
        long calls;
        long successCalls;
        long failedCalls;
        long inputTokens;
        long outputTokens;
        long totalTokens;
        long latencySum;
        BigDecimal cost = BigDecimal.ZERO;

        BucketAcc(String key, String label) {
            this.key = key;
            this.label = label;
        }

        void add(boolean ok, int inTok, int outTok, int totTok, int latency, BigDecimal c) {
            calls++;
            if (ok) successCalls++;
            else failedCalls++;
            inputTokens += inTok;
            outputTokens += outTok;
            totalTokens += totTok;
            latencySum += latency;
            cost = cost.add(c);
        }

        AiUsageOverviewVO.TrendBucket toVO() {
            return AiUsageOverviewVO.TrendBucket.builder()
                    .bucketKey(key)
                    .label(label)
                    .calls(calls)
                    .successCalls(successCalls)
                    .failedCalls(failedCalls)
                    .totalTokens(totalTokens)
                    .inputTokens(inputTokens)
                    .outputTokens(outputTokens)
                    .estimatedCost(cost.setScale(6, RoundingMode.HALF_UP))
                    .avgLatencyMs(calls == 0 ? 0.0 : round1(latencySum * 1.0 / calls))
                    .build();
        }
    }

    private static final class GroupAcc {
        final String key;
        final String extra;
        long calls;
        long successCalls;
        long inputTokens;
        long outputTokens;
        long totalTokens;
        long latencySum;
        BigDecimal cost = BigDecimal.ZERO;

        GroupAcc(String key, String extra) {
            this.key = key;
            this.extra = extra;
        }

        void add(boolean ok, int inTok, int outTok, int totTok, int latency, BigDecimal c) {
            calls++;
            if (ok) successCalls++;
            inputTokens += inTok;
            outputTokens += outTok;
            totalTokens += totTok;
            latencySum += latency;
            cost = cost.add(c);
        }
    }
}
