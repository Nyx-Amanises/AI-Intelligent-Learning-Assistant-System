package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.impl.WebPageContentFetcher;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.config.AiProperties;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.junit.jupiter.api.Test;

class AssistantWebSearchServiceTest {

    private final AssistantWebSearchService service = new AssistantWebSearchService(new ObjectMapper());
    private static final String CURRENT_DATE = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy年M月d日"));

    @Test
    void compactsEntityAndRelationWithoutInventingCurrentDate() {
        assertEquals("日本 首相", AssistantWebSearchService.compactQuery(CURRENT_DATE + " 日本现任首相是谁", "日本现在的首相是谁"));
        assertEquals("日本 首相", AssistantWebSearchService.compactQuery("日本现在的首相是谁", "日本现在的首相是谁"));
        assertTrue(AssistantWebSearchService.compactQuery("2020年 日本 首相", "2020年日本首相是谁").contains("2020年"));
        assertTrue(AssistantWebSearchService.compactQuery("2020年 日本 首相", "那一年是谁").contains("2020年"));
        assertTrue(AssistantWebSearchService.compactQuery("2025年 北京 人口", "去年北京人口").contains("2025年"));
        assertEquals("《我的世界》", AssistantWebSearchService.compactQuery("《我的世界》", "《我的世界》"));
        assertEquals("的士速递", AssistantWebSearchService.compactQuery("的士速递", "的士速递"));
        assertEquals("搜索引擎", AssistantWebSearchService.compactQuery("搜索引擎", "搜索引擎"));
    }

    @Test
    void refusesCalendarsAndCountryOnlyResultsWhileKeepingGovernmentRolePages() {
        var calendar = new AssistantWebSearchService.WebSearchItem("2026年日历", "https://example.com/calendar", "2026年12月，农历", "Bing");
        var country = new AssistantWebSearchService.WebSearchItem("日本百科", "https://example.com/japan", "日本首都东京，人口1亿，国土面积37万平方公里", "Bing");
        var official = new AssistantWebSearchService.WebSearchItem("首相官邸", "https://www.kantei.go.jp/", "日本の内閣や総理大臣に関する情報", "Bing");
        assertFalse(AssistantWebSearchService.matchesTopic(calendar, "日本 首相"));
        assertFalse(AssistantWebSearchService.matchesTopic(country, "日本 首相"));
        assertFalse(AssistantWebSearchService.matchesTopic(new AssistantWebSearchService.WebSearchItem("阿根廷百科", "https://example.com/ar", "阿根廷位于南美洲", "Bing"), "阿根廷 人口"));
        assertFalse(AssistantWebSearchService.matchesTopic(new AssistantWebSearchService.WebSearchItem("United States", "https://example.com/us", "United States is a country", "Bing"), "United States president"));
        assertTrue(AssistantWebSearchService.matchesTopic(official, "日本 首相"));
        assertTrue(AssistantWebSearchService.matchesTopic(new AssistantWebSearchService.WebSearchItem("首相官邸", "https://www.kantei.go.jp/", "総理大臣に関する情報", "Bing"), "日本 首相"));
        assertFalse(AssistantWebSearchService.matchesTopic(new AssistantWebSearchService.WebSearchItem("UK Prime Minister", "https://www.gov.uk/government/people/prime-minister", "United Kingdom government", "Bing"), "日本 首相"));
        assertTrue(AssistantWebSearchService.matchesTopic(new AssistantWebSearchService.WebSearchItem("Prime Minister of Japan", "https://japan.kantei.go.jp/", "Japan Cabinet", "Bing"), "Japan prime minister"));
    }

    @Test
    void nonEmptyUnrelatedBingResultsTriggerIndependentSearchAndSafeOfficialRead() throws Exception {
        var fetcher = mock(WebPageContentFetcher.class);
        var searching = spy(new AssistantWebSearchService(new ObjectMapper(), null, null, fetcher));
        var unrelated = new AssistantWebSearchService.WebSearchItem("2026日历", "https://example.com/calendar", "12月8日", "Bing");
        var actual = new AssistantWebSearchService.WebSearchItem("首相官邸", "https://www.kantei.go.jp/", "日本首相的政府网页", "DuckDuckGo");
        doReturn(List.of(unrelated)).when(searching).searchBingRss(anyString(), eq("Bing"));
        doReturn(List.of(actual)).when(searching).searchDuckDuckGo(anyString());
        when(fetcher.fetch(actual.url())).thenReturn(new WebPageContentFetcher.FetchedWebPage("官方页面", "本页说明当前内阁与在任负责人，原网页更新时间。", actual.url()));
        var outcome = searching.search(CURRENT_DATE + " 日本现任首相", "日本现在的首相是谁", null);
        assertEquals("日本 首相", outcome.query());
        assertEquals(1, outcome.items().size());
        assertEquals(actual.url(), outcome.items().get(0).url());
        assertTrue(outcome.items().get(0).snippet().contains("已读取原网页正文"));
        assertFalse(outcome.toolExecution().toolResultJson().contains("example.com/calendar"));
        verify(searching, never()).searchWikipedia(anyString());
        verify(fetcher).fetch(actual.url());
    }

