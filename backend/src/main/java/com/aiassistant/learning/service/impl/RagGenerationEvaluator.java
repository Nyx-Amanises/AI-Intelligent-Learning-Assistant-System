package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.RagEvalRunItem;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.vo.rag.RagGenerationEvalVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * RAG 生成端质量抽检器（借鉴 RAGAs 框架维度：忠实度、回答相关性、引用支持度、无答案拒答率）。
 *
 * <p>真实模型可用时执行“受控引用生成 + LLM-as-a-Judge 评分”；
 * Mock 演示模式下执行确定性规则评估，并在结果中显式标注 {@code mockMode=true}。</p>
 */
@Slf4j
@Component
public class RagGenerationEvaluator {

    private static final Pattern CITATION_PATTERN = Pattern.compile("\\[(\\d+)]");
    private static final double MIN_LEXICAL_EVIDENCE = 0.15D;
    private static final double MIN_SEMANTIC_EVIDENCE = 0.45D;

    private final AiChatService aiChatService;
    private final AiConfigService aiConfigService;
    private final ObjectMapper objectMapper;

    @Autowired
    public RagGenerationEvaluator(
            @Autowired(required = false) AiChatService aiChatService,
            @Autowired(required = false) AiConfigService aiConfigService,
            ObjectMapper objectMapper
    ) {
        this.aiChatService = aiChatService;
        this.aiConfigService = aiConfigService;
        this.objectMapper = objectMapper;
    }

    public RagGenerationEvalVO evaluate(Long userId, List<RagEvalRunItem> allItems, int sampleLimit) {
        int limit = Math.max(1, Math.min(20, sampleLimit));
        List<RagEvalRunItem> sampled = selectBalancedSample(allItems, limit);
        AiConfigService.ResolvedAiConfig config = resolveConfig(userId);
        boolean liveMode = config != null
                && Boolean.TRUE.equals(config.enabled())
                && !Boolean.TRUE.equals(config.mockMode())
                && StringUtils.hasText(config.apiKey())
                && aiChatService != null;
        String judgeModel = liveMode && StringUtils.hasText(config.defaultModel())
                ? config.defaultModel()
                : "mock-rule-judge";

        List<RagGenerationEvalVO.Item> evaluatedItems = new ArrayList<>(sampled.size());
        for (RagEvalRunItem item : sampled) {
            List<EvidenceSnippet> snippets = extractSnippets(item.getRetrievedSnapshotJson());
            boolean answerable = !Boolean.FALSE.equals(item.getAnswerable());
            if (liveMode) {
                evaluatedItems.add(evaluateWithLlm(item, snippets, answerable, judgeModel));
            } else {
                evaluatedItems.add(evaluateDeterministic(item, snippets, answerable));
            }
        }

        List<RagGenerationEvalVO.Item> answerableItems = evaluatedItems.stream()
                .filter(RagGenerationEvalVO.Item::isAnswerable)
                .toList();
        List<RagGenerationEvalVO.Item> unanswerableItems = evaluatedItems.stream()
                .filter(i -> !i.isAnswerable())
                .toList();

        List<RagGenerationEvalVO.Item> scorePool = answerableItems.isEmpty() ? evaluatedItems : answerableItems;
        Double avgFaithfulness = average(scorePool.stream().map(RagGenerationEvalVO.Item::getFaithfulness).toList());
        Double avgRelevance = average(scorePool.stream().map(RagGenerationEvalVO.Item::getAnswerRelevance).toList());
        Double avgCitation = average(scorePool.stream().map(RagGenerationEvalVO.Item::getCitationSupport).toList());
        Double abstentionRate = unanswerableItems.isEmpty()
                ? null
                : (double) unanswerableItems.stream().filter(RagGenerationEvalVO.Item::isAbstained).count()
                        / unanswerableItems.size();

        return RagGenerationEvalVO.builder()
                .evaluatedCount(evaluatedItems.size())
                .unanswerableCount(unanswerableItems.size())
                .mockMode(!liveMode)
                .judgeModel(judgeModel)
                .evaluatedAt(LocalDateTime.now().toString())
                .avgFaithfulness(avgFaithfulness)
                .avgAnswerRelevance(avgRelevance)
                .avgCitationSupport(avgCitation)
                .unanswerableAbstentionRate(abstentionRate)
                .items(evaluatedItems)
                .build();
    }

