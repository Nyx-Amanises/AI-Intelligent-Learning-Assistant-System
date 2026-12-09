package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.dto.analytics.LearningAnalyticsQuery;
import com.aiassistant.learning.dto.mastery.KnowledgeMasteryQuery;
import com.aiassistant.learning.dto.plan.StudyPlanGenerateRequest;
import com.aiassistant.learning.dto.plan.StudyPlanTaskStatusRequest;
import com.aiassistant.learning.dto.wrongquestion.WrongQuestionPageQuery;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.entity.StudyPlan;
import com.aiassistant.learning.entity.StudyPlanTask;
import com.aiassistant.learning.mapper.MaterialSegmentMapper;
import com.aiassistant.learning.mapper.StudyPlanMapper;
import com.aiassistant.learning.mapper.StudyPlanTaskMapper;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.service.LearningAnalyticsService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.StudyPlanService;
import com.aiassistant.learning.service.WrongQuestionService;
import com.aiassistant.learning.vo.ai.AiConfigVO;
import com.aiassistant.learning.vo.analytics.LearningAnalyticsOverviewVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.plan.StudyPlanCalendarDayVO;
import com.aiassistant.learning.vo.plan.StudyPlanDayVO;
import com.aiassistant.learning.vo.plan.StudyPlanDetailVO;
import com.aiassistant.learning.vo.plan.StudyPlanSummaryVO;
import com.aiassistant.learning.vo.plan.StudyPlanTaskVO;
import com.aiassistant.learning.vo.plan.StudyPlanTodayOverviewVO;
import com.aiassistant.learning.vo.plan.StudyPlanWeekVO;
import com.aiassistant.learning.vo.wrongquestion.WrongQuestionVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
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
 * AI 驱动的个性化学习计划服务实现类。
 *
 * <p>综合资料章节大纲（MaterialSegment）、薄弱知识点（KnowledgeMastery）、
 * 做题正确率（LearningAnalytics）与错题本（WrongQuestion），自动拆解成
 * 按周/按天的可执行任务计划（读章节 → 复盘错题/闪卡 → 刷专项小测），
 * 并在配置真实大模型时由 AI 定制阶段策略与任务文案，未配置或演示模式时平滑回退结构化编排。</p>
 */
@Service
public class StudyPlanServiceImpl implements StudyPlanService {

    public static final String PLAN_STATUS_ACTIVE = "ACTIVE";
    public static final String PLAN_STATUS_COMPLETED = "COMPLETED";
    public static final String PLAN_STATUS_ARCHIVED = "ARCHIVED";

    public static final String TASK_STATUS_PENDING = "PENDING";
    public static final String TASK_STATUS_COMPLETED = "COMPLETED";
    public static final String TASK_STATUS_SKIPPED = "SKIPPED";

    public static final String TASK_READ_CHAPTER = "READ_CHAPTER";
    public static final String TASK_WRONG_REVIEW = "WRONG_REVIEW";
    public static final String TASK_FLASHCARD_REVIEW = "FLASHCARD_REVIEW";
    public static final String TASK_TOPIC_QUIZ = "TOPIC_QUIZ";
    public static final String TASK_SUMMARY_REVIEW = "SUMMARY_REVIEW";

    private static final Logger log = LoggerFactory.getLogger(StudyPlanServiceImpl.class);
    private static final int MAX_PLAN_DAYS = 28;
    private static final Pattern JSON_OBJECT_PATTERN = Pattern.compile("\\{.*\\}", Pattern.DOTALL);

    private final StudyPlanMapper planMapper;
    private final StudyPlanTaskMapper taskMapper;
    private final StudyMaterialService studyMaterialService;
    private final MaterialSegmentMapper materialSegmentMapper;
    private final KnowledgeMasteryService knowledgeMasteryService;
    private final WrongQuestionService wrongQuestionService;
    private final LearningAnalyticsService learningAnalyticsService;
    private final AiConfigService aiConfigService;
    private final AiChatService aiChatService;
    private final ObjectMapper objectMapper;

