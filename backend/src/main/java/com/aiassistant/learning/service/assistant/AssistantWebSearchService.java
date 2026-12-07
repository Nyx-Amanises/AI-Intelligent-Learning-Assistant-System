package com.aiassistant.learning.service.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * 智能助手实时联网搜索服务。
 *
 * <p>当用户开启「联网搜索」开关时，按稳定性依次尝试公开检索源（Bing CN RSS -> Bing Global RSS -> 中文维基百科 OpenSearch），
 * 无需额外第三方 API Key 即可为大模型提供实时网页参考与可核对来源链接。</p>
 */
@Slf4j
@Component
public class AssistantWebSearchService {

    public static final String TOOL_NAME = "web.search";
    private static final int MAX_RESULTS = 5;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public AssistantWebSearchService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public record WebSearchItem(String title, String url, String snippet, String source) {
    }

    public record WebSearchOutcome(
            String query,
            String provider,
            List<WebSearchItem> items,
            AssistantTool.ToolExecutionResult toolExecution
    ) {
        public boolean hasResults() {
            return items != null && !items.isEmpty();
        }
    }

    /**
     * 对用户问题执行实时联网搜索，并返回结构化结果与对应的工具调用记录。
     */
    public WebSearchOutcome search(String rawQuery) {
        LocalDateTime startedAt = LocalDateTime.now();
        String query = normalizeQuery(rawQuery);
        if (!StringUtils.hasText(query)) {
            return buildOutcome(query, "NONE", List.of(), "FAILED", "搜索关键词为空", startedAt);
        }

        List<String> errors = new ArrayList<>();
        // 1. Bing CN RSS（国内服务器直连稳定、中文检索准确）
        try {
            List<WebSearchItem> items = searchBingRss("https://cn.bing.com/search?q=" + encode(query) + "&format=rss&mkt=zh-CN", "Bing");
            if (!items.isEmpty()) {
                return buildOutcome(query, "Bing", items, "SUCCESS", null, startedAt);
            }
        } catch (Exception ex) {
            errors.add("BingCN: " + ex.getMessage());
            log.debug("Bing CN RSS 搜索失败 query={}: {}", query, ex.getMessage());
        }

        // 2. Bing Global RSS
        try {
            List<WebSearchItem> items = searchBingRss("https://www.bing.com/search?q=" + encode(query) + "&format=rss", "Bing");
            if (!items.isEmpty()) {
                return buildOutcome(query, "Bing", items, "SUCCESS", null, startedAt);
            }
        } catch (Exception ex) {
            errors.add("BingGlobal: " + ex.getMessage());
            log.debug("Bing Global RSS 搜索失败 query={}: {}", query, ex.getMessage());
        }

        // 3. 中文维基百科 MediaWiki Search API 兜底
        try {
            List<WebSearchItem> items = searchWikipedia(query);
            if (!items.isEmpty()) {
                return buildOutcome(query, "Wikipedia", items, "SUCCESS", null, startedAt);
            }
        } catch (Exception ex) {
            errors.add("Wikipedia: " + ex.getMessage());
            log.debug("Wikipedia 搜索失败 query={}: {}", query, ex.getMessage());
        }

        String errorMsg = errors.isEmpty() ? "未检索到相关公开网页" : String.join("; ", errors);
        return buildOutcome(query, "NONE", List.of(), errors.isEmpty() ? "SUCCESS" : "FAILED",
                errors.isEmpty() ? null : abbreviate(errorMsg, 200), startedAt);
    }

