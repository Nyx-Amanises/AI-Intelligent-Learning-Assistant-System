package com.aiassistant.learning.common.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * SM-2 间隔重复算法调度器（结合艾宾浩斯遗忘曲线）。
 *
 * <p>前端使用 4 档直观自评：
 * <ul>
 *   <li>1 = 重来（Again，完全忘记，映射到 SM-2 q=1）</li>
 *   <li>2 = 困难（Hard，勉强想起，映射到 SM-2 q=3）</li>
 *   <li>3 = 一般（Good，正常回忆，映射到 SM-2 q=4）</li>
 *   <li>4 = 简单（Easy，脱口而出，映射到 SM-2 q=5）</li>
 * </ul>
 * </p>
 */
public final class Sm2Scheduler {

    public static final BigDecimal DEFAULT_EASE_FACTOR = new BigDecimal("2.50");
    public static final BigDecimal MIN_EASE_FACTOR = new BigDecimal("1.30");
    public static final BigDecimal MAX_EASE_FACTOR = new BigDecimal("3.20");
    public static final int MAX_INTERVAL_DAYS = 180;

    private Sm2Scheduler() {
    }

    public record State(
            BigDecimal easeFactor,
            int intervalDays,
            int repetitions,
            int lapses
    ) {
    }

    public record ScheduleResult(
            BigDecimal easeFactor,
            int intervalDays,
            int repetitions,
            int lapses,
            LocalDateTime nextReviewAt,
            String status
    ) {
    }

    /**
     * 根据当前卡片状态和本次自评等级（1-4），计算下次复习间隔与 EF 系数。
     */
    public static ScheduleResult schedule(State current, int rating, LocalDateTime now) {
        if (rating < 1 || rating > 4) {
            throw new IllegalArgumentException("复习评分必须为 1 到 4 之间的整数");
        }
        LocalDateTime reviewTime = now == null ? LocalDateTime.now() : now;
        double currentEf = current != null && current.easeFactor() != null
                ? clampEf(current.easeFactor().doubleValue())
                : DEFAULT_EASE_FACTOR.doubleValue();
        int prevInterval = current == null ? 0 : Math.max(0, current.intervalDays());
        int prevReps = current == null ? 0 : Math.max(0, current.repetitions());
        int prevLapses = current == null ? 0 : Math.max(0, current.lapses());

        int sm2Quality = toSm2Quality(rating);
        double nextEf = clampEf(currentEf + (0.1 - (5 - sm2Quality) * (0.08 + (5 - sm2Quality) * 0.02)));

        int nextReps;
        int nextIntervalDays;
        int nextLapses = prevLapses;
        LocalDateTime nextReviewAt;

        if (rating == 1) {
            // 重来：重置连续回忆次数，10 分钟后再次强化（当天仍待复习）
            nextReps = 0;
            nextIntervalDays = 0;
            nextLapses = prevLapses + 1;
            nextReviewAt = reviewTime.plusMinutes(10);
        } else if (rating == 2) {
            // 困难：保留进度但温和增长，避免过早拉长间隔导致遗忘
            nextReps = Math.max(1, prevReps + (prevReps == 0 ? 1 : 0));
            if (prevInterval <= 0) {
                nextIntervalDays = 1;
            } else {
                nextIntervalDays = Math.min(MAX_INTERVAL_DAYS, Math.max(1, (int) Math.round(prevInterval * 1.2)));
            }
            nextReviewAt = reviewTime.plusDays(nextIntervalDays);
        } else if (rating == 3) {
            // 一般：经典 SM-2 递推（1 天 -> 6 天 -> 上次间隔 * EF）
            nextReps = prevReps + 1;
            if (nextReps == 1) {
                nextIntervalDays = 1;
            } else if (nextReps == 2) {
                nextIntervalDays = 6;
            } else {
                int base = Math.max(1, prevInterval);
                nextIntervalDays = Math.min(MAX_INTERVAL_DAYS, Math.max(base + 1, (int) Math.round(base * nextEf)));
            }
            nextReviewAt = reviewTime.plusDays(nextIntervalDays);
        } else {
            // 简单：加速拉长间隔（首次 4 天，二次 10 天，其后 interval * EF * 1.3）
            nextReps = prevReps + 1;
            if (nextReps == 1) {
                nextIntervalDays = 4;
            } else if (nextReps == 2) {
                nextIntervalDays = 10;
            } else {
                int base = Math.max(2, prevInterval);
                nextIntervalDays = Math.min(MAX_INTERVAL_DAYS, Math.max(base + 2, (int) Math.round(base * nextEf * 1.3)));
            }
            nextReviewAt = reviewTime.plusDays(nextIntervalDays);
        }

        BigDecimal roundedEf = BigDecimal.valueOf(nextEf).setScale(2, RoundingMode.HALF_UP);
        String nextStatus = nextReps >= 5 && nextIntervalDays >= 21 ? "MASTERED" : "ACTIVE";
        return new ScheduleResult(roundedEf, nextIntervalDays, nextReps, nextLapses, nextReviewAt, nextStatus);
    }

    /**
     * 估算当前记忆留存率（0 - 100），基于艾宾浩斯指数遗忘模型 R = e^(-t / S)。
     */
    public static int estimateRetentionPercent(
            Integer intervalDays,
            Integer repetitions,
            LocalDateTime lastReviewedAt,
            LocalDateTime createdAt,
            LocalDateTime now
    ) {
        LocalDateTime reference = now == null ? LocalDateTime.now() : now;
        LocalDateTime anchor = lastReviewedAt != null ? lastReviewedAt : createdAt;
        if (anchor == null) {
            return 100;
        }
        long elapsedMinutes = Math.max(0L, java.time.Duration.between(anchor, reference).toMinutes());
        double elapsedDays = elapsedMinutes / 1440.0;
        // 稳定性 S：未复习新卡默认 1.0 天，已复习卡片取 intervalDays 与 repetitions 的稳定下界
        int reps = repetitions == null ? 0 : Math.max(0, repetitions);
        int interval = intervalDays == null ? 0 : Math.max(0, intervalDays);
        double stabilityDays = Math.max(0.8, interval > 0 ? interval * 1.35 : (reps > 0 ? 1.5 : 0.9));
        double retention = Math.exp(-elapsedDays / stabilityDays);
        int percent = (int) Math.round(retention * 100.0);
        return Math.max(5, Math.min(100, percent));
    }

    private static int toSm2Quality(int rating) {
        return switch (rating) {
            case 1 -> 1;
            case 2 -> 3;
            case 3 -> 4;
            case 4 -> 5;
            default -> throw new IllegalArgumentException("无效评分: " + rating);
        };
    }

    private static double clampEf(double ef) {
        return Math.max(MIN_EASE_FACTOR.doubleValue(), Math.min(MAX_EASE_FACTOR.doubleValue(), ef));
    }
}
