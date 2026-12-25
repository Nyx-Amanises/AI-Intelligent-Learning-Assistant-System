package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 题集 Mock 演示题生成器及出题内部核心数据结构（供 {@link AiQuestionServiceImpl} 与原题提取协作者复用）。
 */
final class QuestionMockGenerator {

    private QuestionMockGenerator() {
    }

    /** 内部题目数据结构。 */
    record GeneratedQuestion(
            String questionType,
            String stemText,
            String optionA,
            String optionB,
            String optionC,
            String optionD,
            String correctAnswer,
            String answerAnalysis,
            String knowledgePoint,
            int score
    ) {
    }

    /** 本次出题数量计划。 */
    record QuestionPlan(
            int singleCount,
            int multipleCount,
            int judgeCount,
            int shortAnswerCount,
            int totalCount
    ) {
    }

    /** 一次出题/提取产出的题目批次及其来源模式（LIVE / MOCK）。 */
    record GeneratedQuestionBatch(List<GeneratedQuestion> questions, String mode) {
    }

    /** 演示题也取自当前知识点对应的摘录，便于检查范围、题型和作答流程。 */
    static List<GeneratedQuestion> buildScopedMockQuestions(
            List<MaterialSegment> segments,
            QuestionPlan plan,
            int difficultyLevel,
            List<String> points
    ) {
        List<String> types = new ArrayList<>();
        for (int count = 0; count < plan.singleCount(); count++) types.add("SINGLE");
        for (int count = 0; count < plan.multipleCount(); count++) types.add("MULTIPLE");
        for (int count = 0; count < plan.judgeCount(); count++) types.add("JUDGE");
        for (int count = 0; count < plan.shortAnswerCount(); count++) types.add("SHORT_ANSWER");
        List<GeneratedQuestion> questions = new ArrayList<>();
        for (int index = 0; index < types.size(); index++) {
            int pointIndex = index % points.size();
            String point = points.get(pointIndex);
            MaterialSegment matchedSegment = segments.stream()
                    .filter(seg -> seg != null && point.equals(seg.getKeywords()))
                    .findFirst()
                    .orElse(segments.get(Math.min(pointIndex, segments.size() - 1)));
            String evidence = scopedMockEvidence(matchedSegment.getContentText(), point);
            String analysis = "知识点「" + point + "」的资料依据：“" + evidence + "”。";
            GeneratedQuestion question = switch (types.get(index)) {
                case "SINGLE" -> new GeneratedQuestion(
                        "SINGLE", "关于「" + point + "」，哪项说明有资料依据？",
                        evidence, "资料未包含该知识点的任何说明", "资料明确否定了所列摘录中的全部内容",
                        "该知识点与所选资料完全无关", "A", analysis, point, 5);
                case "MULTIPLE" -> new GeneratedQuestion(
                        "MULTIPLE", "关于「" + point + "」的摘录，哪些说法成立？",
                        "摘录包含以下内容：“" + evidence + "”", "该知识点有可供复习的资料依据",
                        "资料未包含该知识点的任何说明", "摘录与该知识点完全无关", "A,B",
                        analysis + "A复述摘录，B说明依据存在；C、D与摘录不符。全部选对得分。", point, 5);
                case "JUDGE" -> new GeneratedQuestion(
                        "JUDGE", "「" + point + "」的资料说明包含以下内容：“" + evidence + "”。",
                        "正确", "错误", null, null, "正确", analysis, point, 5);
                default -> new GeneratedQuestion(
                        "SHORT_ANSWER", "请概括「" + point + "」的主要内容。",
                        null, null, null, null, evidence, analysis + "回答应覆盖摘录中的关键表述。", point,
                        difficultyLevel >= 4 ? 15 : 10);
            };
            questions.add(question);
        }
        return questions;
    }

    private static String scopedMockEvidence(String content, String point) {
        String[] sentences = content.split("(?<=[。！？])|\\R+");
        String evidence = content;
        for (String sentence : sentences) {
            if (sentence.toLowerCase(Locale.ROOT).contains(point.toLowerCase(Locale.ROOT))) {
                evidence = sentence.strip();
                break;
            }
        }
        if (evidence.length() > 360) {
            int pointPosition = evidence.toLowerCase(Locale.ROOT).indexOf(point.toLowerCase(Locale.ROOT));
            int start = Math.max(0, pointPosition - 80);
            int end = Math.min(evidence.length(), start + 360);
            evidence = (start > 0 ? "…" : "") + evidence.substring(start, end) + (end < evidence.length() ? "…" : "");
        }
        return evidence.strip();
    }

    /** Mock 模式下生成固定结构的示例题目。 */
    static List<GeneratedQuestion> buildMockQuestions(
            StudyMaterial material,
            List<MaterialSegment> segments,
            QuestionPlan questionPlan,
            int difficultyLevel
    ) {
        List<String> lines = new ArrayList<>();
        for (MaterialSegment segment : segments) {
            lines.add(segment.getContentText());
        }
        String materialText = String.join(" ", lines);
        String shortText = materialText.length() > 120 ? materialText.substring(0, 120) + "..." : materialText;

        List<GeneratedQuestion> questions = new ArrayList<>();
        for (int i = 1; i <= questionPlan.singleCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "SINGLE",
                    "下列哪一项最符合该资料的核心主题？",
                    "核心知识点与基本概念",
                    "前端界面像素规范",
                    "云服务器巡检策略",
                    "图像识别训练流程",
                    "A",
                    "题目围绕资料的核心知识点设计。",
                    material.getTitle(),
                    5
            ));
        }
        for (int i = 1; i <= questionPlan.multipleCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "MULTIPLE",
                    "哪些学习方式有助于理解该资料的核心内容？",
                    "梳理核心概念与定义",
                    "结合具体场景分析应用",
                    "只记目录而不理解内容",
                    "忽略概念之间的联系",
                    "A,B",
                    "A、B 有助于理解核心知识；C、D 无法建立完整的知识理解。本题全部选对得分。",
                    material.getTitle(),
                    5
            ));
        }
        for (int i = 1; i <= questionPlan.judgeCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "JUDGE",
                    "关键原理通常需要结合应用场景理解。",
                    "正确",
                    "错误",
                    null,
                    null,
                    "正确",
                    "这是学习资料类题目的常见考查方式。",
                    material.getTitle(),
                    5
            ));
        }
        for (int i = 1; i <= questionPlan.shortAnswerCount(); i++) {
            questions.add(new GeneratedQuestion(
                    "SHORT_ANSWER",
                    "请概括一个核心知识点并说明其作用。可参考资料摘要：“" + shortText + "”。",
                    null,
                    null,
                    null,
                    null,
                    "可从定义、特点、作用和适用场景几个角度组织答案",
                    "回答时尽量覆盖定义、特点和应用场景。",
                    material.getTitle(),
                    difficultyLevel >= 4 ? 15 : 10
            ));
        }
        return questions;
    }
}
