package com.community.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.community.persistence.Db;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.*;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.*;

import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Provider HTTP protocol tests only; they do not evaluate real model quality. */
class ModelGatewayTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private Db db;
    private TransactionTemplate tx;
    private String content = "{\"intent\":\"KNOWLEDGE\",\"params\":{}}";
    private boolean retryFormat;
    private long delay;
    private tools.jackson.databind.JsonNode lastRequestBody;

    @BeforeEach
    void setup() throws Exception {
        db = mock(Db.class);
        tx = mock(TransactionTemplate.class);
        when(db.one(any(String.class), any(Object[].class))).thenReturn(Map.of("calls", 0));
        when(db.one("SELECT calls FROM ai_daily_usage WHERE day=CURRENT_DATE FOR UPDATE"))
                .thenReturn(Map.of("calls", 0));
        when(tx.execute(any()))
                .thenAnswer(
                        call ->
                                ((TransactionCallback<?>) call.getArgument(0))
                                        .doInTransaction(mock(TransactionStatus.class)));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/chat/completions",
                exchange -> {
                    calls.incrementAndGet();
                    var body = json.readTree(exchange.getRequestBody().readAllBytes());
                    lastRequestBody = body;
                    if (delay > 0)
                        try {
                            Thread.sleep(delay);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    if (retryFormat && body.has("response_format")) {
                        exchange.sendResponseHeaders(400, 0);
                        exchange.close();
                        return;
                    }
                    byte[] response =
                            json.writeValueAsBytes(
                                    Map.of(
                                            "choices",
                                            List.of(
                                                    Map.of(
                                                            "message",
                                                            Map.of("content", content)))));
                    try {
                        exchange.sendResponseHeaders(200, response.length);
                        exchange.getResponseBody().write(response);
                    } finally {
                        exchange.close();
                    }
                });
        server.start();
    }

    @AfterEach
    void close() {
        server.stop(0);
    }

    private ModelGateway gateway(String key, long timeout) {
        return gateway(key, timeout, false);
    }

    private ModelGateway gateway(String key, long timeout, boolean disableThinking) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        return new ModelGateway(
                db,
                tx,
                true,
                url,
                "fixture",
                key,
                url,
                "",
                "",
                url,
                "",
                "",
                timeout,
                20,
                disableThinking);
    }

    @Test
    void missingKeyDoesNotContactProvider() {
        var result =
                gateway("", 1000).generate("TEST", "instructions", "question", List.of(), true);
        assertThat(result.success()).isFalse();
        assertThat(result.reason()).contains("未配置");
        assertThat(calls).hasValue(0);
    }

    @Test
    void unsupportedResponseFormatRetriesButStillValidatesJson() {
        retryFormat = true;
        var result =
                gateway("fixture-key", 1000)
                        .generate("TEST", "instructions", "question", List.of(), true);
        assertThat(result.success()).isTrue();
        assertThat(calls).hasValue(2);
        assertThat(result.content()).contains("KNOWLEDGE");
    }

    @Test
    void arraysAndMalformedJsonAreNotStructuredActions() {
        content = "[{\"intent\":\"DELETE_USERS\"}]";
        var result =
                gateway("fixture-key", 1000)
                        .generate("TEST", "instructions", "question", List.of(), true);
        assertThat(result.success()).isFalse();
        assertThat(result.mode()).isEqualTo("RULES");
        assertThat(result.content()).isEmpty();
    }

    @Test
    void timeoutReturnsExplicitFallback() {
        delay = 500;
        var result =
                gateway("fixture-key", 100)
                        .generate("TEST", "instructions", "question", List.of(), true);
        assertThat(result.success()).isFalse();
        assertThat(result.reason()).contains("超时");
        assertThat(result.content()).isEmpty();
    }

    @Test
    void disableThinkingFlagIsSentOnlyWhenConfigured() {
        var defaultResult =
                gateway("fixture-key", 1000, false)
                        .generate("TEST", "instructions", "question", List.of(), true);
        assertThat(defaultResult.success()).isTrue();
        assertThat(lastRequestBody.has("enable_thinking")).isFalse();

        var disabledResult =
                gateway("fixture-key", 1000, true)
                        .generate("TEST", "instructions", "question", List.of(), true);
        assertThat(disabledResult.success()).isTrue();
        assertThat(lastRequestBody.path("enable_thinking").asBoolean()).isFalse();
    }
}
