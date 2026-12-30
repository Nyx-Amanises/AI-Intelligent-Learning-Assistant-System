package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.AiTask;
import com.aiassistant.learning.mapper.AiTaskMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 按任务载荷中的业务记录 ID 批量关联生成任务。同一资料可以同时生成多份内容。 */
@Component
public class ActiveGenerationTasks {
    private final AiTaskMapper tasks;
    private final ObjectMapper json;

    public ActiveGenerationTasks(AiTaskMapper tasks, ObjectMapper json) {
        this.tasks = tasks;
        this.json = json;
    }

    public Map<Long, Long> find(Long userId, String taskType, String recordField, Map<Long, Long> materialByRecord) {
        if (materialByRecord.isEmpty()) return Map.of();
        var active = tasks.selectList(new LambdaQueryWrapper<AiTask>()
                .select(AiTask::getId, AiTask::getPayloadJson)
                .eq(AiTask::getUserId, userId)
                .eq(AiTask::getTaskType, taskType)
                .in(AiTask::getStatus, "PENDING", "RUNNING"));
        Map<Long, Long> result = new HashMap<>();
        for (AiTask task : active) {
            ObjectNode payload = readPayload(task);
            if (payload == null) continue;
            Long recordId = payload.path(recordField).asLong(0);
            Long materialId = materialByRecord.get(recordId);
            if (materialId != null && materialId.equals(payload.path("materialId").asLong(0))) {
                result.merge(recordId, task.getId(), Long::max);
            }
        }
        return result;
    }

    /** 保留失败任务及生成参数。用户下次重试时，已有任务流程可创建新的总结记录。 */
    void detachFailedSummary(Long userId, Long materialId, Long recordId) {
        var candidates = tasks.selectList(new LambdaQueryWrapper<AiTask>()
                .select(AiTask::getId, AiTask::getStatus, AiTask::getPayloadJson)
                .eq(AiTask::getUserId, userId)
                .eq(AiTask::getTaskType, "SUMMARY")
                .in(AiTask::getStatus, "FAILED", "PENDING", "RUNNING"));
        for (AiTask task : candidates) {
            ObjectNode payload = readPayload(task);
            if (payload == null || !recordId.equals(payload.path("recordId").asLong(0))
                    || !materialId.equals(payload.path("materialId").asLong(0))) continue;
            // 生成记录可能已标记失败，但任务尚未结束。此时删除会让稍后的重试失去原记录。
            if (!"FAILED".equals(task.getStatus())) throw new BusinessException(409, "任务状态正在同步，请稍后重试");
            payload.remove("recordId");
            int updated = tasks.update(null, new LambdaUpdateWrapper<AiTask>()
                    .eq(AiTask::getId, task.getId()).eq(AiTask::getUserId, userId)
                    .eq(AiTask::getStatus, "FAILED").eq(AiTask::getPayloadJson, task.getPayloadJson())
                    .set(AiTask::getPayloadJson, payload.toString()));
            if (updated != 1) throw new BusinessException(409, "任务状态已变化，请刷新后重试");
        }
    }

    private ObjectNode readPayload(AiTask task) {
        if (task.getPayloadJson() == null) return null;
        try {
            return json.readTree(task.getPayloadJson()) instanceof ObjectNode object ? object : null;
        } catch (JsonProcessingException ignored) {
            // 历史异常载荷无法确认归属，不能为其展示取消入口或变更内容。
            return null;
        }
    }
}
