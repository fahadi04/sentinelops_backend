package com.sentinelops.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sentinelops.common.ApiException;
import com.sentinelops.service.ServiceDtos.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class ServiceManagementService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<UUID, Window> rateWindows = new ConcurrentHashMap<>();
    private static final int RATE_LIMIT_PER_MINUTE = 120;
    private record Window(long startsAt, AtomicInteger count) {}

    public ServiceManagementService(JdbcTemplate jdbc, ObjectMapper mapper) { this.jdbc = jdbc; this.mapper = mapper; }

    private static String slug(String value) {
        if (value != null && !value.isBlank()) {
            String safe=value.length()>80?value.substring(0,80).replaceAll("-+$",""):value;
            if(!safe.isBlank()) return safe;
        }
        return "service-" + UUID.randomUUID().toString().substring(0, 8);
    }
    private static ApiException missing(String thing) { return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", thing + " was not found"); }
    private static java.sql.Timestamp ts(Instant value) { return value == null ? null : java.sql.Timestamp.from(value); }
    private UUID requireService(UUID organizationId, UUID serviceId) {
        List<UUID> result = jdbc.query("SELECT id FROM services WHERE organization_id=? AND id=?", (rs, n) -> (UUID) rs.getObject(1), organizationId, serviceId);
        if (result.isEmpty()) throw missing("Service"); return result.getFirst();
    }
    private final RowMapper<ServiceView> serviceMapper = (rs, n) -> new ServiceView((UUID)rs.getObject("id"), (UUID)rs.getObject("organization_id"),
            rs.getString("name"), rs.getString("slug"), rs.getString("description"), ApplicationType.valueOf(rs.getString("application_type")),
            ServiceStatus.valueOf(rs.getString("status")), (UUID)rs.getObject("created_by"), rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    private final RowMapper<EnvironmentView> envMapper = (rs, n) -> new EnvironmentView((UUID)rs.getObject("id"), (UUID)rs.getObject("organization_id"),
            (UUID)rs.getObject("service_id"), EnvironmentName.valueOf(rs.getString("name")), rs.getString("slug"), rs.getString("description"),
            EnvironmentStatus.valueOf(rs.getString("status")), rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    private final RowMapper<ApiKeyView> keyMapper = (rs, n) -> new ApiKeyView((UUID)rs.getObject("id"), (UUID)rs.getObject("service_id"),
            (UUID)rs.getObject("environment_id"), rs.getString("name"), rs.getString("key_prefix"), rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("last_used_at") == null ? null : rs.getTimestamp("last_used_at").toInstant(),
            rs.getTimestamp("expires_at") == null ? null : rs.getTimestamp("expires_at").toInstant(),
            rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant());

    @Transactional
    public ServiceView createService(UUID org, UUID user, CreateServiceRequest request) {
        UUID id=UUID.randomUUID(); Instant now=Instant.now(); String cleanSlug=slug(request.slug()==null?request.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","-").replaceAll("(^-|-$)",""):request.slug());
        jdbc.update("INSERT INTO services(id,organization_id,name,slug,description,application_type,status,created_by,created_at,updated_at) VALUES (?,?,?,?,?,?,'ACTIVE',?,?,?)",
                id,org,request.name().trim(),cleanSlug,request.description(),request.applicationType().name(),user,ts(now),ts(now));
        return getService(org,id);
    }
    public Page<ServiceView> listServices(UUID org, String search, ServiceStatus status, int page, int size, String sort) {
        String order=switch(sort==null?"name":sort) { case "createdAt" -> "created_at DESC, id DESC"; case "updatedAt" -> "updated_at DESC, id DESC"; case "name" -> "name ASC, id ASC"; default -> throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_SORT","Unsupported service sort"); };
        String condition="organization_id=? AND (?::varchar IS NULL OR status=?) AND (?::varchar IS NULL OR name ILIKE '%' || ? || '%' OR slug ILIKE '%' || ? || '%')";
        Long total=jdbc.queryForObject("SELECT count(*) FROM services WHERE "+condition,Long.class,org,status==null?null:status.name(),status==null?null:status.name(),search,search,search);
        List<ServiceView> rows=jdbc.query("SELECT * FROM services WHERE "+condition+" ORDER BY "+order+" LIMIT ? OFFSET ?",serviceMapper,org,status==null?null:status.name(),status==null?null:status.name(),search,search,search,size,(long)page*size);
        return new Page<>(rows,page,size,total==null?0:total,(int)Math.ceil((total==null?0:total)/(double)size));
    }
    public ServiceView getService(UUID org, UUID id) { return jdbc.query("SELECT * FROM services WHERE organization_id=? AND id=?",serviceMapper,org,id).stream().findFirst().orElseThrow(()->missing("Service")); }
    @Transactional public ServiceView updateService(UUID org, UUID id, UpdateServiceRequest r) {
        requireService(org,id); jdbc.update("UPDATE services SET name=?,slug=?,description=?,application_type=?,updated_at=? WHERE organization_id=? AND id=?",r.name().trim(),slug(r.slug()==null?r.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","-").replaceAll("(^-|-$)",""):r.slug()),r.description(),r.applicationType().name(),ts(Instant.now()),org,id); return getService(org,id);
    }
    @Transactional public ServiceView changeServiceStatus(UUID org, UUID id, ServiceStatus status) { ServiceView current=getService(org,id); if(current.status()==ServiceStatus.ARCHIVED&&status!=ServiceStatus.ARCHIVED) throw new ApiException(HttpStatus.CONFLICT,"SERVICE_ARCHIVED","Archived services cannot be resumed"); if(current.status()!=status) jdbc.update("UPDATE services SET status=?,updated_at=? WHERE organization_id=? AND id=?",status.name(),ts(Instant.now()),org,id); return getService(org,id); }

    @Transactional public EnvironmentView createEnvironment(UUID org, UUID serviceId, EnvironmentRequest r) {
        requireService(org,serviceId); UUID id=UUID.randomUUID(); Instant now=Instant.now(); String s=slug(r.slug()==null?r.name().name().toLowerCase(Locale.ROOT):r.slug());
        jdbc.update("INSERT INTO environments(id,organization_id,service_id,name,slug,description,status,created_at,updated_at) VALUES(?,?,?,?,?,?,'ACTIVE',?,?)",id,org,serviceId,r.name().name(),s,r.description(),ts(now),ts(now)); return getEnvironment(org,serviceId,id);
    }
    public List<EnvironmentView> listEnvironments(UUID org, UUID serviceId) { requireService(org,serviceId); return jdbc.query("SELECT * FROM environments WHERE organization_id=? AND service_id=? ORDER BY name,slug",envMapper,org,serviceId); }
    public EnvironmentView getEnvironment(UUID org, UUID serviceId, UUID id) { return jdbc.query("SELECT * FROM environments WHERE organization_id=? AND service_id=? AND id=?",envMapper,org,serviceId,id).stream().findFirst().orElseThrow(()->missing("Environment")); }
    @Transactional public EnvironmentView updateEnvironment(UUID org,UUID serviceId,UUID id,EnvironmentUpdateRequest r) { getEnvironment(org,serviceId,id); jdbc.update("UPDATE environments SET name=?,slug=?,description=?,status=?,updated_at=? WHERE organization_id=? AND service_id=? AND id=?",r.name().name(),slug(r.slug()==null?r.name().name().toLowerCase(Locale.ROOT):r.slug()),r.description(),r.status().name(),ts(Instant.now()),org,serviceId,id); return getEnvironment(org,serviceId,id); }
    @Transactional public void deleteEnvironment(UUID org,UUID serviceId,UUID id) {
        EnvironmentView e=getEnvironment(org,serviceId,id); if(e.name()==EnvironmentName.PRODUCTION) throw new ApiException(HttpStatus.CONFLICT,"PRODUCTION_ENVIRONMENT_PROTECTED","Production environments cannot be deleted");
        Integer events=jdbc.queryForObject("SELECT count(*) FROM events WHERE environment_id=?",Integer.class,id); if(events!=null&&events>0) throw new ApiException(HttpStatus.CONFLICT,"ENVIRONMENT_HAS_EVENTS","Environments with historical events cannot be deleted; deactivate instead");
        jdbc.update("DELETE FROM environments WHERE organization_id=? AND service_id=? AND id=?",org,serviceId,id);
    }

    @Transactional public ApiKeyCreated createKey(UUID org,UUID user,UUID serviceId,UUID envId,ApiKeyCreateRequest r) {
        getEnvironment(org,serviceId,envId); if(r.expiresAt()!=null&&!r.expiresAt().isAfter(Instant.now())) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_EXPIRY","Expiration must be in the future");
        UUID id=UUID.randomUUID(); String secret=randomSecret(); String raw="sops_live_"+id+"_"+secret; String prefix="sops_live_"+id;
        Instant now=Instant.now(); jdbc.update("INSERT INTO service_api_keys(id,organization_id,service_id,environment_id,name,key_prefix,key_hash,created_by,created_at,expires_at) VALUES(?,?,?,?,?,?,?,?,?,?)",id,org,serviceId,envId,r.name().trim(),prefix,sha256(raw),user,ts(now),ts(r.expiresAt()));
        return new ApiKeyCreated(new ApiKeyView(id,serviceId,envId,r.name().trim(),prefix,now,null,r.expiresAt(),null),raw);
    }
    public List<ApiKeyView> listKeys(UUID org,UUID serviceId,UUID envId) { getEnvironment(org,serviceId,envId); return jdbc.query("SELECT id,service_id,environment_id,name,key_prefix,created_at,last_used_at,expires_at,revoked_at FROM service_api_keys WHERE organization_id=? AND service_id=? AND environment_id=? ORDER BY created_at DESC",keyMapper,org,serviceId,envId); }
    @Transactional public void revokeKey(UUID org,UUID id) { int n=jdbc.update("UPDATE service_api_keys SET revoked_at=? WHERE organization_id=? AND id=? AND revoked_at IS NULL",ts(Instant.now()),org,id); if(n==0) throw missing("Active API key"); }
    @Transactional public ApiKeyCreated rotateKey(UUID org,UUID user,UUID id) {
        var rows=jdbc.query("SELECT service_id,environment_id,name,expires_at FROM service_api_keys WHERE organization_id=? AND id=? AND revoked_at IS NULL",(rs,n)->new Object[]{rs.getObject(1),rs.getObject(2),rs.getString(3),rs.getTimestamp(4)},org,id); if(rows.isEmpty()) throw missing("Active API key");
        Object[] r=rows.getFirst(); revokeKey(org,id); return createKey(org,user,(UUID)r[0],(UUID)r[1],new ApiKeyCreateRequest((String)r[2],r[3]==null?null:((java.sql.Timestamp)r[3]).toInstant()));
    }
    private String randomSecret() { byte[] bytes=new byte[32];random.nextBytes(bytes);return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    private static String sha256(String s) { try { byte[] hash=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)); return HexFormat.of().formatHex(hash); } catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);} }

    @Transactional public IngestResult ingest(String rawKey,IngestRequest r) {
        if(rawKey==null||rawKey.length()>200||!rawKey.startsWith("sops_live_")) throw new ApiException(HttpStatus.UNAUTHORIZED,"INVALID_API_KEY","A valid ingestion API key is required");
        UUID id; try { id=UUID.fromString(rawKey.substring("sops_live_".length(),rawKey.indexOf('_',"sops_live_".length()))); } catch(Exception e) { throw new ApiException(HttpStatus.UNAUTHORIZED,"INVALID_API_KEY","A valid ingestion API key is required"); }
        var keys=jdbc.query("SELECT id,organization_id,service_id,environment_id,key_hash,expires_at,revoked_at FROM service_api_keys WHERE id=?",(rs,n)->new Object[]{rs.getObject(1),rs.getObject(2),rs.getObject(3),rs.getObject(4),rs.getString(5),rs.getTimestamp(6),rs.getTimestamp(7)},id);
        if(keys.isEmpty()) throw new ApiException(HttpStatus.UNAUTHORIZED,"INVALID_API_KEY","A valid ingestion API key is required"); Object[] k=keys.getFirst();
        if(!MessageDigest.isEqual(((String)k[4]).getBytes(StandardCharsets.US_ASCII),sha256(rawKey).getBytes(StandardCharsets.US_ASCII))||k[6]!=null||(k[5]!=null&&!((java.sql.Timestamp)k[5]).toInstant().isAfter(Instant.now()))) throw new ApiException(HttpStatus.UNAUTHORIZED,"INVALID_API_KEY","A valid ingestion API key is required");
        UUID keyId=(UUID)k[0],org=(UUID)k[1],service=(UUID)k[2],env=(UUID)k[3];
        String status=jdbc.queryForObject("SELECT status FROM services WHERE organization_id=? AND id=?",String.class,org,service); if("ARCHIVED".equals(status)) throw new ApiException(HttpStatus.CONFLICT,"SERVICE_ARCHIVED","Archived services cannot receive events");
        var envRows=jdbc.query("SELECT name,status FROM environments WHERE organization_id=? AND service_id=? AND id=?",(rs,n)->new String[]{rs.getString(1),rs.getString(2)},org,service,env); if(envRows.isEmpty()||!"ACTIVE".equals(envRows.getFirst()[1])) throw new ApiException(HttpStatus.CONFLICT,"ENVIRONMENT_INACTIVE","Inactive environments cannot receive events");
        if(r.environment()!=null&&!r.environment().equalsIgnoreCase(envRows.getFirst()[0])&&!r.environment().equalsIgnoreCase(slug(envRows.getFirst()[0].toLowerCase(Locale.ROOT)))) throw new ApiException(HttpStatus.BAD_REQUEST,"ENVIRONMENT_SCOPE_MISMATCH","The supplied environment does not match this API key");
        if("PAUSED".equals(status)) throw new ApiException(HttpStatus.CONFLICT,"SERVICE_PAUSED","Events for paused services are rejected");
        long nowMillis=System.currentTimeMillis();
        if(rateWindows.size()>10_000) rateWindows.entrySet().removeIf(entry->nowMillis-entry.getValue().startsAt()>=60_000);
        Window window=rateWindows.compute(keyId,(ignored,old)->old==null||nowMillis-old.startsAt()>=60_000?new Window(nowMillis,new AtomicInteger(0)):old); if(window.count().incrementAndGet()>RATE_LIMIT_PER_MINUTE) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"INGEST_RATE_LIMITED","Ingestion rate limit exceeded");
        Instant timestamp=r.timestamp()==null?Instant.now():r.timestamp(); if(timestamp.isBefore(Instant.now().minusSeconds(365L*24*3600))||timestamp.isAfter(Instant.now().plusSeconds(86400))) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_EVENT_TIMESTAMP","Event timestamp is outside the accepted range");
        JsonNode metadata=r.metadata()==null?mapper.createObjectNode():r.metadata(); JsonNode tags=r.tags()==null?mapper.createArrayNode():mapper.valueToTree(r.tags()); if(!metadata.isObject()||jsonBytes(metadata)>16_384||jsonBytes(tags)>8_192) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_EVENT_METADATA","Metadata must be a JSON object within the size limit");
        if(r.externalEventId()!=null) {
            List<Object[]> existing=jdbc.query("SELECT id,received_at FROM events WHERE service_id=? AND environment_id=? AND external_event_id=?",(rs,n)->new Object[]{rs.getObject(1),rs.getTimestamp(2)},service,env,r.externalEventId());
            if(!existing.isEmpty()) { Object[] prior=existing.getFirst(); jdbc.update("UPDATE service_api_keys SET last_used_at=? WHERE id=?",ts(Instant.now()),keyId); return new IngestResult((UUID)prior[0],true,((java.sql.Timestamp)prior[1]).toInstant()); }
        }
        UUID eventId=UUID.randomUUID(); Instant received=Instant.now();
        int inserted=jdbc.update("INSERT INTO events(id,organization_id,service_id,environment_id,api_key_id,external_event_id,event_type,severity,message,source,event_timestamp,received_at,fingerprint,exception_name,stack_trace,request_id,trace_id,hostname,application_version,tags,metadata) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb) ON CONFLICT (service_id,environment_id,external_event_id) WHERE external_event_id IS NOT NULL DO NOTHING",eventId,org,service,env,keyId,r.externalEventId(),r.eventType().name(),r.severity().name(),r.message(),r.source(),ts(timestamp),ts(received),r.fingerprint(),r.exceptionName(),r.stackTrace(),r.requestId(),r.traceId(),r.hostname(),r.applicationVersion(),json(tags),json(metadata));
        if(inserted==0) { Object[] prior=jdbc.queryForObject("SELECT id,received_at FROM events WHERE service_id=? AND environment_id=? AND external_event_id=?",(rs,n)->new Object[]{rs.getObject(1),rs.getTimestamp(2)},service,env,r.externalEventId()); jdbc.update("UPDATE service_api_keys SET last_used_at=? WHERE id=?",ts(Instant.now()),keyId); return new IngestResult((UUID)prior[0],true,((java.sql.Timestamp)prior[1]).toInstant()); }
        jdbc.update("INSERT INTO alert_processing_outbox(id,organization_id,event_id,status,attempts,next_attempt_at,created_at,updated_at) VALUES(?,?,?,'PENDING',0,?,?,?)",UUID.randomUUID(),org,eventId,ts(received),ts(received),ts(received));
        jdbc.update("UPDATE service_api_keys SET last_used_at=? WHERE id=?",ts(received),keyId); return new IngestResult(eventId,false,received);
    }
    private int jsonBytes(JsonNode n) { return n.toString().getBytes(StandardCharsets.UTF_8).length; }
    private String json(JsonNode n) { try{return mapper.writeValueAsString(n);}catch(JsonProcessingException e){throw new IllegalArgumentException(e);} }
    @Transactional(readOnly=true) public Page<EventSummary> listEvents(UUID org,UUID serviceId,UUID environmentId,Severity severity,EventType type,Instant from,Instant to,String search,int page,int size) {
        if(from!=null&&to!=null&&from.isAfter(to)) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_TIME_RANGE","The from timestamp must not be after to");
        String base=" FROM events e JOIN environments en ON en.id=e.environment_id AND en.organization_id=e.organization_id WHERE e.organization_id=? AND (?::uuid IS NULL OR e.service_id=?) AND (?::uuid IS NULL OR e.environment_id=?) AND (?::varchar IS NULL OR e.severity=?) AND (?::varchar IS NULL OR e.event_type=?) AND (?::timestamptz IS NULL OR e.event_timestamp>=?) AND (?::timestamptz IS NULL OR e.event_timestamp<=?) AND (?::varchar IS NULL OR e.message ILIKE '%' || ? || '%' OR e.source ILIKE '%' || ? || '%')";
        Object[] args={org,serviceId,serviceId,environmentId,environmentId,severity==null?null:severity.name(),severity==null?null:severity.name(),type==null?null:type.name(),type==null?null:type.name(),ts(from),ts(from),ts(to),ts(to),search,search,search};
        Long total=jdbc.queryForObject("SELECT count(*)"+base,Long.class,args);
        List<EventSummary> items=jdbc.query("SELECT e.id,e.service_id,e.environment_id,en.name AS environment_name,e.event_type,e.severity,e.message,e.source,e.event_timestamp,e.received_at,e.fingerprint,e.exception_name,e.request_id,e.trace_id,e.hostname,e.application_version,e.tags"+base+" ORDER BY e.event_timestamp DESC,e.id DESC LIMIT ? OFFSET ?",summaryMapper,argsWith(args,size,(long)page*size));
        return new Page<>(items,page,size,total==null?0:total,(int)Math.ceil((total==null?0:total)/(double)size));
    }
    private Object[] argsWith(Object[] values,Object... tail){Object[] all=Arrays.copyOf(values,values.length+tail.length);System.arraycopy(tail,0,all,values.length,tail.length);return all;}
    private final RowMapper<EventView> eventMapper=(rs,n)->new EventView((UUID)rs.getObject("id"),(UUID)rs.getObject("organization_id"),(UUID)rs.getObject("service_id"),(UUID)rs.getObject("environment_id"),rs.getString("environment_name"),EventType.valueOf(rs.getString("event_type")),Severity.valueOf(rs.getString("severity")),rs.getString("message"),rs.getString("source"),rs.getTimestamp("event_timestamp").toInstant(),rs.getTimestamp("received_at").toInstant(),rs.getString("fingerprint"),rs.getString("exception_name"),rs.getString("stack_trace"),rs.getString("request_id"),rs.getString("trace_id"),rs.getString("hostname"),rs.getString("application_version"),readJson(rs.getString("tags")),readJson(rs.getString("metadata")));
    private final RowMapper<EventSummary> summaryMapper=(rs,n)->new EventSummary((UUID)rs.getObject("id"),(UUID)rs.getObject("service_id"),(UUID)rs.getObject("environment_id"),rs.getString("environment_name"),EventType.valueOf(rs.getString("event_type")),Severity.valueOf(rs.getString("severity")),rs.getString("message"),rs.getString("source"),rs.getTimestamp("event_timestamp").toInstant(),rs.getTimestamp("received_at").toInstant(),rs.getString("fingerprint"),rs.getString("exception_name"),rs.getString("request_id"),rs.getString("trace_id"),rs.getString("hostname"),rs.getString("application_version"),readJson(rs.getString("tags")));
    private JsonNode readJson(String s){try{return mapper.readTree(s);}catch(JsonProcessingException e){return mapper.createObjectNode();}}
    public EventView getEvent(UUID org,UUID id) { return jdbc.query("SELECT e.*,en.name AS environment_name FROM events e JOIN environments en ON en.id=e.environment_id AND en.organization_id=e.organization_id WHERE e.organization_id=? AND e.id=?",eventMapper,org,id).stream().findFirst().orElseThrow(()->missing("Event")); }
    @Transactional public void validatePayloadSize(int bytes){ if(bytes>262_144) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"PAYLOAD_TOO_LARGE","Event payload exceeds 256 KiB"); }
}
