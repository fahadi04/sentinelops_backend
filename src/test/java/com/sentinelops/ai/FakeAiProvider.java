package com.sentinelops.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic provider used only by backend integration tests. */
public final class FakeAiProvider implements AiProvider {
    private final ObjectMapper mapper=new ObjectMapper();private final AtomicInteger failures=new AtomicInteger();
    public void failNextRetryableCall(){failures.incrementAndGet();}
    @Override public boolean isConfigured(){return true;}
    @Override public String providerName(){return "fake-test";}
    @Override public String modelName(){return "sentinelops-test-model";}
    @Override public Result analyze(Map<String,Object> context){
        if(failures.getAndUpdate(value->Math.max(0,value-1))>0)throw new AiProviderException("AI_PROVIDER_RATE_LIMITED",true);
        String eventId="";Object events=context.get("events");if(events instanceof List<?> list&&!list.isEmpty()&&list.getFirst() instanceof Map<?,?> event)eventId=String.valueOf(event.get("id"));
        JsonNode json=mapper.valueToTree(Map.of("summary","A test event shows a connection timeout.","hypotheses",List.of(Map.of("title","Connection timeout","explanation","The supplied event message contains a timeout.","confidenceEstimate",0.6,"supportingEvidence",List.of("Test event timeout"),"missingOrContradictingEvidence",List.of(),"relatedEventRefs",eventId.isBlank()?List.of():List.of(eventId),"investigationSteps",List.of("Inspect the dependency connection"))),"technicalAnalysis",List.of("Only one test event is available."),"impact",Map.of("affectedService","Test service","affectedEnvironment","development","observedErrorFrequency","One observed event","knownAffectedOperations",List.of(),"potentialImpact","The affected operation may fail.","missingInformation",List.of("Request volume")),"remediationSuggestions",List.of(Map.of("title","Inspect connection settings","description","Review the affected service connection settings.","technicalReasoning","The event reports a timeout.","supportingEvidence",List.of("Test event timeout"),"implementationSteps",List.of("Review timeout metrics"),"potentialRisk","Changing timeouts may increase request latency.","priority","MEDIUM","expectedOutcome","Identify whether the dependency is slow.","manualApprovalRequired",false))));
        return new Result(json,null,100,50);
    }
    @Override public Result answer(Map<String,Object> context,List<Map<String,String>> history,String question){
        String eventId="";Object events=context.get("events");if(events instanceof List<?> list&&!list.isEmpty()&&list.getFirst() instanceof Map<?,?> event)eventId=String.valueOf(event.get("id"));
        return new Result(mapper.valueToTree(Map.of("answer","The supplied event reports a timeout; inspect the dependency connection.","evidenceRefs",eventId.isBlank()?List.of():List.of(eventId))),null,80,20);
    }
}
