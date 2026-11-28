package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.common.util.MaterialTextChunker;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 安全的网页正文抓取与提取器。
 *
 * <p>复用 {@link OutboundUrlGuard} 校验目标 URL 及重定向地址防止 SSRF，限制最大下载字节数与超时，
 * 自动识别 HTML / Markdown / 纯文本并提取标题与结构化正文。</p>
 */
@Component
public class WebPageContentFetcher {

    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 3;
    private static final Pattern TITLE_PATTERN = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ARTICLE_PATTERN = Pattern.compile("<(article|main)[^>]*>(.*?)</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern BODY_PATTERN = Pattern.compile("<body[^>]*>(.*?)</body>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CHARSET_PATTERN = Pattern.compile("charset\\s*=\\s*\"?([a-zA-Z0-9_-]+)\"?", Pattern.CASE_INSENSITIVE);
    private static final Pattern STRIP_NON_CONTENT_PATTERN = Pattern.compile(
            "<(script|style|noscript|svg|iframe|nav|footer|aside|header)[^>]*>.*?</\\1>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );
    private static final Pattern HTML_COMMENT_PATTERN = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern BLOCK_TAG_PATTERN = Pattern.compile(
            "</?(p|div|section|article|main|h[1-6]|li|tr|blockquote|pre|br|hr)[^>]*>",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ANY_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private final OutboundUrlGuard outboundUrlGuard;
    private final HttpClient httpClient;

    public WebPageContentFetcher(OutboundUrlGuard outboundUrlGuard) {
        this.outboundUrlGuard = outboundUrlGuard;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public FetchedWebPage fetch(String rawUrl) {
        if (!StringUtils.hasText(rawUrl)) {
            throw new BusinessException("请输入有效的网页地址");
        }
        URI currentUri = parseAndValidateUri(rawUrl.trim());
        HttpResponse<InputStream> response = null;

        for (int redirectCount = 0; redirectCount <= MAX_REDIRECTS; redirectCount++) {
            HttpRequest request = HttpRequest.newBuilder(currentUri)
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "AI-Learning-Assistant/1.0 (+StudyMaterialFetcher)")
                    .header("Accept", "text/html,text/markdown,text/plain;q=0.9,*/*;q=0.5")
                    .GET()
                    .build();
            try {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (java.net.http.HttpTimeoutException ex) {
                throw new BusinessException("抓取网页超时，请确认链接可公网访问后重试");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException("抓取网页被中断");
            } catch (IOException ex) {
                throw new BusinessException("无法连接该网页：" + currentUri.getHost());
            }

            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("Location").orElse("");
                closeQuietly(response.body());
                if (!StringUtils.hasText(location)) {
                    throw new BusinessException("目标网页重定向地址无效");
                }
                currentUri = currentUri.resolve(location.trim());
                outboundUrlGuard.checkRequestTarget(currentUri, "网页链接");
                continue;
            }
            if (status < 200 || status >= 300) {
                closeQuietly(response.body());
                throw new BusinessException("网页访问失败（HTTP " + status + "），请确认该链接公开可读");
            }
            break;
        }

        if (response == null) {
            throw new BusinessException("网页重定向次数过多，无法抓取");
        }

        byte[] bodyBytes = readLimitedBytes(response.body());
        String contentType = response.headers().firstValue("Content-Type").orElse("text/html; charset=utf-8");
        Charset charset = resolveCharset(contentType, bodyBytes);
        String rawBody = new String(bodyBytes, charset);

        String lowerType = contentType.toLowerCase(Locale.ROOT);
        if (lowerType.contains("text/markdown") || currentUri.getPath().toLowerCase(Locale.ROOT).endsWith(".md")) {
            return extractMarkdownPage(currentUri, rawBody);
        }
        if (lowerType.contains("text/plain")) {
            return extractPlainTextPage(currentUri, rawBody);
        }
        if (!lowerType.contains("html") && !lowerType.contains("xml") && !rawBody.trim().startsWith("<")) {
            throw new BusinessException("该链接返回的不是网页或纯文本内容（Content-Type: " + contentType + "）");
        }
        return extractHtmlPage(currentUri, rawBody);
    }

    /**
     * 从 HTML 源码中提取网页标题和可读正文（包级可见，方便单元测试直接验证解析质量）。
     */
    FetchedWebPage extractHtmlPage(URI uri, String html) {
        String title = "";
        Matcher titleMatcher = TITLE_PATTERN.matcher(html);
        if (titleMatcher.find()) {
            title = decodeHtmlEntities(ANY_TAG_PATTERN.matcher(titleMatcher.group(1)).replaceAll("")).trim();
        }
        if (!StringUtils.hasText(title)) {
            title = uri == null ? "网页资料" : uri.getHost();
        }

        String fragment = html;
        Matcher articleMatcher = ARTICLE_PATTERN.matcher(html);
        if (articleMatcher.find()) {
            fragment = articleMatcher.group(2);
        } else {
            Matcher bodyMatcher = BODY_PATTERN.matcher(html);
            if (bodyMatcher.find()) {
                fragment = bodyMatcher.group(1);
            }
        }

        fragment = HTML_COMMENT_PATTERN.matcher(fragment).replaceAll(" ");
        fragment = STRIP_NON_CONTENT_PATTERN.matcher(fragment).replaceAll("\n");
        fragment = BLOCK_TAG_PATTERN.matcher(fragment).replaceAll("\n");
        fragment = ANY_TAG_PATTERN.matcher(fragment).replaceAll(" ");
        fragment = decodeHtmlEntities(fragment);

        StringBuilder cleaned = new StringBuilder();
        for (String line : fragment.replace("\r\n", "\n").split("\n")) {
            String trimmed = line.replaceAll("[ \\t\\x0B\\f]+", " ").trim();
            if (!trimmed.isEmpty()) {
                if (cleaned.length() > 0) {
                    cleaned.append('\n');
                }
                cleaned.append(trimmed);
            }
        }
        String normalized = MaterialTextChunker.normalize(cleaned.toString());
        if (normalized.length() < 20) {
            throw new BusinessException("未能从该网页提取到有效正文（可能是动态渲染或需要登录的页面），建议复制正文后使用「粘贴文本」导入");
        }
        return new FetchedWebPage(trimTitle(title), normalized, uri == null ? "" : uri.toString());
    }

    private FetchedWebPage extractMarkdownPage(URI uri, String markdown) {
        String normalized = MaterialTextChunker.normalize(markdown);
        if (normalized.length() < 10) {
            throw new BusinessException("该 Markdown 链接内容为空");
        }
        String title = uri.getHost();
        for (String line : normalized.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("# ")) {
                title = trimmed.substring(2).trim();
                break;
            }
        }
        return new FetchedWebPage(trimTitle(title), normalized, uri.toString());
    }

    private FetchedWebPage extractPlainTextPage(URI uri, String text) {
        String normalized = MaterialTextChunker.normalize(text);
        if (normalized.length() < 10) {
            throw new BusinessException("该文本链接内容为空");
        }
        return new FetchedWebPage(trimTitle(uri.getHost()), normalized, uri.toString());
    }

    private URI parseAndValidateUri(String rawUrl) {
        URI uri;
        try {
            uri = new URI(rawUrl);
        } catch (Exception ex) {
            throw new BusinessException("网页链接格式不正确，请输入完整的 http:// 或 https:// 地址");
        }
        outboundUrlGuard.checkRequestTarget(uri, "网页链接");
        return uri;
    }

    private byte[] readLimitedBytes(InputStream input) {
        try (InputStream stream = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) {
                    break;
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            throw new BusinessException("读取网页内容失败，请稍后重试");
        }
    }

    private Charset resolveCharset(String contentType, byte[] bytes) {
        Matcher matcher = CHARSET_PATTERN.matcher(contentType);
        if (matcher.find()) {
            Charset parsed = tryCharset(matcher.group(1));
            if (parsed != null) return parsed;
        }
        String head = new String(bytes, 0, Math.min(bytes.length, 2048), StandardCharsets.ISO_8859_1);
        Matcher metaMatcher = CHARSET_PATTERN.matcher(head);
        if (metaMatcher.find()) {
            Charset parsed = tryCharset(metaMatcher.group(1));
            if (parsed != null) return parsed;
        }
        return StandardCharsets.UTF_8;
    }

    private Charset tryCharset(String name) {
        try {
            return Charset.forName(name.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private String decodeHtmlEntities(String input) {
        if (input == null || input.isEmpty()) return "";
        String result = input
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–")
                .replace("&ldquo;", "“")
                .replace("&rdquo;", "”");
        Matcher numeric = Pattern.compile("&#(\\d+);").matcher(result);
        StringBuilder sb = new StringBuilder();
        while (numeric.find()) {
            try {
                int cp = Integer.parseInt(numeric.group(1));
                numeric.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception ignored) {
                numeric.appendReplacement(sb, " ");
            }
        }
        numeric.appendTail(sb);
        return sb.toString();
    }

    private String trimTitle(String title) {
        if (!StringUtils.hasText(title)) return "网页学习资料";
        String clean = title.replaceAll("\\s+", " ").trim();
        return clean.length() > 200 ? clean.substring(0, 200) : clean;
    }

    private void closeQuietly(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }
    }

    public record FetchedWebPage(String title, String contentText, String finalUrl) {
    }
}