    @Test
    void dateOnlyPlannerQueryRecoversOriginalSubject() throws Exception {
        var searching = spy(service);
        var actual = new AssistantWebSearchService.WebSearchItem("首相官邸", "https://www.kantei.go.jp/", "日本首相", "Bing");
        doReturn(List.of(actual)).when(searching).searchBingRss(contains("q=%E6%97%A5%E6%9C%AC+%E9%A6%96%E7%9B%B8"), eq("Bing"));
        var outcome = searching.search(CURRENT_DATE, "日本现在的首相是谁", null);
        assertEquals("日本 首相", outcome.query());
        assertEquals(actual.url(), outcome.items().get(0).url());
    }

    @Test
    void historicalYearSurvivesCountryFollowUpPlanningAndSearch() throws Exception {
        var chat = mock(AiChatService.class);
        var policy = mock(AssistantModelPolicy.class);
        when(policy.shouldUseAiModel()).thenReturn(true);
        var searching = spy(new AssistantWebSearchService(new ObjectMapper(), chat, policy));
        when(chat.chat(anyString(), anyList(), eq("model"), eq(0.0)))
                .thenReturn("{\"search\":true,\"query\":\"2020年 美国 总统\"}");
        var history = List.of(new AiChatService.ChatMessage("user", "2020年日本首相是谁"));
        String query = searching.planQuery("那美国呢？", history, "model");
        assertEquals("2020年 美国 总统", query);
        var actual = new AssistantWebSearchService.WebSearchItem("美国总统档案", "https://www.example.gov/", "2020年美国总统记录", "Bing");
        doReturn(List.of(actual)).when(searching).searchBingRss(contains("2020%E5%B9%B4"), eq("Bing"));
        var outcome = searching.search(query, "那美国呢？", "model");
        assertEquals(query, outcome.query());
        assertEquals(actual.url(), outcome.items().get(0).url());
        verify(chat, never()).chat(anyString(), anyString(), anyString(), anyDouble());
    }

    @Test
    void unavailableIndependentProviderContinuesToWikipediaAndDiscardsIrrelevantResults() throws Exception {
        var searching = spy(service);
        doReturn(List.of(new AssistantWebSearchService.WebSearchItem("日历", "https://example.com/calendar", "2026年", "Bing")))
                .when(searching).searchBingRss(anyString(), anyString());
        doThrow(new IllegalStateException("challenge")).when(searching).searchDuckDuckGo(anyString());
        var item = new AssistantWebSearchService.WebSearchItem("日本首相", "https://zh.wikipedia.org/wiki/test", "日本首相职务与任职情况", "Wikipedia");
        doReturn(List.of(item)).when(searching).searchWikipedia("日本 首相");
        var outcome = searching.search("日本现在的首相是谁", "日本现在的首相是谁", null);
        assertEquals(List.of(item), outcome.items());
        assertTrue(outcome.toolExecution().toolResultJson().contains("unavailable"));
    }

    @Test
    void modelCanOnlySelectExistingResultIndexesAndCannotInventUrls() {
        var chat = mock(AiChatService.class);
        var policy = mock(AssistantModelPolicy.class);
        when(policy.shouldUseAiModel()).thenReturn(true);
        var searching = new AssistantWebSearchService(new ObjectMapper(), chat, policy);
        when(chat.chat(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn("{\"relevantIndexes\":[0,55,-1,0],\"url\":\"https://invented.example/\"}");
        var item = new AssistantWebSearchService.WebSearchItem("实际结果", "https://example.com/real", "原始摘要", "Bing");
        assertEquals(List.of(item), searching.selectRelevant(List.of(item), "主题", "问题", "model"));
    }

    @Test
    void parsesDuckDuckGoLinksSnippetsAndFiltersMalformedRedirects() {
        String html = """
                <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.kantei.go.jp%2F&amp;rut=abc">首相<b>官邸</b></a>
                <a class="result__snippet">日本首相的<b>官方页面</b> &amp; 信息</a>
                <a href="javascript:alert(1)" class="result__a">不安全</a>
                <a class="result__a" href="https://example.com/news">News</a><div class="result__snippet">Current news</div>
                """;
        var items = service.parseDuckDuckGoResults(html);
        assertEquals(2, items.size());
        assertEquals("https://www.kantei.go.jp/", items.get(0).url());
        assertEquals("日本首相的 官方页面 & 信息", items.get(0).snippet());
        assertEquals("Current news", items.get(1).snippet());
    }

    @Test
    @EnabledIfSystemProperty(named = "assistant.web.live", matches = "true")
    void livePublicSearchKeepsPrimeMinisterTopicAndReadsActualGovernmentEvidence() {
        long started = System.nanoTime();
        var searching = new AssistantWebSearchService(new ObjectMapper(), null, null,
                new WebPageContentFetcher(new OutboundUrlGuard(new AiProperties())));
        var outcome = searching.search(CURRENT_DATE + " 日本现任首相是谁", "日本现在的首相是谁", null);
        System.out.println("LIVE_PUBLIC_SEARCH elapsedMs=" + (System.nanoTime() - started) / 1_000_000 + " " + outcome.toolExecution().toolResultJson());
        assertEquals("日本 首相", outcome.query());
        assertTrue(outcome.hasResults());
        assertTrue(outcome.items().stream().noneMatch(item -> item.title().contains("日历")));
        assertTrue(outcome.items().stream().anyMatch(item -> item.url().contains("kantei.go.jp") && item.snippet().contains("已读取原网页正文")));
    }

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
