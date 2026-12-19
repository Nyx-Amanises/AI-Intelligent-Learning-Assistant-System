package com.aiassistant.learning.service.task;

import com.aiassistant.learning.service.AiTaskService;
import com.aiassistant.learning.service.RagEvalService;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.StudyResourceService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 应用启动完成后回收上次进程遗留的 AI 任务、中断的 RAG 评测运行与后台 PDF OCR 任务。
 */
@Slf4j
@Component
public class AiTaskRecoveryRunner implements ApplicationRunner {

    private final AiTaskService aiTaskService;
    private final RagEvalService ragEvalService;
    private final StudyResourceService studyResourceService;
    private final StudyMaterialService studyMaterialService;

    public AiTaskRecoveryRunner(AiTaskService aiTaskService) {
        this(aiTaskService, null, null, null);
    }

    public AiTaskRecoveryRunner(AiTaskService aiTaskService, RagEvalService ragEvalService) {
        this(aiTaskService, ragEvalService, null, null);
    }

    @Autowired
    public AiTaskRecoveryRunner(
            AiTaskService aiTaskService,
            @Autowired(required = false) RagEvalService ragEvalService,
            @Autowired(required = false) StudyResourceService studyResourceService,
            @Autowired(required = false) StudyMaterialService studyMaterialService
    ) {
        this.aiTaskService = aiTaskService;
        this.ragEvalService = ragEvalService;
        this.studyResourceService = studyResourceService;
        this.studyMaterialService = studyMaterialService;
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
        if (studyResourceService != null) {
            try {
                int recoveredOcr = studyResourceService.recoverInterruptedOcrTasks();
                if (recoveredOcr > 0) {
                    log.info("启动时已回收 {} 条中断的公共教材后台 OCR 任务", recoveredOcr);
                }
            } catch (Exception exception) {
                log.error("启动时回收中断公共教材 OCR 任务失败: {}", exception.getMessage(), exception);
            }
        }
        if (studyMaterialService != null) {
            try {
                int recoveredMaterials = studyMaterialService.recoverInterruptedParseTasks();
                if (recoveredMaterials > 0) {
                    log.info("启动时已回收 {} 条中断的个人资料解析/OCR 任务", recoveredMaterials);
                }
            } catch (Exception exception) {
                log.error("启动时回收中断个人资料解析任务失败: {}", exception.getMessage(), exception);
            }
        }
    }
}
