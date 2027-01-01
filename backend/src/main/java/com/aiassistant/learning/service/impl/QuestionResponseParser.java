package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MultipleChoiceAnswers;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.GeneratedQuestion;
import com.aiassistant.learning.service.impl.QuestionMockGenerator.QuestionPlan;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 解析并校验模型返回的题目。生成模式严格执行题型配额，原题提取允许跳过残缺项。 */
final class QuestionResponseParser {

    /** 题干中不希望出现的套话前缀。 */
    private static final List<String> STEM_FILLER_PREFIXES = List.of(
            "根据资料，", "根据资料", "根据学习资料，", "根据学习资料", "根据资料内容，", "根据资料内容",
            "根据材料，", "根据材料", "根据认证指南，", "根据认证指南", "根据学习阶段划分，", "根据学习阶段划分",
            "根据容器与虚拟机的对比，", "根据容器与虚拟机的对比", "根据知识点依赖关系，", "根据知识点依赖关系",
            "资料中提到，", "资料中提到", "资料中指出，", "资料中指出", "资料中写明，", "资料中写明",
            "材料中提到，", "材料中提到", "材料中指出，", "材料中指出", "依据材料，", "依据材料",
            "依据资料，", "依据资料", "结合资料，", "结合资料"
    );

    private final ObjectMapper objectMapper;

    QuestionResponseParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 解析 AI 返回的 JSON，并转换成内部题目对象。
     */
    List<GeneratedQuestion> parseGenerated(String content, QuestionPlan questionPlan) {
        try {
            String normalized = ModelJson.stripCodeFence(content);
            GeneratedQuestionSetPayload payload = objectMapper.readValue(normalized, GeneratedQuestionSetPayload.class);
            if (payload == null || payload.questions == null || payload.questions.isEmpty()) {
                throw new BusinessException("AI 未返回有效题目");
            }

            List<GeneratedQuestion> questions = new ArrayList<>();
            Map<String, Integer> remainingByType = new LinkedHashMap<>();
            remainingByType.put("SINGLE", questionPlan.singleCount());
            remainingByType.put("MULTIPLE", questionPlan.multipleCount());
            remainingByType.put("JUDGE", questionPlan.judgeCount());
            remainingByType.put("SHORT_ANSWER", questionPlan.shortAnswerCount());
            for (GeneratedQuestionPayload item : payload.questions) {
                if (item == null) {
                    continue;
                }
                String questionType = normalizeQuestionType(item.questionType);
                // 先按题型额度筛选，再校验答案；额外题目不能占掉其他题型，也不能让已满足的计划失败。
                int remaining = remainingByType.getOrDefault(questionType, 0);
                if (remaining <= 0 || !StringUtils.hasText(item.stemText)) {
                    continue;
                }
                questions.add(toQuestion(item, questionType, false));
                remainingByType.put(questionType, remaining - 1);
                if (remainingByType.values().stream().allMatch(count -> count == 0)) {
                    break;
                }
            }

            if (questions.isEmpty()) {
                throw new BusinessException("AI 返回的题目无法解析");
            }
            return normalizeQuestionsByPlan(questions, questionPlan);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(500, "解析 AI 出题结果失败: " + exception.getMessage());
        }
    }

    /**
     * 解析原题提取结果：不强制固定题型配比，容错过滤个别残缺项，保留所有合法原题。
     */
    List<ExtractedQuestionEntry> parseExtracted(String content, int maxCount, boolean requireNonEmpty) {
        try {
            String normalized = ModelJson.stripCodeFence(content);
            GeneratedQuestionSetPayload payload = objectMapper.readValue(normalized, GeneratedQuestionSetPayload.class);
            if (payload == null || payload.questions == null || payload.questions.isEmpty()) {
                if (requireNonEmpty) {
                    throw new BusinessException("未能从该习题集提取出有效题目，请调整页码范围或重试");
                }
                return List.of();
            }
            List<ExtractedQuestionEntry> extracted = new ArrayList<>();
            for (GeneratedQuestionPayload item : payload.questions) {
                if (extracted.size() >= maxCount) break;
                if (item == null || !StringUtils.hasText(item.stemText)) continue;
                String questionType = normalizeQuestionType(item.questionType);
                if (!Set.of("SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER").contains(questionType)) {
                    questionType = "SHORT_ANSWER";
                }
                try {
                    GeneratedQuestion question = toQuestion(item, questionType, true);
                    extracted.add(new ExtractedQuestionEntry(question, item.pageNo));
                } catch (BusinessException ignored) {
                    // 单道残缺原题跳过，不影响整卷其余合法原题。
                }
            }
            if (extracted.isEmpty() && requireNonEmpty) {
                throw new BusinessException("未能从该习题集提取出符合格式的有效题目，请调整页码范围后重试");
            }
            return extracted;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(500, "解析习题提取结果失败: " + exception.getMessage());
        }
    }

