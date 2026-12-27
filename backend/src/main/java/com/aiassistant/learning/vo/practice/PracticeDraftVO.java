package com.aiassistant.learning.vo.practice;

/** 仅核实本机草稿对应的未交卷练习。答案保存在原浏览器。 */
public record PracticeDraftVO(Long sessionId, String sessionName, Integer totalQuestions, Long materialId) {}
