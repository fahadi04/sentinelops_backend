package com.sentinelops.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sentinelops.ai.AiDtos.ChatMessage;
import com.sentinelops.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class AiChatService {
    private final JdbcTemplate jdbc;private final AiProvider provider;private final IncidentContextService contexts;private final ObjectMapper mapper;private final int chatLimitPerMinute;private final int maxContextCharacters;
    public AiChatService(JdbcTemplate jdbc,AiProvider provider,IncidentContextService contexts,ObjectMapper mapper,@Value("${sentinelops.ai.max-chat-requests-per-user-per-minute:10}") int chatLimitPerMinute,@Value("${sentinelops.ai.max-context-characters:12000}") int maxContextCharacters){this.jdbc=jdbc;this.provider=provider;this.contexts=contexts;this.mapper=mapper;this.chatLimitPerMinute=Math.max(1,chatLimitPerMinute);this.maxContextCharacters=Math.max(2000,maxContextCharacters);}

    public ChatMessage ask(UUID org,UUID user,UUID incident,String question) {
        IncidentContextService.Snapshot snapshot=contexts.collect(org,incident);
        if(!provider.isConfigured())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"AI_PROVIDER_UNAVAILABLE","AI investigation chat is unavailable. Configure an external AI provider on the backend.");
        Long recent=jdbc.queryForObject("SELECT count(*) FROM ai_usage_records WHERE organization_id=? AND requested_by=? AND operation='CHAT' AND created_at>now()-interval '1 minute'",Long.class,org,user);
        if(recent!=null&&recent>=chatLimitPerMinute)throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"AI_CHAT_RATE_LIMIT","Please wait before sending another AI investigation question.");
        Instant now=Instant.now();
        jdbc.update("INSERT INTO ai_conversations(id,organization_id,incident_id,created_by,created_at,updated_at) VALUES(?,?,?,?,?,?) ON CONFLICT(organization_id,incident_id) DO UPDATE SET updated_at=EXCLUDED.updated_at",UUID.randomUUID(),org,incident,user,Timestamp.from(now),Timestamp.from(now));
        UUID conversation=jdbc.queryForObject("SELECT id FROM ai_conversations WHERE organization_id=? AND incident_id=?",UUID.class,org,incident);
        List<Map<String,String>> history=jdbc.query("SELECT role,body FROM ai_conversation_messages WHERE organization_id=? AND conversation_id=? ORDER BY created_at DESC,id DESC LIMIT 10",(r,n)->Map.of("role",r.getString("role").equals("ASSISTANT")?"assistant":"user","content",r.getString("body")),org,conversation);
        Collections.reverse(history);
        int budget=Math.max(0,maxContextCharacters-mapper.valueToTree(snapshot.context()).toString().length()-question.length()-1000);
        List<Map<String,String>> boundedHistory=new ArrayList<>();int used=0;
        for(int index=history.size()-1;index>=0;index--){Map<String,String> message=history.get(index);String content=contexts.sanitize(message.get("content"),Math.min(5000,budget));if(content.isBlank()||used+content.length()>budget)continue;boundedHistory.add(Map.of("role",message.get("role"),"content",content));used+=content.length();}
        Collections.reverse(boundedHistory);
        jdbc.update("INSERT INTO ai_conversation_messages(id,organization_id,conversation_id,author_id,role,body,created_at) VALUES(?,?,?,?,'USER',?,?)",UUID.randomUUID(),org,conversation,user,contexts.sanitize(question,2000),Timestamp.from(now));
        long start=System.nanoTime();AiProvider.Result result;
        try { result=provider.answer(snapshot.context(),boundedHistory,contexts.sanitize(question,2000)); }
        catch(AiProviderException e){recordUsage(org,user,incident,"FAILED",null,null,(System.nanoTime()-start)/1_000_000);throw new ApiException(e.retryable()?HttpStatus.SERVICE_UNAVAILABLE:HttpStatus.BAD_GATEWAY,e.getMessage(),"AI provider could not answer this request.");}
        long duration=(System.nanoTime()-start)/1_000_000;
        JsonNode answer=result.structured();if(answer==null||!answer.path("answer").isTextual()||answer.path("answer").asText().isBlank()){recordUsage(org,user,incident,"FAILED",result.inputTokens(),result.outputTokens(),duration);throw new ApiException(HttpStatus.BAD_GATEWAY,"AI_INVALID_PROVIDER_RESPONSE","AI provider returned an invalid response.");}
        String body=contexts.sanitize(answer.path("answer").asText(),5000);Set<String> allowed=new HashSet<>();Object ev=snapshot.context().get("events");if(ev instanceof List<?> list)for(Object item:list)if(item instanceof Map<?,?> event&&event.get("id")!=null)allowed.add(event.get("id").toString());
        List<String> refs=new ArrayList<>();JsonNode references=answer.path("evidenceRefs");if(references.isArray())for(JsonNode ref:references)if(ref.isTextual()&&allowed.contains(ref.asText())&&!refs.contains(ref.asText()))refs.add(ref.asText());
        UUID message=UUID.randomUUID();jdbc.update("INSERT INTO ai_conversation_messages(id,organization_id,conversation_id,author_id,role,body,evidence_refs,created_at) VALUES(?,?,?,NULL,'ASSISTANT',?,?::jsonb,?)",message,org,conversation,body,json(refs),Timestamp.from(Instant.now()));
        jdbc.update("UPDATE ai_conversations SET updated_at=? WHERE organization_id=? AND id=?",Timestamp.from(Instant.now()),org,conversation);
        recordUsage(org,user,incident,"SUCCEEDED",result.inputTokens(),result.outputTokens(),duration);
        return new ChatMessage(message,"ASSISTANT",body,refs,Instant.now());
    }
    @Transactional(readOnly=true)
    public List<ChatMessage> history(UUID org,UUID incident,int page,int size) {
        contexts.collect(org,incident);
        List<UUID> conversations=jdbc.query("SELECT id FROM ai_conversations WHERE organization_id=? AND incident_id=?",(r,n)->(UUID)r.getObject(1),org,incident);
        if(conversations.isEmpty())return List.of();
        return jdbc.query("SELECT m.* FROM ai_conversation_messages m JOIN ai_conversations c ON c.organization_id=m.organization_id AND c.id=m.conversation_id WHERE m.organization_id=? AND c.incident_id=? ORDER BY m.created_at,m.id LIMIT ? OFFSET ?",(r,n)->{
            List<String> refs=new ArrayList<>();try{JsonNode arr=mapper.readTree(r.getString("evidence_refs"));if(arr.isArray())arr.forEach(x->refs.add(x.asText()));}catch(Exception ignored){}
            return new ChatMessage((UUID)r.getObject("id"),r.getString("role"),r.getString("body"),refs,r.getTimestamp("created_at").toInstant());
        },org,incident,size,(long)page*size);
    }
    private void recordUsage(UUID org,UUID user,UUID incident,String status,Integer input,Integer output,long duration){jdbc.update("INSERT INTO ai_usage_records(id,organization_id,requested_by,incident_id,provider,model,operation,status,input_tokens,output_tokens,total_tokens,duration_ms,created_at) VALUES(?,?,?,?,?,?,'CHAT',?,?,?,?,?,?)",UUID.randomUUID(),org,user,incident,provider.providerName(),provider.modelName(),status,input,output,input==null||output==null?null:input+output,duration,Timestamp.from(Instant.now()));}
    private String json(Object value){try{return mapper.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
}
