package com.manypost.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.common.config.AppProperties;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GeminiClientTest {

    @Test
    void generateJson_retriesOn429And503AndParsesResponse() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"candidates":[{"content":{"parts":[{"text":"{\\"ok\\":true}"}]}}]}
                        """, MediaType.APPLICATION_JSON));

        List<Long> delays = new ArrayList<>();
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null,
                new AppProperties.Ai("test-key", "gemini-3.8-flash"),
                null
        );

        GeminiClient client = new GeminiClient(builder.build(), new ObjectMapper(), props, delays::add);
        String result = client.generateJson("test prompt", List.of());

        assertEquals("{\"ok\":true}", result);
        assertEquals(List.of(1000L, 2000L), delays);
        server.verify();
    }

    @Test
    void generateJson_throwsWhenApiKeyMissing() {
        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null,
                new AppProperties.Ai("", "gemini-3.8-flash"),
                null
        );
        GeminiClient client = new GeminiClient(RestClient.builder().build(), new ObjectMapper(), props, ms -> {});
        assertThrows(IllegalStateException.class, () -> client.generateJson("prompt", List.of()));
    }

    @Test
    void generateJson_fallsBackToGemini25FlashWhenPrimary503Exhausted() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        for (int i = 0; i < 3; i++) {
            server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent?key=test-key"))
                    .andExpect(method(HttpMethod.POST))
                    .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        }

        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"candidates":[{"content":{"parts":[{"text":"{\\"ok\\":true}"}]}}]}
                        """, MediaType.APPLICATION_JSON));

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null,
                new AppProperties.Ai("test-key", "gemini-3.8-flash"),
                null
        );
        GeminiClient client = new GeminiClient(builder.build(), new ObjectMapper(), props, ms -> {});
        assertEquals("{\"ok\":true}", client.generateJson("prompt", List.of()));
        server.verify();
    }
}