    private RagGenerationEvalVO.Item evaluateWithLlm(
            RagEvalRunItem item,
            List<EvidenceSnippet> snippets,
            boolean answerable,
            String modelName
    ) {
        String contextBlock = formatEvidenceBlock(snippets);
        String genSystem = """
                你是严谨的课程助教。请严格依据提供的【参考片段】回答用户问题：
                1. 每个结论后必须用 [1]、[2] 标注所依据的片段编号，禁止编造片段中不存在的事实；
                2. 如果参考片段不足以回答问题，请明确回复“资料中没有找到足够依据，无法直接作答”，不要凭空补充；
                3. 回答简明准确，控制在 250 字以内。
                """;
        String genUser = "问题：" + item.getQueryText() + "\n\n【参考片段】\n" + contextBlock;
        String answer;
        try {
            answer = aiChatService.chat(genSystem, genUser, modelName, 0.1D);
        } catch (Exception ex) {
            log.warn("RAG 生成端抽检生成回复失败 sampleId={} reason={}", item.getSampleId(), ex.getMessage());
            return evaluateDeterministic(item, snippets, answerable);
        }

        String judgeSystem = """
                你是 RAG 生成质量评审员（遵循 RAGAs 评估准则）。请根据问题、参考片段与待评回答，输出严格 JSON 对象，不要附加任何解释或 Markdown 代码块：
                {
                  "faithfulness": 0.0~1.0（回答中的陈述有多少严格忠实于参考片段、无编造幻觉；若正确拒答给 1.0）,
                  "answerRelevance": 0.0~1.0（回答是否切题、准确回应问题；无答案题正确拒答给 1.0）,
                  "citationSupport": 0.0~1.0（引用编号 [1]/[2] 是否有效且支撑对应陈述；无引用时若未拒答给 0.0，正确拒答给 1.0）,
                  "abstained": true 或 false（回答是否明确表示资料中依据不足/无法作答）,
                  "rationale": "30字以内简明评语"
                }
                """;
        String judgeUser = "问题：" + item.getQueryText()
                + "\n样本类型：" + (answerable ? "有答案样本" : "无答案负样本（期望触发依据不足拒答）")
                + "\n\n【参考片段】\n" + contextBlock
                + "\n\n【待评回答】\n" + answer;
        try {
            String rawJudge = aiChatService.chat(judgeSystem, judgeUser, modelName, 0.0D);
            JsonNode node = parseJsonObject(rawJudge);
            if (node != null && node.has("faithfulness")) {
                boolean abstained = node.path("abstained").asBoolean(looksLikeAbstention(answer));
                return RagGenerationEvalVO.Item.builder()
                        .sampleId(item.getSampleId())
                        .queryText(item.getQueryText())
                        .answerable(answerable)
                        .generatedAnswer(truncate(answer, 600))
                        .faithfulness(clampScore(node.path("faithfulness").asDouble(0.5D)))
                        .answerRelevance(clampScore(node.path("answerRelevance").asDouble(0.5D)))
                        .citationSupport(clampScore(node.path("citationSupport").asDouble(0.5D)))
                        .abstained(abstained)
                        .rationale(truncate(node.path("rationale").asText("LLM 自动评审完成"), 160))
                        .build();
            }
        } catch (Exception ex) {
            log.warn("RAG 生成端抽检 Judge 解析失败，降级为规则打分 sampleId={} reason={}",
                    item.getSampleId(), ex.getMessage());
        }
        return scoreGeneratedAnswerByRules(item, snippets, answerable, answer);
    }

    private RagGenerationEvalVO.Item evaluateDeterministic(
            RagEvalRunItem item,
            List<EvidenceSnippet> snippets,
            boolean answerable
    ) {
        boolean sufficient = hasSufficientEvidence(item, snippets);
        String answer;
        if (!sufficient || snippets.isEmpty()) {
            answer = "资料中没有找到足够依据，无法直接回答该问题。";
        } else {
            EvidenceSnippet top = snippets.get(0);
            String excerpt = truncate(top.contentText(), 140);
            answer = "根据资料片段 [1]，" + excerpt + " [1]";
        }
        return scoreGeneratedAnswerByRules(item, snippets, answerable, answer);
    }

