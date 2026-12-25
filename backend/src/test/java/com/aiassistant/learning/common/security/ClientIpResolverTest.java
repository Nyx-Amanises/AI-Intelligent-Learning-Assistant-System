package com.aiassistant.learning.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverTest {

    @AfterEach
    void restoreDefault() {
        ClientIpResolver.setTrustProxyHeaders(true);
    }

    @Test
    void ignoresSpoofedHeadersFromUntrustedPublicRemoteAddr() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("198.51.100.25");
        request.addHeader("X-Forwarded-For", "1.1.1.1");
        request.addHeader("X-Real-IP", "2.2.2.2");

        assertEquals("198.51.100.25", ClientIpResolver.resolve(request));
    }

    @Test
    void prefersXRealIpFromTrustedProxyOverSpoofedXffLeftmost() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "9.9.9.9, 203.0.113.42");
        request.addHeader("X-Real-IP", "203.0.113.42");

        assertEquals("203.0.113.42", ClientIpResolver.resolve(request));
    }

    @Test
    void picksRightmostNonProxyIpFromXffWhenBehindTrustedProxy() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.18.0.5");
        request.addHeader("X-Forwarded-For", "8.8.8.8, 203.0.113.77, 172.18.0.2");

        assertEquals("203.0.113.77", ClientIpResolver.resolve(request));
    }

    @Test
    void ignoresProxyHeadersWhenTrustProxyDisabled() {
        ClientIpResolver.setTrustProxyHeaders(false);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Real-IP", "203.0.113.88");
        request.addHeader("X-Forwarded-For", "203.0.113.88");

        assertEquals("127.0.0.1", ClientIpResolver.resolve(request));
    }
}