    public StudyPlanServiceImpl(
            StudyPlanMapper planMapper,
            StudyPlanTaskMapper taskMapper,
            StudyMaterialService studyMaterialService,
            MaterialSegmentMapper materialSegmentMapper,
            KnowledgeMasteryService knowledgeMasteryService,
            WrongQuestionService wrongQuestionService,
            LearningAnalyticsService learningAnalyticsService,
            AiConfigService aiConfigService,
            AiChatService aiChatService,
            ObjectMapper objectMapper
    ) {
        this.planMapper = planMapper;
        this.taskMapper = taskMapper;
        this.studyMaterialService = studyMaterialService;
        this.materialSegmentMapper = materialSegmentMapper;
        this.knowledgeMasteryService = knowledgeMasteryService;
        this.wrongQuestionService = wrongQuestionService;
        this.learningAnalyticsService = learningAnalyticsService;
        this.aiConfigService = aiConfigService;
        this.aiChatService = aiChatService;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudyPlanDetailVO generatePlan(Long userId, StudyPlanGenerateRequest request) {
        LocalDate today = LocalDate.now();
        LocalDate examDate = request.getTargetExamDate();
        if (examDate == null || examDate.isBefore(today)) {
            throw new BusinessException("目标考试日期不能早于今天");
        }
        long rawSpanDays = ChronoUnit.DAYS.between(today, examDate) + 1;
        int scheduledDays = (int) Math.max(3, Math.min(MAX_PLAN_DAYS, rawSpanDays));
        int dailyMinutes = request.getDailyMinutes() == null ? 60 : Math.max(20, Math.min(360, request.getDailyMinutes()));

        StudyMaterial material = resolveOwnedMaterial(userId, request.getMaterialId());
        List<String> chapters = loadMaterialChapters(material);
        List<String> weakPoints = collectWeakKnowledgePoints(userId, material, request.getFocusKnowledgePoints());
        int wrongQuestionCount = countWrongQuestions(userId, material == null ? null : material.getId());
        int accuracyPercent = resolveRecentAccuracy(userId, material == null ? null : material.getId());

        String planTitle = StringUtils.hasText(request.getTitle())
                ? request.getTitle().trim()
                : buildDefaultTitle(material, examDate);
        String goalDescription = StringUtils.hasText(request.getGoalDescription())
                ? request.getGoalDescription().trim()
                : buildDefaultGoal(material, examDate, weakPoints, accuracyPercent);

        GeneratedBlueprint blueprint = generateBlueprint(
                userId,
                planTitle,
                goalDescription,
                material,
                today,
                examDate,
                scheduledDays,
                dailyMinutes,
                chapters,
                weakPoints,
                wrongQuestionCount,
                accuracyPercent
        );

        // 将旧的 ACTIVE 计划自动归档，保持首页与学习日历只聚焦当前主计划
        List<StudyPlan> activePlans = planMapper.selectList(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getUserId, userId)
                .eq(StudyPlan::getStatus, PLAN_STATUS_ACTIVE));
        for (StudyPlan old : activePlans) {
            old.setStatus(PLAN_STATUS_ARCHIVED);
            planMapper.updateById(old);
        }

        StudyPlan plan = new StudyPlan();
        plan.setUserId(userId);
        plan.setTitle(trimToMax(planTitle, 160));
        plan.setGoalDescription(trimToMax(goalDescription, 500));
        plan.setMaterialId(material == null ? null : material.getId());
        plan.setMaterialTitle(material == null ? null : trimToMax(material.getTitle(), 200));
        plan.setStartDate(today);
        plan.setTargetExamDate(examDate);
        plan.setDailyMinutes(dailyMinutes);
        plan.setGenerationMode(blueprint.mode());
        plan.setStrategySummary(trimToMax(blueprint.strategySummary(), 1000));
        plan.setStatus(PLAN_STATUS_ACTIVE);
        planMapper.insert(plan);

        List<StudyPlanTask> insertedTasks = new ArrayList<>();
        for (TaskDraft draft : blueprint.tasks()) {
            StudyPlanTask task = new StudyPlanTask();
            task.setPlanId(plan.getId());
            task.setUserId(userId);
            task.setWeekNo(draft.weekNo());
            task.setPlanDate(draft.planDate());
            task.setSortOrder(draft.sortOrder());
            task.setTaskType(draft.taskType());
            task.setTitle(trimToMax(draft.title(), 200));
            task.setDetail(trimToMax(draft.detail(), 600));
            task.setEstimatedMinutes(draft.estimatedMinutes());
            task.setMaterialId(material == null ? null : material.getId());
            task.setKnowledgePoint(trimToMax(draft.knowledgePoint(), 120));
            task.setTargetRoute(buildTargetRoute(draft.taskType(), material == null ? null : material.getId(), draft.knowledgePoint()));
            task.setStatus(TASK_STATUS_PENDING);
            taskMapper.insert(task);
            insertedTasks.add(task);
        }

        return buildDetailVO(plan, insertedTasks, today);
    }

    @Override
    public List<StudyPlanSummaryVO> listPlans(Long userId) {
        LocalDate today = LocalDate.now();
        List<StudyPlan> plans = planMapper.selectList(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getUserId, userId)
                .orderByAsc(StudyPlan::getStatus)
                .orderByDesc(StudyPlan::getCreatedAt));
        if (plans.isEmpty()) {
            return List.of();
        }
        Set<Long> planIds = plans.stream().map(StudyPlan::getId).collect(Collectors.toSet());
        Map<Long, List<StudyPlanTask>> tasksByPlan = taskMapper.selectList(new LambdaQueryWrapper<StudyPlanTask>()
                        .eq(StudyPlanTask::getUserId, userId)
                        .in(StudyPlanTask::getPlanId, planIds))
                .stream()
                .collect(Collectors.groupingBy(StudyPlanTask::getPlanId));

        return plans.stream()
                .sorted(Comparator
                        .comparing((StudyPlan p) -> PLAN_STATUS_ACTIVE.equals(p.getStatus()) ? 0 : 1)
                        .thenComparing(StudyPlan::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(plan -> toSummaryVO(plan, tasksByPlan.getOrDefault(plan.getId(), List.of()), today))
                .toList();
    }

    @Override
    public StudyPlanDetailVO getPlanDetail(Long userId, Long planId) {
        StudyPlan plan = requireOwnedPlan(userId, planId);
        List<StudyPlanTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<StudyPlanTask>()
                .eq(StudyPlanTask::getUserId, userId)
                .eq(StudyPlanTask::getPlanId, plan.getId())
                .orderByAsc(StudyPlanTask::getPlanDate)
                .orderByAsc(StudyPlanTask::getSortOrder)
                .orderByAsc(StudyPlanTask::getId));
        return buildDetailVO(plan, tasks, LocalDate.now());
    }

