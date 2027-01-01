package com.aiassistant.learning.service.assistant;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/** 各任务共用的语义计划判断、离线文本规范化和参数读取。 */
final class AssistantIntentText {
    /** 从用户消息中提取模型名。 */
    private static final Pattern MODEL_PATTERN = Pattern.compile(
            "(?:用|使用|模型(?:名称)?|model)\\s*(?:改为|改成|换成|设为|[:：=])?\\s*([A-Za-z0-9][A-Za-z0-9._:/-]*)",
            Pattern.CASE_INSENSITIVE
    );
    /** 识别难度等级。 */
    private static final Pattern DIFFICULTY_PATTERN = Pattern.compile("难度\\s*(?:改为|改成|设为|[:：=])?\\s*([1-5])(?!\\d)");
    /** 只解析明确的知识点范围语法，不从普通问题或资料标题推断。 */
    static final Pattern KNOWLEDGE_SCOPE_PATTERN = Pattern.compile(
            "(?:围绕|针对|按|关于)\\s*([^。！？\\n]{1,240}?)\\s*(?:这些|这几个|的)?知识点(?=\\s*(?:出|生成|练习)|\\s*[,，。;；！!？?]|$)"
    );
    static final Pattern KNOWLEDGE_LABEL_PATTERN = Pattern.compile(
            "知识点\\s*[:：]\\s*(.+?)(?=[。！？\\n]|[,，;；]\\s*(?:出|生成|共|总|单选|多选|判断|简答|难度)|$)"
    );
    /** 识别《资料标题》这种书名号里的标题。 */
    private static final List<String> DEFAULT_CHOICE_KEYWORDS = List.of("默认", "都行", "你定", "按默认", "默认就行", "都可以");

    private AssistantIntentText() {
    }

    static boolean semantic(AssistantStructuredIntent intent) {
        return intent != null && Boolean.TRUE.equals(intent.getSemanticPlan());
    }

    /** 离线时只读肯定的配置片段。被否定的类型、数量和默认配置不应重新混入。 */
    static String fallbackOptions(String message, AssistantStructuredIntent intent) {
        if (semantic(intent) || !StringUtils.hasText(message)) return "";
        StringBuilder options = new StringBuilder();
        for (String part : message.split("[，,。；;！!\\n]|(?<!模型|温度)(?=改成|改为|换成)")) {
            if (!containsAny(part, "不要", "不用", "不想", "不是", "不出", "别出", "别用", "别选", "别给", "别做", "别生成", "取消")) {
                options.append(part).append('，');
            }
        }
        return options.toString();
    }

    static boolean isDefaultChoice(String userMessage) {
        return containsAny(userMessage, DEFAULT_CHOICE_KEYWORDS.toArray(String[]::new));
    }

    static String resolveModelName(String text, String fallbackModelName) {
        if (StringUtils.hasText(text)) {
            Matcher matcher = MODEL_PATTERN.matcher(text);
            if (matcher.find()) {
                return matcher.group(1).trim();
            }
        }
        return StringUtils.hasText(fallbackModelName) ? fallbackModelName.trim() : null;
    }

    static Integer detectDifficultyLevel(String text) {
        if (StringUtils.hasText(text)) {
            Matcher matcher = DIFFICULTY_PATTERN.matcher(text);
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1));
            }
        }
        if (containsAny(text, "高难度", "很难", "困难", "拔高")) {
            return 5;
        }
        if (containsAny(text, "偏难", "难一点", "稍难")) {
            return 4;
        }
        if (containsAny(text, "中等", "适中")) {
            return 3;
        }
        if (containsAny(text, "偏简单", "简单一点")) {
            return 2;
        }
        if (containsAny(text, "基础", "简单", "入门")) {
            return 1;
        }
        return null;
    }

    static Integer parseFlexibleInt(String rawValue) {
        if (!StringUtils.hasText(rawValue)) {
            return null;
        }
        String normalized = rawValue.trim();
        if (normalized.chars().allMatch(Character::isDigit)) {
            try {
                return Integer.parseInt(normalized);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return parseChineseNumber(normalized);
    }

    private static Integer parseChineseNumber(String rawValue) {
        if (!StringUtils.hasText(rawValue)) {
            return null;
        }
        String normalized = rawValue.replace("两", "二").replace("零", "");
        if ("十".equals(normalized)) {
            return 10;
        }
        int total = 0;
        int hundredIndex = normalized.indexOf('百');
        if (hundredIndex >= 0) {
            String hundredText = normalized.substring(0, hundredIndex);
            total += resolveChineseDigit(hundredText) * 100;
            normalized = normalized.substring(hundredIndex + 1);
        }
        int tenIndex = normalized.indexOf('十');
        if (tenIndex >= 0) {
            String tenText = normalized.substring(0, tenIndex);
            total += (StringUtils.hasText(tenText) ? resolveChineseDigit(tenText) : 1) * 10;
            normalized = normalized.substring(tenIndex + 1);
        }
        if (StringUtils.hasText(normalized)) {
            total += resolveChineseDigit(normalized);
        }
        return total > 0 ? total : null;
    }

    private static int resolveChineseDigit(String digitText) {
        return switch (digitText) {
            case "一" -> 1;
            case "二" -> 2;
            case "三" -> 3;
            case "四" -> 4;
            case "五" -> 5;
            case "六" -> 6;
            case "七" -> 7;
            case "八" -> 8;
            case "九" -> 9;
            default -> 0;
        };
    }

    static String firstNonBlank(String... values) {
        if (values == null || values.length == 0) {
            return null;
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    @SafeVarargs
    static <T> T firstNonNull(T... values) {
        if (values == null || values.length == 0) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    static String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    static boolean containsAny(String text, String... keywords) {
        if (!StringUtils.hasText(text) || keywords == null || keywords.length == 0) {
            return false;
        }
        String normalized = normalize(text);
        for (String keyword : keywords) {
            if (StringUtils.hasText(keyword) && normalized.contains(normalize(keyword))) {
                return true;
            }
        }
        return false;
    }

}
