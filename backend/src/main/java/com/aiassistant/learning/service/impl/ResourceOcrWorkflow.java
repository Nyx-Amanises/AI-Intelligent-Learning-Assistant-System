package com.aiassistant.learning.service.impl;

import static com.aiassistant.learning.service.impl.ResourceBookFiles.MAX_STORED_TEXT_CHARS;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_COMPLETED;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_FAILED;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_PENDING;
import static com.aiassistant.learning.service.impl.ResourcePublication.OCR_PROCESSING;
import static com.aiassistant.learning.service.impl.ResourcePublication.PUBLISHED;
import static com.aiassistant.learning.service.impl.ResourcePublication.buildDefaultSummary;
import static com.aiassistant.learning.service.impl.ResourcePublication.isImportable;
import static com.aiassistant.learning.service.impl.ResourcePublication.truncate;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.entity.StudyResource;
import com.aiassistant.learning.entity.StudyResourceUser;
import com.aiassistant.learning.mapper.StudyResourceMapper;
import com.aiassistant.learning.mapper.StudyResourceQuestionTemplateMapper;
import com.aiassistant.learning.mapper.StudyResourceUserMapper;
import com.aiassistant.learning.mapper.StudyResourceVectorIndexMapper;
import com.aiassistant.learning.service.AiTaskService;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** OCR 排队、进度、任务回写和副本同步。OCR 执行不占用数据库事务。 */
final class ResourceOcrWorkflow {
    private static final Logger log = LoggerFactory.getLogger(ResourceOcrWorkflow.class);
    private final StudyResourceMapper resourceMapper;
    private final StudyResourceUserMapper userResourceMapper;
    private final LocalPdfOcrService localPdfOcrService;
    private final StudyResourceVectorIndexMapper sharedVectorIndexMapper;
    private final AiTaskService aiTaskService;
    private final StudyResourceQuestionTemplateMapper questionTemplateMapper;
    private final PlatformTransactionManager transactionManager;
    private final ResourceCopies copies;

    ResourceOcrWorkflow(StudyResourceMapper resourceMapper, StudyResourceUserMapper userResourceMapper,
                        LocalPdfOcrService localPdfOcrService, StudyResourceVectorIndexMapper sharedVectorIndexMapper,
                        StudyResourceQuestionTemplateMapper questionTemplateMapper, AiTaskService aiTaskService,
                        PlatformTransactionManager transactionManager, ResourceCopies copies) {
        this.resourceMapper = resourceMapper;
        this.userResourceMapper = userResourceMapper;
        this.localPdfOcrService = localPdfOcrService;
        this.sharedVectorIndexMapper = sharedVectorIndexMapper;
        this.aiTaskService = aiTaskService;
        this.questionTemplateMapper = questionTemplateMapper;
        this.transactionManager = transactionManager;
        this.copies = copies;
    }

