package com.sentinelops.alert;

import com.sentinelops.alert.AlertRuleDtos.ConditionType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.sentinelops.notification.EscalationEngine;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** PostgreSQL-backed at-least-once evaluator. Ingest and outbox insertion share a transaction. */
@Component
public class AlertOutboxWorker {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final TransactionTemplate transactions;
    private final EscalationEngine escalations;
    public AlertOutboxWorker(JdbcTemplate jdbc, ObjectMapper mapper, PlatformTransactionManager transactionManager,EscalationEngine escalations) { this.jdbc=jdbc; this.mapper=mapper; this.transactions=new TransactionTemplate(transactionManager);this.escalations=escalations; }

    public void poll() {
        List<UUID> ids=jdbc.query("SELECT id FROM alert_processing_outbox WHERE status IN ('PENDING','PROCESSING') AND next_attempt_at<=now() ORDER BY created_at,id LIMIT 20",(rs,n)->(UUID)rs.getObject(1));
        for(UUID id:ids) process(id);
    }

    public void process(UUID id) {
        try { transactions.executeWithoutResult(status -> processInTransaction(id)); }
        catch (RuntimeException ex) {
            transactions.executeWithoutResult(status -> {
                Integer attempts=jdbc.queryForObject("SELECT attempts FROM alert_processing_outbox WHERE id=?",Integer.class,id);
                if(attempts==null)return;
                jdbc.update("UPDATE alert_processing_outbox SET attempts=attempts+1,status=?,next_attempt_at=?,last_error=?,updated_at=? WHERE id=?",attempts+1>=8?"FAILED":"PENDING",java.sql.Timestamp.from(Instant.now().plusSeconds(Math.min(3600,1L<<Math.min(attempts+1,11)))),safe(ex),java.sql.Timestamp.from(Instant.now()),id);
            });
        }
    }
    private void processInTransaction(UUID id) {
        var rows=jdbc.query("SELECT o.organization_id,o.event_id,e.service_id,e.environment_id,e.event_type,e.severity,e.message,e.exception_name,e.stack_trace,e.fingerprint,e.event_timestamp FROM alert_processing_outbox o JOIN events e ON e.id=o.event_id WHERE o.id=? AND o.status IN ('PENDING','PROCESSING') FOR UPDATE OF o",(rs,n)->new Object[]{rs.getObject(1),rs.getObject(2),rs.getObject(3),rs.getObject(4),rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8),rs.getString(9),rs.getString(10),rs.getTimestamp(11)},id);
        if(rows.isEmpty()) return;
        Object[] e=rows.getFirst(); UUID org=(UUID)e[0],event=(UUID)e[1],service=(UUID)e[2],env=(UUID)e[3]; Instant now=Instant.now();
        jdbc.update("UPDATE alert_processing_outbox SET status='PROCESSING',attempts=attempts+1,updated_at=? WHERE id=?",java.sql.Timestamp.from(now),id);
        {
            var rules=jdbc.query("SELECT r.id,r.condition_type,r.threshold,r.window_seconds,r.grouping_window_seconds,r.incident_severity FROM alert_rules r WHERE r.organization_id=? AND r.enabled AND (NOT EXISTS(SELECT 1 FROM alert_rule_services s WHERE s.organization_id=r.organization_id AND s.rule_id=r.id) OR EXISTS(SELECT 1 FROM alert_rule_services s WHERE s.organization_id=r.organization_id AND s.rule_id=r.id AND s.service_id=?)) AND (NOT EXISTS(SELECT 1 FROM alert_rule_environments a WHERE a.organization_id=r.organization_id AND a.rule_id=r.id) OR EXISTS(SELECT 1 FROM alert_rule_environments a WHERE a.organization_id=r.organization_id AND a.rule_id=r.id AND a.environment_id=?)) AND (r.event_types='[]'::jsonb OR r.event_types @> to_jsonb(?::text)) AND (r.severities='[]'::jsonb OR r.severities @> to_jsonb(?::text)) ORDER BY r.created_at,r.id",(rs,n)->new Object[]{rs.getObject(1),rs.getString(2),rs.getInt(3),rs.getInt(4),rs.getInt(5),rs.getString(6)},org,service,env,e[4],e[5]);
            for(Object[] r:rules) if(matches(org,service,env,e,ConditionType.valueOf((String)r[1]),(int)r[2],(int)r[3])) trigger(org,event,service,env,e,(UUID)r[0],(String)r[5],(int)r[4]);
            jdbc.update("UPDATE alert_processing_outbox SET status='PROCESSED',last_error=NULL,updated_at=? WHERE id=?",java.sql.Timestamp.from(Instant.now()),id);
        }
    }
    private String safe(RuntimeException e) { String s=e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage()); return s.length()>1000?s.substring(0,1000):s; }
    private boolean matches(UUID org,UUID service,UUID env,Object[] e,ConditionType type,int threshold,int window) {
        String eventType=(String)e[4], severity=(String)e[5];
        return switch(type) {
            case ANY_MATCH -> true;
            case CRITICAL_EVENT -> "CRITICAL".equals(severity);
            case EVENT_COUNT_THRESHOLD -> count(org,service,env,"",window)>=threshold;
            case REPEATED_FINGERPRINT -> repeatedCount(org,service,env,e,window,threshold)>=threshold;
            case ERROR_RATE_THRESHOLD -> { Integer all=jdbc.queryForObject("SELECT count(*) FROM events WHERE organization_id=? AND service_id=? AND environment_id=? AND received_at>=now()-(? * interval '1 second')",Integer.class,org,service,env,window); Integer errors=jdbc.queryForObject("SELECT count(*) FROM events WHERE organization_id=? AND service_id=? AND environment_id=? AND severity IN ('CRITICAL','HIGH') AND received_at>=now()-(? * interval '1 second')",Integer.class,org,service,env,window); yield all!=null&&all>0&&errors*100/all>=threshold; }
        };
    }
    private int count(UUID org,UUID service,UUID env,String fp,int window) {
        if(fp.isEmpty()) return jdbc.queryForObject("SELECT count(*) FROM events WHERE organization_id=? AND service_id=? AND environment_id=? AND received_at>=now()-(? * interval '1 second')",Integer.class,org,service,env,window);
        return jdbc.queryForObject("SELECT count(*) FROM events WHERE organization_id=? AND service_id=? AND environment_id=? AND COALESCE(NULLIF(fingerprint,''),lower(regexp_replace(COALESCE(exception_name,'')||':'||COALESCE(message,''),'\\s+',' ','g')))=? AND received_at>=now()-(? * interval '1 second')",Integer.class,org,service,env,fp,window);
    }
    private int repeatedCount(UUID org,UUID service,UUID env,Object[] current,int window,int stopAt) {
        String target=fingerprint(current);
        List<Object[]> candidates=jdbc.query("SELECT event_type,severity,message,exception_name,stack_trace,fingerprint FROM events WHERE organization_id=? AND service_id=? AND environment_id=? AND received_at>=now()-(? * interval '1 second') ORDER BY received_at DESC LIMIT 10001",(rs,n)->new Object[]{rs.getString("event_type"),rs.getString("severity"),rs.getString("message"),rs.getString("exception_name"),rs.getString("stack_trace"),rs.getString("fingerprint")},org,service,env,window);
        int count=0;
        for(Object[] row:candidates) {
            Object[] shaped={null,null,service,env,row[0],row[1],row[2],row[3],row[4],row[5],null};
            if(fingerprint(shaped).equals(target)&&++count>=stopAt)return count;
        }
        return count;
    }
    private String fingerprint(Object[] e) {
        String explicit=(String)e[9]; String raw;
        if(explicit!=null&&!explicit.isBlank()&&explicit.length()<=200&&explicit.matches("[A-Za-z0-9._:-]+")) raw="client:"+explicit;
        else {
            String msg=String.valueOf(e[6]).toLowerCase().replaceAll("0x[0-9a-f]+","<addr>").replaceAll("\\b[0-9a-f]{8,}\\b","<id>").replaceAll("\\b\\d+\\b","<n>").replaceAll("\\s+"," ").trim();
            String stack=String.valueOf(e[8]).lines().filter(x->x.stripLeading().startsWith("at ")).limit(8).map(x->x.replaceAll(":\\d+\\)",":#)").replaceAll("\\s+"," ").trim()).reduce("",(a,b)->a+'|'+b);
            raw=String.valueOf(e[7])+"|"+msg+"|"+stack;
        }
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((e[2]+"|"+e[3]+"|"+raw).getBytes(StandardCharsets.UTF_8))); } catch(Exception ex){throw new IllegalStateException(ex);}
    }
    private void trigger(UUID org,UUID event,UUID service,UUID env,Object[] e,UUID rule,String severity,int grouping) {
        String fp=fingerprint(e); jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",Object.class,org+":"+service+":"+env+":"+fp);
        var found=jdbc.query("SELECT id,status,last_seen FROM incidents WHERE organization_id=? AND service_id=? AND environment_id=? AND fingerprint=? AND status IN ('TRIGGERED','ACKNOWLEDGED','INVESTIGATING','REOPENED') ORDER BY created_at DESC LIMIT 1 FOR UPDATE",(rs,n)->new Object[]{rs.getObject(1),rs.getString(2),rs.getTimestamp(3)},org,service,env,fp);
        Instant now=Instant.now(); UUID incident;
        if(!found.isEmpty()) {
            Object[] current=found.getFirst(); incident=(UUID)current[0];
            Integer already=jdbc.queryForObject("SELECT count(*) FROM incident_events WHERE incident_id=? AND event_id=?",Integer.class,incident,event);
            if(already!=null&&already>0)return;
            jdbc.update("UPDATE incidents SET occurrence_count=occurrence_count+1,last_seen=GREATEST(last_seen,?),updated_at=? WHERE id=?",e[10],java.sql.Timestamp.from(now),incident);
            attach(org,incident,event,now); history(org,incident,null,"EVENT_ATTACHED",null,null,event.toString(),now);
            return;
        }
        var resolved=jdbc.query("SELECT id,resolved_at FROM incidents WHERE organization_id=? AND service_id=? AND environment_id=? AND fingerprint=? AND status='RESOLVED' ORDER BY resolved_at DESC LIMIT 1 FOR UPDATE",(rs,n)->new Object[]{rs.getObject(1),rs.getTimestamp(2)},org,service,env,fp);
        if(!resolved.isEmpty()&&((java.sql.Timestamp)resolved.getFirst()[1]).toInstant().plusSeconds(grouping).isAfter(now)) {
            incident=(UUID)resolved.getFirst()[0]; jdbc.update("UPDATE incidents SET status='REOPENED',resolved_at=NULL,acknowledged_at=NULL,occurrence_count=occurrence_count+1,last_seen=GREATEST(last_seen,?),updated_at=?,alert_rule_id=? WHERE id=?",e[10],java.sql.Timestamp.from(now),rule,incident);
            attach(org,incident,event,now); history(org,incident,null,"REOPENED","RESOLVED","REOPENED","grouping window event",now);escalations.start(org,incident,service,rule); return;
        }
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text,1))",Object.class,org.toString());
        long number=jdbc.queryForObject("SELECT COALESCE(max(incident_number),0)+1 FROM incidents WHERE organization_id=?",Long.class,org);
        incident=UUID.randomUUID(); String title=(e[7]==null?"Event":e[7])+": "+e[6]; if(title.length()>300)title=title.substring(0,300);
        jdbc.update("INSERT INTO incidents(id,organization_id,incident_number,title,description,service_id,environment_id,alert_rule_id,fingerprint,severity,status,occurrence_count,first_seen,last_seen,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,'TRIGGERED',1,?,?,?,?)",incident,org,number,title,"Triggered by "+e[4]+" event",service,env,rule,fp,severity,e[10],e[10],java.sql.Timestamp.from(now),java.sql.Timestamp.from(now));
        attach(org,incident,event,now); history(org,incident,null,"CREATED",null,"TRIGGERED",event.toString(),now);escalations.start(org,incident,service,rule);
    }
    private void attach(UUID org,UUID incident,UUID event,Instant now) { jdbc.update("INSERT INTO incident_events(organization_id,incident_id,event_id,attached_at) VALUES(?,?,?,?) ON CONFLICT(incident_id,event_id) DO NOTHING",org,incident,event,java.sql.Timestamp.from(now)); }
    private void history(UUID org,UUID incident,UUID actor,String action,String prev,String next,String meta,Instant now) { jdbc.update("INSERT INTO incident_history(id,organization_id,incident_id,actor_id,action_type,previous_value,new_value,metadata,created_at) VALUES(?,?,?,?,?,?,?,jsonb_build_object('detail',?),?)",UUID.randomUUID(),org,incident,actor,action,prev,next,meta,java.sql.Timestamp.from(now)); }
}
