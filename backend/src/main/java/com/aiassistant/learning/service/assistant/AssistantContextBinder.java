package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.assistant.AssistantMessageSendRequest;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.entity.PracticeSession;
import com.aiassistant.learning.entity.QuestionSet;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.mapper.PracticeSessionMapper;
import com.aiassistant.learning.mapper.QuestionSetMapper;
import com.aiassistant.learning.mapper.StudyMaterialMapper;
import com.aiassistant.learning.service.StudyResourceService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 在写入助手会话前校验上下文归属，关联资料和题集从拥有的业务记录派生。 */
@Component
public class AssistantContextBinder {
    private final PracticeSessionMapper practices;
    private final QuestionSetMapper questionSets;
    private final StudyMaterialMapper materials;
    private final StudyResourceService studyResourceService;

    public AssistantContextBinder(PracticeSessionMapper practices, QuestionSetMapper questionSets, StudyMaterialMapper materials) {
        this(practices, questionSets, materials, null);
    }

    @Autowired
    public AssistantContextBinder(
            PracticeSessionMapper practices,
            QuestionSetMapper questionSets,
            StudyMaterialMapper materials,
            @Lazy @Autowired(required = false) StudyResourceService studyResourceService
    ) {
        this.practices = practices;
        this.questionSets = questionSets;
        this.materials = materials;
        this.studyResourceService = studyResourceService;
    }

    /** 只有发送消息可显式回到通用对话，未提供上下文的普通追问仍沿用会话绑定。 */
    public List<String> bindMessage(AssistantSession session, AssistantMessageSendRequest request) {
        if (request.getMaterialIds() != null) return bindAttachments(session, request);
        String type = request.getContextType();
        if (type != null && "GENERAL".equalsIgnoreCase(type.trim())) {
            if (request.getContextId() != null || request.getMaterialId() != null || request.getResourceId() != null
                    || request.getQuestionSetId() != null || request.getPracticeSessionId() != null) {
                throw new BusinessException("通用对话不能同时指定关联记录");
            }
            session.setCurrentContextType(null);
            session.setCurrentContextId(null);
            session.setCurrentMaterialId(null);
            session.setCurrentMaterialIds(null);
            session.setCurrentQuestionSetId(null);
            session.setCurrentPracticeSessionId(null);
            session.setPendingActionType(null);
            session.setPendingActionPayloadJson(null);
        } else {
            bind(session, type, request.getContextId(), request.getMaterialId(), request.getQuestionSetId(),
                    request.getPracticeSessionId(), request.getResourceId());
        }
        return List.of();
    }

    /** 同时返回本轮附件的真实名称，供历史消息保留当时选择的资料。 */
    public List<String> bindAttachments(AssistantSession session, AssistantMessageSendRequest request) {
        List<Long> requested = request.getMaterialIds();
        if (requested == null || requested.isEmpty() || requested.size() > 5
                || requested.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new BusinessException("每条消息可附带 1 至 5 份有效资料");
        }
        List<Long> ids = requested.stream().distinct().toList();
        String type = ids.size() == 1 ? "MATERIAL" : "MATERIALS";
        if ((StringUtils.hasText(request.getContextType()) && !type.equalsIgnoreCase(request.getContextType()))
                || request.getPracticeSessionId() != null || request.getQuestionSetId() != null
                || request.getResourceId() != null) {
            throw new BusinessException("附件与会话上下文不一致");
        }
        reconcile(request.getMaterialId(), ids.get(0));
        reconcile(request.getContextId(), ids.get(0));
        List<StudyMaterial> owned = materials.selectList(new LambdaQueryWrapper<StudyMaterial>()
                .select(StudyMaterial::getId, StudyMaterial::getParseStatus, StudyMaterial::getTitle)
                .eq(StudyMaterial::getUserId, session.getUserId()).in(StudyMaterial::getId, ids));
        if (owned.size() != ids.size()) throw new BusinessException(404, "部分附件不存在或无权访问");
        if (owned.stream().anyMatch(item -> !"SUCCESS".equals(item.getParseStatus()))) {
            throw new BusinessException("部分附件尚未解析成功，请在资料页检查后重试");
        }
        var titles = owned.stream().collect(Collectors.toMap(StudyMaterial::getId,
                item -> StringUtils.hasText(item.getTitle()) ? item.getTitle() : "资料 #" + item.getId()));
        if (!titles.keySet().containsAll(ids)) throw new BusinessException(404, "部分附件不存在或无权访问");
        Long single = ids.size() == 1 ? ids.get(0) : null;
        session.setCurrentContextType(type);
        session.setCurrentContextId(single);
        session.setCurrentMaterialId(single);
        session.setCurrentMaterialIds(single == null ? ids.stream().map(String::valueOf).collect(Collectors.joining(",")) : null);
        session.setCurrentPracticeSessionId(null);
        session.setCurrentQuestionSetId(null);
        session.setPendingActionType(null);
        session.setPendingActionPayloadJson(null);
        return ids.stream().map(titles::get).toList();
    }

    public void bind(AssistantSession session, String contextType, Long contextId, Long materialId,
                     Long questionSetId, Long practiceSessionId) {
        bind(session, contextType, contextId, materialId, questionSetId, practiceSessionId, null);
    }

