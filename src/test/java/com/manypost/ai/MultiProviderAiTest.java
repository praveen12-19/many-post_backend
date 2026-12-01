package com.manypost.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.common.config.AppProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MultiProviderAiTest {

    @TempDir
    Path tempDir;

    @Test
    void compositeAiClient_failsOverFromGeminiToGroq_andSupportsVision() throws Exception {
        Path frame = tempDir.resolve("frame1.jpg");
        Files.writeString(frame, "fake-jpeg-bytes");

        RestClient.Builder geminiBuilder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        MockRestServiceServer geminiServer = MockRestServiceServer.bindTo(geminiBuilder).build();
        for (int i = 0; i < 3; i++) {
            geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent?key=gem-key"))
                    .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        }
        for (int i = 0; i < 3; i++) {
            geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=gem-key"))
                    .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        }

        RestClient.Builder groqBuilder = RestClient.builder();
        MockRestServiceServer groqServer = MockRestServiceServer.bindTo(groqBuilder).build();
        groqServer.expect(requestTo("https://api.groq.com/openai/v1/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer groq-key"))
                .andRespond(withSuccess("""
                        {"choices":[{"message":{"content":"{\\"productName\\":\\"Cotton Kurti\\"}"}}]}
                        """, MediaType.APPLICATION_JSON));

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null,
                new AppProperties.Ai(
                        "gem-key", "gemini-3.8-flash",
                        new AppProperties.Ai.Groq("groq-key", "llama-3.3-70b-versatile",
                                "meta-llama/llama-4-scout-17b-16e-instruct", "https://api.groq.com/openai/v1"),
                        new AppProperties.Ai.Ollama(false, "http://localhost:11434", "llama3.2", "llama3.2-vision")
                ),
                null
        );

        ObjectMapper mapper = new ObjectMapper();
        GeminiClient gemini = new GeminiClient(geminiBuilder.build(), mapper, props, ms -> {});
        GroqClient groq = new GroqClient(groqBuilder.build(), mapper, props);
        OllamaClient ollama = new OllamaClient(RestClient.builder().build(), mapper, props);

        CompositeAiClient composite = new CompositeAiClient(gemini, groq, ollama);
        String result = composite.generateJson("extract product", List.of(frame));

        assertEquals("{\"productName\":\"Cotton Kurti\"}", result);
        geminiServer.verify();
        groqServer.verify();
    }

    @Test
    void compositeAiClient_failsOverToOllamaWhenGroqFails() {
        RestClient.Builder groqBuilder = RestClient.builder();
        MockRestServiceServer groqServer = MockRestServiceServer.bindTo(groqBuilder).build();
        groqServer.expect(requestTo("https://api.groq.com/openai/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        RestClient.Builder ollamaBuilder = RestClient.builder();
        MockRestServiceServer ollamaServer = MockRestServiceServer.bindTo(ollamaBuilder).build();
        ollamaServer.expect(requestTo("http://localhost:11434/api/chat"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"message":{"content":"{\\"hook\\":\\"Fresh style\\"}"}}
                        """, MediaType.APPLICATION_JSON));

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null,
                new AppProperties.Ai(
                        "", "gemini-3.8-flash",
                        new AppProperties.Ai.Groq("groq-key", "llama-3.3-70b-versatile",
                                "meta-llama/llama-4-scout-17b-16e-instruct", "https://api.groq.com/openai/v1"),
                        new AppProperties.Ai.Ollama(true, "http://localhost:11434", "llama3.2", "llama3.2-vision")
                ),
                null
        );

        ObjectMapper mapper = new ObjectMapper();
        GeminiClient gemini = new GeminiClient(RestClient.builder().build(), mapper, props, ms -> {});
        GroqClient groq = new GroqClient(groqBuilder.build(), mapper, props);
        OllamaClient ollama = new OllamaClient(ollamaBuilder.build(), mapper, props);

        CompositeAiClient composite = new CompositeAiClient(gemini, groq, ollama);
        String result = composite.generateJson("write caption");

        assertEquals("{\"hook\":\"Fresh style\"}", result);
        groqServer.verify();
        ollamaServer.verify();
    }
}
