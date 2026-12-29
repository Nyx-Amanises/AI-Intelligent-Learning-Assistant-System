package com.aiassistant.learning.service.assistant.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.RetrievalService;
import com.aiassistant.learning.service.RetrievalService.RetrievalHit;
import com.aiassistant.learning.service.RetrievalService.RetrievalResult;
import com.aiassistant.learning.service.StudyMaterialService;
import com.aiassistant.learning.service.VectorStoreService.RetrievedSegment;
import com.aiassistant.learning.service.assistant.AssistantTool.ToolContext;
import com.aiassistant.learning.service.assistant.AssistantTool.ToolExecutionResult;
import com.aiassistant.learning.vo.assistant.AssistantRagEvidenceVO;
import com.aiassistant.learning.vo.material.MaterialDetailVO;
import com.aiassistant.learning.vo.material.MaterialSegmentVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RagRetrieveAssistantToolTest {

    private static final long USER_ID = 7L;
    private static final long MATERIAL_ID = 42L;

    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final StudyMaterialService materials = mock(StudyMaterialService.class);
    private final RagRetrieveAssistantTool tool = new RagRetrieveAssistantTool(retrieval, json, materials);

    @Test
    void bundledHelloAlgoFirstChapterUsesBodyPagesNotFrontMatterOrNextChapter() throws Exception {
        var pdf = Path.of(System.getProperty("basedir", ".")).toAbsolutePath().getParent()
                .resolve("frontend/public/open-books/hello-algo-zh-complete/book.pdf");
        var segments = new ArrayList<MaterialSegmentVO>();
        for (var page : MaterialFileParser.readPdfPages(pdf).pages()) {
            if (page.pageNo() > 40 || page.text().isBlank()) continue;
            for (var part : MaterialTextChunker.split(page.text(), page.pageNo(), MaterialTextChunker.options(null, null))) {
                int number = segments.size() + 1;
                segments.add(MaterialSegmentVO.builder().id((long) number).segmentNo(number).pageNo(part.pageNo())
                        .contentText(part.contentText()).sectionTitle(part.sectionTitle()).build());
            }
        }
        when(materials.getMaterialDetail(USER_ID, MATERIAL_ID)).thenReturn(MaterialDetailVO.builder()
                .id(MATERIAL_ID).title("Hello 算法").segments(segments).build());
        var evidence = json.readTree(tool.execute(context("这本书第一章主要讲什么？")).toolResultJson());
        var citations = evidence.path("citations");
        assertTrue(citations.size() >= 3, evidence.toString());
        for (var citation : citations) {
            int page = citation.path("pageNo").asInt();
            assertTrue(page >= 17 && page <= 23, citation.toString());
        }
        assertTrue(citations.toString().contains("查字典"), citations.toString());
        assertTrue(citations.toString().contains("算法定义"), citations.toString());
        assertTrue(citations.toString().contains("数据结构与算法的关系"), citations.toString());
        assertFalse(citations.toString().contains("复杂度分析"), citations.toString());
    }

    @Test
    void chapterOverviewFindsBodyBetweenPdfHeadersAndKeepsPageNumbers() throws Exception {
        when(materials.getMaterialDetail(USER_ID, MATERIAL_ID)).thenReturn(MaterialDetailVO.builder()
                .id(MATERIAL_ID).title("Hello 算法").segments(List.of(
                        chunk(1, "第1 章初识算法\n10\n1.1 算法无处不在 . . . . 11"),
                        chunk(2, "第0 章前言\n读者可以运行本书中的程序示例。"),
                        chunk(3, "第1 章初识算法\nwww.hello-algo.com\n11"),
                        chunk(4, "1.1 算法无处不在\n查字典的过程，实际上就是二分查找。"),
                        chunk(5, "第1 章初识算法\n1.2 算法是什么\n算法是为了解决特定问题而设计的步骤。"),
                        chunk(6, "第2 章复杂度分析\n接下来将研究算法效率。")
                )).build());
        var evidence = json.readTree(tool.execute(context("这本书第一章主要讲什么？")).toolResultJson());
        var citations = evidence.path("citations");
        assertEquals(2, citations.size(), evidence.toString());
        assertEquals(4, citations.get(0).path("pageNo").asInt());
        assertTrue(citations.get(0).path("contentText").asText().contains("二分查找"));
        assertEquals(MATERIAL_ID, citations.get(1).path("materialId").asLong());
        assertEquals(5L, citations.get(1).path("segmentId").asLong());
        verifyNoInteractions(retrieval);
    }

    @Test
    void sameSegmentChapterBoundariesKeepEarlierContentAndContinuationPagesSeparate() throws Exception {
        when(materials.getMaterialDetail(USER_ID, MATERIAL_ID)).thenReturn(MaterialDetailVO.builder()
                .id(MATERIAL_ID).title("测试教材").segments(List.of(
                        chunk(1, "第 1 章 初识\n这是第一章的正文。\n第 2 章 进阶\n这是第二章的正文。"),
                        chunk(2, "这里是第二章的续文。\n第 3 章 拓展\n第三章会介绍新内容。")
                )).build());
        var first = json.readTree(tool.execute(context("第一章讲了什么？")).toolResultJson()).path("citations");
        assertEquals(1, first.size());
        assertEquals("这是第一章的正文。", first.get(0).path("contentText").asText());
        var second = json.readTree(tool.execute(context("第二章讲了什么？")).toolResultJson()).path("citations");
        assertEquals(2, second.size());
        assertEquals("这是第二章的正文。", second.get(0).path("contentText").asText());
        assertEquals("这里是第二章的续文。", second.get(1).path("contentText").asText());
    }

    @Test
    void chapterHeadingOrTocWithoutBodyCannotBecomeEvidence() throws Exception {
        when(materials.getMaterialDetail(USER_ID, MATERIAL_ID)).thenReturn(MaterialDetailVO.builder()
                .id(MATERIAL_ID).title("Hello 算法").segments(List.of(
                        chunk(1, "第一章 初识算法......10\n第二章 复杂度分析......17"),
                        chunk(2, "第一章 初识算法\n11"),
                        chunk(3, "第十一章 排序\n这是另一个章节的正文。")
                )).build());
        var evidence = json.readTree(tool.execute(context("第 1 章讲了什么？")).toolResultJson());
        assertEquals("NONE", evidence.path("evidenceLevel").asText());
        assertTrue(evidence.path("citations").isEmpty());
        verifyNoInteractions(retrieval);
    }

    private MaterialSegmentVO chunk(int index, String text) {
        return MaterialSegmentVO.builder().id((long) index).pageNo(index).segmentNo(index).contentText(text).build();
    }

    @Test
    void multipleAttachmentsCarryTheirOwnNumberedSourcesAndMarkUnrankedOpenings() throws Exception {
        ToolContext request = context("比较两份资料");
        request.session().setCurrentContextType("MATERIALS");
        request.session().setCurrentMaterialId(null);
        request.session().setCurrentMaterialIds("43,42");
        var genetics = new RetrievedSegment(81L, 43L, 2, 3, "遗传规律", "孟德尔实验", null, 0.8);
        var cells = new RetrievedSegment(82L, 42L, 1, 3, "细胞膜", "细胞的边界", null, 0D);
        when(retrieval.retrieveAttachments(USER_ID, List.of(43L, 42L), request.userMessage(), 5))
                .thenReturn(new RetrievalResult(null, "本次附件（2 份）", RetrievalService.MODE_VECTOR, false,
                        null, false, List.of(new RetrievalHit(genetics, 0.8, 0.5, 0.7, "遗传学"),
                        new RetrievalHit(cells, null, 0D, 0D, "细胞学"))));

        assertTrue(tool.supports(request));
        ToolExecutionResult result = tool.execute(request);

        assertEquals("SUCCESS", result.status());
        JsonNode args = json.readTree(result.toolArgsJson());
        assertEquals(json.readTree("[43,42]"), args.path("materialIds"));
        assertFalse(args.has("materialId"));
        JsonNode citations = json.readTree(result.toolResultJson()).path("citations");
        assertEquals(2, citations.size());
        assertEquals(1, citations.get(0).path("index").asInt());
        assertEquals(43L, citations.get(0).path("materialId").asLong());
        assertEquals("遗传学", citations.get(0).path("materialTitle").asText());
        assertEquals(81L, citations.get(0).path("segmentId").asLong());
        assertTrue(citations.get(0).path("locationText").asText().contains("《遗传学》"));
        assertEquals(2, citations.get(1).path("index").asInt());
        assertEquals(42L, citations.get(1).path("materialId").asLong());
        assertEquals("细胞学", citations.get(1).path("materialTitle").asText());
        assertEquals("细胞的边界", citations.get(1).path("contentText").asText());
        assertTrue(citations.get(1).path("locationText").asText().contains("仅供概览"));
        assertTrue(result.summaryText().contains("[1] 《遗传学》"));
        assertTrue(result.summaryText().contains("[2] 《细胞学》"));
        verify(retrieval).retrieveAttachments(USER_ID, List.of(43L, 42L), request.userMessage(), 5);
        verifyNoMoreInteractions(retrieval);
    }

    @Test
    void attachmentFailureDoesNotRetryAgainstOneMaterialOrTheWholeLibrary() {
        ToolContext request = context("比较两份资料");
        request.session().setCurrentContextType("MATERIALS");
        request.session().setCurrentMaterialIds("42,43");
        when(retrieval.retrieveAttachments(USER_ID, List.of(42L, 43L), request.userMessage(), 5))
                .thenThrow(new BusinessException("部分附件已不可用"));

        ToolExecutionResult result = tool.execute(request);

        assertEquals("FAILED", result.status());
        assertEquals("部分附件已不可用", result.errorMessage());
        assertNull(result.toolResultJson());
        verify(retrieval).retrieveAttachments(USER_ID, List.of(42L, 43L), request.userMessage(), 5);
        verifyNoMoreInteractions(retrieval);
    }

    @Test
    void returnsNumberedCitationsWhoseSourcesComeFromRetrievalNotTheModel() throws Exception {
        when(retrieval.retrieve(eq(USER_ID), eq(MATERIAL_ID), anyString(), anyInt())).thenReturn(result(
                RetrievalService.MODE_VECTOR, false, null, false,
                hit(11L, 3, 2, "第3页·第2段·光合作用", "光合作用的场所是叶绿体。", 0.58, 0.6),
                hit(12L, 4, 1, "第4页·第1段·呼吸作用", "细胞呼吸主要在线粒体中进行。", 0.31, 0.05)));

        ToolContext single = context("光合作用在哪里进行？");
        single.session().setCurrentContextType("MATERIAL");
        single.session().setCurrentMaterialIds("42,43");
        ToolExecutionResult result = tool.execute(single);

        assertEquals("SUCCESS", result.status());
        verify(retrieval).retrieve(USER_ID, MATERIAL_ID, single.userMessage(), 5);
        verifyNoMoreInteractions(retrieval);
        JsonNode evidence = json.readTree(result.toolResultJson());
        assertEquals("生物必修1", evidence.path("materialTitle").asText());
        assertEquals("SUFFICIENT", evidence.path("evidenceLevel").asText());
        assertEquals(1, evidence.path("citations").get(0).path("index").asInt());
        assertEquals(11L, evidence.path("citations").get(0).path("segmentId").asLong());
        assertEquals("第3页·第2段·光合作用", evidence.path("citations").get(0).path("locationText").asText());
        assertEquals("光合作用的场所是叶绿体。", evidence.path("citations").get(0).path("contentText").asText());
        assertTrue(result.summaryText().startsWith("在《生物必修1》中检索到 2 条相关片段"));
        assertTrue(result.summaryText().contains("[2] 第4页·第1段·呼吸作用"));
    }

    @Test
    void flagsWeakEvidenceWhenEverySnippetIsOnlyLooselyRelated() {
        RetrievalResult loose = result(RetrievalService.MODE_VECTOR, false, null, false,
                hit(11L, 1, 1, "细胞膜", "细胞膜由磷脂双分子层构成。", 0.32, 0.05));

        assertEquals(AssistantRagEvidenceVO.EVIDENCE_WEAK, RagRetrieveAssistantTool.resolveEvidenceLevel(loose));
    }

    @Test
    void semanticMatchCountsAsEvidenceOnlyForRealEmbeddings() {
        RetrievalHit paraphrase = hit(11L, 1, 1, "细胞膜", "细胞的边界由磷脂双分子层构成。", 0.71, 0.02);

        assertEquals(AssistantRagEvidenceVO.EVIDENCE_SUFFICIENT, RagRetrieveAssistantTool.resolveEvidenceLevel(
                result(RetrievalService.MODE_VECTOR, false, null, false, paraphrase)));
        assertEquals(AssistantRagEvidenceVO.EVIDENCE_WEAK, RagRetrieveAssistantTool.resolveEvidenceLevel(
                result(RetrievalService.MODE_VECTOR, false, null, true, paraphrase)));
    }

    @Test
    void reportsMissingEvidenceAndDegradedRetrievalInTheSummary() {
        when(retrieval.retrieve(eq(USER_ID), eq(MATERIAL_ID), anyString(), anyInt()))
                .thenReturn(result(RetrievalService.MODE_TEXT, true, "向量模型调用失败，已改用数据库文本检索", false));

        ToolExecutionResult empty = tool.execute(context("量子力学是什么？"));
        assertTrue(empty.summaryText().contains("没有检索到相关片段"));

        when(retrieval.retrieve(eq(USER_ID), eq(MATERIAL_ID), anyString(), anyInt()))
                .thenReturn(result(RetrievalService.MODE_TEXT, true, "向量模型调用失败，已改用数据库文本检索", false,
                        hit(11L, 1, 1, "细胞膜", "细胞膜由磷脂双分子层构成。", null, 0.4)));
        ToolExecutionResult degraded = tool.execute(context("细胞膜由什么构成？"));
        assertTrue(degraded.summaryText().contains("向量模型调用失败，已改用数据库文本检索"));
    }

    @Test
    void locationTextDoesNotRepeatPageOrSegmentAlreadyInTheSectionTitle() {
        assertEquals("第3页·第2段·光合作用", RagRetrieveAssistantTool.formatLocation(
                new RetrievedSegment(1L, 2, 3, "第3页·第2段·光合作用", "正文", null, 0D), "生物"));
        assertEquals("第 5 页 · 第 9 段 · 呼吸作用", RagRetrieveAssistantTool.formatLocation(
                new RetrievedSegment(1L, 9, 5, "呼吸作用", "正文", null, 0D), "生物"));
        assertEquals("第 1 段", RagRetrieveAssistantTool.formatLocation(
                new RetrievedSegment(1L, 1, null, "我的笔记", "正文", null, 0D), "我的笔记"));
    }

    private ToolContext context(String message) {
        AssistantSession session = new AssistantSession();
        session.setId(1L);
        session.setUserId(USER_ID);
        session.setCurrentMaterialId(MATERIAL_ID);
        return new ToolContext(USER_ID, session, message, null, null);
    }

    private RetrievalResult result(String mode, boolean degraded, String reason, boolean mock, RetrievalHit... hits) {
        return new RetrievalResult(MATERIAL_ID, "生物必修1", mode, degraded, reason, mock, List.of(hits));
    }

    private RetrievalHit hit(Long id, int pageNo, int segmentNo, String section, String content,
                             Double semantic, double lexical) {
        RetrievedSegment segment = new RetrievedSegment(id, segmentNo, pageNo, section, content, null,
                semantic == null ? 0D : semantic);
        return new RetrievalHit(segment, semantic, lexical, lexical + (semantic == null ? 0 : semantic));
    }
}
