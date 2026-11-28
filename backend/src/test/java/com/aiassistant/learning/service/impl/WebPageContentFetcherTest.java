package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import java.net.URI;
import org.junit.jupiter.api.Test;

class WebPageContentFetcherTest {

    @Test
    void extractsCleanArticleContentAndStripsScriptsAndNav() {
        OutboundUrlGuard guard = mock(OutboundUrlGuard.class);
        WebPageContentFetcher fetcher = new WebPageContentFetcher(guard);

        String html = """
                <!DOCTYPE html>
                <html>
                  <head>
                    <title>红黑树原理详解 &amp; 代码实现</title>
                    <style>body { color: red; }</style>
                  </head>
                  <body>
                    <nav>首页 登录 注册</nav>
                    <article>
                      <h1>一、红黑树的五条性质</h1>
                      <p>每个节点非红即黑，根节点必须是黑色，所有叶子节点（NIL）都是黑色。</p>
                      <script>alert('xss')</script>
                      <p>从任一节点到其每个叶子的所有路径都包含相同数目的黑色节点。</p>
                    </article>
                    <footer>版权所有</footer>
                  </body>
                </html>
                """;

        WebPageContentFetcher.FetchedWebPage page = fetcher.extractHtmlPage(URI.create("https://example.com/rbt"), html);

        assertEquals("红黑树原理详解 & 代码实现", page.title());
        assertTrue(page.contentText().contains("一、红黑树的五条性质"));
        assertTrue(page.contentText().contains("相同数目的黑色节点"));
        assertFalse(page.contentText().contains("alert"));
        assertFalse(page.contentText().contains("首页 登录"));
        assertFalse(page.contentText().contains("版权所有"));
    }

    @Test
    void rejectsBlockedPrivateNetworkUrlBeforeSendingRequest() {
        OutboundUrlGuard guard = mock(OutboundUrlGuard.class);
        doThrow(new BusinessException("指向本机或内网地址，已拒绝访问")).when(guard).checkRequestTarget(any(), any());
        WebPageContentFetcher fetcher = new WebPageContentFetcher(guard);

        BusinessException ex = assertThrows(BusinessException.class, () -> fetcher.fetch("http://127.0.0.1/admin"));
        assertTrue(ex.getMessage().contains("内网"));
    }
}
