package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.service.AiConfigService.ResolvedAiConfig;
import com.aiassistant.learning.service.VectorStoreService;
import com.aiassistant.learning.service.ai.AiUsageRecorder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmbeddingDimensionGuardTest {
    private final VectorStoreService vectors = mock(VectorStoreService.class);
    private final OutboundUrlGuard urls = mock(OutboundUrlGuard.class);
    private final EmbeddingDimensionGuard guard = new EmbeddingDimensionGuard(
            vectors, urls, new ObjectMapper(), mock(AiUsageRecorder.class));
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private URI endpoint;
    private volatile String response = "{\"data\":[{\"embedding\":[0.2,0.7]}]}";

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/embeddings", exchange -> {
            calls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/embeddings");
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void noConfiguredCollectionSkipsAutomaticProbeButAllowsExplicitProfileTest() {
        when(vectors.existingCollectionVectorSize()).thenReturn(null);
        guard.validateSwitch(config(false));
        assertEquals(0, calls.get());
        verifyNoInteractions(urls);
        assertEquals(2, guard.testProfile("OPENAI_COMPATIBLE", "model", endpoint, "test-key"));
        assertEquals(1, calls.get());
    }

    @Test
    void switchAndProfileTestRejectMismatchWithoutWriting() {
        when(vectors.existingCollectionVectorSize()).thenReturn(3);
        assertEquals(409, assertThrows(BusinessException.class, () -> guard.validateSwitch(config(false))).getCode());
        assertEquals(409, assertThrows(BusinessException.class,
                () -> guard.testProfile("OPENAI_COMPATIBLE", "model", endpoint, "test-key")).getCode());
        assertEquals(2, calls.get());
        verify(vectors, never()).upsertMaterialSegments(any());
        verify(vectors, never()).ensureCollectionCompatible(anyInt());
    }

    @Test
    void matchingProfileCanBeActivatedButInvalidNumericalResponseIsRejected() {
        when(vectors.existingCollectionVectorSize()).thenReturn(2);
        guard.validateSwitch(config(false));
        response = "{\"data\":{\"dense_embedding\":[null,0.1]}}";
        assertEquals(502, assertThrows(BusinessException.class, () -> guard.validateSwitch(config(false))).getCode());
        assertEquals(2, calls.get());
    }

    @Test
    void mockModeChecksLocalDimensionWithoutSendingAnyProbe() {
        when(vectors.existingCollectionVectorSize()).thenReturn(AiTextEmbeddingServiceImpl.MOCK_VECTOR_SIZE, 2);
        guard.validateSwitch(config(true));
        assertEquals(409, assertThrows(BusinessException.class, () -> guard.validateSwitch(config(true))).getCode());
        assertEquals(0, calls.get());
        verifyNoInteractions(urls);
    }

    private ResolvedAiConfig config(boolean mock) {
        return new ResolvedAiConfig(true, mock, "OPENAI_COMPATIBLE", null, null, "OPENAI_COMPATIBLE",
                "http://" + endpoint.getAuthority(), "/embeddings", null, "test-key", null, "model");
    }
}
