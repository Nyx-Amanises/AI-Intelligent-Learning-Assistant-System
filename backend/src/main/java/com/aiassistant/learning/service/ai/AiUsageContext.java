package com.aiassistant.learning.service.ai;

import java.util.Map;
import java.util.function.Supplier;

/**
 * 线程级 AI 调用业务场景上下文，供底层 AiChatService / EmbeddingService 自动标注日志来源。
 */
public final class AiUsageContext {

    public static final String SCENE_ASSISTANT_CHAT = "ASSISTANT_CHAT";
    public static final String SCENE_SUMMARY = "SUMMARY";
    public static final String SCENE_QUIZ_GENERATE = "QUIZ_GENERATE";
    public static final String SCENE_PRACTICE_GRADE = "PRACTICE_GRADE";
    public static final String SCENE_EMBEDDING = "EMBEDDING";
    public static final String SCENE_STUDY_PLAN = "STUDY_PLAN";
    public static final String SCENE_RESOURCE_AUTOFILL = "RESOURCE_AUTOFILL";
    public static final String SCENE_CONNECTION_TEST = "CONNECTION_TEST";
    public static final String SCENE_OTHER = "OTHER";

    private static final Map<String, String> LABELS = Map.of(
            SCENE_ASSISTANT_CHAT, "AI 助教对话",
            SCENE_SUMMARY, "资料总结",
            SCENE_QUIZ_GENERATE, "智能出题",
            SCENE_PRACTICE_GRADE, "简答题判分",
            SCENE_EMBEDDING, "文本向量化",
            SCENE_STUDY_PLAN, "学习计划",
            SCENE_RESOURCE_AUTOFILL, "资料编目辅助",
            SCENE_CONNECTION_TEST, "连通性测试",
            SCENE_OTHER, "其他调用"
    );

    private static final ThreadLocal<String> CURRENT_SCENE = new ThreadLocal<>();

    private AiUsageContext() {
    }

    public static String currentSceneOrDefault(String fallback) {
        String scene = CURRENT_SCENE.get();
        return scene != null && !scene.isBlank() ? scene : fallback;
    }

    public static <T> T callWithScene(String scene, Supplier<T> action) {
        String previous = CURRENT_SCENE.get();
        CURRENT_SCENE.set(scene);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT_SCENE.remove();
            } else {
                CURRENT_SCENE.set(previous);
            }
        }
    }

    public static void runWithScene(String scene, Runnable action) {
        callWithScene(scene, () -> {
            action.run();
            return null;
        });
    }

    public static String labelOf(String scene) {
        if (scene == null || scene.isBlank()) {
            return LABELS.get(SCENE_OTHER);
        }
        return LABELS.getOrDefault(scene.trim().toUpperCase(java.util.Locale.ROOT), scene);
    }

    /** 根据当前调用栈自动推断业务场景（未显式标注时的兜底，确保所有真实调用归类清晰）。 */
    public static String inferScene(String callType) {
        String explicit = CURRENT_SCENE.get();
        if (explicit != null && !explicit.isBlank()) {
            return explicit;
        }
        if ("EMBEDDING".equalsIgnoreCase(callType)) {
            return SCENE_EMBEDDING;
        }
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            String cls = frame.getClassName();
            if (cls.contains("AiSummaryService")) return SCENE_SUMMARY;
            if (cls.contains("AiQuestionService")) return SCENE_QUIZ_GENERATE;
            if (cls.contains("Practice") || cls.contains("Review")) return SCENE_PRACTICE_GRADE;
            if (cls.contains("Assistant")) return SCENE_ASSISTANT_CHAT;
            if (cls.contains("StudyPlan")) return SCENE_STUDY_PLAN;
            if (cls.contains("AiController") || cls.contains("AiAdminController") || cls.contains("AiModelProfileService")) {
                return SCENE_CONNECTION_TEST;
            }
        }
        return SCENE_OTHER;
    }
}
