package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.common.util.Sm2Scheduler;
import com.aiassistant.learning.dto.mastery.KnowledgeMasteryQuery;
import com.aiassistant.learning.dto.review.FlashcardGenerateRequest;
import com.aiassistant.learning.dto.review.ReviewCardCreateRequest;
import com.aiassistant.learning.dto.review.ReviewCardPageQuery;
import com.aiassistant.learning.dto.review.ReviewCardRateRequest;
import com.aiassistant.learning.dto.wrongquestion.WrongQuestionPageQuery;
import com.aiassistant.learning.entity.AiGenerationRecord;
import com.aiassistant.learning.entity.PersonalNote;
import com.aiassistant.learning.entity.SpacedReviewCard;
import com.aiassistant.learning.entity.SpacedReviewLog;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.PersonalNoteMapper;
import com.aiassistant.learning.mapper.SpacedReviewCardMapper;
import com.aiassistant.learning.mapper.SpacedReviewLogMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.SpacedReviewService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.vo.ai.AiConfigVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.review.FlashcardGenerateResultVO;
import com.aiassistant.learning.vo.review.ReviewCardVO;
import com.aiassistant.learning.vo.review.ReviewForecastDayVO;
import com.aiassistant.learning.vo.review.ReviewTodayOverviewVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 间隔重复复习与闪卡业务实现类。
 *
 * <p>核心能力：
 * <ol>
 *   <li>自动幂等同步错题本（WrongQuestion）与薄弱知识点（KnowledgeMastery &lt; 70%）到间隔重复队列；</li>
 *   <li>采用 SM-2 算法根据 4 档记忆反馈动态计算下次复习时间与 EF 系数，并输出未来 7 天负荷预测；</li>
 *   <li>支持将学习总结或个人笔记一键抽取为闪卡（优先 AI 抽取，未配置或演示模式自动平滑回退规则抽取）。</li>
 * </ol>
 * </p>
 */
@Service
public class SpacedReviewServiceImpl implements SpacedReviewService {

    public static final String SOURCE_WRONG_QUESTION = "WRONG_QUESTION";
    public static final String SOURCE_KNOWLEDGE_POINT = "KNOWLEDGE_POINT";
    public static final String SOURCE_SUMMARY = "SUMMARY";
    public static final String SOURCE_NOTE = "NOTE";
    public static final String SOURCE_MANUAL = "MANUAL";

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_MASTERED = "MASTERED";
    public static final String STATUS_SUSPENDED = "SUSPENDED";

    private static final Logger log = LoggerFactory.getLogger(SpacedReviewServiceImpl.class);
    private static final int MAX_SYNC_WRONG_QUESTIONS = 100;
    private static final int MAX_SYNC_WEAK_POINTS = 40;
    private static final int FORECAST_DAYS = 7;
    private static final Pattern HEADING_PATTERN = Pattern.compile("^#{1,6}\\s+(.+)$");
    private static final Pattern COLON_PAIR_PATTERN = Pattern.compile("^([^：:]{2,42})[：:]\\s*(.{6,})$");
    private static final Pattern JSON_ARRAY_PATTERN = Pattern.compile("\\[.*]", Pattern.DOTALL);

    private final SpacedReviewCardMapper cardMapper;
    private final SpacedReviewLogMapper logMapper;
    private final WrongQuestionService wrongQuestionService;
    private final KnowledgeMasteryService knowledgeMasteryService;
    private final StudyMaterialService studyMaterialService;
    private final AiGenerationRecordMapper aiGenerationRecordMapper;
    private final PersonalNoteMapper personalNoteMapper;
    private final AiConfigService aiConfigService;
    private final AiChatService aiChatService;
    private final ObjectMapper objectMapper;