    private GeneratedQuestion toQuestion(GeneratedQuestionPayload item, String questionType, boolean extracted) {
        if ("MULTIPLE".equals(questionType)
                && (!StringUtils.hasText(item.optionA) || !StringUtils.hasText(item.optionB)
                || !StringUtils.hasText(item.optionC) || !StringUtils.hasText(item.optionD))) {
            throw new BusinessException("AI 返回的多选题缺少选项，请重试");
        }
        String correctAnswer = normalizeCorrectAnswer(questionType, item.correctAnswer);
        if ("SINGLE".equals(questionType)) {
            String selectedOption = switch (correctAnswer) {
                case "A" -> item.optionA;
                case "B" -> item.optionB;
                case "C" -> item.optionC;
                case "D" -> item.optionD;
                default -> null;
            };
            if (!StringUtils.hasText(extracted ? trimToNull(selectedOption) : selectedOption)) {
                throw new BusinessException("AI 返回的单选题答案对应选项不存在，请重试");
            }
        }
        // 仅原题提取需要补齐判断题选项、移除多余选项，并将简答题缺省分设为 10。
        boolean extractedJudge = extracted && "JUDGE".equals(questionType);
        boolean extractedShort = extracted && "SHORT_ANSWER".equals(questionType);
        int defaultScore = extractedShort ? 10 : 5;
        return new GeneratedQuestion(
                questionType,
                sanitizeQuestionStem(item.stemText, questionType),
                extractedJudge ? "正确" : trimToNull(item.optionA),
                extractedJudge ? "错误" : trimToNull(item.optionB),
                extractedJudge || extractedShort ? null : trimToNull(item.optionC),
                extractedJudge || extractedShort ? null : trimToNull(item.optionD),
                correctAnswer,
                trimToNull(item.answerAnalysis),
                trimToNull(item.knowledgePoint),
                item.score == null || item.score <= 0 ? defaultScore : item.score
        );
    }

    /**
     * 按题型计划筛选 AI 返回结果，确保最终题型数量符合要求。
     */
    List<GeneratedQuestion> normalizeQuestionsByPlan(List<GeneratedQuestion> questions, QuestionPlan questionPlan) {
        Map<String, List<GeneratedQuestion>> grouped = new LinkedHashMap<>();
        grouped.put("SINGLE", new ArrayList<>());
        grouped.put("MULTIPLE", new ArrayList<>());
        grouped.put("JUDGE", new ArrayList<>());
        grouped.put("SHORT_ANSWER", new ArrayList<>());

        for (GeneratedQuestion question : questions) {
            String type = normalizeQuestionType(question.questionType());
            List<GeneratedQuestion> bucket = grouped.get(type);
            if (bucket != null) {
                bucket.add(new GeneratedQuestion(
                        type,
                        question.stemText(),
                        question.optionA(),
                        question.optionB(),
                        question.optionC(),
                        question.optionD(),
                        question.correctAnswer(),
                        question.answerAnalysis(),
                        question.knowledgePoint(),
                        question.score()
                ));
            }
        }

        List<GeneratedQuestion> normalized = new ArrayList<>();
        appendQuestionsByType(normalized, grouped.get("SINGLE"), questionPlan.singleCount(), "单选题");
        appendQuestionsByType(normalized, grouped.get("MULTIPLE"), questionPlan.multipleCount(), "多选题");
        appendQuestionsByType(normalized, grouped.get("JUDGE"), questionPlan.judgeCount(), "判断题");
        appendQuestionsByType(normalized, grouped.get("SHORT_ANSWER"), questionPlan.shortAnswerCount(), "简答题");
        return normalized;
    }

    /**
     * 按题型追加指定数量的题目。
     */
    private void appendQuestionsByType(
            List<GeneratedQuestion> target,
            List<GeneratedQuestion> source,
            int expectedCount,
            String label
    ) {
        if (expectedCount <= 0) {
            return;
        }
        if (source == null || source.size() < expectedCount) {
            throw new BusinessException("AI 未按要求返回足够的" + label + "数量，请重试");
        }
        target.addAll(source.subList(0, expectedCount));
    }

    /**
     * 统一题型名称，兼容模型返回 SHORT 这类简写。
     */
    private String normalizeQuestionType(String questionType) {
        String normalized = StringUtils.hasText(questionType) ? questionType.trim().toUpperCase() : "";
        return switch (normalized) {
            case "MULTI" -> "MULTIPLE";
            case "SHORT" -> "SHORT_ANSWER";
            default -> normalized;
        };
    }

    /** 选定范围时，返回的知识点标签必须合法，且不能遗漏任何选定知识点。 */
    void validateKnowledgeCoverage(List<GeneratedQuestion> questions, List<String> knowledgePoints) {
        if (knowledgePoints.isEmpty()) {
            return;
        }
        List<String> covered = new ArrayList<>();
        for (GeneratedQuestion question : questions) {
            if (!knowledgePoints.contains(question.knowledgePoint())) {
                throw new BusinessException("AI 返回了所选范围以外的知识点，请重新生成");
            }
            covered.add(question.knowledgePoint());
        }
        if (!covered.containsAll(knowledgePoints)) {
            throw new BusinessException("AI 未覆盖全部所选知识点，请重新生成");
        }
    }

