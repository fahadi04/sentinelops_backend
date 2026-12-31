package com.sentinelops.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAiCompatibleProviderTest {
    @Test
    void disabledProviderDoesNotSendOrFabricateAnalysis() {
        var provider = new OpenAiCompatibleProvider(new ObjectMapper(), "none", "http://127.0.0.1:1/v1", "", "gpt-4o-mini", 1, 256);

        assertThat(provider.isConfigured()).isFalse();
        assertThatThrownBy(() -> provider.analyze(Map.of("incident", Map.of("id", "example"))))
                .isInstanceOf(AiProviderException.class)
                .hasMessage("AI_PROVIDER_UNAVAILABLE");
    }
}
