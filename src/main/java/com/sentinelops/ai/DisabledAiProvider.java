package com.sentinelops.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name="sentinelops.ai.provider",havingValue="none",matchIfMissing=true)
public class DisabledAiProvider implements AiProvider {
    @Override public boolean isConfigured(){return false;}
    @Override public String providerName(){return "none";}
    @Override public String modelName(){return "";}
    @Override public Result analyze(Map<String,Object> context){throw new AiProviderException("AI_PROVIDER_UNAVAILABLE",false);}
    @Override public Result answer(Map<String,Object> context,List<Map<String,String>> history,String question){throw new AiProviderException("AI_PROVIDER_UNAVAILABLE",false);}
}