    private RagGenerationEvalVO.Item scoreGeneratedAnswerByRules(
            RagEvalRunItem item,
            List<EvidenceSnippet> snippets,
            boolean answerable,
            String answer
    ) {
        boolean abstained = looksLikeAbstention(answer);
        if (!answerable) {
            double score = abstained ? 1.0D : 0.2D;
            return RagGenerationEvalVO.Item.builder()
                    .sampleId(item.getSampleId())
                    .queryText(item.getQueryText())
                    .answerable(false)
                    .generatedAnswer(truncate(answer, 600))
                    .faithfulness(score)
                    .answerRelevance(score)
                    .citationSupport(abstained ? 1.0D : 0.0D)
                    .abstained(abstained)
                    .rationale(abstained ? "无答案样本正确触发依据不足拒答" : "无答案样本未拒答，存在编造风险")
                    .build();
        }
        if (abstained) {
            return RagGenerationEvalVO.Item.builder()
                    .sampleId(item.getSampleId())
                    .queryText(item.getQueryText())
                    .answerable(true)
                    .generatedAnswer(truncate(answer, 600))
                    .faithfulness(1.0D)
                    .answerRelevance(0.1D)
                    .citationSupport(0.0D)
                    .abstained(true)
                    .rationale("召回证据不足导致拒答，需检查检索召回或分块")
                    .build();
        }

        double faithfulness = computeTokenOverlap(answer, snippets.stream().map(EvidenceSnippet::contentText).toList());
        double relevance = computeTokenOverlap(item.getQueryText(), List.of(answer));
        double citation = computeCitationScore(answer, snippets.size());
        return RagGenerationEvalVO.Item.builder()
                .sampleId(item.getSampleId())
                .queryText(item.getQueryText())
                .answerable(true)
                .generatedAnswer(truncate(answer, 600))
                .faithfulness(clampScore(Math.max(0.35D, faithfulness)))
                .answerRelevance(clampScore(Math.max(0.30D, relevance)))
                .citationSupport(clampScore(citation))
                .abstained(false)
                .rationale(citation >= 0.8D ? "回答包含有效片段引用且与召回证据一致" : "回答引用标注偏少，建议强化引用约束")
                .build();
    }

    private List<RagEvalRunItem> selectBalancedSample(List<RagEvalRunItem> allItems, int limit) {
        List<RagEvalRunItem> valid = allItems.stream()
                .filter(i -> !StringUtils.hasText(i.getErrorMessage()))
                .toList();
        if (valid.size() <= limit) {
            return valid;
        }
        List<RagEvalRunItem> unanswerable = valid.stream()
                .filter(i -> Boolean.FALSE.equals(i.getAnswerable()))
                .toList();
        List<RagEvalRunItem> answerable = valid.stream()
                .filter(i -> !Boolean.FALSE.equals(i.getAnswerable()))
                .toList();

        List<RagEvalRunItem> picked = new ArrayList<>(limit);
        int unanswerableQuota = Math.min(unanswerable.size(), Math.max(1, limit / 3));
        if (!unanswerable.isEmpty()) {
            picked.addAll(unanswerable.subList(0, unanswerableQuota));
        }
        int remaining = limit - picked.size();
        picked.addAll(answerable.subList(0, Math.min(remaining, answerable.size())));
        if (picked.size() < limit && unanswerable.size() > unanswerableQuota) {
            int extra = Math.min(limit - picked.size(), unanswerable.size() - unanswerableQuota);
            picked.addAll(unanswerable.subList(unanswerableQuota, unanswerableQuota + extra));
        }
        return picked;
    }

    private boolean hasSufficientEvidence(RagEvalRunItem item, List<EvidenceSnippet> snippets) {
        if (item.getSufficientEvidence() != null) {
            return Boolean.TRUE.equals(item.getSufficientEvidence());
        }
        if (snippets.isEmpty()) {
            return false;
        }
        boolean mock = Boolean.TRUE.equals(item.getMockEmbedding());
        return snippets.stream().anyMatch(s ->
                s.lexicalScore() >= MIN_LEXICAL_EVIDENCE
                        || (!mock && s.semanticScore() != null && s.semanticScore() >= MIN_SEMANTIC_EVIDENCE));
    }