    @Override
    public StudyPlanTodayOverviewVO getTodayOverview(Long userId, LocalDate startDate, LocalDate endDate) {
        LocalDate today = LocalDate.now();
        LocalDate rangeStart = startDate != null ? startDate : today.minusDays(6);
        LocalDate rangeEnd = endDate != null ? endDate : today.plusDays(6);
        if (rangeEnd.isBefore(rangeStart)) {
            rangeEnd = rangeStart;
        }
        if (ChronoUnit.DAYS.between(rangeStart, rangeEnd) > 62) {
            rangeEnd = rangeStart.plusDays(62);
        }

        StudyPlan activePlan = planMapper.selectOne(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getUserId, userId)
                .eq(StudyPlan::getStatus, PLAN_STATUS_ACTIVE)
                .orderByDesc(StudyPlan::getCreatedAt)
                .last("limit 1"));

        List<StudyPlanTask> activePlanTasks = activePlan == null
                ? List.of()
                : taskMapper.selectList(new LambdaQueryWrapper<StudyPlanTask>()
                        .eq(StudyPlanTask::getUserId, userId)
                        .eq(StudyPlanTask::getPlanId, activePlan.getId())
                        .orderByAsc(StudyPlanTask::getPlanDate)
                        .orderByAsc(StudyPlanTask::getSortOrder));

        // 优先取今天的任务；如果今天没有排任务则取最近一天的待办任务
        List<StudyPlanTask> todayTasks = activePlanTasks.stream()
                .filter(task -> today.equals(task.getPlanDate()))
                .toList();
        if (todayTasks.isEmpty() && !activePlanTasks.isEmpty()) {
            LocalDate nearestDate = activePlanTasks.stream()
                    .filter(task -> !task.getPlanDate().isBefore(today))
                    .map(StudyPlanTask::getPlanDate)
                    .findFirst()
                    .orElse(activePlanTasks.get(activePlanTasks.size() - 1).getPlanDate());
            todayTasks = activePlanTasks.stream()
                    .filter(task -> nearestDate.equals(task.getPlanDate()))
                    .toList();
        }

        // 统计日期范围内的日历打卡点（覆盖该用户所有计划的任务，保证历史打卡也完整呈现）
        List<StudyPlanTask> rangeTasks = taskMapper.selectList(new LambdaQueryWrapper<StudyPlanTask>()
                .eq(StudyPlanTask::getUserId, userId)
                .ge(StudyPlanTask::getPlanDate, rangeStart)
                .le(StudyPlanTask::getPlanDate, rangeEnd));

        Map<LocalDate, List<StudyPlanTask>> byDate = rangeTasks.stream()
                .collect(Collectors.groupingBy(StudyPlanTask::getPlanDate));

        List<StudyPlanCalendarDayVO> calendarDays = new ArrayList<>();
        for (LocalDate cursor = rangeStart; !cursor.isAfter(rangeEnd); cursor = cursor.plusDays(1)) {
            List<StudyPlanTask> dayTasks = byDate.getOrDefault(cursor, List.of());
            int completed = (int) dayTasks.stream().filter(t -> TASK_STATUS_COMPLETED.equals(t.getStatus())).count();
            calendarDays.add(new StudyPlanCalendarDayVO(cursor.toString(), dayTasks.size(), completed, completed > 0));
        }

        // 计算连续打卡天数（近 60 天内有完成任务记录的天数）
        List<StudyPlanTask> recentCompleted = taskMapper.selectList(new LambdaQueryWrapper<StudyPlanTask>()
                .eq(StudyPlanTask::getUserId, userId)
                .eq(StudyPlanTask::getStatus, TASK_STATUS_COMPLETED)
                .ge(StudyPlanTask::getPlanDate, today.minusDays(60)));
        int streakDays = calculatePlanStreak(recentCompleted, today);

        int todayCompleted = (int) todayTasks.stream().filter(t -> TASK_STATUS_COMPLETED.equals(t.getStatus())).count();
        int todayMinutes = todayTasks.stream()
                .mapToInt(t -> t.getEstimatedMinutes() == null ? 0 : t.getEstimatedMinutes())
                .sum();

