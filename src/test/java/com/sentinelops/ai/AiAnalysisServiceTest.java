package com.sentinelops.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sentinelops.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AiAnalysisServiceTest {
    @Test
    void disabledProviderReturnsExplicitUnavailableWithoutCollectingOrPersistingContext() {
        var jdbc=mock(JdbcTemplate.class);var contexts=mock(IncidentContextService.class);
        AiProvider provider=new OpenAiCompatibleProvider(new ObjectMapper(),"none","http://127.0.0.1:1/v1","","test-model",1,256);
        var service=new AiAnalysisService(jdbc,new ObjectMapper(),provider,contexts,mock(PlatformTransactionManager.class),3,100,2,30);

        assertThatThrownBy(()->service.start(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),false))
                .isInstanceOfSatisfying(ApiException.class,error->{
                    org.assertj.core.api.Assertions.assertThat(error.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    org.assertj.core.api.Assertions.assertThat(error.code()).isEqualTo("AI_PROVIDER_UNAVAILABLE");
                });
        verifyNoInteractions(jdbc,contexts);
    }
}
