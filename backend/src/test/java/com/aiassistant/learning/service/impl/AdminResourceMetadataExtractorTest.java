package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.vo.resource.AdminResourceAutofillVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class AdminResourceMetadataExtractorTest {

    private static AiConfigService.ResolvedAiConfig liveConfig() {
        return new AiConfigService.ResolvedAiConfig(
                true, false, "openai", "https://api.example.com/v1", "/chat/completions",
                "openai", "https://api.example.com/v1", "/embeddings",
                "sk-live-key", "sk-live-key", "deepseek-chat", "text-embedding-3-small"
        );
    }

    private static AiConfigService.ResolvedAiConfig mockConfig() {
        return new AiConfigService.ResolvedAiConfig(
                true, true, "openai", "https://api.example.com/v1", "/chat/completions",
                "openai", "https://api.example.com/v1", "/embeddings",
                "", "", "deepseek-chat", "text-embedding-3-small"
        );
    }

    @Test
    void extractsAndSanitizesLiveChatAiJsonWithUsageScene() {
        AiChatService chatService = mock(AiChatService.class);
        AiConfigService configService = mock(AiConfigService.class);
        when(configService.getResolvedConfig(1L)).thenReturn(liveConfig());

        AtomicReference<String> capturedScene = new AtomicReference<>();
        when(chatService.chat(anyString(), anyString(), eq("deepseek-chat"), eq(0.1D))).thenAnswer(inv -> {
            capturedScene.set(AiUsageContext.currentSceneOrDefault("NONE"));
            return """
                    ```json
                    {
                      "title": "计算机网络（第8版）",
                      "subject": "计网",
                      "resourceKind": "textbook",
                      "author": "谢希仁",
                      "publisher": "电子工业出版社",
                      "publicationYear": "2021年6月",
                      "isbn": "978-7-121-41174-8",
                      "knowledgePoints": "物理层、数据链路层，TCP/IP，HTTP，路由算法",
                      "summary": "系统介绍计算机网络体系结构与核心协议，适合计算机及相关专业本科学习。",
                      "difficultyLevel": 4
                    }
                    ```
                    """;
        });

        AdminResourceMetadataExtractor extractor =
                new AdminResourceMetadataExtractor(chatService, configService, new ObjectMapper());
        AdminResourceAutofillRequest req = new AdminResourceAutofillRequest();
        req.setFileName("计算机网络_第8版.pdf");
        req.setFileType("PDF");
        req.setPageCount(432);
        req.setSampleText("计算机网络 第8版 谢希仁 编著 电子工业出版社 ISBN 978-7-121-41174-8 2021年出版 前言 本书系统讲解物理层、数据链路层、网络层与运输层。");

        AdminResourceAutofillVO vo = extractor.extract(1L, req);

        assertEquals(AiUsageContext.SCENE_RESOURCE_AUTOFILL, capturedScene.get());
        assertEquals("计算机网络（第8版）", vo.getTitle());
        assertEquals("计算机网络", vo.getSubject());
        assertEquals("TEXTBOOK", vo.getResourceKind());
        assertEquals("谢希仁", vo.getAuthor());
        assertEquals("电子工业出版社", vo.getPublisher());
        assertEquals(2021, vo.getPublicationYear());
        assertEquals("9787121411748", vo.getIsbn());
        assertEquals("物理层, 数据链路层, TCP/IP, HTTP, 路由算法", vo.getKnowledgePoints());
        assertEquals(4, vo.getDifficultyLevel());
        assertEquals("deepseek-chat", vo.getModelName());
        assertFalse(Boolean.TRUE.equals(vo.getMockFallback()));
    }

    @Test
    void rejectsHallucinatedPlaceholdersAndInvalidIsbnOrYear() {
        AiChatService chatService = mock(AiChatService.class);
        AiConfigService configService = mock(AiConfigService.class);
        when(configService.getResolvedConfig(1L)).thenReturn(liveConfig());
        when(chatService.chat(anyString(), anyString(), eq("deepseek-chat"), eq(0.1D))).thenReturn("""
                {
                  "title": "离散数学复习提纲",
                  "subject": "离散数学",
                  "resourceKind": "REVIEW_PACK",
                  "author": "未知",
                  "publisher": "暂无",
                  "publicationYear": 1750,
                  "isbn": "12345-not-isbn",
                  "knowledgePoints": ["命题逻辑", "集合论", "图论"],
                  "summary": "期末重点整理。",
                  "difficultyLevel": 99
                }
                """);

        AdminResourceMetadataExtractor extractor =
                new AdminResourceMetadataExtractor(chatService, configService, new ObjectMapper());
        AdminResourceAutofillRequest req = new AdminResourceAutofillRequest();
        req.setFileName("离散数学复习提纲.md");
        req.setFileType("MD");
        req.setSampleText("# 离散数学期末复习提纲\n重点覆盖命题逻辑、集合论与图论。");

        AdminResourceAutofillVO vo = extractor.extract(1L, req);

        assertNull(vo.getAuthor());
        assertNull(vo.getPublisher());
        assertNull(vo.getPublicationYear());
        assertNull(vo.getIsbn());
        assertEquals("REVIEW_PACK", vo.getResourceKind());
        assertEquals("命题逻辑, 集合论, 图论", vo.getKnowledgePoints());
        assertEquals(5, vo.getDifficultyLevel());
    }

    @Test
    void returnsRuleFallbackWhenMockModeEnabled() {
        AiChatService chatService = mock(AiChatService.class);
        AiConfigService configService = mock(AiConfigService.class);
        when(configService.getResolvedConfig(1L)).thenReturn(mockConfig());

        AdminResourceMetadataExtractor extractor =
                new AdminResourceMetadataExtractor(chatService, configService, new ObjectMapper());
        AdminResourceAutofillRequest req = new AdminResourceAutofillRequest();
        req.setFileName("操作系统讲义.pdf");
        req.setFileType("PDF");
        req.setPageCount(120);
        req.setPdfAuthor("汤小丹");
        req.setSampleText("本书介绍操作系统进程调度、内存管理与文件系统。ISBN: 978-7-5606-3350-3");

        AdminResourceAutofillVO vo = extractor.extract(1L, req);

        verifyNoInteractions(chatService);
        assertTrue(Boolean.TRUE.equals(vo.getMockFallback()));
        assertEquals("操作系统讲义", vo.getTitle());
        assertEquals("操作系统", vo.getSubject());
        assertEquals("COURSE_PACK", vo.getResourceKind());
        assertEquals("汤小丹", vo.getAuthor());
        assertEquals("9787560633503", vo.getIsbn());
    }

    @Test
    void throwsClearMessageWhenAiDisabledOrInputEmpty() {
        AiChatService chatService = mock(AiChatService.class);
        AiConfigService configService = mock(AiConfigService.class);
        when(configService.getResolvedConfig(1L)).thenReturn(new AiConfigService.ResolvedAiConfig(
                false, false, "openai", "https://api.example.com/v1", "/chat/completions",
                "openai", "https://api.example.com/v1", "/embeddings",
                "", "", "deepseek-chat", "text-embedding-3-small"
        ));

        AdminResourceMetadataExtractor extractor =
                new AdminResourceMetadataExtractor(chatService, configService, new ObjectMapper());

        assertThrows(BusinessException.class, () -> extractor.extract(1L, new AdminResourceAutofillRequest()));

        AdminResourceAutofillRequest req = new AdminResourceAutofillRequest();
        req.setFileName("线性代数.pdf");
        BusinessException disabledEx = assertThrows(BusinessException.class, () -> extractor.extract(1L, req));
        assertTrue(disabledEx.getMessage().contains("AI 配置"));
    }

    @Test
    void classifiesExerciseSetsAndPastExamsInRuleFallbackAndLiveJson() {
        AiChatService chatService = mock(AiChatService.class);
        AiConfigService configService = mock(AiConfigService.class);
        when(configService.getResolvedConfig(1L)).thenReturn(mockConfig());

        AdminResourceMetadataExtractor extractor =
                new AdminResourceMetadataExtractor(chatService, configService, new ObjectMapper());
        AdminResourceAutofillRequest req = new AdminResourceAutofillRequest();
        req.setFileName("概率论与数理统计习题与解答.pdf");
        req.setFileType("PDF");
        req.setPageCount(462);
        req.setSampleText("本书为概率论与数理统计教程配套习题与解答，含600多道习题详解。");

        AdminResourceAutofillVO fallbackVo = extractor.extract(1L, req);
        assertEquals("EXERCISE_SET", fallbackVo.getResourceKind());
        assertEquals("概率论与数理统计", fallbackVo.getSubject());

        when(configService.getResolvedConfig(1L)).thenReturn(liveConfig());
        when(chatService.chat(anyString(), anyString(), eq("deepseek-chat"), eq(0.1D))).thenReturn("""
                {
                  "title": "数据结构考研真题",
                  "subject": "计算机",
                  "resourceKind": "真题试卷",
                  "author": "",
                  "publisher": "",
                  "publicationYear": null,
                  "isbn": "",
                  "knowledgePoints": "链表,树,图",
                  "summary": "数据结构历年考研真题汇编。",
                  "difficultyLevel": 4
                }
                """);
        AdminResourceAutofillVO liveVo = extractor.extract(1L, req);
        assertEquals("EXERCISE_SET", liveVo.getResourceKind());
    }
}
