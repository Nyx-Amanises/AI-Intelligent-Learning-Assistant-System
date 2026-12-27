package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.entity.AssistantAction;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.mapper.AssistantActionMapper;
import com.aiassistant.learning.mapper.AssistantSessionMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 在删除练习或题集的事务中解除会话引用，保留消息和已完成的动作。 */
@Component
class PracticeAssistantCleanup {
    private final AssistantSessionMapper sessions;
    private final AssistantActionMapper actions;

    PracticeAssistantCleanup(AssistantSessionMapper sessions, AssistantActionMapper actions) {
        this.sessions = sessions;
        this.actions = actions;
    }

    void detach(Long userId, Long questionSetId, List<Long> practiceIds) {
        Set<Long> ids = Set.copyOf(practiceIds);
        if (ids.isEmpty() && questionSetId == null) return;
        // 同时兼容早期只保存通用类型和编号的会话。先锁会话再失效动作，与确认操作顺序一致。
        var affected = sessions.selectList(new LambdaQueryWrapper<AssistantSession>()
                .select(AssistantSession::getId, AssistantSession::getCurrentContextType, AssistantSession::getCurrentContextId)
                .eq(AssistantSession::getUserId, userId)
                .and(scope -> {
                    if (!ids.isEmpty()) {
                        scope.in(AssistantSession::getCurrentPracticeSessionId, ids)
                                .or(p -> p.eq(AssistantSession::getCurrentContextType, "PRACTICE_SESSION")
                                        .in(AssistantSession::getCurrentContextId, ids));
                    }
                    if (questionSetId != null) {
                        scope.or().eq(AssistantSession::getCurrentQuestionSetId, questionSetId)
                                .or(q -> q.eq(AssistantSession::getCurrentContextType, "QUESTION_SET")
                                        .eq(AssistantSession::getCurrentContextId, questionSetId));
                    }
                })
                .orderByAsc(AssistantSession::getId)
                .last("for update"));
        if (affected.isEmpty()) return;
        // 任务上下文可能仍挂着旧练习的外键，仅在当前上下文本身已删除时清除通用指针。
        var groups = affected.stream().collect(Collectors.partitioningBy(session -> {
            Long contextId = session.getCurrentContextId();
            return "PRACTICE_SESSION".equals(session.getCurrentContextType()) && contextId != null && ids.contains(contextId)
                    || "QUESTION_SET".equals(session.getCurrentContextType()) && questionSetId != null && questionSetId.equals(contextId);
        }));
        groups.forEach((clearContext, group) -> {
            if (group.isEmpty()) return;
            sessions.update(null, new LambdaUpdateWrapper<AssistantSession>()
                    .eq(AssistantSession::getUserId, userId)
                    .in(AssistantSession::getId, group.stream().map(AssistantSession::getId).toList())
                    .set(AssistantSession::getCurrentPracticeSessionId, null)
                    .set(questionSetId != null, AssistantSession::getCurrentQuestionSetId, null)
                    .set(clearContext, AssistantSession::getCurrentContextType, null)
                    .set(clearContext, AssistantSession::getCurrentContextId, null)
                    .set(AssistantSession::getPendingActionType, null)
                    .set(AssistantSession::getPendingActionPayloadJson, null));
        });
        actions.update(null, new LambdaUpdateWrapper<AssistantAction>()
                .eq(AssistantAction::getUserId, userId)
                .in(AssistantAction::getSessionId, affected.stream().map(AssistantSession::getId).toList())
                .eq(AssistantAction::getStatus, "PENDING")
                .set(AssistantAction::getStatus, "SUPERSEDED")
                .set(AssistantAction::getDecidedAt, LocalDateTime.now()));
    }
}