    void manualRetry(Long userId, StudyResource resource, Path pdfPath) {
        Long resourceId = resource.getId();
        if (localPdfOcrService == null || !localPdfOcrService.isAvailable()) {
            throw new BusinessException(503, "当前运行环境未安装 OCRmyPDF 本地引擎（Docker 部署镜像已内置自动支持）");
        }
        if (OCR_PENDING.equals(resource.getOcrStatus()) || OCR_PROCESSING.equals(resource.getOcrStatus())) {
            return;
        }

        String queuedMsg = "已手动提交后台本地 OCR 队列，完成后将自动生成双层可搜索 PDF 并更新全文";
        if (resourceMapper.updateOcrStatus(resourceId, resource.getOcrStatus(), OCR_PENDING, queuedMsg) != 1) {
            return;
        }
        Long ocrTaskId = createTrackedOcrTaskQuietly(userId, resourceId, resource.getTitle(), resource.getPageCount(), queuedMsg);
        boolean submitted = localPdfOcrService.submitAsync(() ->
                runResourceOcrTask(resourceId, pdfPath, resource.getPageCount(), ocrTaskId));
        if (!submitted) {
            String fullMsg = "后台 OCR 队列已满，请稍后再试";
            resourceMapper.updateOcrStatus(resourceId, OCR_PENDING, OCR_FAILED, fullMsg);
            updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, fullMsg);
            throw new BusinessException(503, fullMsg);
        }
    }

    void queueAfterUpload(Long userId, StudyResource resource, Path pdfPath) {
        Long resourceId = resource.getId();
        Integer pageCount = resource.getPageCount();
        Long ocrTaskId = createTrackedOcrTaskQuietly(userId, resourceId, resource.getTitle(),
                pageCount, resource.getOcrMessage());
        Runnable trigger = () -> {
            boolean submitted = localPdfOcrService.submitAsync(() ->
                    runResourceOcrTask(resourceId, pdfPath, pageCount, ocrTaskId));
            if (!submitted) {
                String msg = "后台 OCR 任务队列已满，请稍后在资料详情中重试";
                resourceMapper.updateOcrStatus(resourceId, OCR_PENDING, OCR_FAILED, msg);
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, msg);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    trigger.run();
                }
            });
        } else {
            trigger.run();
        }
    }

    void runResourceOcrTask(Long resourceId, Path pdfPath, Integer pageCount, Long ocrTaskId) {
        try {
            String runningMsg = pageCount != null && pageCount > 0
                    ? "后台本地 OCR 正在逐页识别文字层（共 " + pageCount + " 页），完成后自动解锁全文检索与 AI 功能…"
                    : "后台本地 OCR 正在逐页识别文字层，完成后自动解锁全文检索与 AI 功能…";
            if (resourceMapper.updateOcrStatus(resourceId, OCR_PENDING, OCR_PROCESSING, runningMsg) != 1) {
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, "教材已删除或本次 OCR 排队任务已失效");
                return;
            }
            updateTrackedOcrTaskQuietly(ocrTaskId, "RUNNING", 1, runningMsg, null);

            LocalPdfOcrService.OcrExecutionResult result = localPdfOcrService.ocrPdfInPlace(
                    pdfPath,
                    pageCount,
                    (completed, total) -> {
                        int percent = total > 0 ? Math.min(99, (int) Math.round(completed * 100.0 / total)) : 0;
                        String progressMsg = String.format(
                                "后台本地 OCR 识别中：已完成 %d / %d 页（%d%%），完成后将自动解锁全文检索与 AI 功能…",
                                completed, total, percent);
                        resourceMapper.updateOcrStatus(resourceId, OCR_PROCESSING, OCR_PROCESSING, progressMsg);
                        updateTrackedOcrTaskQuietly(ocrTaskId, "RUNNING", percent, progressMsg, null);
                    }
            );
            if (!result.success() || result.parsedFile() == null || result.parsedFile().text().isBlank()) {
                String failMsg = truncate(result.message(), 500);
                resourceMapper.updateOcrStatus(resourceId, OCR_PROCESSING, OCR_FAILED, failMsg);
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, failMsg);
                return;
            }
            String doneMsg = truncate(result.message(), 500);
            ParsedFile pdf = result.parsedFile();
            String storedText = truncate(pdf.text(), MAX_STORED_TEXT_CHARS);
            StudyResource previous = inOcrTransaction(() -> {
                StudyResource current = resourceMapper.lockById(resourceId);
                if (current == null || !OCR_PROCESSING.equals(current.getOcrStatus())) return null;
                String refreshedSummary = null;
                if (current.getSummary() == null || current.getSummary().contains("本站托管 PDF 教材")) {
                    refreshedSummary = buildDefaultSummary(current.getTitle(), current.getSubject(), current.getAuthor(),
                            pdf.totalPages(), storedText);
                }
                if (resourceMapper.applyOcrResult(resourceId, storedText, pdf.text().length(), refreshedSummary,
                        OCR_COMPLETED, doneMsg) != 1) return null;
                if (sharedVectorIndexMapper != null) sharedVectorIndexMapper.deleteById(resourceId);
                if (questionTemplateMapper != null) questionTemplateMapper.deleteByResourceId(resourceId);
                return current;
            });
            if (previous == null) {
                updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, "教材已删除或本次 OCR 已失效，未写入结果");
                return;
            }
            boolean synced = syncOcrCopies(previous, pdf, storedText);
            updateTrackedOcrTaskQuietly(ocrTaskId, "SUCCESS", 100,
                    synced ? doneMsg : "OCR 已完成，部分个人资料未同步，可重新导入", null);
        } catch (Exception ex) {
            log.error("公共教材后台 OCR 失败 resourceId={}: {}", resourceId, ex.getMessage(), ex);
            String errMsg = truncate("后台 OCR 执行失败：" + ex.getMessage(), 500);
            try {
                resourceMapper.updateOcrStatus(resourceId, OCR_PROCESSING, OCR_FAILED, errMsg);
            } catch (Exception ignored) {
                // 避免状态写回异常掩盖原始日志
            }
            updateTrackedOcrTaskQuietly(ocrTaskId, "FAILED", 0, null, errMsg);
        }
    }

    private Long createTrackedOcrTaskQuietly(Long userId, Long resourceId, String title, Integer pageCount, String message) {
        if (aiTaskService == null) return null;
        try {
            return aiTaskService.createTrackedOcrTask(userId, "RESOURCE", resourceId, title, pageCount, message);
        } catch (Exception ex) {
            log.debug("创建 OCR 任务中心记录失败 resourceId={}: {}", resourceId, ex.getMessage());
            return null;
        }
    }

    private void updateTrackedOcrTaskQuietly(Long taskId, String status, Integer progressRate, String resultMsg, String errMsg) {
        if (aiTaskService == null || taskId == null) return;
        try {
            aiTaskService.updateTrackedOcrTask(taskId, status, progressRate, resultMsg, errMsg);
        } catch (Exception ex) {
            log.debug("更新 OCR 任务中心记录失败 taskId={}: {}", taskId, ex.getMessage());
        }
    }

    private <T> T inOcrTransaction(Supplier<T> work) {
        return transactionManager == null ? work.get() : new TransactionTemplate(transactionManager).execute(s -> work.get());
    }

    // 后台线程中每份副本独立提交。重查绑定、收藏与版本，避免恢复已删除资料或覆盖新一轮 OCR。
    private boolean syncOcrCopies(StudyResource previous, ParsedFile pdf, String storedText) {
        Long id = previous.getId();
        boolean allSynced = true;
        List<StudyResourceUser> recipients;
        try {
            recipients = userResourceMapper.findOcrRecipients(id);
        } catch (RuntimeException ex) {
            log.warn("读取 OCR 待同步列表失败 resourceId={}", id, ex);
            return false;
        }
        for (StudyResourceUser recipient : recipients) {
            Long userId = recipient.getUserId();
            try {
                inOcrTransaction(() -> {
                    StudyResource resource = resourceMapper.lockById(id);
                    if (resource == null || !PUBLISHED.equals(resource.getStatus())
                            || !OCR_COMPLETED.equals(resource.getOcrStatus()) || !isImportable(resource)
                            || !storedText.equals(resource.getContentText())) return null;
                    copies.syncAfterOcr(previous, resource, recipient, pdf);
                    return null;
                });
            } catch (RuntimeException ex) {
                allSynced = false;
                log.warn("OCR 副本同步失败，可重新导入 resourceId={} userId={}", id, userId, ex);
            }
        }
        return allSynced;
    }
}