    public SpacedReviewServiceImpl(
            SpacedReviewCardMapper cardMapper,
            SpacedReviewLogMapper logMapper,
            WrongQuestionService wrongQuestionService,
            KnowledgeMasteryService knowledgeMasteryService,
            StudyMaterialService studyMaterialService,
            AiGenerationRecordMapper aiGenerationRecordMapper,
            PersonalNoteMapper personalNoteMapper,
            AiConfigService aiConfigService,
            AiChatService aiChatService,
            ObjectMapper objectMapper
    ) {
        this.cardMapper = cardMapper;
        this.logMapper = logMapper;
        this.wrongQuestionService = wrongQuestionService;
        this.knowledgeMasteryService = knowledgeMasteryService;
        this.studyMaterialService = studyMaterialService;
        this.aiGenerationRecordMapper = aiGenerationRecordMapper;
        this.personalNoteMapper = personalNoteMapper;
        this.aiConfigService = aiConfigService;
        this.aiChatService = aiChatService;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReviewTodayOverviewVO getTodayOverview(Long userId, int limit) {
        syncFromLearningRecords(userId);
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        int safeLimit = Math.max(1, Math.min(50, limit));

        List<SpacedReviewCard> allCards = cardMapper.selectList(new LambdaQueryWrapper<SpacedReviewCard>()
                .eq(SpacedReviewCard::getUserId, userId)
                .orderByAsc(SpacedReviewCard::getNextReviewAt)
                .orderByAsc(SpacedReviewCard::getId));

        List<SpacedReviewCard> activeCards = allCards.stream()
                .filter(card -> STATUS_ACTIVE.equals(card.getStatus()))
                .toList();
        long masteredCards = allCards.stream()
                .filter(card -> STATUS_MASTERED.equals(card.getStatus()))
                .count();

        List<SpacedReviewCard> dueCards = activeCards.stream()
                .filter(card -> isDueNow(card, now))
                .sorted(Comparator
                        .comparing(SpacedReviewCard::getNextReviewAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(SpacedReviewCard::getLapses, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(SpacedReviewCard::getId))
                .toList();

        long dueWrong = dueCards.stream().filter(c -> SOURCE_WRONG_QUESTION.equals(c.getSourceType())).count();
        long dueWeakKp = dueCards.stream().filter(c -> SOURCE_KNOWLEDGE_POINT.equals(c.getSourceType())).count();
        long dueFlashcard = dueCards.size() - dueWrong - dueWeakKp;

        List<SpacedReviewLog> recentLogs = logMapper.selectList(new LambdaQueryWrapper<SpacedReviewLog>()
                .eq(SpacedReviewLog::getUserId, userId)
                .ge(SpacedReviewLog::getReviewedAt, today.minusDays(60).atStartOfDay())
                .orderByDesc(SpacedReviewLog::getReviewedAt));

        long reviewedToday = recentLogs.stream()
                .filter(item -> item.getReviewedAt() != null && item.getReviewedAt().toLocalDate().equals(today))
                .count();
        int streakDays = calculateStreakDays(recentLogs, today);

        List<ReviewForecastDayVO> forecastDays = buildForecastDays(activeCards, today, now);

        return ReviewTodayOverviewVO.builder()
                .dueCount((long) dueCards.size())
                .dueWrongQuestionCount(dueWrong)
                .dueKnowledgePointCount(dueWeakKp)
                .dueFlashcardCount(dueFlashcard)
                .reviewedTodayCount(reviewedToday)
                .totalActiveCards((long) activeCards.size())
                .masteredCards(masteredCards)
                .streakDays(streakDays)
                .forecastDays(forecastDays)
                .dueCards(dueCards.stream().limit(safeLimit).map(card -> toVO(card, now)).toList())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PageVO<ReviewCardVO> pageCards(Long userId, ReviewCardPageQuery query) {
        syncFromLearningRecords(userId);
        LocalDateTime now = LocalDateTime.now();

        List<SpacedReviewCard> cards = cardMapper.selectList(new LambdaQueryWrapper<SpacedReviewCard>()
                .eq(SpacedReviewCard::getUserId, userId)
                .eq(StringUtils.hasText(query.getSourceType()), SpacedReviewCard::getSourceType,
                        normalizeUpper(query.getSourceType()))
                .orderByAsc(SpacedReviewCard::getNextReviewAt)
                .orderByDesc(SpacedReviewCard::getId));

        String statusFilter = normalizeUpper(query.getStatus());
        String keyword = query.getKeyword() == null ? "" : query.getKeyword().trim().toLowerCase(Locale.ROOT);

        List<ReviewCardVO> filtered = cards.stream()
                .filter(card -> matchesStatusFilter(card, statusFilter, now))
                .filter(card -> matchesKeyword(card, keyword))
                .map(card -> toVO(card, now))
                .toList();

        long total = filtered.size();
        long current = query.getCurrent() == null ? 1L : Math.max(1L, query.getCurrent());
        long size = query.getSize() == null ? 12L : Math.max(1L, Math.min(50L, query.getSize()));
        int fromIndex = (int) Math.min(total, (current - 1) * size);
        int toIndex = (int) Math.min(total, fromIndex + size);

        return PageVO.<ReviewCardVO>builder()
                .current(current)
                .size(size)
                .total(total)
                .pages(total == 0 ? 0L : (long) Math.ceil((double) total / size))
                .records(filtered.subList(fromIndex, toIndex))
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReviewCardVO createCard(Long userId, ReviewCardCreateRequest request) {
        LocalDateTime now = LocalDateTime.now();
        String materialTitle = resolveOwnedMaterialTitle(userId, request.getMaterialId());

        SpacedReviewCard card = newInitialCard(userId, SOURCE_MANUAL, null, null, now);
        card.setMaterialId(request.getMaterialId());
        card.setMaterialTitle(materialTitle);
        card.setKnowledgePoint(trimToMax(request.getKnowledgePoint(), 120));
        card.setFrontText(trimToMax(request.getFrontText(), 1000));
        card.setBackText(trimToMax(request.getBackText(), 4000));
        card.setHintText(trimToMax(request.getHintText(), 500));
        cardMapper.insert(card);
        return toVO(card, now);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReviewCardVO rateCard(Long userId, Long cardId, ReviewCardRateRequest request) {
        SpacedReviewCard card = requireOwnedCard(userId, cardId);
        LocalDateTime now = LocalDateTime.now();

        int previousInterval = card.getIntervalDays() == null ? 0 : card.getIntervalDays();
        Sm2Scheduler.State state = new Sm2Scheduler.State(
                card.getEaseFactor(),
                previousInterval,
                card.getRepetitions() == null ? 0 : card.getRepetitions(),
                card.getLapses() == null ? 0 : card.getLapses()
        );
        Sm2Scheduler.ScheduleResult result = Sm2Scheduler.schedule(state, request.getQuality(), now);

        card.setEaseFactor(result.easeFactor());
        card.setIntervalDays(result.intervalDays());
        card.setRepetitions(result.repetitions());
        card.setLapses(result.lapses());
        card.setLastQuality(request.getQuality());
        card.setLastReviewedAt(now);
        card.setNextReviewAt(result.nextReviewAt());
        if (!STATUS_SUSPENDED.equals(card.getStatus())) {
            card.setStatus(result.status());
        }
        cardMapper.updateById(card);

        SpacedReviewLog reviewLog = new SpacedReviewLog();
        reviewLog.setUserId(userId);
        reviewLog.setCardId(card.getId());
        reviewLog.setQuality(request.getQuality());
        reviewLog.setPreviousIntervalDays(previousInterval);
        reviewLog.setNextIntervalDays(result.intervalDays());
        reviewLog.setEaseFactorAfter(result.easeFactor());
        reviewLog.setReviewedAt(now);
        logMapper.insert(reviewLog);

        return toVO(card, now);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReviewCardVO updateCardStatus(Long userId, Long cardId, String status) {
        SpacedReviewCard card = requireOwnedCard(userId, cardId);
        String normalized = normalizeUpper(status);
        if (!Set.of(STATUS_ACTIVE, STATUS_SUSPENDED, STATUS_MASTERED).contains(normalized)) {
            throw new BusinessException("不支持的卡片状态：" + status);
        }
        LocalDateTime now = LocalDateTime.now();
        card.setStatus(normalized);
        if (STATUS_ACTIVE.equals(normalized) && (card.getNextReviewAt() == null || card.getNextReviewAt().isAfter(now.plusDays(30)))) {
            card.setNextReviewAt(now);
        }
        cardMapper.updateById(card);
        return toVO(card, now);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCard(Long userId, Long cardId) {
        SpacedReviewCard card = requireOwnedCard(userId, cardId);
        cardMapper.deleteById(card.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FlashcardGenerateResultVO generateFromSummary(Long userId, Long summaryRecordId, FlashcardGenerateRequest request) {
        AiGenerationRecord summary = aiGenerationRecordMapper.selectOne(new LambdaQueryWrapper<AiGenerationRecord>()
                .eq(AiGenerationRecord::getId, summaryRecordId)
                .eq(AiGenerationRecord::getUserId, userId)
                .last("limit 1"));
        if (summary == null || !StringUtils.hasText(summary.getOutputText())) {
            throw new BusinessException(404, "未找到可用的学习总结内容");
        }
        String materialTitle = resolveOwnedMaterialTitle(userId, summary.getMaterialId());
        int maxCards = request == null || request.getMaxCards() == null ? 6 : Math.max(1, Math.min(12, request.getMaxCards()));

        ExtractionResult extracted = extractFlashcards(
                userId,
                materialTitle == null ? "学习总结" : materialTitle,
                summary.getOutputText(),
                maxCards
        );

        return persistGeneratedFlashcards(
                userId,
                SOURCE_SUMMARY,
                summary.getId(),
                summary.getMaterialId(),
                materialTitle,
                extracted
        );
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FlashcardGenerateResultVO generateFromNote(Long userId, Long noteId, FlashcardGenerateRequest request) {
        PersonalNote note = personalNoteMapper.findOwned(userId, noteId);
        if (note == null) {
            throw new BusinessException(404, "笔记不存在");
        }
        String noteBody = StringUtils.hasText(note.getContentText()) ? note.getContentText() : note.getSourceExcerpt();
        if (!StringUtils.hasText(noteBody)) {
            throw new BusinessException("这条笔记正文为空，先写一点要点再生成闪卡吧");
        }
        String title = StringUtils.hasText(note.getTitle()) ? note.getTitle() : (StringUtils.hasText(note.getSourceTitle()) ? note.getSourceTitle() : "个人笔记");
        Long materialId = "MATERIAL".equalsIgnoreCase(note.getSourceType()) ? note.getSourceId() : null;
        String materialTitle = materialId != null ? resolveOwnedMaterialTitle(userId, materialId) : title;
        int maxCards = request == null || request.getMaxCards() == null ? 6 : Math.max(1, Math.min(12, request.getMaxCards()));

        ExtractionResult extracted = extractFlashcards(userId, title, noteBody, maxCards);
        return persistGeneratedFlashcards(
                userId,
                SOURCE_NOTE,
                note.getId(),
                materialId,
                materialTitle,
                extracted
        );
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int syncFromLearningRecords(Long userId) {
        LocalDateTime now = LocalDateTime.now();
        List<SpacedReviewCard> existing = cardMapper.selectList(new LambdaQueryWrapper<SpacedReviewCard>()
                .eq(SpacedReviewCard::getUserId, userId)
                .in(SpacedReviewCard::getSourceType, List.of(SOURCE_WRONG_QUESTION, SOURCE_KNOWLEDGE_POINT)));

        Set<String> existingKeys = existing.stream()
                .map(SpacedReviewCard::getSourceKey)
                .filter(StringUtils::hasText)
                .collect(Collectors.toCollection(HashSet::new));

        int inserted = 0;

        // 1. 同步错题本中的错题
        WrongQuestionPageQuery wrongQuery = new WrongQuestionPageQuery();
        wrongQuery.setCurrent(1L);
        wrongQuery.setSize((long) MAX_SYNC_WRONG_QUESTIONS);
        PageVO<WrongQuestionVO> wrongPage = wrongQuestionService.pageWrongQuestions(userId, wrongQuery);
        if (wrongPage != null && wrongPage.getRecords() != null) {
            for (WrongQuestionVO item : wrongPage.getRecords()) {
                if (item.getAnswerId() == null || !StringUtils.hasText(item.getStemText())) {
                    continue;
                }
                String key = "WQ:" + item.getAnswerId();
                if (!existingKeys.add(key)) {
                    continue;
                }
                SpacedReviewCard card = newInitialCard(userId, SOURCE_WRONG_QUESTION, item.getAnswerId(), key, now);
                card.setMaterialId(item.getMaterialId());
                card.setMaterialTitle(trimToMax(item.getMaterialTitle(), 200));
                card.setKnowledgePoint(trimToMax(item.getKnowledgePoint(), 120));
                card.setFrontText(buildWrongQuestionFront(item));
                card.setBackText(buildWrongQuestionBack(item));
                card.setHintText(trimToMax(buildWrongQuestionHint(item), 500));
                cardMapper.insert(card);
                inserted++;
            }
        }

        // 2. 同步知识掌握度中的薄弱知识点（掌握度 < 70%）
        KnowledgeMasteryQuery masteryQuery = new KnowledgeMasteryQuery();
        masteryQuery.setCurrent(1L);
        masteryQuery.setSize((long) MAX_SYNC_WEAK_POINTS);
        KnowledgeMasteryOverviewVO mastery = knowledgeMasteryService.overview(userId, masteryQuery);
        if (mastery != null && mastery.getPage() != null && mastery.getPage().getRecords() != null) {
            for (KnowledgeMasteryItemVO item : mastery.getPage().getRecords()) {
                if (!StringUtils.hasText(item.getKnowledgePoint())
                        || "未标注知识点".equals(item.getKnowledgePoint().trim())) {
                    continue;
                }
                int percent = item.getMasteryPercent() == null ? 100 : item.getMasteryPercent();
                int wrongCount = item.getWrongCount() == null ? 0 : item.getWrongCount();
                if (percent >= 70 && wrongCount == 0) {
                    continue;
                }
                String normalizedPoint = item.getKnowledgePoint().trim();
                String key = "KP:" + (item.getMaterialId() == null ? 0L : item.getMaterialId()) + ":"
                        + Integer.toHexString(normalizedPoint.hashCode());
                if (!existingKeys.add(key)) {
                    continue;
                }
                SpacedReviewCard card = newInitialCard(userId, SOURCE_KNOWLEDGE_POINT, item.getMaterialId(), key, now);
                card.setMaterialId(item.getMaterialId());
                card.setMaterialTitle(trimToMax(item.getMaterialTitle(), 200));
                card.setKnowledgePoint(trimToMax(normalizedPoint, 120));
                card.setFrontText(trimToMax("薄弱知识点复盘：请复述「" + normalizedPoint + "」的核心概念、易错点与典型例题思路。", 1000));
                card.setBackText(trimToMax(buildWeakKnowledgeBack(item), 4000));
                card.setHintText(trimToMax("来源资料：" + (StringUtils.hasText(item.getMaterialTitle()) ? item.getMaterialTitle() : "学习记录"), 500));
                cardMapper.insert(card);
                inserted++;
            }
        }

        return inserted;
    }

    private FlashcardGenerateResultVO persistGeneratedFlashcards(
            Long userId,
            String sourceType,
            Long sourceId,
            Long materialId,
            String materialTitle,
            ExtractionResult extracted
    ) {
        LocalDateTime now = LocalDateTime.now();
        List<SpacedReviewCard> existing = cardMapper.selectList(new LambdaQueryWrapper<SpacedReviewCard>()
                .eq(SpacedReviewCard::getUserId, userId)
                .eq(SpacedReviewCard::getSourceType, sourceType)
                .eq(SpacedReviewCard::getSourceId, sourceId));
        Set<String> existingFronts = existing.stream()
                .map(card -> normalizeCompare(card.getFrontText()))
                .collect(Collectors.toCollection(HashSet::new));

        List<ReviewCardVO> created = new ArrayList<>();
        for (FlashcardDraft draft : extracted.drafts()) {
            String front = trimToMax(draft.front(), 1000);
            String back = trimToMax(draft.back(), 4000);
            if (!StringUtils.hasText(front) || !StringUtils.hasText(back)) {
                continue;
            }
            if (!existingFronts.add(normalizeCompare(front))) {
                continue;
            }
            String key = sourceType + ":" + sourceId + ":" + Integer.toHexString(normalizeCompare(front).hashCode());
            SpacedReviewCard card = newInitialCard(userId, sourceType, sourceId, key, now);
            card.setMaterialId(materialId);
            card.setMaterialTitle(trimToMax(materialTitle, 200));
            card.setKnowledgePoint(trimToMax(draft.knowledgePoint(), 120));
            card.setFrontText(front);
            card.setBackText(back);
            card.setHintText(trimToMax(draft.hint(), 500));
            cardMapper.insert(card);
            created.add(toVO(card, now));
        }

        return FlashcardGenerateResultVO.builder()
                .sourceType(sourceType)
                .sourceId(sourceId)
                .generationMode(extracted.mode())
                .createdCount(created.size())
                .cards(created)
                .build();
    }

    private ExtractionResult extractFlashcards(Long userId, String title, String content, int maxCards) {
        String trimmedContent = content.trim();
        if (trimmedContent.length() > 6000) {
            trimmedContent = trimmedContent.substring(0, 6000);
        }

        try {
            AiConfigVO config = aiConfigService.getConfig(userId);
            if (config != null && Boolean.TRUE.equals(config.getEnabled()) && !Boolean.TRUE.equals(config.getMockMode())) {
                String systemPrompt = """
                        你是一名擅长主动回忆与间隔重复学习的助教。
                        请从用户提供的学习总结或个人笔记中提炼高质量记忆闪卡，严格只返回 JSON 数组，不要输出任何额外解释或代码块以外的文本。
                        每个元素包含字段：
                        - front: 清晰具体的提问或回忆提示（不超过120字）
                        - back: 准确精炼的答案或要点（不超过400字）
                        - knowledgePoint: 对应的知识点短标签（不超过30字，可为空）
                        - hint: 一句记忆线索或易错提醒（不超过80字，可为空）
                        """;
                String userPrompt = "标题：" + title + "\n请提炼最多 " + maxCards + " 张闪卡，直接输出 JSON 数组。\n正文：\n" + trimmedContent;
                String reply = aiChatService.chat(systemPrompt, userPrompt, config.getDefaultModel(), 0.3);
                List<FlashcardDraft> aiCards = parseAiFlashcards(reply, maxCards);
                if (!aiCards.isEmpty()) {
                    return new ExtractionResult(GenerationModes.LIVE, aiCards);
                }
            }
        } catch (Exception ex) {
            log.warn("AI 闪卡抽取失败，降级为结构化规则抽取: {}", ex.getMessage());
        }

        List<FlashcardDraft> ruleCards = extractFlashcardsByRules(title, trimmedContent, maxCards);
        return new ExtractionResult(GenerationModes.MOCK, ruleCards);
    }

    private List<FlashcardDraft> parseAiFlashcards(String rawReply, int maxCards) {
        if (!StringUtils.hasText(rawReply)) {
            return List.of();
        }
        String candidate = rawReply.trim();
        Matcher matcher = JSON_ARRAY_PATTERN.matcher(candidate);
        if (matcher.find()) {
            candidate = matcher.group();
        }
        try {
            JsonNode root = objectMapper.readTree(candidate);
            if (!root.isArray()) {
                return List.of();
            }
            List<FlashcardDraft> result = new ArrayList<>();
            for (JsonNode node : root) {
                if (result.size() >= maxCards) {
                    break;
                }
                String front = node.path("front").asText("").trim();
                String back = node.path("back").asText("").trim();
                String kp = node.path("knowledgePoint").asText("").trim();
                String hint = node.path("hint").asText("").trim();
                if (StringUtils.hasText(front) && StringUtils.hasText(back)) {
                    result.add(new FlashcardDraft(front, back, kp, hint));
                }
            }
            return result;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /**
     * 结构化规则抽取：解析 Markdown 标题小节、冒号定义条目与核心段落，保证无 AI Key 时也能稳定一键成卡。
     */
    List<FlashcardDraft> extractFlashcardsByRules(String title, String content, int maxCards) {
        List<FlashcardDraft> drafts = new ArrayList<>();
        String[] lines = content.replace("\r\n", "\n").split("\n");

        // 1. 优先按 Markdown 标题分段抽取
        String currentHeading = null;
        StringBuilder sectionBody = new StringBuilder();
        for (String rawLine : lines) {
            String line = rawLine.trim();
            Matcher headingMatcher = HEADING_PATTERN.matcher(line);
            if (headingMatcher.matches()) {
                flushSectionCard(drafts, currentHeading, sectionBody.toString(), title, maxCards);
                currentHeading = stripMarkdown(headingMatcher.group(1));
                sectionBody.setLength(0);
            } else if (!line.isEmpty()) {
                if (sectionBody.length() > 0) {
                    sectionBody.append('\n');
                }
                sectionBody.append(stripBullet(line));
            }
        }
        flushSectionCard(drafts, currentHeading, sectionBody.toString(), title, maxCards);

        // 2. 不足时补充“概念：解释”条目
        if (drafts.size() < maxCards) {
            Set<String> seen = drafts.stream().map(d -> normalizeCompare(d.front())).collect(Collectors.toCollection(HashSet::new));
            for (String rawLine : lines) {
                if (drafts.size() >= maxCards) {
                    break;
                }
                String clean = stripBullet(rawLine.trim());
                Matcher pair = COLON_PAIR_PATTERN.matcher(clean);
                if (pair.matches()) {
                    String term = stripMarkdown(pair.group(1));
                    String definition = stripMarkdown(pair.group(2));
                    String front = "请简述「" + term + "」的核心要点？";
                    if (seen.add(normalizeCompare(front))) {
                        drafts.add(new FlashcardDraft(front, definition, term, "来源：" + title));
                    }
                }
            }
        }

        // 3. 仍为空时按段落切分兜底
        if (drafts.isEmpty()) {
            String[] paragraphs = content.replace("\r\n", "\n").split("\\n\\s*\\n+");
            int index = 1;
            for (String paragraph : paragraphs) {
                if (drafts.size() >= maxCards) {
                    break;
                }
                String clean = stripMarkdown(paragraph.trim());
                if (clean.length() < 8) {
                    continue;
                }
                String front = paragraphs.length == 1
                        ? "请回顾「" + title + "」的核心内容与关键结论。"
                        : "请回顾「" + title + "」第 " + index + " 部分的核心要点。";
                drafts.add(new FlashcardDraft(front, clean, trimToMax(title, 30), "主动回忆后再翻面核对"));
                index++;
            }
        }

        return drafts.size() > maxCards ? drafts.subList(0, maxCards) : drafts;
    }

    private void flushSectionCard(
            List<FlashcardDraft> drafts,
            String heading,
            String body,
            String title,
            int maxCards
    ) {
        if (drafts.size() >= maxCards || !StringUtils.hasText(heading)) {
            return;
        }
        String cleanBody = stripMarkdown(body.trim());
        if (cleanBody.length() < 8) {
            return;
        }
        String front = "关于「" + heading + "」，关键内容与记忆要点是什么？";
        drafts.add(new FlashcardDraft(front, trimToMax(cleanBody, 800), trimToMax(heading, 30), "来源：" + title));
    }

    private List<ReviewForecastDayVO> buildForecastDays(List<SpacedReviewCard> activeCards, LocalDate today, LocalDateTime now) {
        Map<LocalDate, Long> counts = new LinkedHashMap<>();
        for (int i = 0; i < FORECAST_DAYS; i++) {
            counts.put(today.plusDays(i), 0L);
        }
        for (SpacedReviewCard card : activeCards) {
            LocalDateTime nextAt = card.getNextReviewAt();
            LocalDate bucket;
            if (nextAt == null || !nextAt.isAfter(now) || nextAt.toLocalDate().isBefore(today)) {
                bucket = today;
            } else {
                bucket = nextAt.toLocalDate();
            }
            if (counts.containsKey(bucket)) {
                counts.put(bucket, counts.get(bucket) + 1);
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new ReviewForecastDayVO(entry.getKey().toString(), entry.getValue()))
                .toList();
    }

    private int calculateStreakDays(List<SpacedReviewLog> logs, LocalDate today) {
        Set<LocalDate> reviewedDays = logs.stream()
                .map(SpacedReviewLog::getReviewedAt)
                .filter(Objects::nonNull)
                .map(LocalDateTime::toLocalDate)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        LocalDate cursor = reviewedDays.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (reviewedDays.contains(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    private SpacedReviewCard newInitialCard(Long userId, String sourceType, Long sourceId, String sourceKey, LocalDateTime now) {
        SpacedReviewCard card = new SpacedReviewCard();
        card.setUserId(userId);
        card.setSourceType(sourceType);
        card.setSourceId(sourceId);
        card.setSourceKey(sourceKey);
        card.setEaseFactor(Sm2Scheduler.DEFAULT_EASE_FACTOR);
        card.setIntervalDays(0);
        card.setRepetitions(0);
        card.setLapses(0);
        card.setNextReviewAt(now);
        card.setStatus(STATUS_ACTIVE);
        return card;
    }

    private SpacedReviewCard requireOwnedCard(Long userId, Long cardId) {
        SpacedReviewCard card = cardMapper.selectOne(new LambdaQueryWrapper<SpacedReviewCard>()
                .eq(SpacedReviewCard::getId, cardId)
                .eq(SpacedReviewCard::getUserId, userId)
                .last("limit 1"));
        if (card == null) {
            throw new BusinessException(404, "复习卡片不存在");
        }
        return card;
    }

    private String resolveOwnedMaterialTitle(Long userId, Long materialId) {
        if (materialId == null) {
            return null;
        }
        StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        return material == null ? null : material.getTitle();
    }

    private boolean isDueNow(SpacedReviewCard card, LocalDateTime now) {
        return STATUS_ACTIVE.equals(card.getStatus())
                && (card.getNextReviewAt() == null || !card.getNextReviewAt().isAfter(now));
    }

    private boolean matchesStatusFilter(SpacedReviewCard card, String statusFilter, LocalDateTime now) {
        if (!StringUtils.hasText(statusFilter) || "ALL".equals(statusFilter)) {
            return true;
        }
        if ("DUE".equals(statusFilter)) {
            return isDueNow(card, now);
        }
        return statusFilter.equals(card.getStatus());
    }

    private boolean matchesKeyword(SpacedReviewCard card, String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return true;
        }
        return contains(card.getFrontText(), keyword)
                || contains(card.getBackText(), keyword)
                || contains(card.getKnowledgePoint(), keyword)
                || contains(card.getMaterialTitle(), keyword);
    }

    private boolean contains(String source, String keyword) {
        return source != null && source.toLowerCase(Locale.ROOT).contains(keyword);
    }

    private ReviewCardVO toVO(SpacedReviewCard card, LocalDateTime now) {
        int retention = Sm2Scheduler.estimateRetentionPercent(
                card.getIntervalDays(),
                card.getRepetitions(),
                card.getLastReviewedAt(),
                card.getCreatedAt(),
                now
        );
        return ReviewCardVO.builder()
                .id(card.getId())
                .sourceType(card.getSourceType())
                .sourceId(card.getSourceId())
                .materialId(card.getMaterialId())
                .materialTitle(card.getMaterialTitle())
                .knowledgePoint(card.getKnowledgePoint())
                .frontText(card.getFrontText())
                .backText(card.getBackText())
                .hintText(card.getHintText())
                .easeFactor(card.getEaseFactor() == null ? Sm2Scheduler.DEFAULT_EASE_FACTOR : card.getEaseFactor())
                .intervalDays(card.getIntervalDays() == null ? 0 : card.getIntervalDays())
                .repetitions(card.getRepetitions() == null ? 0 : card.getRepetitions())
                .lapses(card.getLapses() == null ? 0 : card.getLapses())
                .lastQuality(card.getLastQuality())
                .lastReviewedAt(card.getLastReviewedAt())
                .nextReviewAt(card.getNextReviewAt())
                .status(card.getStatus())
                .dueNow(isDueNow(card, now))
                .retentionPercent(retention)
                .createdAt(card.getCreatedAt())
                .build();
    }

    private String buildWrongQuestionFront(WrongQuestionVO item) {
        StringBuilder sb = new StringBuilder(item.getStemText().trim());
        List<String> options = new ArrayList<>();
        if (StringUtils.hasText(item.getOptionA())) options.add("A. " + item.getOptionA().trim());
        if (StringUtils.hasText(item.getOptionB())) options.add("B. " + item.getOptionB().trim());
        if (StringUtils.hasText(item.getOptionC())) options.add("C. " + item.getOptionC().trim());
        if (StringUtils.hasText(item.getOptionD())) options.add("D. " + item.getOptionD().trim());
        if (!options.isEmpty()) {
            sb.append("\n\n").append(String.join("\n", options));
        }
        return trimToMax(sb.toString(), 1000);
    }

    private String buildWrongQuestionBack(WrongQuestionVO item) {
        StringBuilder sb = new StringBuilder();
        sb.append("参考答案：").append(StringUtils.hasText(item.getCorrectAnswer()) ? item.getCorrectAnswer().trim() : "见解析");
        if (StringUtils.hasText(item.getAnswerAnalysis())) {
            sb.append("\n\n答案解析：\n").append(item.getAnswerAnalysis().trim());
        }
        return trimToMax(sb.toString(), 4000);
    }

    private String buildWrongQuestionHint(WrongQuestionVO item) {
        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(item.getUserAnswer())) {
            sb.append("上次作答：").append(item.getUserAnswer().trim());
        }
        if (StringUtils.hasText(item.getReviewComment())) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(item.getReviewComment().trim());
        }
        return sb.toString();
    }

    private String buildWeakKnowledgeBack(KnowledgeMasteryItemVO item) {
        int percent = item.getMasteryPercent() == null ? 0 : item.getMasteryPercent();
        int wrong = item.getWrongCount() == null ? 0 : item.getWrongCount();
        int attempts = item.getAttemptCount() == null ? 0 : item.getAttemptCount();
        StringBuilder sb = new StringBuilder();
        sb.append("当前掌握度：").append(percent).append("%（累计作答 ")
                .append(attempts).append(" 次，错题 ").append(wrong).append(" 次）");
        if (StringUtils.hasText(item.getSuggestion())) {
            sb.append("\n\n学习建议：\n").append(item.getSuggestion().trim());
        }
        sb.append("\n\n复习方法：先合上资料口头复述定义与推导步骤，再结合对应资料或错题做 1-2 道巩固题。");
        return sb.toString();
    }

    private String stripBullet(String line) {
        return line.replaceFirst("^([-*+•]|\\d+[.、)])\\s+", "").trim();
    }

    private String stripMarkdown(String text) {
        return text.replaceAll("\\*\\*|__|`|~~", "").trim();
    }

    private String normalizeUpper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeCompare(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    private String trimToMax(String value, int maxLen) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }

    record FlashcardDraft(String front, String back, String knowledgePoint, String hint) {
    }

    private record ExtractionResult(String mode, List<FlashcardDraft> drafts) {
    }
}
