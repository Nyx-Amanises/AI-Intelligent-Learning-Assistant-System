package com.aiassistant.learning.service.ai;

import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.entity.AiModelProfile;
import com.aiassistant.learning.entity.AiUsageLog;
import com.aiassistant.learning.mapper.AiModelProfileMapper;
import com.aiassistant.learning.mapper.AiUsageLogMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 真实 AI 调用用量记录器（静默容错，绝不影响主业务链路）。
 */
@Slf4j
@Service
public class AiUsageRecorder {

    private static final BigDecimal ONE_MILLION = BigDecimal.valueOf(1_000_000L);

    private final AiUsageLogMapper usageLogMapper;
    private final AiModelProfileMapper profileMapper;

    public AiUsageRecorder(AiUsageLogMapper usageLogMapper, AiModelProfileMapper profileMapper) {
        this.usageLogMapper = usageLogMapper;
        this.profileMapper = profileMapper;
    }

    public void recordSuccess(
            String callType,
            String providerType,
            String modelName,
            int inputTokens,
            int outputTokens,
            int cachedTokens,
            long latencyMs,
            Integer httpStatus
    ) {
        saveLog(callType, providerType, modelName, "SUCCESS", inputTokens, outputTokens, cachedTokens,
                latencyMs, httpStatus, null);
    }

    public void recordFailure(
            String callType,
            String providerType,
            String modelName,
            int inputTokens,
            long latencyMs,
            Integer httpStatus,
            String errorMessage
    ) {
        saveLog(callType, providerType, modelName, "FAILED", inputTokens, 0, 0,
                latencyMs, httpStatus, errorMessage);
    }

    /** 估算未返回 usage 字段时的近似 Token 数（中英文混合约 2.2 字符 / token）。 */
    public static int estimateTokens(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(text.length() / 2.2));
    }

    private void saveLog(
            String callType,
            String providerType,
            String modelName,
            String status,
            int inputTokens,
            int outputTokens,
            int cachedTokens,
            long latencyMs,
            Integer httpStatus,
            String errorMessage
    ) {
        try {
            int safeIn = Math.max(0, inputTokens);
            int safeOut = Math.max(0, outputTokens);
            int safeCached = Math.max(0, Math.min(cachedTokens, safeIn));
            int total = safeIn + safeOut;
            String normalizedType = "EMBEDDING".equalsIgnoreCase(callType) ? "EMBEDDING" : "CHAT";
            String safeModel = StringUtils.hasText(modelName) ? modelName.trim() : "unknown";

            AiModelProfile activeProfile = findActiveProfile(normalizedType);
            BigDecimal estimatedCost = computeCost(safeModel, safeIn, safeOut, activeProfile);

            AiUsageLog entry = new AiUsageLog();
            entry.setUserId(UserContext.getCurrentUserId());
            if (activeProfile != null) {
                entry.setProfileId(activeProfile.getId());
                entry.setProfileName(activeProfile.getName());
            }
            entry.setCallType(normalizedType);
            entry.setBizScene(AiUsageContext.inferScene(normalizedType));
            entry.setProviderType(providerType);
            entry.setModelName(safeModel.length() > 120 ? safeModel.substring(0, 120) : safeModel);
            entry.setStatus(status);
            entry.setInputTokens(safeIn);
            entry.setOutputTokens(safeOut);
            entry.setCachedTokens(safeCached);
            entry.setTotalTokens(total);
            entry.setEstimatedCost(estimatedCost);
            entry.setLatencyMs((int) Math.min(Integer.MAX_VALUE, Math.max(0L, latencyMs)));
            entry.setHttpStatus(httpStatus);
            if (StringUtils.hasText(errorMessage)) {
                String trimmed = errorMessage.trim();
                entry.setErrorMessage(trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed);
            }
            entry.setCreatedAt(LocalDateTime.now());
            usageLogMapper.insert(entry);
        } catch (Exception ex) {
            log.debug("记录 AI 调用用量日志失败（已忽略，不影响主流程）: {}", ex.getMessage());
        }
    }

    private AiModelProfile findActiveProfile(String profileType) {
        try {
            return profileMapper.selectOne(new LambdaQueryWrapper<AiModelProfile>()
                    .eq(AiModelProfile::getProfileType, profileType)
                    .eq(AiModelProfile::getIsActive, true)
                    .last("limit 1"));
        } catch (Exception ignored) {
            return null;
        }
    }

    static BigDecimal computeCost(String modelName, int inputTokens, int outputTokens, AiModelProfile profile) {
        BigDecimal inPrice = profile != null && profile.getInputPricePerMillion() != null
                && profile.getInputPricePerMillion().compareTo(BigDecimal.ZERO) > 0
                ? profile.getInputPricePerMillion() : defaultInputPrice(modelName);
        BigDecimal outPrice = profile != null && profile.getOutputPricePerMillion() != null
                && profile.getOutputPricePerMillion().compareTo(BigDecimal.ZERO) > 0
                ? profile.getOutputPricePerMillion() : defaultOutputPrice(modelName);
        BigDecimal inCost = BigDecimal.valueOf(inputTokens).multiply(inPrice).divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
        BigDecimal outCost = BigDecimal.valueOf(outputTokens).multiply(outPrice).divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
        return inCost.add(outCost);
    }

    private static BigDecimal defaultInputPrice(String model) {
        String m = model == null ? "" : model.toLowerCase(Locale.ROOT);
        if (m.contains("embedding") || m.contains("bge")) return new BigDecimal("0.02");
        if (m.contains("deepseek-reasoner") || m.contains("r1")) return new BigDecimal("0.55");
        if (m.contains("deepseek")) return new BigDecimal("0.27");
        if (m.contains("gpt-4o-mini")) return new BigDecimal("0.15");
        if (m.contains("gpt-4o") || m.contains("gpt-4.1")) return new BigDecimal("2.50");
        if (m.contains("doubao") || m.contains("qwen")) return new BigDecimal("0.12");
        if (m.contains("claude")) return new BigDecimal("3.00");
        if (m.contains("gemini")) return new BigDecimal("0.50");
        return new BigDecimal("0.30");
    }

    private static BigDecimal defaultOutputPrice(String model) {
        String m = model == null ? "" : model.toLowerCase(Locale.ROOT);
        if (m.contains("embedding") || m.contains("bge")) return BigDecimal.ZERO;
        if (m.contains("deepseek-reasoner") || m.contains("r1")) return new BigDecimal("2.19");
        if (m.contains("deepseek")) return new BigDecimal("1.10");
        if (m.contains("gpt-4o-mini")) return new BigDecimal("0.60");
        if (m.contains("gpt-4o") || m.contains("gpt-4.1")) return new BigDecimal("10.00");
        if (m.contains("doubao") || m.contains("qwen")) return new BigDecimal("0.36");
        if (m.contains("claude")) return new BigDecimal("15.00");
        if (m.contains("gemini")) return new BigDecimal("1.50");
        return new BigDecimal("1.00");
    }
}
