package com.aiassistant.learning.service.task;

import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.RagEvalService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 应用启动完成后回收上次进程遗留的 AI 任务与中断的 RAG 评测运行。
 */
@Slf4j
@Component
public class AiTaskRecoveryRunner implements ApplicationRunner {

    private final AiTaskService aiTaskService;
    private final RagEvalService ragEvalService;

    public AiTaskRecoveryRunner(AiTaskService aiTaskService) {
        this(aiTaskService, null);
    }

    @Autowired
    public AiTaskRecoveryRunner(
            AiTaskService aiTaskService,
            @Autowired(required = false) RagEvalService ragEvalService
    ) {
        this.aiTaskService = aiTaskService;
        this.ragEvalService = ragEvalService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            aiTaskService.recoverInterruptedTasks();
        } catch (Exception exception) {
            // 回收失败不应阻止应用启动。
            log.error("启动时回收遗留 AI 任务失败: {}", exception.getMessage(), exception);
        }
        if (ragEvalService != null) {
            try {
                int recoveredRuns = ragEvalService.recoverInterruptedRuns();
                if (recoveredRuns > 0) {
                    log.info("启动时已回收 {} 条中断的 RAG 评测运行记录", recoveredRuns);
                }
            } catch (Exception exception) {
                log.error("启动时回收中断 RAG 评测运行失败: {}", exception.getMessage(), exception);
            }
        }
    }
}