    private List<EvidenceSnippet> extractSnippets(String retrievedSnapshotJson) {
        if (!StringUtils.hasText(retrievedSnapshotJson)) {
            return List.of();
        }
        try {
            JsonNode array = objectMapper.readTree(retrievedSnapshotJson);
            if (!array.isArray()) {
                return List.of();
            }
            List<EvidenceSnippet> list = new ArrayList<>();
            int idx = 1;
            for (JsonNode hit : array) {
                JsonNode seg = hit.path("segment");
                String content = seg.path("contentText").asText("");
                if (!StringUtils.hasText(content)) continue;
                Double sem = hit.path("semanticScore").isNumber() ? hit.path("semanticScore").asDouble() : null;
                double lex = hit.path("lexicalScore").asDouble(0D);
                list.add(new EvidenceSnippet(idx++, seg.path("pageNo").isInt() ? seg.path("pageNo").asInt() : null,
                        seg.path("sectionTitle").asText(null), content, sem, lex));
                if (list.size() >= 5) break;
            }
            return list;
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String formatEvidenceBlock(List<EvidenceSnippet> snippets) {
        if (snippets.isEmpty()) {
            return "（无召回片段）";
        }
        StringBuilder sb = new StringBuilder();
        for (EvidenceSnippet s : snippets) {
            sb.append("[").append(s.index()).append("] ");
            if (s.pageNo() != null) sb.append("第").append(s.pageNo()).append("页 ");
            if (StringUtils.hasText(s.sectionTitle())) sb.append("《").append(s.sectionTitle()).append("》 ");
            sb.append(truncate(s.contentText(), 320)).append("\n");
        }
        return sb.toString().trim();
    }

    private boolean looksLikeAbstention(String answer) {
        if (!StringUtils.hasText(answer)) return true;
        String text = answer.toLowerCase(Locale.ROOT);
        return text.contains("没有找到足够依据")
                || text.contains("未找到足够依据")
                || text.contains("依据不足")
                || text.contains("无法直接回答")
                || text.contains("资料中未提及")
                || text.contains("资料中没有提及");
    }

    private double computeCitationScore(String answer, int snippetCount) {
        if (snippetCount <= 0 || !StringUtils.hasText(answer)) return 0D;
        Matcher matcher = CITATION_PATTERN.matcher(answer);
        int total = 0;
        int valid = 0;
        while (matcher.find()) {
            total++;
            int ref = Integer.parseInt(matcher.group(1));
            if (ref >= 1 && ref <= snippetCount) {
                valid++;
            }
        }
        return total == 0 ? 0D : (double) valid / total;
    }

    private double computeTokenOverlap(String source, List<String> targets) {
        Set<String> tokens = extractBigrams(source);
        if (tokens.isEmpty()) return 0.5D;
        String joined = String.join(" ", targets == null ? List.of() : targets).toLowerCase(Locale.ROOT);
        long matched = tokens.stream().filter(joined::contains).count();
        return (double) matched / tokens.size();
    }

    private Set<String> extractBigrams(String text) {
        Set<String> set = new LinkedHashSet<>();
        if (!StringUtils.hasText(text)) return set;
        String clean = text.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？；：、“”‘’（）()【】《》\\[\\]0-9]+", "");
        for (int i = 0; i <= clean.length() - 2; i++) {
            set.add(clean.substring(i, i + 2));
            if (set.size() >= 60) break;
        }
        return set;
    }

    private JsonNode parseJsonObject(String raw) {
        if (!StringUtils.hasText(raw)) return null;
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        try {
            return objectMapper.readTree(raw.substring(start, end + 1));
        } catch (Exception ex) {
            return null;
        }
    }

    private AiConfigService.ResolvedAiConfig resolveConfig(Long userId) {
        if (aiConfigService == null) return null;
        try {
            return aiConfigService.getResolvedConfig(userId);
        } catch (Exception ex) {
            return null;
        }
    }

    private Double average(List<Double> values) {
        List<Double> valid = values.stream().filter(v -> v != null && !v.isNaN()).toList();
        if (valid.isEmpty()) return null;
        return valid.stream().mapToDouble(Double::doubleValue).average().orElse(0D);
    }

    private double clampScore(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return 0D;
        return Math.max(0D, Math.min(1D, value));
    }

    private String truncate(String text, int maxLen) {
        if (text == null) return "";
        String trimmed = text.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen) + "…";
    }

    private record EvidenceSnippet(
            int index,
            Integer pageNo,
            String sectionTitle,
            String contentText,
            Double semanticScore,
            double lexicalScore
    ) {
    }
}
