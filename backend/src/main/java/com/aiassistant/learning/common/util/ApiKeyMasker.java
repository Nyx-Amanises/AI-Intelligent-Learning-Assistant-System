package com.aiassistant.learning.common.util;

import org.springframework.util.StringUtils;

/**
 * API Key 首尾字符脱敏工具。
 *
 * <p>保留关键前缀与首尾若干字符（如 {@code sk-12ab••••••89cd}），
 * 绝不返回完整明文，也不返回难以核对的全星号。</p>
 */
public final class ApiKeyMasker {

    private ApiKeyMasker() {
    }

    public static String mask(String rawKey) {
        if (!StringUtils.hasText(rawKey)) {
            return "";
        }
        String trimmed = rawKey.trim();
        int len = trimmed.length();
        if (len <= 2) {
            return trimmed.charAt(0) + "•••";
        }
        if (len <= 5) {
            return trimmed.charAt(0) + "•••" + trimmed.charAt(len - 1);
        }
        if (len < 12) {
            return trimmed.substring(0, 2) + "••••" + trimmed.substring(len - 2);
        }
        int prefixLen = hasStandardKeyPrefix(trimmed) && len >= 15 ? 7 : 4;
        return trimmed.substring(0, prefixLen) + "••••••" + trimmed.substring(len - 4);
    }

    private static boolean hasStandardKeyPrefix(String key) {
        String lower = key.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("sk-") || lower.startsWith("ak-") || lower.startsWith("pk-");
    }
}
