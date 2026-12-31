package com.sentinelops.analytics;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.sentinelops.common.ApiException;
import org.springframework.http.HttpStatus;
import java.time.*;
import java.util.*;

@Service
public class AnalyticsService {
    private final JdbcTemplate jdbc;
    public AnalyticsService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Overview(long totalIncidents,long openIncidents,long triggered,long acknowledged,long investigating,long resolved,long reopened,long critical,long previousPeriodIncidents,Double volumeChangePercent,Double mttaSeconds,Double firstResolutionSeconds,long pendingAcknowledgement,long unresolved,long slaApplicable,long slaMet,long slaBreaches,Double slaCompliancePercent,Instant from,Instant to){}
    public record Bucket(LocalDate date,long created,long resolved,long reopened){}
    public record Distribution(String dimension,String key,long count){}
    public record ServiceMetric(UUID serviceId,String serviceName,long incidents,long openIncidents,long criticalIncidents,long eventVolume,Double mttaSeconds,Double firstResolutionSeconds,long reopened,long slaApplicable,long slaBreaches,Double slaCompliancePercent){}
    public record EscalationMetric(long executions,long active,long completed,long queuedSteps,long failedSteps,long deliveredNotifications,long incidentsWithMultipleSteps,long resolvedWithoutEscalation){}
    public record SlaMetric(long applicable,long responseOnTrack,long responseAtRisk,long responseBreached,long responseMet,long resolutionOnTrack,long resolutionAtRisk,long resolutionBreached,long resolutionMet,long totalBreaches,Double compliancePercent){}
    private java.sql.Timestamp ts(Instant value){return java.sql.Timestamp.from(value);}
    @Transactional(readOnly=true) public Overview overview(UUID org,Instant from,Instant to){
        Map<String,Object> m=jdbc.queryForMap("""
            SELECT count(*) total,
              count(*) FILTER(WHERE i.status IN ('TRIGGERED','ACKNOWLEDGED','INVESTIGATING','REOPENED')) open_count,
              count(*) FILTER(WHERE i.status='TRIGGERED') triggered,
              count(*) FILTER(WHERE i.status='ACKNOWLEDGED') acknowledged,
              count(*) FILTER(WHERE i.status='INVESTIGATING') investigating,
              count(*) FILTER(WHERE i.status='RESOLVED') resolved,
              count(*) FILTER(WHERE EXISTS(SELECT 1 FROM incident_history h WHERE h.organization_id=i.organization_id AND h.incident_id=i.id AND h.action_type='REOPENED' AND h.created_at>=? AND h.created_at<?)) reopened,
              count(*) FILTER(WHERE i.severity='CRITICAL') critical,
              count(*) FILTER(WHERE NOT EXISTS(SELECT 1 FROM incident_history h WHERE h.organization_id=i.organization_id AND h.incident_id=i.id AND h.action_type='ACKNOWLEDGED')) pending_ack,
              count(*) FILTER(WHERE i.status<>'RESOLVED') unresolved,
              avg(EXTRACT(EPOCH FROM (a.first_ack-i.first_seen))) FILTER(WHERE a.first_ack IS NOT NULL) mtta,
              avg(EXTRACT(EPOCH FROM (r.first_resolve-i.first_seen))) FILTER(WHERE r.first_resolve IS NOT NULL) mttr
            FROM incidents i
            LEFT JOIN LATERAL (SELECT min(created_at) first_ack FROM incident_history WHERE organization_id=i.organization_id AND incident_id=i.id AND action_type='ACKNOWLEDGED') a ON true
            LEFT JOIN LATERAL (SELECT min(created_at) first_resolve FROM incident_history WHERE organization_id=i.organization_id AND incident_id=i.id AND action_type='RESOLVED') r ON true
            WHERE i.organization_id=? AND i.created_at>=? AND i.created_at<?
            """, ts(from),ts(to),org,ts(from),ts(to));
        long total=num(m,"total"); long prev=Objects.requireNonNullElse(jdbc.queryForObject("SELECT count(*) FROM incidents WHERE organization_id=? AND created_at>=? AND created_at<?",Long.class,org,ts(from.minus(Duration.between(from,to))),ts(from)),0L);
        long applicable=Objects.requireNonNullElse(jdbc.queryForObject("SELECT count(*) FROM incident_sla_tracking s JOIN incidents i ON i.organization_id=s.organization_id AND i.id=s.incident_id WHERE s.organization_id=? AND i.created_at>=? AND i.created_at<?",Long.class,org,ts(from),ts(to)),0L);
        long breached=Objects.requireNonNullElse(jdbc.queryForObject("SELECT count(*) FROM incident_sla_tracking s JOIN incidents i ON i.organization_id=s.organization_id AND i.id=s.incident_id WHERE s.organization_id=? AND i.created_at>=? AND i.created_at<? AND (s.response_status='BREACHED' OR s.resolution_status='BREACHED')",Long.class,org,ts(from),ts(to)),0L);
        long met=Objects.requireNonNullElse(jdbc.queryForObject("SELECT count(*) FROM incident_sla_tracking s JOIN incidents i ON i.organization_id=s.organization_id AND i.id=s.incident_id WHERE s.organization_id=? AND i.created_at>=? AND i.created_at<? AND s.response_status='MET' AND s.resolution_status='MET'",Long.class,org,ts(from),ts(to)),0L);
        Double compliance=applicable==0?null:100.0*met/applicable;
        Double change=prev==0?null:100.0*(total-prev)/prev;
        return new Overview(total,num(m,"open_count"),num(m,"triggered"),num(m,"acknowledged"),num(m,"investigating"),num(m,"resolved"),num(m,"reopened"),num(m,"critical"),prev,change,decimal(m,"mtta"),decimal(m,"mttr"),num(m,"pending_ack"),num(m,"unresolved"),applicable,met,breached,compliance,from,to);
    }
    @Transactional(readOnly=true) public List<Bucket> trends(UUID org,Instant from,Instant to){return jdbc.query("""
        WITH days AS (SELECT generate_series(date_trunc('day',?::timestamptz AT TIME ZONE 'UTC'),date_trunc('day',(?::timestamptz - interval '1 microsecond') AT TIME ZONE 'UTC'),interval '1 day')::date d),
        created AS (SELECT (created_at AT TIME ZONE 'UTC')::date d,count(*) n FROM incidents WHERE organization_id=? AND created_at>=? AND created_at<? GROUP BY 1),
        resolved AS (SELECT (created_at AT TIME ZONE 'UTC')::date d,count(*) n FROM incident_history WHERE organization_id=? AND action_type='RESOLVED' AND created_at>=? AND created_at<? GROUP BY 1),
        reopened AS (SELECT (created_at AT TIME ZONE 'UTC')::date d,count(*) n FROM incident_history WHERE organization_id=? AND action_type='REOPENED' AND created_at>=? AND created_at<? GROUP BY 1)
        SELECT days.d,coalesce(c.n,0),coalesce(r.n,0),coalesce(o.n,0) FROM days LEFT JOIN created c USING(d) LEFT JOIN resolved r USING(d) LEFT JOIN reopened o USING(d) ORDER BY days.d
        """,(r,n)->new Bucket(r.getDate(1).toLocalDate(),r.getLong(2),r.getLong(3),r.getLong(4)),ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to));
    }
    @Transactional(readOnly=true) public List<Distribution> distribution(UUID org,Instant from,Instant to,String dimension){
        String expression=switch(dimension){case "severity"->"i.severity";case "status"->"i.status";case "priority"->"i.severity";case "service"->"s.name";case "environment"->"e.name";case "alertRule"->"coalesce(ar.name,'No alert rule')";default->throw new IllegalArgumentException("Unsupported distribution dimension");};
        return jdbc.query("SELECT "+expression+" label,count(*) n FROM incidents i JOIN services s ON s.organization_id=i.organization_id AND s.id=i.service_id JOIN environments e ON e.organization_id=i.organization_id AND e.id=i.environment_id LEFT JOIN alert_rules ar ON ar.organization_id=i.organization_id AND ar.id=i.alert_rule_id WHERE i.organization_id=? AND i.created_at>=? AND i.created_at<? GROUP BY 1 ORDER BY n DESC,label LIMIT 50",(r,n)->new Distribution(dimension,r.getString(1),r.getLong(2)),org,ts(from),ts(to));
    }
    @Transactional(readOnly=true) public List<ServiceMetric> services(UUID org,Instant from,Instant to){return jdbc.query("""
        WITH selected AS (SELECT id,organization_id,name FROM services WHERE organization_id=? AND status<>'ARCHIVED'),
        inc AS (SELECT i.service_id,count(*) total,count(*) FILTER(WHERE i.status IN ('TRIGGERED','ACKNOWLEDGED','INVESTIGATING','REOPENED')) open_count,count(*) FILTER(WHERE i.severity='CRITICAL') critical,count(*) FILTER(WHERE EXISTS(SELECT 1 FROM incident_history h WHERE h.organization_id=i.organization_id AND h.incident_id=i.id AND h.action_type='REOPENED' AND h.created_at>=? AND h.created_at<?)) reopened,avg(EXTRACT(EPOCH FROM (a.ack-i.first_seen))) FILTER(WHERE a.ack IS NOT NULL) mtta,avg(EXTRACT(EPOCH FROM (r.resolved-i.first_seen))) FILTER(WHERE r.resolved IS NOT NULL) mttr FROM incidents i LEFT JOIN LATERAL(SELECT min(created_at) ack FROM incident_history WHERE organization_id=i.organization_id AND incident_id=i.id AND action_type='ACKNOWLEDGED') a ON true LEFT JOIN LATERAL(SELECT min(created_at) resolved FROM incident_history WHERE organization_id=i.organization_id AND incident_id=i.id AND action_type='RESOLVED') r ON true WHERE i.organization_id=? AND i.created_at>=? AND i.created_at<? GROUP BY i.service_id),
        ev AS (SELECT service_id,count(*) n FROM events WHERE organization_id=? AND received_at>=? AND received_at<? GROUP BY service_id),
        sla AS (SELECT i.service_id,count(*) n,count(*) FILTER(WHERE s.response_status='BREACHED' OR s.resolution_status='BREACHED') breached,count(*) FILTER(WHERE s.response_status='MET' AND s.resolution_status='MET') met FROM incident_sla_tracking s JOIN incidents i ON i.organization_id=s.organization_id AND i.id=s.incident_id WHERE s.organization_id=? AND i.created_at>=? AND i.created_at<? GROUP BY i.service_id)
        SELECT s.id,s.name,coalesce(i.total,0),coalesce(i.open_count,0),coalesce(i.critical,0),coalesce(ev.n,0),i.mtta,i.mttr,coalesce(i.reopened,0),coalesce(sla.n,0),coalesce(sla.breached,0),CASE WHEN sla.n IS NULL OR sla.n=0 THEN NULL ELSE 100.0*sla.met/sla.n END FROM selected s LEFT JOIN inc i ON i.service_id=s.id LEFT JOIN ev ON ev.service_id=s.id LEFT JOIN sla ON sla.service_id=s.id ORDER BY coalesce(i.total,0) DESC,s.name LIMIT 100
        """,(r,n)->new ServiceMetric((UUID)r.getObject(1),r.getString(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getLong(6),decimal(r,7),decimal(r,8),r.getLong(9),r.getLong(10),r.getLong(11),decimal(r,12)),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to));
    }
    @Transactional(readOnly=true) public EscalationMetric escalations(UUID org,Instant from,Instant to){return jdbc.queryForObject("""
        SELECT (SELECT count(*) FROM escalation_executions WHERE organization_id=? AND created_at>=? AND created_at<?),
        (SELECT count(*) FROM escalation_executions WHERE organization_id=? AND created_at>=? AND created_at<? AND status='ACTIVE'),
        (SELECT count(*) FROM escalation_executions WHERE organization_id=? AND created_at>=? AND created_at<? AND status='COMPLETED'),
        (SELECT count(*) FROM escalation_history WHERE organization_id=? AND created_at>=? AND created_at<? AND outcome='QUEUED'),
        (SELECT count(*) FROM escalation_history WHERE organization_id=? AND created_at>=? AND created_at<? AND outcome='FAILED'),
        (SELECT count(DISTINCT h.id) FROM escalation_history h JOIN notifications n ON n.organization_id=h.organization_id AND n.idempotency_key=h.execution_id::text||':step:'||h.step_order JOIN notification_deliveries d ON d.organization_id=n.organization_id AND d.notification_id=n.id WHERE h.organization_id=? AND h.created_at>=? AND h.created_at<? AND d.status='SENT'),
        (SELECT count(*) FROM (SELECT h.incident_id FROM escalation_history h WHERE h.organization_id=? AND h.created_at>=? AND h.created_at<? GROUP BY h.incident_id HAVING count(DISTINCT h.step_order)>1) multi),
        (SELECT count(*) FROM incidents i WHERE i.organization_id=? AND i.created_at>=? AND i.created_at<? AND i.status='RESOLVED' AND NOT EXISTS(SELECT 1 FROM escalation_executions x WHERE x.organization_id=i.organization_id AND x.incident_id=i.id))
        """,(r,n)->new EscalationMetric(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getLong(6),r.getLong(7),r.getLong(8)),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to),org,ts(from),ts(to));}
    @Transactional(readOnly=true) public SlaMetric sla(UUID org,Instant from,Instant to){return jdbc.queryForObject("SELECT count(*),count(*) FILTER(WHERE response_status='ON_TRACK'),count(*) FILTER(WHERE response_status='AT_RISK'),count(*) FILTER(WHERE response_status='BREACHED'),count(*) FILTER(WHERE response_status='MET'),count(*) FILTER(WHERE resolution_status='ON_TRACK'),count(*) FILTER(WHERE resolution_status='AT_RISK'),count(*) FILTER(WHERE resolution_status='BREACHED'),count(*) FILTER(WHERE resolution_status='MET'),count(*) FILTER(WHERE response_status='BREACHED' OR resolution_status='BREACHED'),CASE WHEN count(*)=0 THEN NULL ELSE 100.0*count(*) FILTER(WHERE response_status='MET' AND resolution_status='MET')/count(*) END FROM incident_sla_tracking s JOIN incidents i ON i.organization_id=s.organization_id AND i.id=s.incident_id WHERE s.organization_id=? AND i.created_at>=? AND i.created_at<?",(r,n)->new SlaMetric(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getLong(6),r.getLong(7),r.getLong(8),r.getLong(9),r.getLong(10),decimal(r,11)),org,ts(from),ts(to));}
    @Transactional(readOnly=true) public List<List<String>> csvRows(UUID org,Instant from,Instant to){var data=jdbc.query("SELECT i.incident_number,i.title,i.status,i.severity,s.name service_name,e.name environment_name,i.created_at,i.acknowledged_at,i.resolved_at FROM incidents i JOIN services s ON s.organization_id=i.organization_id AND s.id=i.service_id JOIN environments e ON e.organization_id=i.organization_id AND e.id=i.environment_id WHERE i.organization_id=? AND i.created_at>=? AND i.created_at<? ORDER BY i.created_at,i.id LIMIT 10001",(r,n)->List.of(Long.toString(r.getLong(1)),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getTimestamp(7).toInstant().toString(),r.getTimestamp(8)==null?"":r.getTimestamp(8).toInstant().toString(),r.getTimestamp(9)==null?"":r.getTimestamp(9).toInstant().toString()),org,ts(from),ts(to));if(data.size()>10000)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"REPORT_LIMIT_EXCEEDED","This CSV report is limited to 10,000 incidents; narrow the reporting period");return data;}
    private long num(Map<String,Object> m,String k){Object x=m.get(k);return x==null?0:((Number)x).longValue();}
    private Double decimal(Map<String,Object> m,String k){Object x=m.get(k);return x instanceof Number n?n.doubleValue():null;}
    private Double decimal(java.sql.ResultSet r,int i)throws java.sql.SQLException{Object x=r.getObject(i);return x instanceof Number n?n.doubleValue():null;}
}
