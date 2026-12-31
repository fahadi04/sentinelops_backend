package com.sentinelops.notification;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class EscalationEngine {
    public record Step(int order,int delaySeconds,UUID userId) {}
    public record History(UUID id,UUID incidentId,int stepOrder,UUID recipientId,String outcome,String detail,Instant createdAt) {}
    private final JdbcTemplate jdbc;private final ObjectMapper mapper;private final TransactionTemplate tx;private final NotificationService notifications;
    public EscalationEngine(JdbcTemplate jdbc,ObjectMapper mapper,PlatformTransactionManager tm,NotificationService notifications){this.jdbc=jdbc;this.mapper=mapper;this.tx=new TransactionTemplate(tm);this.notifications=notifications;}
    private Timestamp ts(Instant x){return Timestamp.from(x);}
    public void start(UUID org,UUID incident,UUID service,UUID rule){
        var policies=jdbc.query("SELECT p.id,p.repeat_enabled,p.max_attempts FROM escalation_policies p WHERE p.organization_id=? AND p.enabled AND (p.id=(SELECT ar.escalation_policy_id FROM alert_rules ar WHERE ar.organization_id=? AND ar.id=?) OR p.service_id=? OR p.is_default) ORDER BY CASE WHEN p.id=(SELECT ar.escalation_policy_id FROM alert_rules ar WHERE ar.organization_id=? AND ar.id=?) THEN 0 WHEN p.service_id=? THEN 1 ELSE 2 END LIMIT 1",(r,n)->new Object[]{r.getObject(1),r.getBoolean(2),r.getInt(3)},org,org,rule,service,org,rule,service);
        if(policies.isEmpty())return;Object[] p=policies.getFirst();UUID policy=(UUID)p[0];List<Step> steps=jdbc.query("SELECT step_order,delay_seconds,target_user_id FROM escalation_policy_steps WHERE organization_id=? AND policy_id=? ORDER BY step_order",(r,n)->new Step(r.getInt(1),r.getInt(2),(UUID)r.getObject(3)),org,policy);if(steps.isEmpty())return;
        String snapshot;try{snapshot=mapper.writeValueAsString(steps);}catch(Exception e){throw new IllegalStateException(e);}jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text,2))",Object.class,org+":"+incident);
        Integer cycle=jdbc.queryForObject("SELECT COALESCE(max(cycle_number),0)+1 FROM escalation_executions WHERE organization_id=? AND incident_id=?",Integer.class,org,incident);Instant now=Instant.now();
        jdbc.update("INSERT INTO escalation_executions(id,organization_id,incident_id,policy_id,cycle_number,status,current_step,attempt_count,max_attempts,repeat_enabled,steps_snapshot,next_execution_at,created_at,updated_at) VALUES(?,?,?,?,?,'ACTIVE',0,0,?,?,?::jsonb,?,?,?)",UUID.randomUUID(),org,incident,policy,cycle,p[2],p[1],snapshot,ts(now.plusSeconds(steps.getFirst().delaySeconds())),ts(now),ts(now));
    }
    public void stop(UUID org,UUID incident,String reason){Instant now=Instant.now();List<UUID> ids=jdbc.query("UPDATE escalation_executions SET status='STOPPED',stopped_reason=?,next_execution_at=NULL,updated_at=? WHERE organization_id=? AND incident_id=? AND status='ACTIVE' RETURNING id",(r,n)->(UUID)r.getObject(1),reason,ts(now),org,incident);for(UUID id:ids)history(org,id,incident,0,null,"STOPPED",reason,now);}
    public void poll(){tx.executeWithoutResult(status->{var due=jdbc.query("SELECT id,organization_id,incident_id,current_step,attempt_count,max_attempts,repeat_enabled,steps_snapshot FROM escalation_executions WHERE status='ACTIVE' AND next_execution_at<=now() ORDER BY next_execution_at,id FOR UPDATE SKIP LOCKED LIMIT 50",(r,n)->new Object[]{r.getObject(1),r.getObject(2),r.getObject(3),r.getInt(4),r.getInt(5),r.getInt(6),r.getBoolean(7),r.getString(8)});for(Object[] e:due)advance(e);});}
    private void advance(Object[] e){UUID execution=(UUID)e[0],org=(UUID)e[1],incident=(UUID)e[2];String status=jdbc.queryForObject("SELECT status FROM incidents WHERE organization_id=? AND id=? FOR UPDATE",String.class,org,incident);if(!"TRIGGERED".equals(status)){stop(org,incident,"INCIDENT_"+status);return;}List<Step> steps;try{steps=mapper.readValue((String)e[7],new TypeReference<>(){});}catch(Exception x){throw new IllegalStateException(x);}int current=(int)e[3],attempt=(int)e[4],max=(int)e[5];boolean repeat=(boolean)e[6];Instant now=Instant.now();if(current<steps.size()){Step step=steps.get(current);notifications.notifyUser(org,step.userId(),incident,"ESCALATED","Incident escalation","Incident requires attention. Escalation step "+step.order()+".",execution+":step:"+step.order());history(org,execution,incident,step.order(),step.userId(),"QUEUED","Notification queued",now);int next=current+1;Timestamp nextTime=null;String nextStatus="ACTIVE";if(next<steps.size())nextTime=ts(now.plusSeconds(steps.get(next).delaySeconds()));else if(repeat&&attempt+1<max){next=0;attempt++;nextTime=ts(now.plusSeconds(Math.max(1,step.delaySeconds())));}else nextStatus="COMPLETED";jdbc.update("UPDATE escalation_executions SET current_step=?,attempt_count=?,status=?,next_execution_at=?,updated_at=? WHERE id=?",next,attempt,nextStatus,nextTime,ts(now),execution);return;}jdbc.update("UPDATE escalation_executions SET status='COMPLETED',next_execution_at=NULL,updated_at=? WHERE id=?",ts(now),execution);}
    private void history(UUID org,UUID execution,UUID incident,int step,UUID recipient,String outcome,String detail,Instant now){jdbc.update("INSERT INTO escalation_history(id,organization_id,execution_id,incident_id,step_order,recipient_id,outcome,detail,created_at) VALUES(?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),org,execution,incident,step,recipient,outcome,detail,ts(now));}
    public List<History> history(UUID org,UUID incident){if(jdbc.queryForList("SELECT 1 FROM incidents WHERE organization_id=? AND id=?",Integer.class,org,incident).isEmpty())throw new com.sentinelops.common.ApiException(HttpStatus.NOT_FOUND,"INCIDENT_NOT_FOUND","Incident was not found");return jdbc.query("SELECT id,incident_id,step_order,recipient_id,outcome,detail,created_at FROM escalation_history WHERE organization_id=? AND incident_id=? ORDER BY created_at,id",(r,n)->new History((UUID)r.getObject(1),(UUID)r.getObject(2),r.getInt(3),(UUID)r.getObject(4),r.getString(5),r.getString(6),r.getTimestamp(7).toInstant()),org,incident);}
}