    /**
     * 去空格，空字符串统一转成 null。
     */
    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 精确解析整段正确答案；未知或互相矛盾的内容不能默认为正确答案。
     */
    private String normalizeCorrectAnswer(String questionType, String value) {
        if ("MULTIPLE".equals(questionType)) {
            String answer = MultipleChoiceAnswers.normalize(value);
            if (answer == null || !answer.contains(",")) {
                throw new BusinessException("AI 返回的多选题答案无效，必须包含至少两个不同的 A-D 选项，请重试");
            }
            return answer;
        }
        String normalized = trimToNull(value);
        if (!StringUtils.hasText(normalized)) {
            throw new BusinessException("AI 返回的题目缺少正确答案，请重试");
        }

        if ("SINGLE".equals(questionType)) {
            String answer = unwrapAnswerMarker(normalized).toUpperCase(Locale.ROOT);
            if (answer.matches("[A-D]")) {
                return answer;
            }
            throw new BusinessException("AI 返回的单选题答案无效，必须明确指定一个 A-D 选项，请重试");
        }

        if ("JUDGE".equals(questionType)) {
            return switch (unwrapAnswerMarker(normalized).toLowerCase(Locale.ROOT)) {
                case "正确", "对", "是", "真", "true", "t", "yes", "correct", "1", "√", "✓", "✔" -> "正确";
                case "错误", "错", "不正确", "不对", "否", "假", "false", "f", "no", "incorrect", "wrong", "0", "×", "✗", "✘" -> "错误";
                default -> throw new BusinessException("AI 返回的判断题答案无效，必须明确表示正确或错误，请重试");
            };
        }

        return normalized.length() > 1000 ? normalized.substring(0, 1000) : normalized;
    }

    /** 只移除明确的答案前缀和成对括号，不从解释句、多个标记或否定句中猜答案。 */
    private String unwrapAnswerMarker(String value) {
        String marker = Normalizer.normalize(value, Normalizer.Form.NFKC).trim();
        marker = marker.replaceFirst(
                "(?i)^(?:(?:correct\\s+answer|answer)\\s*[:=]\\s*|(?:正确答案|参考答案|答案)\\s*(?:[:=]|为|是)\\s*)", "").trim();
        if (marker.endsWith("。") || marker.endsWith(".")) {
            marker = marker.substring(0, marker.length() - 1).trim();
        }
        if ((marker.startsWith("(") && marker.endsWith(")"))
                || (marker.startsWith("[") && marker.endsWith("]"))
                || (marker.startsWith("【") && marker.endsWith("】"))) {
            marker = marker.substring(1, marker.length() - 1).trim();
        }
        return marker;
    }

    /**
     * 清理题干中的“根据资料”等套话，让题目更像正常练习题。
     */
    private String sanitizeQuestionStem(String stemText, String questionType) {
        String sanitized = trimToNull(stemText);
        if (!StringUtils.hasText(sanitized)) {
            return sanitized;
        }

        String original = sanitized;
        sanitized = sanitized.replaceFirst("^第\\s*\\d+\\s*题[：:]\\s*", "").trim();
        sanitized = sanitized.replaceFirst("^\\d{1,3}\\s*[.、．]\\s*(?=[^\\d.\\s])", "").trim();
        sanitized = sanitized.replaceFirst("^(请)?(?:根据|依据|结合)(?:学习)?(?:资料|材料|本文|文档)(?:内容)?[，,：: ]*", "").trim();
        sanitized = sanitized.replaceFirst("^(?:资料|材料)(?:中)?(?:提到|指出|写明|说明|提及|显示)[，,：: ]*", "").trim();
        for (String prefix : STEM_FILLER_PREFIXES) {
            if (sanitized.startsWith(prefix)) {
                sanitized = sanitized.substring(prefix.length()).trim();
                break;
            }
        }
        sanitized = sanitized.replaceFirst("^下列哪一项是资料中(?:给出|提到|列出)的", "下列哪一项是");
        sanitized = sanitized.replaceFirst("^请根据[^，,：:]{0,12}简要", "请简要");
        if (!StringUtils.hasText(sanitized)) {
            sanitized = original;
        }
        if ("JUDGE".equals(questionType) && sanitized.endsWith("？")) {
            sanitized = sanitized.substring(0, sanitized.length() - 1).trim() + "。";
        }
        return sanitized;
    }

    record ExtractedQuestionEntry(GeneratedQuestion question, Integer pageNo) {
    }

    /**
     * AI 返回 JSON 的外层结构。
     */
    private static class GeneratedQuestionSetPayload {
        public String title;
        public List<GeneratedQuestionPayload> questions;
    }

    /**
     * AI 返回 JSON 中的单道题结构。
     */
    private static class GeneratedQuestionPayload {
        public String questionType;
        public Integer pageNo;
        public String stemText;
        public String optionA;
        public String optionB;
        public String optionC;
        public String optionD;
        public String correctAnswer;
        public String answerAnalysis;
        public String knowledgePoint;
        public Integer score;
    }
}
