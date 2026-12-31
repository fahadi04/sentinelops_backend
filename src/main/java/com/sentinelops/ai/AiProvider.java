package com.sentinelops.ai;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

public interface AiProvider {
    record Result(JsonNode structured, String text, Integer inputTokens, Integer outputTokens) {}
    boolean isConfigured();
    String providerName();
    String modelName();
    Result analyze(Map<String, Object> context) throws AiProviderException;
    Result answer(Map<String, Object> context, List<Map<String, String>> history, String question) throws AiProviderException;
}