        return StudyPlanTodayOverviewVO.builder()
                .activePlan(activePlan == null ? null : toSummaryVO(activePlan, activePlanTasks, today))
                .todayTotalTasks(todayTasks.size())
                .todayCompletedTasks(todayCompleted)
                .todayEstimatedMinutes(todayMinutes)
                .streakDays(streakDays)
                .todayTasks(todayTasks.stream().map(this::toTaskVO).toList())
                .calendarDays(calendarDays)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudyPlanTaskVO updateTaskStatus(Long userId, Long taskId, StudyPlanTaskStatusRequest request) {
        StudyPlanTask task = taskMapper.selectOne(new LambdaQueryWrapper<StudyPlanTask>()
                .eq(StudyPlanTask::getId, taskId)
                .eq(StudyPlanTask::getUserId, userId)
                .last("limit 1"));
        if (task == null) {
            throw new BusinessException(404, "学习任务不存在");
        }
        String status = request.getStatus().trim().toUpperCase(Locale.ROOT);
        task.setStatus(status);
        task.setCompletedAt(TASK_STATUS_COMPLETED.equals(status) ? LocalDateTime.now() : null);
        taskMapper.updateById(task);

        // 若该计划全部任务均已完成或跳过，自动标记计划完成；反之恢复 ACTIVE
        StudyPlan plan = planMapper.selectById(task.getPlanId());
        if (plan != null && !PLAN_STATUS_ARCHIVED.equals(plan.getStatus())) {
            List<StudyPlanTask> allTasks = taskMapper.selectList(new LambdaQueryWrapper<StudyPlanTask>()
                    .eq(StudyPlanTask::getPlanId, plan.getId())
                    .eq(StudyPlanTask::getUserId, userId));
            boolean allFinished = !allTasks.isEmpty()
                    && allTasks.stream().allMatch(t -> !TASK_STATUS_PENDING.equals(t.getStatus()));
            String nextPlanStatus = allFinished ? PLAN_STATUS_COMPLETED : PLAN_STATUS_ACTIVE;
            if (!nextPlanStatus.equals(plan.getStatus())) {
                plan.setStatus(nextPlanStatus);
                planMapper.updateById(plan);
            }
        }

        return toTaskVO(task);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePlan(Long userId, Long planId) {
        StudyPlan plan = requireOwnedPlan(userId, planId);
        taskMapper.delete(new LambdaQueryWrapper<StudyPlanTask>()
                .eq(StudyPlanTask::getPlanId, plan.getId())
                .eq(StudyPlanTask::getUserId, userId));
        planMapper.deleteById(plan.getId());
    }

    private GeneratedBlueprint generateBlueprint(
            Long userId,
            String title,
            String goalDescription,
            StudyMaterial material,
            LocalDate startDate,
            LocalDate examDate,
            int scheduledDays,
            int dailyMinutes,
            List<String> chapters,
            List<String> weakPoints,
            int wrongQuestionCount,
            int accuracyPercent
    ) {
        List<TaskDraft> structuredTasks = buildStructuredTasks(
                material, startDate, scheduledDays, dailyMinutes, chapters, weakPoints, wrongQuestionCount);
        String defaultStrategy = buildDefaultStrategy(
                examDate, scheduledDays, dailyMinutes, chapters.size(), weakPoints, wrongQuestionCount, accuracyPercent);

        try {
            AiConfigVO config = aiConfigService.getConfig(userId);
            if (config != null && Boolean.TRUE.equals(config.getEnabled()) && !Boolean.TRUE.equals(config.getMockMode())) {
                String systemPrompt = """
                        你是一名擅长科学备考规划的个性化学习导师。
                        根据用户的考试日期、每日学习时长、资料章节大纲、薄弱知识点与错题量，
                        返回严格的 JSON 对象（不要输出额外说明）：
                        {
                          "strategySummary": "100-180字的整体备考策略建议",
                          "days": [
                            {
                              "dayOffset": 0,
                              "tasks": [
                                {
                                  "taskType": "READ_CHAPTER | WRONG_REVIEW | TOPIC_QUIZ | SUMMARY_REVIEW",
                                  "title": "具体可执行任务标题（不超过60字）",
                                  "detail": "具体步骤与检验标准（不超过150字）",
                                  "estimatedMinutes": 20,
                                  "knowledgePoint": "关联知识点（可为空）"
                                }
                              ]
                            }
                          ]
                        }
                        要求：每天安排 3 个循序渐进的任务（读章节/精读要点 -> 复盘错题或巩固薄弱点 -> 专项小测检验），
                        总时长接近用户每日目标时长；dayOffset 覆盖 0 到 planDays-1（最多 14 天重点拆解，剩余天数自动沿用冲刺节奏）。
                        """;
                int aiDays = Math.min(scheduledDays, 14);
                String userPrompt = String.format(
                        "计划标题：%s\n目标说明：%s\n目标考试日期：%s（共排期 %d 天，请为前 %d 天生成每日任务）\n每日目标时长：%d 分钟\n"
                                + "主资料：%s\n资料章节大纲：%s\n薄弱知识点：%s\n待复盘错题数：%d，近期正确率：%d%%",
                        title,
                        goalDescription,
                        examDate,
                        scheduledDays,
                        aiDays,
                        dailyMinutes,
                        material == null ? "综合备考" : material.getTitle(),
                        chapters.isEmpty() ? "无章节大纲" : String.join(" / ", chapters.subList(0, Math.min(12, chapters.size()))),
                        weakPoints.isEmpty() ? "暂无薄弱知识点" : String.join("、", weakPoints),
                        wrongQuestionCount,
                        accuracyPercent
                );
                String reply = aiChatService.chat(systemPrompt, userPrompt, config.getDefaultModel(), 0.35);
                GeneratedBlueprint aiBlueprint = parseAiBlueprint(reply, startDate, scheduledDays, dailyMinutes, structuredTasks, defaultStrategy);
                if (aiBlueprint != null) {
                    return aiBlueprint;
                }
            }
        } catch (Exception ex) {
            log.warn("AI 个性化学习计划生成失败，自动回退结构化编排: {}", ex.getMessage());
        }

        return new GeneratedBlueprint(GenerationModes.MOCK, defaultStrategy, structuredTasks);
    }

    private GeneratedBlueprint parseAiBlueprint(
            String rawReply,
            LocalDate startDate,
            int scheduledDays,
            int dailyMinutes,
            List<TaskDraft> fallbackTasks,
            String defaultStrategy
    ) {
        if (!StringUtils.hasText(rawReply)) {
            return null;
        }
        String candidate = rawReply.trim();
        Matcher matcher = JSON_OBJECT_PATTERN.matcher(candidate);
        if (matcher.find()) {
            candidate = matcher.group();
        }
        try {
            JsonNode root = objectMapper.readTree(candidate);
            String strategy = root.path("strategySummary").asText("").trim();
            if (!StringUtils.hasText(strategy)) {
                strategy = defaultStrategy;
            }
            JsonNode daysNode = root.path("days");
            if (!daysNode.isArray() || daysNode.isEmpty()) {
                return null;
            }
            Map<Integer, List<TaskDraft>> aiByOffset = new LinkedHashMap<>();
            for (JsonNode dayNode : daysNode) {
                int offset = dayNode.path("dayOffset").asInt(-1);
                if (offset < 0 || offset >= scheduledDays) {
                    continue;
                }
                JsonNode tasksNode = dayNode.path("tasks");
                if (!tasksNode.isArray()) {
                    continue;
                }
                List<TaskDraft> dayList = new ArrayList<>();
                int sort = 1;
                for (JsonNode t : tasksNode) {
                    if (dayList.size() >= 4) break;
                    String taskTitle = t.path("title").asText("").trim();
                    if (!StringUtils.hasText(taskTitle)) continue;
                    String taskType = normalizeTaskType(t.path("taskType").asText(""));
                    String detail = t.path("detail").asText("").trim();
                    int minutes = Math.max(10, Math.min(120, t.path("estimatedMinutes").asInt(Math.max(15, dailyMinutes / 3))));
                    String kp = t.path("knowledgePoint").asText("").trim();
                    dayList.add(new TaskDraft(
                            (offset / 7) + 1,
                            startDate.plusDays(offset),
                            sort++,
                            taskType,
                            taskTitle,
                            detail,
                            minutes,
                            kp
                    ));
                }
                if (!dayList.isEmpty()) {
                    aiByOffset.put(offset, dayList);
                }
            }
            if (aiByOffset.isEmpty()) {
                return null;
            }

            Map<LocalDate, List<TaskDraft>> fallbackByDate = fallbackTasks.stream()
                    .collect(Collectors.groupingBy(TaskDraft::planDate));
            List<TaskDraft> merged = new ArrayList<>();
            for (int day = 0; day < scheduledDays; day++) {
                LocalDate date = startDate.plusDays(day);
                List<TaskDraft> dayTasks = aiByOffset.getOrDefault(day, fallbackByDate.getOrDefault(date, List.of()));
                merged.addAll(dayTasks);
            }
            return new GeneratedBlueprint(GenerationModes.LIVE, strategy, merged);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * 结构化规则拆解：按「精读章节/提纲 -> 错题或闪卡复盘 -> 薄弱点专项小测」三步闭环排期。
     */
    List<TaskDraft> buildStructuredTasks(
            StudyMaterial material,
            LocalDate startDate,
            int scheduledDays,
            int dailyMinutes,
            List<String> chapters,
            List<String> weakPoints,
            int wrongQuestionCount
    ) {
        List<TaskDraft> tasks = new ArrayList<>();
        int readMins = Math.max(15, (int) Math.round(dailyMinutes * 0.40));
        int reviewMins = Math.max(10, (int) Math.round(dailyMinutes * 0.30));
        int quizMins = Math.max(10, dailyMinutes - readMins - reviewMins);
        int wrongBatch = wrongQuestionCount > 0 ? Math.min(8, Math.max(3, wrongQuestionCount / Math.max(1, Math.min(5, scheduledDays)))) : 5;
        String materialName = material == null ? "目标课程资料" : material.getTitle();

        for (int day = 0; day < scheduledDays; day++) {
            LocalDate date = startDate.plusDays(day);
            int weekNo = (day / 7) + 1;
            boolean isFinalSprint = day >= scheduledDays - 2 && scheduledDays >= 4;
            String weakPoint = weakPoints.isEmpty() ? null : weakPoints.get(day % weakPoints.size());

            // 任务 1：章节精读 / 冲刺总结复盘
            if (isFinalSprint) {
                tasks.add(new TaskDraft(
                        weekNo, date, 1, TASK_SUMMARY_REVIEW,
                        "考前总览：通读「" + materialName + "」高频考点与核心总结",
                        "对照学习总结与个人笔记，梳理知识框架与易混淆概念，标记仍不熟练的条目。",
                        readMins, weakPoint
                ));
            } else {
                String chapter = chapters.isEmpty()
                        ? "第 " + (day + 1) + " 单元核心内容"
                        : chapters.get(day % chapters.size());
                tasks.add(new TaskDraft(
                        weekNo, date, 1, TASK_READ_CHAPTER,
                        "精读章节：" + chapter,
                        "在资料库阅读「" + materialName + "」的对应章节，边读边记录 2-3 条关键小记并提炼概念定义。",
                        readMins, weakPoint
                ));
            }

            // 任务 2：错题复盘 / 核心考点梳理
            if (wrongQuestionCount > 0 && day % 2 == 0) {
                String kpNote = weakPoint != null ? "优先聚焦「" + weakPoint + "」相关错题，" : "";
                tasks.add(new TaskDraft(
                        weekNo, date, 2, TASK_WRONG_REVIEW,
                        "复盘 " + wrongBatch + " 道高频错题并口述错因",
                        kpNote + "打开错题本重做历史错题，核对解析并把关键易错点补充到个人笔记。",
                        reviewMins, weakPoint
                ));
            } else {
                String kpTitle = weakPoint != null ? "梳理「" + weakPoint + "」核心考点与易错点" : "回顾资料学习总结并整理知识框架";
                tasks.add(new TaskDraft(
                        weekNo, date, 2, TASK_SUMMARY_REVIEW,
                        kpTitle,
                        "打开「学习总结」对照提纲复述核心概念，结合个人笔记补全薄弱环节。",
                        reviewMins, weakPoint
                ));
            }

            // 任务 3：薄弱知识点专项小测 / 综合模拟自测
            if (weakPoint != null && !isFinalSprint) {
                tasks.add(new TaskDraft(
                        weekNo, date, 3, TASK_TOPIC_QUIZ,
                        "刷一套「" + weakPoint + "」专项小测",
                        "针对薄弱知识点生成 5-8 道专项题，限时作答并即时核对解析，目标正确率 ≥ 80%。",
                        quizMins, weakPoint
                ));
            } else {
                tasks.add(new TaskDraft(
                        weekNo, date, 3, TASK_TOPIC_QUIZ,
                        isFinalSprint ? "全真模拟小测与考前查漏补缺" : "完成一套阶段综合巩固小测",
                        "基于当前学习资料生成综合练习题检验吸收效果，答错题目自动进入错题本与遗忘曲线队列。",
                        quizMins, weakPoint
                ));
            }
        }
        return tasks;
    }

    private StudyPlanDetailVO buildDetailVO(StudyPlan plan, List<StudyPlanTask> tasks, LocalDate today) {
        StudyPlanSummaryVO summary = toSummaryVO(plan, tasks, today);
        List<StudyPlanTaskVO> todayTasks = tasks.stream()
                .filter(task -> today.equals(task.getPlanDate()))
                .map(this::toTaskVO)
                .toList();

        Map<Integer, List<StudyPlanTask>> byWeek = tasks.stream()
                .collect(Collectors.groupingBy(
                        t -> t.getWeekNo() == null ? 1 : t.getWeekNo(),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        List<StudyPlanWeekVO> weeks = new ArrayList<>();
        int totalWeeks = Math.max(1, byWeek.size());
        for (Map.Entry<Integer, List<StudyPlanTask>> weekEntry : byWeek.entrySet()) {
            int weekNo = weekEntry.getKey();
            List<StudyPlanTask> weekTasks = weekEntry.getValue();
            Map<LocalDate, List<StudyPlanTask>> byDay = weekTasks.stream()
                    .collect(Collectors.groupingBy(StudyPlanTask::getPlanDate, LinkedHashMap::new, Collectors.toList()));
            List<StudyPlanDayVO> dayVos = new ArrayList<>();
            for (Map.Entry<LocalDate, List<StudyPlanTask>> dayEntry : byDay.entrySet()) {
                List<StudyPlanTask> dayTasks = dayEntry.getValue();
                int completed = (int) dayTasks.stream().filter(t -> TASK_STATUS_COMPLETED.equals(t.getStatus())).count();
                int minutes = dayTasks.stream().mapToInt(t -> t.getEstimatedMinutes() == null ? 0 : t.getEstimatedMinutes()).sum();
                dayVos.add(StudyPlanDayVO.builder()
                        .date(dayEntry.getKey())
                        .weekNo(weekNo)
                        .totalTasks(dayTasks.size())
                        .completedTasks(completed)
                        .totalMinutes(minutes)
                        .checkedIn(completed > 0)
                        .tasks(dayTasks.stream().map(this::toTaskVO).toList())
                        .build());
            }
            int weekCompleted = (int) weekTasks.stream().filter(t -> TASK_STATUS_COMPLETED.equals(t.getStatus())).count();
            LocalDate start = dayVos.isEmpty() ? plan.getStartDate() : dayVos.get(0).getDate();
            LocalDate end = dayVos.isEmpty() ? plan.getTargetExamDate() : dayVos.get(dayVos.size() - 1).getDate();
            weeks.add(StudyPlanWeekVO.builder()
                    .weekNo(weekNo)
                    .theme(resolveWeekTheme(weekNo, totalWeeks))
                    .startDate(start)
                    .endDate(end)
                    .totalTasks(weekTasks.size())
                    .completedTasks(weekCompleted)
                    .days(dayVos)
                    .build());
        }

        return StudyPlanDetailVO.builder()
                .plan(summary)
                .todayTasks(todayTasks)
                .weeks(weeks)
                .build();
    }

    private StudyPlanSummaryVO toSummaryVO(StudyPlan plan, List<StudyPlanTask> tasks, LocalDate today) {
        int totalTasks = tasks.size();
        int completedTasks = (int) tasks.stream().filter(t -> TASK_STATUS_COMPLETED.equals(t.getStatus())).count();
        int progress = totalTasks == 0 ? 0 : (int) Math.round((completedTasks * 100.0) / totalTasks);
        int daysRemaining = plan.getTargetExamDate() == null
                ? 0
                : (int) Math.max(0, ChronoUnit.DAYS.between(today, plan.getTargetExamDate()));
        return StudyPlanSummaryVO.builder()
                .id(plan.getId())
                .title(plan.getTitle())
                .goalDescription(plan.getGoalDescription())
                .materialId(plan.getMaterialId())
                .materialTitle(plan.getMaterialTitle())
                .startDate(plan.getStartDate())
                .targetExamDate(plan.getTargetExamDate())
                .daysRemaining(daysRemaining)
                .dailyMinutes(plan.getDailyMinutes())
                .generationMode(GenerationModes.normalize(plan.getGenerationMode()))
                .strategySummary(plan.getStrategySummary())
                .status(plan.getStatus())
                .totalTasks(totalTasks)
                .completedTasks(completedTasks)
                .progressPercent(progress)
                .createdAt(plan.getCreatedAt())
                .build();
    }

    private StudyPlanTaskVO toTaskVO(StudyPlanTask task) {
        return StudyPlanTaskVO.builder()
                .id(task.getId())
                .planId(task.getPlanId())
                .weekNo(task.getWeekNo())
                .planDate(task.getPlanDate())
                .sortOrder(task.getSortOrder())
                .taskType(task.getTaskType())
                .title(task.getTitle())
                .detail(task.getDetail())
                .estimatedMinutes(task.getEstimatedMinutes())
                .materialId(task.getMaterialId())
                .knowledgePoint(task.getKnowledgePoint())
                .targetRoute(task.getTargetRoute())
                .status(task.getStatus())
                .completedAt(task.getCompletedAt())
                .build();
    }

    private StudyPlan requireOwnedPlan(Long userId, Long planId) {
        StudyPlan plan = planMapper.selectOne(new LambdaQueryWrapper<StudyPlan>()
                .eq(StudyPlan::getId, planId)
                .eq(StudyPlan::getUserId, userId)
                .last("limit 1"));
        if (plan == null) {
            throw new BusinessException(404, "学习计划不存在");
        }
        return plan;
    }

    private StudyMaterial resolveOwnedMaterial(Long userId, Long materialId) {
        if (materialId == null) {
            return null;
        }
        StudyMaterial material = studyMaterialService.getOne(new LambdaQueryWrapper<StudyMaterial>()
                .eq(StudyMaterial::getId, materialId)
                .eq(StudyMaterial::getUserId, userId)
                .last("limit 1"));
        if (material == null) {
            throw new BusinessException(404, "所选学习资料不存在");
        }
        return material;
    }

    private List<String> loadMaterialChapters(StudyMaterial material) {
        if (material == null) {
            return List.of();
        }
        List<MaterialSegment> segments = materialSegmentMapper.selectList(new LambdaQueryWrapper<MaterialSegment>()
                .eq(MaterialSegment::getMaterialId, material.getId())
                .orderByAsc(MaterialSegment::getSegmentNo)
                .last("limit 60"));
        Set<String> titles = new LinkedHashSet<>();
        for (MaterialSegment segment : segments) {
            if (StringUtils.hasText(segment.getSectionTitle())) {
                String clean = segment.getSectionTitle().trim();
                if (clean.length() >= 2 && clean.length() <= 60) {
                    titles.add(clean);
                }
            }
            if (titles.size() >= 18) {
                break;
            }
        }
        return new ArrayList<>(titles);
    }

    private List<String> collectWeakKnowledgePoints(Long userId, StudyMaterial material, List<String> customPoints) {
        Set<String> points = new LinkedHashSet<>();
        if (customPoints != null) {
            for (String point : customPoints) {
                if (StringUtils.hasText(point)) {
                    points.add(point.trim());
                }
            }
        }
        try {
            KnowledgeMasteryQuery query = new KnowledgeMasteryQuery();
            query.setCurrent(1L);
            query.setSize(12L);
            if (material != null) {
                query.setMaterialId(material.getId());
            }
            KnowledgeMasteryOverviewVO overview = knowledgeMasteryService.overview(userId, query);
            if (overview != null && overview.getPage() != null && overview.getPage().getRecords() != null) {
                for (KnowledgeMasteryItemVO item : overview.getPage().getRecords()) {
                    if (!StringUtils.hasText(item.getKnowledgePoint())
                            || "未标注知识点".equals(item.getKnowledgePoint().trim())) {
                        continue;
                    }
                    int mastery = item.getMasteryPercent() == null ? 100 : item.getMasteryPercent();
                    if (mastery < 75 || (item.getWrongCount() != null && item.getWrongCount() > 0)) {
                        points.add(item.getKnowledgePoint().trim());
                    }
                    if (points.size() >= 10) {
                        break;
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("读取薄弱知识点失败，跳过自动补充: {}", ex.getMessage());
        }
        return new ArrayList<>(points);
    }

    private int countWrongQuestions(Long userId, Long materialId) {
        try {
            WrongQuestionPageQuery query = new WrongQuestionPageQuery();
            query.setCurrent(1L);
            query.setSize(1L);
            query.setMaterialId(materialId);
            PageVO<WrongQuestionVO> page = wrongQuestionService.pageWrongQuestions(userId, query);
            return page == null || page.getTotal() == null ? 0 : page.getTotal().intValue();
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int resolveRecentAccuracy(Long userId, Long materialId) {
        try {
            LearningAnalyticsQuery query = new LearningAnalyticsQuery();
            query.setDays(30);
            query.setMaterialId(materialId);
            LearningAnalyticsOverviewVO overview = learningAnalyticsService.overview(userId, query);
            if (overview == null || overview.getAverageAccuracyRate() == null) {
                return 0;
            }
            return overview.getAverageAccuracyRate().intValue();
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int calculatePlanStreak(List<StudyPlanTask> completedTasks, LocalDate today) {
        Set<LocalDate> checkedDays = completedTasks.stream()
                .map(StudyPlanTask::getPlanDate)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        LocalDate cursor = checkedDays.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (checkedDays.contains(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    private String buildTargetRoute(String taskType, Long materialId, String knowledgePoint) {
        if (TASK_READ_CHAPTER.equals(taskType)) {
            return materialId != null ? "/materials?materialId=" + materialId : "/materials";
        }
        if (TASK_SUMMARY_REVIEW.equals(taskType)) {
            return materialId != null ? "/summary?materialId=" + materialId : "/summary";
        }
        if (TASK_WRONG_REVIEW.equals(taskType)) {
            if (StringUtils.hasText(knowledgePoint)) {
                return "/wrong-questions?knowledgePoint=" + encodeParam(knowledgePoint);
            }
            return "/wrong-questions";
        }
        if (TASK_FLASHCARD_REVIEW.equals(taskType)) {
            return "/wrong-questions";
        }
        if (TASK_TOPIC_QUIZ.equals(taskType)) {
            if (materialId != null && StringUtils.hasText(knowledgePoint)) {
                return "/quiz?materialId=" + materialId + "&knowledgePoint=" + encodeParam(knowledgePoint) + "&generate=1";
            }
            if (materialId != null) {
                return "/quiz?materialId=" + materialId + "&generate=1";
            }
            return "/quiz";
        }
        return "/dashboard";
    }

    private String encodeParam(String value) {
        return URLEncoder.encode(value.trim(), StandardCharsets.UTF_8);
    }

    private String normalizeTaskType(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (Set.of(TASK_READ_CHAPTER, TASK_WRONG_REVIEW, TASK_FLASHCARD_REVIEW, TASK_TOPIC_QUIZ, TASK_SUMMARY_REVIEW)
                .contains(normalized)) {
            return normalized;
        }
        return TASK_READ_CHAPTER;
    }

    private String resolveWeekTheme(int weekNo, int totalWeeks) {
        if (totalWeeks <= 1) {
            return "集中突破与考前验收";
        }
        if (weekNo == 1) {
            return "夯实框架与章节精读";
        }
        if (weekNo == totalWeeks) {
            return "考前冲刺与综合模拟";
        }
        return "薄弱点攻坚与错题闭环";
    }

    private String buildDefaultTitle(StudyMaterial material, LocalDate examDate) {
        String prefix = material == null ? "个性化备考" : material.getTitle();
        return trimToMax(prefix + " · 冲刺计划（至 " + examDate + "）", 160);
    }

    private String buildDefaultGoal(StudyMaterial material, LocalDate examDate, List<String> weakPoints, int accuracy) {
        StringBuilder sb = new StringBuilder();
        sb.append("在 ").append(examDate).append(" 前完成");
        sb.append(material == null ? "核心课程" : "「" + material.getTitle() + "」");
        sb.append("的系统复习");
        if (!weakPoints.isEmpty()) {
            sb.append("，重点攻克：").append(String.join("、", weakPoints.subList(0, Math.min(3, weakPoints.size()))));
        }
        if (accuracy > 0) {
            sb.append("（当前近 30 天正确率 ").append(accuracy).append("%）");
        }
        return sb.toString();
    }

    private String buildDefaultStrategy(
            LocalDate examDate,
            int scheduledDays,
            int dailyMinutes,
            int chapterCount,
            List<String> weakPoints,
            int wrongQuestionCount,
            int accuracyPercent
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("距离目标日期（").append(examDate).append("）规划 ").append(scheduledDays)
                .append(" 天、每日 ").append(dailyMinutes).append(" 分钟的学习节奏。");
        sb.append("每日遵循「精读章节（40%）→ 错题与考点复盘（30%）→ 专项小测验收（30%）」三步闭环");
        if (chapterCount > 0) {
            sb.append("，已结合资料中的 ").append(chapterCount).append(" 个章节大纲均匀拆解");
        }
        if (!weakPoints.isEmpty()) {
            sb.append("，并优先将薄弱知识点（").append(String.join("、", weakPoints.subList(0, Math.min(4, weakPoints.size()))))
                    .append("）排入高频专项训练");
        }
        if (wrongQuestionCount > 0) {
            sb.append("；当前有 ").append(wrongQuestionCount).append(" 道历史错题，已穿插安排定时复盘");
        }
        if (accuracyPercent > 0 && accuracyPercent < 75) {
            sb.append("（近期正确率 ").append(accuracyPercent).append("%，建议先稳固基础题再提速）");
        }
        sb.append("。");
        return sb.toString();
    }

    private String trimToMax(String value, int maxLen) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }

    record TaskDraft(
            int weekNo,
            LocalDate planDate,
            int sortOrder,
            String taskType,
            String title,
            String detail,
            int estimatedMinutes,
            String knowledgePoint
    ) {
    }

    private record GeneratedBlueprint(String mode, String strategySummary, List<TaskDraft> tasks) {
    }
}
