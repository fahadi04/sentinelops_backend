package com.sentinelops.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.util.List;
import java.util.Map;

class AnthropicProviderTest {
    @Test
    void providerNeedsBackendKeyBeforeMakingRequests() {
        var provider=new AnthropicProvider(new ObjectMapper(),"http://127.0.0.1:1","","test-model",1,256);
        assertThat(provider.providerName()).isEqualTo("anthropic");
        assertThat(provider.isConfigured()).isFalse();
        assertThatThrownBy(()->provider.answer(Map.of(),List.of(),"question"))
                .isInstanceOf(AiProviderException.class).hasMessage("AI_PROVIDER_UNAVAILABLE");
    }
}
