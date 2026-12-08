package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import com.aiassistant.learning.service.AiChatService;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.junit.jupiter.api.Test;

class AssistantWebSearchServiceTest {

    private final AssistantWebSearchService service = new AssistantWebSearchService(new ObjectMapper());

    @Test
    void enablingWebDoesNotTurnConversationOrEditingIntoSearches() {
        for (String prompt : List.of("你好", "你能帮我做些什么？", "谢谢！", "请翻译这段：今天首相发表了讲话", "解释勾股定理", "查一下我的笔记", "搜索资料库最新资料")) {
            assertEquals("", service.planQuery(prompt, List.of(), "test-model"), prompt);
        }
        assertEquals("查一下现在日本的首相是谁？", service.planQuery("查一下现在日本的首相是谁？", List.of(), "test-model"));
    }

    @Test
    void mixedEditingOrLocalContextStillAllowsExplicitWebVerification() {
        for (String prompt : List.of("请解释这段新闻并联网核实", "查资料库之外日本现在首相是谁", "请翻译这段新闻并上网查证真实性",
                "请总结这周日本首相的最新新闻", "请解释这次最新汇率变化")) {
            assertEquals(prompt, service.planQuery(prompt, List.of(), "test-model"));
        }
    }

    @Test
    void modelResolvesFollowUpFromHistoryAndKeepsWholeSearchQuestion() {
        AiChatService chat = mock(AiChatService.class);
        AssistantModelPolicy policy = mock(AssistantModelPolicy.class);
        when(policy.shouldUseAiModel()).thenReturn(true);
        var planned = new AssistantWebSearchService(new ObjectMapper(), chat, policy);
        when(chat.chat(anyString(), anyList(), eq("real-model"), eq(0.0)))
                .thenReturn("{\"search\":true,\"query\":\"日本现任首相出生日期 官方资料\"}");
        var history = List.of(new AiChatService.ChatMessage("user", "日本现任首相是谁？"),
                new AiChatService.ChatMessage("assistant", "需要核实最新官方资料。"));
        assertEquals("日本现任首相出生日期 官方资料", planned.planQuery("他是哪年出生的？", history, "real-model"));
        verify(chat).chat(anyString(), eq(List.of(history.get(0), history.get(1),
                new AiChatService.ChatMessage("user", "他是哪年出生的？"))), eq("real-model"), eq(0.0));
    }

    @Test
    void currentFactsStillRequireEvidenceWhenRouterFailsOrSaysNo() {
        AiChatService chat = mock(AiChatService.class);
        AssistantModelPolicy policy = mock(AssistantModelPolicy.class);
        when(policy.shouldUseAiModel()).thenReturn(true);
        var planned = new AssistantWebSearchService(new ObjectMapper(), chat, policy);
        when(chat.chat(anyString(), anyList(), anyString(), anyDouble())).thenReturn("{\"search\":false}");
        assertEquals("现在日本首相是谁", planned.planQuery("现在日本首相是谁", List.of(), "real-model"));
        when(chat.chat(anyString(), anyList(), anyString(), anyDouble())).thenThrow(new RuntimeException("unavailable"));
        assertEquals("搜索最新日本首相", planned.planQuery("搜索最新日本首相", List.of(), "real-model"));
    }

    @Test
    void unavailableSearchAndMockCannotMasqueradeAsVerifiedAnswer() {
        var outcome = new AssistantWebSearchService.WebSearchOutcome("日本现任首相", "NONE", List.of(), null);
        assertTrue(service.formatForPrompt(outcome).contains("不得凭旧知识猜测"));
        assertTrue(service.formatFallbackReply(outcome).contains("未启用可用的真实 AI 模型"));
        assertFalse(service.formatFallbackReply(outcome).contains("已通过联网搜索为你找到"));
    }

    @Test
    void parsesBingRssItemsAndFiltersUnsafeUrls() throws Exception {
        String xml = """
                <?xml version="1.0" encoding="utf-8"?>
                <rss version="2.0">
                  <channel>
                    <item>
                      <title>Spring Boot 3.3 新特性 &amp; 指南</title>
                      <link>https://spring.io/blog/spring-boot-3-3</link>
                      <description>&lt;b&gt;Spring Boot&lt;/b&gt; 3.3 支持虚拟线程与 CDS 优化。</description>
                    </item>
                    <item>
                      <title>非法协议链接应被过滤</title>
                      <link>javascript:alert(1)</link>
                      <description>should be skipped</description>
                    </item>
                  </channel>
                </rss>
                """;

        List<AssistantWebSearchService.WebSearchItem> items = service.parseRssItems(xml, "Bing");

        assertEquals(1, items.size());
        assertEquals("Spring Boot 3.3 新特性 & 指南", items.get(0).title());
        assertEquals("https://spring.io/blog/spring-boot-3-3", items.get(0).url());
        assertEquals("Spring Boot 3.3 支持虚拟线程与 CDS 优化。", items.get(0).snippet());
    }

    @Test
    void rejectsXmlWithDoctypeToPreventXxe() {
        String xxeXml = """
                <?xml version="1.0"?>
                <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                <rss><channel><item><title>&xxe;</title><link>https://example.com</link></item></channel></rss>
                """;
        assertThrows(Exception.class, () -> service.parseRssItems(xxeXml, "Bing"));
    }

    @Test
    void parsesWikipediaJsonAndFormatsPrompt() throws Exception {
        String json = """
                {
                  "query": {
                    "search": [
                      {
                        "title": "快速排序",
                        "snippet": "<span class=\\"searchmatch\\">快速排序</span>是一种分治算法。"
                      }
                    ]
                  }
                }
                """;

        List<AssistantWebSearchService.WebSearchItem> items = service.parseWikipediaResults(json);
        assertEquals(1, items.size());
        assertEquals("快速排序", items.get(0).title());
        assertTrue(items.get(0).url().startsWith("https://zh.wikipedia.org/wiki/"));
        assertFalse(items.get(0).snippet().contains("<span"));

        AssistantWebSearchService.WebSearchOutcome outcome =
                new AssistantWebSearchService.WebSearchOutcome("快速排序", "Wikipedia", items, null);
        String promptBlock = service.formatForPrompt(outcome);
        assertTrue(promptBlock.contains("[1] 快速排序"));
        assertTrue(promptBlock.contains("Wikipedia"));
    }
}