    /**
     * 把联网检索结果格式化为注入大模型的参考上下文。
     */
    public String formatForPrompt(WebSearchOutcome outcome) {
        if (outcome == null || !outcome.hasResults()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【实时联网搜索结果（来源：").append(outcome.provider()).append("，检索词：").append(outcome.query()).append("）】\n");
        sb.append("请优先结合以下最新公开网页信息回答用户问题，并在引用处使用 [1]、[2] 等编号标注出处；若网页信息不足，再结合通用知识补充。\n");
        List<WebSearchItem> items = outcome.items();
        for (int i = 0; i < items.size(); i++) {
            WebSearchItem item = items.get(i);
            sb.append('[').append(i + 1).append("] ").append(item.title()).append('\n');
            if (StringUtils.hasText(item.snippet())) {
                sb.append("摘要：").append(item.snippet()).append('\n');
            }
            if (StringUtils.hasText(item.url())) {
                sb.append("链接：").append(item.url()).append('\n');
            }
        }
        return sb.toString().trim();
    }

    /**
     * 演示/未启用真实模型时，将联网搜索结果整理为清晰可读的回复。
     */
    public String formatFallbackReply(WebSearchOutcome outcome) {
        if (outcome == null || !outcome.hasResults()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("已通过联网搜索为你找到以下参考信息：\n\n");
        List<WebSearchItem> items = outcome.items();
        for (int i = 0; i < items.size(); i++) {
            WebSearchItem item = items.get(i);
            sb.append(i + 1).append(". **").append(item.title()).append("**\n");
            if (StringUtils.hasText(item.snippet())) {
                sb.append("   ").append(item.snippet()).append('\n');
            }
            if (StringUtils.hasText(item.url())) {
                sb.append("   来源：").append(item.url()).append('\n');
            }
        }
        return sb.toString().trim();
    }

    private List<WebSearchItem> searchBingRss(String url, String sourceLabel) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(6))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300 || !StringUtils.hasText(response.body())) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return parseRssItems(response.body(), sourceLabel);
    }

    /**
     * 安全解析 RSS XML（禁用外部实体 XXE），提取前 MAX_RESULTS 条结果。
     */
    List<WebSearchItem> parseRssItems(String xml, String sourceLabel) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setExpandEntityReferences(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(new InputSource(new StringReader(xml)));

        NodeList itemNodes = doc.getElementsByTagName("item");
        List<WebSearchItem> results = new ArrayList<>();
        for (int i = 0; i < itemNodes.getLength() && results.size() < MAX_RESULTS; i++) {
            Node node = itemNodes.item(i);
            if (!(node instanceof Element element)) {
                continue;
            }
            String title = cleanText(childText(element, "title"));
            String link = sanitizeHttpUrl(childText(element, "link"));
            String snippet = cleanText(childText(element, "description"));
            if (!StringUtils.hasText(title) || !StringUtils.hasText(link)) {
                continue;
            }
            results.add(new WebSearchItem(
                    abbreviate(title, 120),
                    link,
                    abbreviate(snippet, 240),
                    sourceLabel
            ));
        }
        return results;
    }

    private List<WebSearchItem> searchWikipedia(String query) throws Exception {
        String url = "https://zh.wikipedia.org/w/api.php?action=query&list=search&format=json&utf8=1&srlimit="
                + MAX_RESULTS + "&srsearch=" + encode(query);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(6))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300 || !StringUtils.hasText(response.body())) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return parseWikipediaResults(response.body());
    }

    List<WebSearchItem> parseWikipediaResults(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        JsonNode searchList = root.path("query").path("search");
        List<WebSearchItem> results = new ArrayList<>();
        if (!searchList.isArray()) {
            return results;
        }
        for (JsonNode item : searchList) {
            if (results.size() >= MAX_RESULTS) {
                break;
            }
            String title = cleanText(item.path("title").asText(""));
            if (!StringUtils.hasText(title)) {
                continue;
            }
            String snippet = cleanText(item.path("snippet").asText(""));
            String pageUrl = "https://zh.wikipedia.org/wiki/" + encode(title.replace(' ', '_'));
            results.add(new WebSearchItem(
                    abbreviate(title, 120),
                    pageUrl,
                    abbreviate(snippet, 240),
                    "Wikipedia"
            ));
        }
        return results;
    }

    private WebSearchOutcome buildOutcome(
            String query,
            String provider,
            List<WebSearchItem> items,
            String status,
            String errorMessage,
            LocalDateTime startedAt
    ) {
        LocalDateTime finishedAt = LocalDateTime.now();
        String argsJson = toJson(Map.of("query", query == null ? "" : query));
        Map<String, Object> resultMap = new LinkedHashMap<>();
        resultMap.put("provider", provider);
        resultMap.put("count", items.size());
        resultMap.put("items", items.stream().map(item -> Map.of(
                "title", item.title(),
                "url", item.url(),
                "snippet", item.snippet(),
                "source", item.source()
        )).toList());
        String summaryText = items.isEmpty()
                ? ("FAILED".equals(status) ? "联网搜索暂时不可用，已改为直接回答。" : "未找到匹配的公开网页结果。")
                : "已通过 " + provider + " 检索到 " + items.size() + " 条实时网页参考。";
        AssistantTool.ToolExecutionResult execution = new AssistantTool.ToolExecutionResult(
                TOOL_NAME,
                status,
                argsJson,
                toJson(resultMap),
                summaryText,
                errorMessage,
                startedAt,
                finishedAt
        );
        return new WebSearchOutcome(query, provider, List.copyOf(items), execution);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private static String normalizeQuery(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String collapsed = raw.replaceAll("\\s+", " ").trim();
        return collapsed.length() <= 160 ? collapsed : collapsed.substring(0, 160);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String childText(Element parent, String tagName) {
        NodeList list = parent.getElementsByTagName(tagName);
        if (list.getLength() == 0) {
            return "";
        }
        return list.item(0).getTextContent();
    }

    private static String sanitizeHttpUrl(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String trimmed = raw.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return (lower.startsWith("http://") || lower.startsWith("https://")) ? trimmed : "";
    }

    private static String cleanText(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        return raw.replaceAll("<[^>]+>", " ")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String abbreviate(String text, int maxLength) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength) + "…";
    }
}
