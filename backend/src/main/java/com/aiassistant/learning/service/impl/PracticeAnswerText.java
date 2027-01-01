package com.aiassistant.learning.service.impl;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 规则评分与证据检索共用的文本处理规则。关键词按原文出现顺序去重。 */
final class PracticeAnswerText {
    private static final Set<String> SHORT_ANSWER_KEYWORD_STOP_WORDS = Set.of(
            "根据", "资料", "材料", "内容", "简要", "说明", "概括", "写出", "列出", "任意", "其中",
            "一个", "两个", "三个", "四个", "答案", "学生", "题目", "示例", "即可", "作答", "回答"
    );

    private PracticeAnswerText() {
    }

    static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    static String normalizeText(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT).replaceAll("[\\p{Punct}\\p{IsPunctuation}\\s]+", "");
    }

    static Set<String> extractKeywords(String text) {
        if (!StringUtils.hasText(text)) {
            return Set.of();
        }
        Set<String> keywords = new LinkedHashSet<>();
        for (String token : text.split("[，。；：,.;:\\s()（）]+")) {
            String item = token.trim();
            if (item.length() >= 2 && !SHORT_ANSWER_KEYWORD_STOP_WORDS.contains(item)) {
                keywords.add(item);
            }
        }
        if (keywords.isEmpty()) {
            keywords.add(text.trim());
        }
        return keywords;
    }
}
