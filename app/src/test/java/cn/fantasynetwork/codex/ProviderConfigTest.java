package cn.fantasynetwork.codex;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ProviderConfigTest {
    @Test
    public void buildsEndpointFromBaseUrlAndNormalizesSlashes() {
        ProviderConfig config = new ProviderConfig("https://example.com/", "key", "model");

        assertEquals("https://example.com/v1/chat/completions", config.chatCompletionsUrl());
        assertEquals("https://example.com/v1/models", config.modelsUrl());
    }

    @Test
    public void preservesExplicitV1AndChatCompletionEndpoints() {
        ProviderConfig v1 = new ProviderConfig("https://example.com/v1", "key", "model");
        ProviderConfig endpoint = new ProviderConfig(
                "https://example.com/v1/chat/completions", "key", "model");

        assertEquals("https://example.com/v1/chat/completions", v1.chatCompletionsUrl());
        assertEquals("https://example.com/v1/models", v1.modelsUrl());
        assertEquals("https://example.com/v1/chat/completions", endpoint.chatCompletionsUrl());
        assertEquals("https://example.com/v1/models", endpoint.modelsUrl());
    }
}
