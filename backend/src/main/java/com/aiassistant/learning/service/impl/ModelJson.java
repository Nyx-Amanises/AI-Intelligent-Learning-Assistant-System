package com.aiassistant.learning.service.impl;

/** 出题与简答题评分共用的 JSON 外层处理，内容校验留给各自的解析器。 */
final class ModelJson {
    private ModelJson() {
    }

    static String stripCodeFence(String content) {
        String normalized = content == null ? "" : content.trim();
        if (normalized.startsWith("```json")) {
            normalized = normalized.substring(7).trim();
        } else if (normalized.startsWith("```")) {
            normalized = normalized.substring(3).trim();
        }
        if (normalized.endsWith("```")) {
            normalized = normalized.substring(0, normalized.length() - 3).trim();
        }
        return normalized;
    }
}
