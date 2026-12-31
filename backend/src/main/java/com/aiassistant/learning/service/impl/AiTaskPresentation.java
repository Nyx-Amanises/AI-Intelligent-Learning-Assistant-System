package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.util.GenerationModes;
import com.aiassistant.learning.entity.AiGenerationRecord;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.AiGenerationRecordMapper;
import com.aiassistant.learning.mapper.AiTaskMapper;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.vo.ai.AiTaskDetailVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 任务是历史快照，跳转目标可能已删除。分页与缓存命中共用按账号、按类型批量校验。 */
record AiTaskPresentation(AiTaskMapper taskMapper, StudyMaterialMapper materials, PracticeSessionMapper sessions,
                          QuestionSetMapper sets, AiGenerationRecordMapper records, ObjectMapper json) {

    void resolve(Long userId, List<AiTaskDetailVO> tasks) {
        Set<Long> materialIds = new HashSet<>();
        Set<Long> resourceIds = new HashSet<>();
        Set<Long> sessionIds = new HashSet<>();
        Set<Long> setIds = new HashSet<>();
        Set<Long> summaryIds = new HashSet<>();
        Map<Long, Long> outputIds = new HashMap<>();
        Set<String> missingModels = new HashSet<>();
        for (var task : tasks) {
            task.setBizTitle(null);
            task.setBizUnavailableReason(null);
            var payload = parse(task.getPayloadJson());
            var result = "SUCCESS".equals(task.getStatus()) ? parse(task.getResultJson()) : MissingNode.getInstance();
            resolveModel(task, result);
            Long id = task.getBizId();
            if (id == null) continue;
            if ("MATERIAL".equals(task.getBizType())) {
                materialIds.add(id);
                // 老任务未在入队时保存占位记录 ID，成功后只能从结果恢复。
                if ("QUESTION_GENERATE".equals(task.getTaskType())) {
                    long setId = payload.path("questionSetId").asLong(result.path("id").asLong());
                    if (setId > 0) {
                        setIds.add(setId);
                        outputIds.put(task.getId(), setId);
                        if ("SUCCESS".equals(task.getStatus()) && !StringUtils.hasText(task.getModelName())
                                && task.getModelNote() == null) {
                            missingModels.add("generated_question_set_id=" + setId);
                        }
                    }
                } else if ("SUMMARY".equals(task.getTaskType())) {
                    long recordId = payload.path("recordId").asLong(result.path("recordId").asLong());
                    if (recordId > 0) {
                        summaryIds.add(recordId);
                        outputIds.put(task.getId(), recordId);
                    }
                }
            } else if ("PRACTICE_SESSION".equals(task.getBizType())) {
                sessionIds.add(id);
            } else if ("QUESTION_SET".equals(task.getBizType())) {
                setIds.add(id);
            } else if ("RESOURCE".equals(task.getBizType())) {
                resourceIds.add(id);
                task.setBizTitle(payload.path("title").asText(null));
            }
        }

        Map<Long, String> titles = new HashMap<>();
        Map<Long, String> names = new HashMap<>();
        Map<Long, QuestionSet> questions = new HashMap<>();
        Map<Long, Long> summaries = new HashMap<>();
        Map<String, AiGenerationRecordMapper.QuestionGeneration> generations = new HashMap<>();
        if (!missingModels.isEmpty()) {
            for (var row : records.findQuestionGenerations(userId, materialIds, missingModels)) {
                // 同一产物存在多份记录时不推断。
                if (generations.containsKey(row.outputText())) generations.put(row.outputText(), null);
                else generations.put(row.outputText(), row);
            }
        }
        Set<Long> published = resourceIds.isEmpty() ? Set.of() : taskMapper.publishedResourceIds(resourceIds);
        if (!materialIds.isEmpty()) {
            materials.selectList(new LambdaQueryWrapper<StudyMaterial>()
                    .select(StudyMaterial::getId, StudyMaterial::getTitle)
                    .eq(StudyMaterial::getUserId, userId).in(StudyMaterial::getId, materialIds))
                    .forEach(row -> titles.put(row.getId(), row.getTitle()));
        }
        if (!sessionIds.isEmpty()) {
            sessions.selectList(new LambdaQueryWrapper<PracticeSession>()
                    .select(PracticeSession::getId, PracticeSession::getSessionName)
                    .eq(PracticeSession::getUserId, userId).in(PracticeSession::getId, sessionIds))
                    .forEach(row -> names.put(row.getId(), row.getSessionName()));
        }
        if (!setIds.isEmpty()) {
            sets.selectList(new LambdaQueryWrapper<QuestionSet>()
                    .select(QuestionSet::getId, QuestionSet::getMaterialId, QuestionSet::getTitle)
                    .eq(QuestionSet::getUserId, userId).in(QuestionSet::getId, setIds))
                    .forEach(row -> questions.put(row.getId(), row));
        }
        if (!summaryIds.isEmpty()) {
            records.selectList(new LambdaQueryWrapper<AiGenerationRecord>()
                    .select(AiGenerationRecord::getId, AiGenerationRecord::getMaterialId)
                    .eq(AiGenerationRecord::getUserId, userId).eq(AiGenerationRecord::getTaskType, "SUMMARY")
                    .in(AiGenerationRecord::getId, summaryIds))
                    .forEach(row -> summaries.put(row.getId(), row.getMaterialId()));
        }

        for (var task : tasks) {
            Long id = task.getBizId();
            if (id == null) continue;
            if ("RESOURCE".equals(task.getBizType())) {
                if (!published.contains(id)) task.setBizUnavailableReason("公共教材已下架或不可用");
            } else if ("PRACTICE_SESSION".equals(task.getBizType())) {
                task.setBizTitle(names.get(id));
                if (!names.containsKey(id)) task.setBizUnavailableReason("练习记录已删除或不可用");
            } else if ("QUESTION_SET".equals(task.getBizType())) {
                var set = questions.get(id);
                if (set == null) task.setBizUnavailableReason("题集已删除或不可用");
                else task.setBizTitle(set.getTitle());
            } else if ("MATERIAL".equals(task.getBizType())) {
                task.setBizTitle(titles.get(id));
                if (!titles.containsKey(id)) task.setBizUnavailableReason("资料已删除或不可用");
                Long outputId = outputIds.get(task.getId());
                if (outputId == null) continue;
                if ("QUESTION_GENERATE".equals(task.getTaskType())) {
                    var set = questions.get(outputId);
                    if (set == null || !Objects.equals(set.getMaterialId(), id)) {
                        task.setBizUnavailableReason("题集已删除或不可用");
                    }
                    var generation = generations.get("generated_question_set_id=" + outputId);
                    if (generation != null && Objects.equals(id, generation.materialId())
                            && !StringUtils.hasText(task.getModelName()) && task.getModelNote() == null) {
                        if (generation.reusedTemplate()) task.setModelNote("复用模板");
                        else task.setModelName(generation.modelName());
                    }
                } else if (!Objects.equals(summaries.get(outputId), id)) {
                    task.setBizUnavailableReason("总结已删除或不可用");
                }
            }
        }
    }

    private void resolveModel(AiTaskDetailVO task, JsonNode result) {
        boolean generation = "SUMMARY".equals(task.getTaskType()) || "QUESTION_GENERATE".equals(task.getTaskType());
        task.setGenerationMode(generation ? GenerationModes.normalize(result.path("generationMode").asText())
                : GenerationModes.UNKNOWN);
        task.setModelNote(null);
        if ("PRACTICE_REVIEW".equals(task.getTaskType())) {
            var models = result.path("reviewModels");
            if (models.size() > 1) task.setModelNote("多个评分模型");
            else if (models.size() == 1) task.setModelName(models.path(0).asText(null));
            else if (onlyRuleReviews(result.path("answers"))) task.setModelNote("规则评分");
        } else if (result.path("reusedTemplate").asBoolean()) {
            task.setModelNote("复用模板");
        } else if (GenerationModes.MOCK.equals(task.getGenerationMode())) {
            task.setModelNote("模拟生成");
        } else if ("MOCK".equals(result.path("embeddingMode").asText())) {
            task.setModelNote("模拟向量");
        } else if (StringUtils.hasText(result.path("modelName").asText(null))) {
            task.setModelName(result.path("modelName").asText().trim());
        }
    }

    private boolean onlyRuleReviews(JsonNode answers) {
        boolean found = false;
        for (var answer : answers) {
            String type = answer.path("questionType").asText();
            if (!"SHORT".equalsIgnoreCase(type) && !"SHORT_ANSWER".equalsIgnoreCase(type)) continue;
            if (!StringUtils.hasText(answer.path("userAnswer").asText(null))) continue;
            if (!"RULE".equals(answer.path("reviewMode").asText())) return false;
            found = true;
        }
        return found;
    }

    private JsonNode parse(String value) {
        if (StringUtils.hasText(value)) {
            try {
                return json.readTree(value);
            } catch (JsonProcessingException ignored) {
                // 旧记录中的异常 JSON 不能阻止其他任务显示。
            }
        }
        return MissingNode.getInstance();
    }
}
