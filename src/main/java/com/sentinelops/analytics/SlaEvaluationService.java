package com.sentinelops.analytics;

import com.sentinelops.notification.NotificationService;
import com.sentinelops.common.ApiException;
import com.sentinelops.analytics.SlaDtos.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service
public class SlaEvaluationService {
    private final JdbcTemplate jdbc;private final NotificationService notifications;private final double riskRatio;
    public SlaEvaluationService(JdbcTemplate jdbc,NotificationService notifications,@Value("${sentinelops.sla.at-risk-ratio:0.8}") double riskRatio){this.jdbc=jdbc;this.notifications=notifications;this.riskRatio=Math.max(0.1,Math.min(0.99,riskRatio));}
    private Timestamp ts(Instant x){return Timestamp.from(x);}
    @Transactional public int poll(){
        Boolean locked=jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(hashtext('sentinelops-sla-evaluation'))",Boolean.class);if(!Boolean.TRUE.equals(locked))return 0;
        int created=jdbc.update("""
            INSERT INTO incident_sla_tracking(id,organization_id,incident_id,policy_id,policy_name,response_target_seconds,resolution_target_seconds,response_status,resolution_status,created_at,updated_at)
            SELECT gen_random_uuid(),i.organization_id,i.id,p.id,p.name,p.response_target_seconds,p.resolution_target_seconds,'ON_TRACK','ON_TRACK',now(),now()
            FROM incidents i CROSS JOIN LATERAL (
              SELECT p.* FROM sla_policies p WHERE p.organization_id=i.organization_id AND p.enabled AND p.effective_from<=i.created_at
                AND (p.service_id IS NULL OR p.service_id=i.service_id)
                AND (p.environment_id IS NULL OR p.environment_id=i.environment_id)
                AND (p.severity IS NULL OR p.severity=i.severity)
              ORDER BY (p.environment_id IS NOT NULL) DESC,(p.service_id IS NOT NULL) DESC,(p.severity IS NOT NULL) DESC,p.effective_from DESC,p.created_at DESC,p.id
              LIMIT 1
            ) p
            WHERE NOT EXISTS(SELECT 1 FROM incident_sla_tracking s WHERE s.organization_id=i.organization_id AND s.incident_id=i.id)
            ORDER BY i.created_at,i.id LIMIT 500
            ON CONFLICT(organization_id,incident_id) DO NOTHING
            """);
        var rows=jdbc.query("""
            SELECT s.id,s.organization_id,s.incident_id,s.response_target_seconds,s.resolution_target_seconds,s.response_status,s.resolution_status,
              i.first_seen,i.assignee_id,
              (SELECT min(h.created_at) FROM incident_history h WHERE h.organization_id=i.organization_id AND h.incident_id=i.id AND h.action_type='ACKNOWLEDGED') first_ack,
              (SELECT min(h.created_at) FROM incident_history h WHERE h.organization_id=i.organization_id AND h.incident_id=i.id AND h.action_type='RESOLVED') first_resolve
            FROM incident_sla_tracking s JOIN incidents i ON i.organization_id=s.organization_id AND i.id=s.incident_id
            WHERE s.response_status IN ('ON_TRACK','AT_RISK') OR s.resolution_status IN ('ON_TRACK','AT_RISK')
            ORDER BY s.updated_at,s.id LIMIT 500 FOR UPDATE OF s SKIP LOCKED
            """,(r,n)->new Row((UUID)r.getObject(1),(UUID)r.getObject(2),(UUID)r.getObject(3),r.getInt(4),r.getInt(5),r.getString(6),r.getString(7),r.getTimestamp(8).toInstant(),(UUID)r.getObject(9),instant(r.getTimestamp(10)),instant(r.getTimestamp(11))));
        Instant now=Instant.now();for(Row row:rows){Instant responseDeadline=row.start.plusSeconds(row.responseSeconds),resolutionDeadline=row.start.plusSeconds(row.resolutionSeconds);String response=status(row.ack,responseDeadline,row.responseSeconds,now),resolution=status(row.resolved,resolutionDeadline,row.resolutionSeconds,now);update(row,response,resolution,responseDeadline,resolutionDeadline,now);}
        return created;
    }
    private Instant instant(Timestamp t){return t==null?null:t.toInstant();}
    private String status(Instant completed,Instant deadline,int target,Instant now){if(completed!=null)return completed.isAfter(deadline)?"BREACHED":"MET";if(now.isAfter(deadline))return "BREACHED";return now.isAfter(deadline.minusMillis((long)(target*1000.0*riskRatio)))?"AT_RISK":"ON_TRACK";}
    private void update(Row row,String response,String resolution,Instant responseDeadline,Instant resolutionDeadline,Instant now){
        if(!row.response.equals(response)){jdbc.update("INSERT INTO incident_sla_history(id,organization_id,incident_id,tracking_id,dimension,previous_status,new_status,occurred_at) VALUES(?,?,?,?,?,?,?,?)",UUID.randomUUID(),row.org,row.incident,row.id,"RESPONSE",row.response,response,ts(now));if(response.equals("BREACHED")||response.equals("AT_RISK"))notifyStatus(row,"RESPONSE",response,responseDeadline);}
        if(!row.resolution.equals(resolution)){jdbc.update("INSERT INTO incident_sla_history(id,organization_id,incident_id,tracking_id,dimension,previous_status,new_status,occurred_at) VALUES(?,?,?,?,?,?,?,?)",UUID.randomUUID(),row.org,row.incident,row.id,"RESOLUTION",row.resolution,resolution,ts(now));if(resolution.equals("BREACHED")||resolution.equals("AT_RISK"))notifyStatus(row,"RESOLUTION",resolution,resolutionDeadline);}
        jdbc.update("UPDATE incident_sla_tracking SET response_status=?,resolution_status=?,response_breached_at=CASE WHEN ?='BREACHED' THEN COALESCE(response_breached_at,?) ELSE response_breached_at END,resolution_breached_at=CASE WHEN ?='BREACHED' THEN COALESCE(resolution_breached_at,?) ELSE resolution_breached_at END,updated_at=? WHERE organization_id=? AND id=?",response,resolution,response,ts(responseDeadline),resolution,ts(resolutionDeadline),ts(now),row.org,row.id);
    }
    private void notifyStatus(Row r,String dimension,String status,Instant deadline){String type=status.equals("BREACHED")?"SLA_BREACH":"SLA_AT_RISK";String label=dimension.equals("RESPONSE")?"Response":"Resolution";String title=label+" SLA "+(status.equals("BREACHED")?"breached":"at risk");String body=(status.equals("BREACHED")?"Incident SLA deadline passed at ":"Incident SLA deadline is approaching at ")+deadline+".";List<UUID> users=r.assignee==null?jdbc.query("SELECT user_id FROM organization_memberships WHERE organization_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN')",(x,n)->(UUID)x.getObject(1),r.org):List.of(r.assignee);for(UUID user:users)notifications.notifyUser(r.org,user,r.incident,type,title,body,r.id+":"+dimension+":"+status);}
    @Transactional(readOnly=true) public IncidentSla get(UUID org,UUID incident){return jdbc.query("SELECT id,incident_id,policy_id,policy_name,response_target_seconds,resolution_target_seconds,response_status,resolution_status,response_breached_at,resolution_breached_at,updated_at FROM incident_sla_tracking WHERE organization_id=? AND incident_id=?",(r,n)->new IncidentSla((UUID)r.getObject(1),(UUID)r.getObject(2),(UUID)r.getObject(3),r.getString(4),r.getInt(5),r.getInt(6),r.getString(7),r.getString(8),instant(r.getTimestamp(9)),instant(r.getTimestamp(10)),r.getTimestamp(11).toInstant()),org,incident).stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"INCIDENT_SLA_NOT_FOUND","No SLA policy applies to this incident"));}
    @Transactional(readOnly=true) public List<SlaHistory> history(UUID org,UUID incident){get(org,incident);return jdbc.query("SELECT id,incident_id,dimension,previous_status,new_status,occurred_at FROM incident_sla_history WHERE organization_id=? AND incident_id=? ORDER BY occurred_at,id",(r,n)->new SlaHistory((UUID)r.getObject(1),(UUID)r.getObject(2),r.getString(3),r.getString(4),r.getString(5),r.getTimestamp(6).toInstant()),org,incident);}
    private record Row(UUID id,UUID org,UUID incident,int responseSeconds,int resolutionSeconds,String response,String resolution,Instant start,UUID assignee,Instant ack,Instant resolved){}
}
