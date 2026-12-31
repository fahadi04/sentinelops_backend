package com.sentinelops.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sentinelops.ai.AiDtos.*;
import com.sentinelops.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class AiAnalysisService {
    private static final String PROMPT_VERSION = "incident-analysis-v1";
    private final JdbcTemplate jdbc; private final ObjectMapper mapper; private final AiProvider provider; private final IncidentContextService contexts;
    private final TransactionTemplate transactions;
    private final int maxAttempts; private final int maxRequestsPerDay; private final int maxConcurrentJobs; private final int timeoutSeconds;
    public AiAnalysisService(JdbcTemplate jdbc,ObjectMapper mapper,AiProvider provider,IncidentContextService contexts,PlatformTransactionManager transactionManager,
            @Value("${sentinelops.ai.retry-limit:3}") int maxAttempts,
            @Value("${sentinelops.ai.max-requests-per-organization-per-day:100}") int maxRequestsPerDay,
            @Value("${sentinelops.ai.max-concurrent-jobs:2}") int maxConcurrentJobs,
            @Value("${sentinelops.ai.timeout-seconds:30}") int timeoutSeconds) {
        this.jdbc=jdbc;this.mapper=mapper;this.provider=provider;this.contexts=contexts;this.transactions=new TransactionTemplate(transactionManager);
        this.maxAttempts=Math.max(1,Math.min(10,maxAttempts));this.maxRequestsPerDay=Math.max(1,maxRequestsPerDay);
        this.maxConcurrentJobs=Math.max(1,maxConcurrentJobs);this.timeoutSeconds=Math.max(1,timeoutSeconds);
    }

    @Transactional
    public AnalysisView start(UUID org,UUID user,UUID incident,boolean retry) {
        if(!provider.isConfigured()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"AI_PROVIDER_UNAVAILABLE","AI analysis is unavailable. Configure an external AI provider on the backend.");
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",(org.springframework.jdbc.core.RowCallbackHandler) resultSet->{},org);
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?::text || ':' || ?::text,0))",(org.springframework.jdbc.core.RowCallbackHandler) resultSet->{},org,incident);
        IncidentContextService.Snapshot snapshot=contexts.collect(org,incident);
        if(!retry) {
            List<AnalysisView> duplicate=jdbc.query("SELECT * FROM ai_analyses WHERE organization_id=? AND incident_id=? AND context_hash=? AND status IN ('PENDING','PROCESSING','COMPLETED') ORDER BY analysis_version DESC LIMIT 1",this::analysisRow,org,incident,snapshot.hash());
            if(!duplicate.isEmpty()) return duplicate.getFirst();
        }
        Long today=jdbc.queryForObject("SELECT count(*) FROM ai_analyses WHERE organization_id=? AND created_at>=date_trunc('day',now())",Long.class,org);
        if(today!=null&&today>=maxRequestsPerDay) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"AI_ORGANIZATION_LIMIT_REACHED","The organization AI analysis limit for today has been reached.");
        Long active=jdbc.queryForObject("SELECT count(*) FROM ai_analysis_jobs WHERE organization_id=? AND status IN ('PENDING','PROCESSING')",Long.class,org);
        if(active!=null&&active>=maxConcurrentJobs) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"AI_JOB_LIMIT_REACHED","The organization has reached its active AI job limit.");
        Integer version=jdbc.queryForObject("SELECT COALESCE(max(analysis_version),0)+1 FROM ai_analyses WHERE organization_id=? AND incident_id=?",Integer.class,org,incident);
        UUID id=UUID.randomUUID();Instant now=Instant.now();
        jdbc.update("INSERT INTO ai_analyses(id,organization_id,incident_id,requested_by,provider,model,status,analysis_version,prompt_version,context_hash,context_snapshot,created_at) VALUES(?,?,?,?,?,?,'PENDING',?,?,?,?::jsonb,?)",
                id,org,incident,user,provider.providerName(),provider.modelName(),version==null?1:version,PROMPT_VERSION,snapshot.hash(),json(snapshot.context()),Timestamp.from(now));
        jdbc.update("INSERT INTO ai_analysis_jobs(id,organization_id,analysis_id,status,attempts,max_attempts,next_attempt_at,created_at,updated_at) VALUES(?,?,?,'PENDING',0,?,?,?,?)",UUID.randomUUID(),org,id,maxAttempts,Timestamp.from(now),Timestamp.from(now),Timestamp.from(now));
        return get(org,id);
    }

    @Transactional(readOnly=true) public AnalysisView latest(UUID org,UUID incident) {
        contexts.collect(org,incident);
        return jdbc.query("SELECT * FROM ai_analyses WHERE organization_id=? AND incident_id=? ORDER BY analysis_version DESC LIMIT 1",this::analysisRow,org,incident).stream().findFirst().orElse(null);
    }
    @Transactional(readOnly=true) public List<AnalysisView> history(UUID org,UUID incident,int page,int size) {
        contexts.collect(org,incident);
        return jdbc.query("SELECT * FROM ai_analyses WHERE organization_id=? AND incident_id=? ORDER BY analysis_version DESC LIMIT ? OFFSET ?",this::analysisRow,org,incident,size,(long)page*size);
    }
    @Transactional(readOnly=true) public AnalysisView get(UUID org,UUID id) {
        return jdbc.query("SELECT * FROM ai_analyses WHERE organization_id=? AND id=?",this::analysisRow,org,id).stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"AI_ANALYSIS_NOT_FOUND","AI analysis was not found"));
    }
    @Transactional public AnalysisView retryLatest(UUID org,UUID user,UUID incident) {
        AnalysisView latest=latest(org,incident);
        if(latest==null||!"FAILED".equals(latest.status())) throw new ApiException(HttpStatus.CONFLICT,"AI_ANALYSIS_NOT_RETRYABLE","Only a failed analysis can be retried.");
        return start(org,user,incident,true);
    }
    @Transactional public AnalysisView cancel(UUID org,UUID id) {
        AnalysisView current=get(org,id);
        if(!"PENDING".equals(current.status())) throw new ApiException(HttpStatus.CONFLICT,"AI_ANALYSIS_NOT_CANCELLABLE","Only pending analysis can be cancelled.");
        Instant now=Instant.now();jdbc.update("UPDATE ai_analyses SET status='CANCELLED',completed_at=? WHERE organization_id=? AND id=? AND status='PENDING'",Timestamp.from(now),org,id);
        jdbc.update("UPDATE ai_analysis_jobs SET status='CANCELLED',updated_at=? WHERE organization_id=? AND analysis_id=? AND status='PENDING'",Timestamp.from(now),org,id);
        return get(org,id);
    }

    public void processOne() {
        Claimed job=transactions.execute(status->claim()); if(job==null)return; long started=System.nanoTime();
        try {
            AiProvider.Result response=provider.analyze(job.context());
            JsonNode validated=validate(response.structured(),job.context());
            long duration=(System.nanoTime()-started)/1_000_000;
            transactions.executeWithoutResult(status->complete(job,response,validated,duration));
        } catch(AiProviderException failure) {
            transactions.executeWithoutResult(status->fail(job,failure.getMessage(),failure.retryable(),null,null,(System.nanoTime()-started)/1_000_000));
        } catch(RuntimeException failure) {
            transactions.executeWithoutResult(status->fail(job,"AI_INVALID_PROVIDER_RESPONSE",true,null,null,(System.nanoTime()-started)/1_000_000));
        }
    }

    @Transactional
    protected Claimed claim() {
        Timestamp stale=Timestamp.from(Instant.now().minusSeconds(Math.max(180,timeoutSeconds*4L)));
        jdbc.update("UPDATE ai_analysis_jobs SET status=CASE WHEN attempts>=max_attempts THEN 'FAILED' ELSE 'PENDING' END,next_attempt_at=now(),locked_at=NULL,last_error_code='AI_WORKER_RECOVERED',updated_at=now() WHERE status='PROCESSING' AND locked_at<?",stale);
        jdbc.update("UPDATE ai_analyses a SET status=CASE WHEN j.status='FAILED' THEN 'FAILED' ELSE 'PENDING' END,error_code=CASE WHEN j.status='FAILED' THEN 'AI_WORKER_RECOVERED' ELSE NULL END,completed_at=CASE WHEN j.status='FAILED' THEN now() ELSE NULL END FROM ai_analysis_jobs j WHERE j.organization_id=a.organization_id AND j.analysis_id=a.id AND j.status='FAILED' AND a.status='PROCESSING'");
        List<UUID> rows=jdbc.query("SELECT id FROM ai_analysis_jobs WHERE status='PENDING' AND next_attempt_at<=now() ORDER BY next_attempt_at,created_at FOR UPDATE SKIP LOCKED LIMIT 1",(r,n)->(UUID)r.getObject("id"));
        if(rows.isEmpty())return null;
        UUID jobId=rows.getFirst();
        UUID organization=jdbc.queryForObject("SELECT organization_id FROM ai_analysis_jobs WHERE id=?",UUID.class,jobId);
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",(org.springframework.jdbc.core.RowCallbackHandler) resultSet->{},organization);
        Long processing=jdbc.queryForObject("SELECT count(*) FROM ai_analysis_jobs WHERE organization_id=? AND status='PROCESSING'",Long.class,organization);
        if(processing!=null&&processing>=maxConcurrentJobs)return null;
        jdbc.update("UPDATE ai_analysis_jobs SET status='PROCESSING',attempts=attempts+1,locked_at=now(),updated_at=now() WHERE id=?",jobId);
        jdbc.update("UPDATE ai_analyses SET status='PROCESSING',error_code=NULL WHERE organization_id=? AND id=(SELECT analysis_id FROM ai_analysis_jobs WHERE id=?) AND status='PENDING'",organization,jobId);
        return jdbc.queryForObject("SELECT j.id job_id,j.organization_id,j.analysis_id,j.attempts,j.max_attempts,a.requested_by,a.incident_id,a.provider,a.model,a.context_snapshot FROM ai_analysis_jobs j JOIN ai_analyses a ON a.organization_id=j.organization_id AND a.id=j.analysis_id WHERE j.id=?",(r,n)->{
            try {return new Claimed((UUID)r.getObject("job_id"),(UUID)r.getObject("organization_id"),(UUID)r.getObject("analysis_id"),(UUID)r.getObject("requested_by"),(UUID)r.getObject("incident_id"),r.getInt("attempts"),r.getInt("max_attempts"),r.getString("provider"),r.getString("model"),mapper.readValue(r.getString("context_snapshot"),mapper.getTypeFactory().constructMapType(LinkedHashMap.class,String.class,Object.class)));}
            catch(Exception e){throw new IllegalStateException("Unable to read saved AI context",e);}
        },jobId);
    }

    @Transactional
    protected void complete(Claimed job,AiProvider.Result response,JsonNode result,long duration) {
        Instant now=Instant.now();
        jdbc.update("UPDATE ai_analyses SET status='COMPLETED',result=?::jsonb,input_tokens=?,output_tokens=?,processing_duration_ms=?,completed_at=? WHERE organization_id=? AND id=? AND status='PROCESSING'",result.toString(),response.inputTokens(),response.outputTokens(),duration,Timestamp.from(now),job.organizationId(),job.analysisId());
        jdbc.update("UPDATE ai_analysis_jobs SET status='COMPLETED',locked_at=NULL,updated_at=? WHERE id=?",Timestamp.from(now),job.jobId());
        usage(job,"SUCCEEDED",response.inputTokens(),response.outputTokens(),duration);
    }
    @Transactional
    protected void fail(Claimed job,String code,boolean retryable,Integer input,Integer output,long duration) {
        Instant now=Instant.now();boolean retry=retryable&&job.attempts()<job.maxAttempts();
        if(retry) {
            long delay=Math.min(3600L,5L*(1L<<(Math.min(job.attempts()-1,9))));
            jdbc.update("UPDATE ai_analysis_jobs SET status='PENDING',next_attempt_at=?,locked_at=NULL,last_error_code=?,updated_at=? WHERE id=?",Timestamp.from(now.plusSeconds(delay)),safeCode(code),Timestamp.from(now),job.jobId());
            jdbc.update("UPDATE ai_analyses SET status='PENDING',error_code=? WHERE organization_id=? AND id=?",safeCode(code),job.organizationId(),job.analysisId());
        } else {
            jdbc.update("UPDATE ai_analysis_jobs SET status='FAILED',locked_at=NULL,last_error_code=?,updated_at=? WHERE id=?",safeCode(code),Timestamp.from(now),job.jobId());
            jdbc.update("UPDATE ai_analyses SET status='FAILED',error_code=?,processing_duration_ms=?,completed_at=? WHERE organization_id=? AND id=?",safeCode(code),duration,Timestamp.from(now),job.organizationId(),job.analysisId());
        }
        usage(job,"FAILED",input,output,duration);
    }
    private void usage(Claimed job,String status,Integer input,Integer output,long duration) {
        jdbc.update("INSERT INTO ai_usage_records(id,organization_id,requested_by,incident_id,analysis_id,provider,model,operation,status,input_tokens,output_tokens,total_tokens,duration_ms,created_at) VALUES(?,?,?,?,?,?,?,'ANALYSIS',?,?,?,?,?,?)",UUID.randomUUID(),job.organizationId(),job.requestedBy(),job.incidentId(),job.analysisId(),job.provider(),job.model(),status,input,output,input==null||output==null?null:input+output,duration,Timestamp.from(Instant.now()));
    }

    private JsonNode validate(JsonNode raw,Map<String,Object> context) {
        if(raw==null||!raw.isObject()||!raw.path("summary").isTextual()||raw.path("summary").asText().isBlank()||!raw.path("hypotheses").isArray()||!raw.path("impact").isObject()||!raw.path("remediationSuggestions").isArray()) throw new AiProviderException("AI_INVALID_PROVIDER_RESPONSE",true);
        Set<String> eventIds=new HashSet<>();Object events=context.get("events");if(events instanceof List<?> list)for(Object event:list)if(event instanceof Map<?,?> map&&map.get("id")!=null)eventIds.add(map.get("id").toString());
        ObjectNode safe=raw.deepCopy();safe.put("summary",contexts.sanitize(safe.path("summary").asText(),3000));
        ArrayNode hypotheses=(ArrayNode)safe.path("hypotheses");
        for(JsonNode item:hypotheses) {
            if(!item.isObject()||!item.path("title").isTextual()||!item.path("explanation").isTextual()||!item.path("confidenceEstimate").isNumber())throw new AiProviderException("AI_INVALID_PROVIDER_RESPONSE",true);
            double confidence=item.path("confidenceEstimate").asDouble();if(confidence<0||confidence>1)throw new AiProviderException("AI_INVALID_PROVIDER_RESPONSE",true);
            if(item instanceof ObjectNode object) {object.put("title",contexts.sanitize(object.path("title").asText(),200));object.put("explanation",contexts.sanitize(object.path("explanation").asText(),3000));filterReferences(object,"relatedEventRefs",eventIds);filterStrings(object,"supportingEvidence",1000);filterStrings(object,"missingOrContradictingEvidence",1000);filterStrings(object,"investigationSteps",1000);}
        }
        JsonNode technical=safe.path("technicalAnalysis");if(technical.isArray())sanitizeArray((ArrayNode)technical,2000);
        if(safe.path("impact").isObject())sanitizeObjectStrings((ObjectNode)safe.path("impact"),2000);
        ArrayNode remediations=(ArrayNode)safe.path("remediationSuggestions");
        for(JsonNode item:remediations) {
            if(!item.isObject()||!item.path("title").isTextual()||!item.path("description").isTextual())throw new AiProviderException("AI_INVALID_PROVIDER_RESPONSE",true);
            ObjectNode object=(ObjectNode)item;sanitizeObjectStrings(object,2000);filterStrings(object,"supportingEvidence",1000);filterStrings(object,"implementationSteps",1000);
            if(!object.path("manualApprovalRequired").isBoolean())object.put("manualApprovalRequired",true);else object.put("manualApprovalRequired",true);
        }
        return safe;
    }
    private void filterReferences(ObjectNode node,String field,Set<String> allowed){JsonNode value=node.path(field);if(!value.isArray()){node.set(field,mapper.createArrayNode());return;}ArrayNode kept=mapper.createArrayNode();for(JsonNode ref:value)if(ref.isTextual()&&allowed.contains(ref.asText()))kept.add(ref.asText());node.set(field,kept);}
    private void filterStrings(ObjectNode node,String field,int limit){JsonNode value=node.path(field);if(!value.isArray()){node.set(field,mapper.createArrayNode());return;}ArrayNode kept=mapper.createArrayNode();for(JsonNode item:value)if(item.isTextual()&&kept.size()<20)kept.add(contexts.sanitize(item.asText(),limit));node.set(field,kept);}
    private void sanitizeArray(ArrayNode array,int limit){for(int i=0;i<array.size();i++)if(array.get(i).isTextual())array.set(i,contexts.sanitize(array.get(i).asText(),limit));}
    private void sanitizeObjectStrings(ObjectNode object,int limit){object.fields().forEachRemaining(e->{if(e.getValue().isTextual())object.put(e.getKey(),contexts.sanitize(e.getValue().asText(),limit));});}
    private String safeCode(String code){return code!=null&&code.matches("AI_[A-Z_]+")?code:"AI_PROVIDER_REQUEST_FAILED";}
    private String json(Object value){try{return mapper.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    private AnalysisView analysisRow(java.sql.ResultSet r,int n)throws java.sql.SQLException {
        JsonNode result=null;if(r.getString("result")!=null)try{result=mapper.readTree(r.getString("result"));}catch(Exception ignored){}
        Timestamp completed=r.getTimestamp("completed_at");return new AnalysisView((UUID)r.getObject("id"),(UUID)r.getObject("incident_id"),r.getString("provider"),r.getString("model"),r.getString("status"),r.getInt("analysis_version"),r.getString("prompt_version"),result,r.getString("error_code"),(Integer)r.getObject("input_tokens"),(Integer)r.getObject("output_tokens"),(Long)r.getObject("processing_duration_ms"),r.getTimestamp("created_at").toInstant(),completed==null?null:completed.toInstant());
    }
    private record Claimed(UUID jobId,UUID organizationId,UUID analysisId,UUID requestedBy,UUID incidentId,int attempts,int maxAttempts,String provider,String model,Map<String,Object> context){}
}
