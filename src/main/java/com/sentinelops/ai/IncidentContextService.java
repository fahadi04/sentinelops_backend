package com.sentinelops.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sentinelops.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class IncidentContextService {
    private static final Pattern CREDENTIAL = Pattern.compile("(?i)(\\b(?:authorization|password|passwd|secret|token|api[_-]?key|credential|cookie|set-cookie)\\b\\s*[:=]\\s*)([^\\s,;]+(?:\\s+[^\\s,;]+)?)");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*");
    private static final Pattern EMAIL = Pattern.compile("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");
    private static final Pattern PHONE = Pattern.compile("(?<!\\w)(?:\\+?\\d[\\d ().-]{7,}\\d)(?!\\w)");
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final int maxContextCharacters;

    public IncidentContextService(JdbcTemplate jdbc, ObjectMapper mapper,
                                  @Value("${sentinelops.ai.max-context-characters:12000}") int maxContextCharacters) {
        this.jdbc = jdbc; this.mapper = mapper; this.maxContextCharacters = Math.max(2000, maxContextCharacters);
    }

    @Transactional(readOnly=true)
    public Snapshot collect(UUID organizationId, UUID incidentId) {
        Map<String,Object> incident;
        try {
            incident = jdbc.queryForMap("""
                    SELECT i.id,i.incident_number,i.title,i.description,i.severity,i.status,i.occurrence_count,
                           i.service_id,i.environment_id,
                           i.first_seen,i.last_seen,i.fingerprint,s.name service_name,e.name environment_name,
                           ar.id alert_rule_id,ar.name alert_rule_name,ar.description alert_rule_description,
                           ar.condition_type alert_condition,ar.threshold alert_threshold,ar.window_seconds alert_window
                    FROM incidents i
                    JOIN services s ON s.organization_id=i.organization_id AND s.id=i.service_id
                    JOIN environments e ON e.organization_id=i.organization_id AND e.id=i.environment_id
                    LEFT JOIN alert_rules ar ON ar.organization_id=i.organization_id AND ar.id=i.alert_rule_id
                    WHERE i.organization_id=? AND i.id=?
                    """, organizationId, incidentId);
        } catch (org.springframework.dao.EmptyResultDataAccessException missing) {
            throw new ApiException(HttpStatus.NOT_FOUND,"INCIDENT_NOT_FOUND","Incident was not found");
        }
        Map<String,Object> safeIncident = new LinkedHashMap<>();
        for (String key : List.of("id","incident_number","title","description","severity","status","occurrence_count","first_seen","last_seen","fingerprint","service_name","environment_name","alert_rule_id","alert_rule_name","alert_rule_description","alert_condition","alert_threshold","alert_window")) {
            if (incident.get(key) != null) safeIncident.put(key, sanitize(String.valueOf(incident.get(key)), 2000));
        }
        List<Map<String,Object>> events = jdbc.query("""
                SELECT e.id,e.event_type,e.severity,e.message,e.source,e.event_timestamp,e.received_at,
                       e.exception_name,e.stack_trace,e.request_id,e.trace_id
                FROM incident_events ie JOIN events e ON e.organization_id=ie.organization_id AND e.id=ie.event_id
                WHERE ie.organization_id=? AND ie.incident_id=?
                ORDER BY e.event_timestamp DESC,e.id DESC LIMIT 100
                """, (r,n) -> {
            Map<String,Object> item = new LinkedHashMap<>();
            item.put("id",r.getObject("id").toString()); item.put("eventType",r.getString("event_type"));
            item.put("severity",r.getString("severity")); item.put("message",sanitize(r.getString("message"),1200));
            item.put("source",sanitize(r.getString("source"),200)); item.put("timestamp",r.getTimestamp("event_timestamp").toInstant().toString());
            item.put("receivedAt",r.getTimestamp("received_at").toInstant().toString());
            item.put("exceptionType",sanitize(r.getString("exception_name"),300)); item.put("stackTrace",sanitize(r.getString("stack_trace"),3500));
            item.put("requestId",sanitize(r.getString("request_id"),100)); item.put("traceId",sanitize(r.getString("trace_id"),100));
            return item;
        },organizationId,incidentId);
        // Repeated retries often attach the same fingerprint and message; keep the newest representative.
        LinkedHashMap<String,Map<String,Object>> deduplicated = new LinkedHashMap<>();
        for (Map<String,Object> event : events) {
            String signature = String.join("|",String.valueOf(event.get("eventType")),String.valueOf(event.get("exceptionType")),normalize(String.valueOf(event.get("message"))),String.valueOf(event.get("source")));
            deduplicated.putIfAbsent(signature,event);
        }
        List<Map<String,Object>> comments = jdbc.query("SELECT c.body,c.created_at FROM incident_comments c WHERE c.organization_id=? AND c.incident_id=? ORDER BY c.created_at DESC,c.id DESC LIMIT 20",(r,n)->Map.of("author","organization responder","note",sanitize(r.getString("body"),1000),"timestamp",r.getTimestamp("created_at").toInstant().toString()),organizationId,incidentId);
        List<Map<String,Object>> history = jdbc.query("SELECT action_type,previous_value,new_value,created_at FROM incident_history WHERE organization_id=? AND incident_id=? ORDER BY created_at DESC,id DESC LIMIT 30",(r,n)->{
            Map<String,Object> h=new LinkedHashMap<>();h.put("action",r.getString("action_type"));h.put("previous",sanitize(r.getString("previous_value"),300));h.put("next",sanitize(r.getString("new_value"),300));h.put("timestamp",r.getTimestamp("created_at").toInstant().toString());return h;
        },organizationId,incidentId);
        List<Map<String,Object>> related = jdbc.query("""
                SELECT id,incident_number,title,status,severity,last_seen,resolved_at
                FROM incidents WHERE organization_id=? AND id<>? AND service_id=? AND environment_id=?
                  AND fingerprint=? ORDER BY last_seen DESC LIMIT 5
                """,(r,n)->Map.of("incidentId",r.getObject("id").toString(),"reference","INC-"+r.getLong("incident_number"),"title",sanitize(r.getString("title"),300),"status",r.getString("status"),"severity",r.getString("severity"),"lastSeen",r.getTimestamp("last_seen").toInstant().toString()),organizationId,incidentId,incident.get("service_id"),incident.get("environment_id"),incident.get("fingerprint"));

        List<Map<String,Object>> keptEvents = new ArrayList<>(deduplicated.values());
        Map<String,Object> context = new LinkedHashMap<>();
        context.put("incident",safeIncident); context.put("events",keptEvents); context.put("investigationNotes",comments);
        context.put("history",history); context.put("relatedMatchingIncidents",related);
        while (serializedLength(context) > maxContextCharacters && keptEvents.size() > 1) keptEvents.remove(keptEvents.size()-1);
        if (serializedLength(context) > maxContextCharacters) {
            context.put("investigationNotes", new ArrayList<>(comments.stream().limit(5).toList()));
            context.put("history", new ArrayList<>(history.stream().limit(10).toList()));
        }
        @SuppressWarnings("unchecked") List<Map<String,Object>> safeNotes=(List<Map<String,Object>>)context.get("investigationNotes");
        @SuppressWarnings("unchecked") List<Map<String,Object>> safeHistory=(List<Map<String,Object>>)context.get("history");
        while(serializedLength(context)>maxContextCharacters&&!safeNotes.isEmpty())safeNotes.remove(safeNotes.size()-1);
        while(serializedLength(context)>maxContextCharacters&&!safeHistory.isEmpty())safeHistory.remove(safeHistory.size()-1);
        if(serializedLength(context)>maxContextCharacters&&!keptEvents.isEmpty()) {
            Map<String,Object> event=keptEvents.getFirst();event.put("message",sanitize(String.valueOf(event.get("message")),400));event.put("stackTrace",sanitize(Objects.toString(event.get("stackTrace"),""),800));
            safeIncident.put("description",sanitize(Objects.toString(safeIncident.get("description"),""),500));
        }
        return new Snapshot(context, hash(mapper.valueToTree(context).toString()), maxContextCharacters);
    }

    public String sanitize(String value, int maxLength) {
        if (value == null) return null;
        String safe = BEARER.matcher(value).replaceAll("Bearer [REDACTED]");
        safe = CREDENTIAL.matcher(safe).replaceAll("$1[REDACTED]");
        safe = EMAIL.matcher(safe).replaceAll("[REDACTED_EMAIL]");
        safe = PHONE.matcher(safe).replaceAll("[REDACTED_PHONE]");
        return safe.length() <= maxLength ? safe : safe.substring(0,maxLength)+"…[truncated]";
    }

    private int serializedLength(Map<String,Object> context) { return mapper.valueToTree(context).toString().length(); }
    private String normalize(String input) { return input.toLowerCase(Locale.ROOT).replaceAll("0x[0-9a-f]+","<hex>").replaceAll("\\b\\d+\\b","<n>").replaceAll("\\s+"," ").trim(); }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }
    public record Snapshot(Map<String,Object> context, String hash, int maxCharacters) {}
}