    public void bind(AssistantSession session, String contextType, Long contextId, Long materialId,
                     Long questionSetId, Long practiceSessionId, Long resourceId) {
        boolean explicit = StringUtils.hasText(contextType) || contextId != null || materialId != null
                || questionSetId != null || practiceSessionId != null || resourceId != null;
        if (!explicit) return;
        positive(contextId); positive(materialId); positive(questionSetId); positive(practiceSessionId); positive(resourceId);
        String type = StringUtils.hasText(contextType) ? contextType.trim().toUpperCase(Locale.ROOT)
                : practiceSessionId != null ? "PRACTICE_SESSION"
                : questionSetId != null ? "QUESTION_SET"
                : materialId != null ? "MATERIAL"
                : resourceId != null ? "RESOURCE"
                : "MATERIAL";
        switch (type) {
            case "PRACTICE_SESSION" -> practiceSessionId = reconcile(practiceSessionId, contextId);
            case "QUESTION_SET" -> questionSetId = reconcile(questionSetId, contextId);
            case "MATERIAL" -> materialId = reconcile(materialId, contextId);
            case "RESOURCE" -> resourceId = reconcile(resourceId, contextId);
            default -> throw new BusinessException("不支持的会话上下文类型");
        }
        Long resolvedMaterial;
        Long resolvedQuestionSet = null;
        Long resolvedPractice = null;
        Long resolvedId;
        if ("PRACTICE_SESSION".equals(type)) {
            required(practiceSessionId);
            PracticeSession practice = practices.selectOne(new LambdaQueryWrapper<PracticeSession>()
                    .eq(PracticeSession::getId, practiceSessionId).eq(PracticeSession::getUserId, session.getUserId()));
            if (practice == null) throw new BusinessException(404, "练习记录不存在");
            consistent(materialId, practice.getMaterialId());
            consistent(questionSetId, practice.getQuestionSetId());
            resolvedMaterial = practice.getMaterialId();
            resolvedQuestionSet = practice.getQuestionSetId();
            resolvedPractice = practice.getId();
            resolvedId = practice.getId();
        } else if ("QUESTION_SET".equals(type)) {
            if (practiceSessionId != null) throw new BusinessException("上下文类型与练习记录不一致");
            required(questionSetId);
            QuestionSet set = questionSets.selectOne(new LambdaQueryWrapper<QuestionSet>()
                    .eq(QuestionSet::getId, questionSetId).eq(QuestionSet::getUserId, session.getUserId()));
            if (set == null) throw new BusinessException(404, "题集不存在");
            consistent(materialId, set.getMaterialId());
            resolvedMaterial = set.getMaterialId();
            resolvedQuestionSet = set.getId();
            resolvedId = set.getId();
        } else if ("RESOURCE".equals(type)) {
            if (practiceSessionId != null || questionSetId != null) throw new BusinessException("上下文类型与关联记录不一致");
            if (materialId == null) {
                required(resourceId);
                if (studyResourceService == null) {
                    throw new BusinessException("当前环境不支持公共资源自动绑定");
                }
                materialId = studyResourceService.importMaterial(session.getUserId(), resourceId);
            }
            StudyMaterial material = materials.selectOne(new LambdaQueryWrapper<StudyMaterial>()
                    .eq(StudyMaterial::getId, materialId).eq(StudyMaterial::getUserId, session.getUserId()));
            if (material == null) throw new BusinessException(404, "学习资料不存在");
            type = "MATERIAL";
            resolvedMaterial = material.getId();
            resolvedId = material.getId();
        } else {
            if (practiceSessionId != null || questionSetId != null) throw new BusinessException("上下文类型与关联记录不一致");
            if (materialId == null && resourceId != null && studyResourceService != null) {
                materialId = studyResourceService.importMaterial(session.getUserId(), resourceId);
            }
            required(materialId);
            StudyMaterial material = materials.selectOne(new LambdaQueryWrapper<StudyMaterial>()
                    .eq(StudyMaterial::getId, materialId).eq(StudyMaterial::getUserId, session.getUserId()));
            if (material == null) throw new BusinessException(404, "学习资料不存在");
            resolvedMaterial = material.getId();
            resolvedId = material.getId();
        }
        session.setCurrentContextType(type);
        session.setCurrentContextId(resolvedId);
        session.setCurrentPracticeSessionId(resolvedPractice);
        session.setCurrentQuestionSetId(resolvedQuestionSet);
        session.setCurrentMaterialId(resolvedMaterial);
        session.setCurrentMaterialIds(null);
        session.setPendingActionType(null);
        session.setPendingActionPayloadJson(null);
    }

    private Long reconcile(Long specific, Long contextId) {
        if (specific != null && contextId != null && !specific.equals(contextId))
            throw new BusinessException("上下文 ID 与关联记录不一致");
        return specific != null ? specific : contextId;
    }

    private void consistent(Long requested, Long actual) {
        if (requested != null && !Objects.equals(requested, actual)) throw new BusinessException("关联资料或题集与练习记录不一致");
    }

    private void positive(Long id) { if (id != null && id <= 0) throw new BusinessException("上下文 ID 必须为正整数"); }
    private void required(Long id) { if (id == null) throw new BusinessException("缺少上下文 ID"); }
}
