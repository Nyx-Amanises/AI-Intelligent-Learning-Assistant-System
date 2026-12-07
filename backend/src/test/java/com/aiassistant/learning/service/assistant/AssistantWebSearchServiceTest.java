package com.aiassistant.learning.service.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssistantWebSearchServiceTest {

    private final AssistantWebSearchService service = new AssistantWebSearchService(new ObjectMapper());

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
