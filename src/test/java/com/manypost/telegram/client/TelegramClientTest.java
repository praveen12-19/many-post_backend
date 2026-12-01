package com.manypost.telegram.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.manypost.common.config.AppProperties;
import com.manypost.telegram.dto.TelegramDtos.InlineButton;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class TelegramClientTest {

    @Test
    void getUpdatesAndSendMessageWithKeyboard_callExpectedTelegramEndpoints() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.telegram.org");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://api.telegram.org/botsecret-token/getUpdates?offset=5&timeout=0"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "ok": true,
                          "result": [
                            {
                              "update_id": 5,
                              "message": {
                                "message_id": 11,
                                "chat": { "id": 777, "type": "private" },
                                "text": "/status"
                              }
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://api.telegram.org/botsecret-token/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        AppProperties props = new AppProperties(
                "Asia/Kolkata", null, null, null, null, null, null,
                new AppProperties.Telegram("secret-token", "777", "polling", null, true)
        );
        TelegramClient client = new TelegramClient(builder.build(), props);

        List<TelegramUpdate> updates = client.getUpdates(5, 0);
        assertEquals(1, updates.size());
        assertEquals("/status", updates.getFirst().message().text());

        client.sendMessageWithKeyboard("777", "Draft ready", List.of(
                List.of(new InlineButton("Approve", "draft:approve:1"))
        ));
        server.verify();
    }
}
