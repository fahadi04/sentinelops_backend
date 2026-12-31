package com.sentinelops.ai;

import com.sentinelops.ai.AiDtos.SimilarIncident;
import com.sentinelops.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class IncidentSimilarityService {
    private final JdbcTemplate jdbc;
    public IncidentSimilarityService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Transactional(readOnly=true)
    public List<SimilarIncident> find(UUID org,UUID incident,int limit) {
        Map<String,Object> current=jdbc.query("SELECT fingerprint,service_id,environment_id FROM incidents WHERE organization_id=? AND id=?",(r,n)->Map.<String,Object>of("fingerprint",r.getString("fingerprint"),"serviceId",r.getObject("service_id"),"environmentId",r.getObject("environment_id")),org,incident).stream().findFirst().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"INCIDENT_NOT_FOUND","Incident was not found"));
        List<Map<String,Object>> evidence=jdbc.query("SELECT e.exception_name,e.message FROM incident_events ie JOIN events e ON e.organization_id=ie.organization_id AND e.id=ie.event_id WHERE ie.organization_id=? AND ie.incident_id=? ORDER BY e.event_timestamp DESC LIMIT 30",(r,n)->Map.of("exception",Objects.toString(r.getString("exception_name"),""),"message",normalize(r.getString("message"))),org,incident);
        List<Candidate> candidates=jdbc.query("""
                SELECT i.id,i.incident_number,i.title,i.status,i.severity,i.last_seen,i.resolved_at,i.fingerprint,
                       i.service_id,i.environment_id,s.name service_name,e.name environment_name
                FROM incidents i JOIN services s ON s.organization_id=i.organization_id AND s.id=i.service_id
                JOIN environments e ON e.organization_id=i.organization_id AND e.id=i.environment_id
                WHERE i.organization_id=? AND i.id<>? ORDER BY i.last_seen DESC LIMIT 500
                """,(r,n)->new Candidate((UUID)r.getObject("id"),r.getLong("incident_number"),r.getString("title"),r.getString("status"),r.getString("severity"),r.getTimestamp("last_seen").toInstant(),r.getTimestamp("resolved_at")==null?null:r.getTimestamp("resolved_at").toInstant(),r.getString("fingerprint"),(UUID)r.getObject("service_id"),(UUID)r.getObject("environment_id"),r.getString("service_name"),r.getString("environment_name")),org,incident);
        Map<UUID,List<Map<String,Object>>> evidenceByIncident=new HashMap<>();
        jdbc.query("""
                WITH candidate_ids AS (
                  SELECT id FROM incidents WHERE organization_id=? AND id<>? ORDER BY last_seen DESC LIMIT 500
                )
                SELECT incident_id,exception_name,message FROM (
                  SELECT ie.incident_id,e.exception_name,e.message,
                    row_number() OVER(PARTITION BY ie.incident_id ORDER BY e.event_timestamp DESC,e.id DESC) n
                  FROM incident_events ie JOIN events e ON e.organization_id=ie.organization_id AND e.id=ie.event_id
                  JOIN candidate_ids c ON c.id=ie.incident_id
                  WHERE ie.organization_id=?
                ) recent WHERE n<=30
                """,r->{UUID id=(UUID)r.getObject("incident_id");evidenceByIncident.computeIfAbsent(id,key->new ArrayList<>()).add(Map.of("exception",Objects.toString(r.getString("exception_name"),""),"message",normalize(r.getString("message"))));},org,incident,org);
        List<SimilarIncident> result=new ArrayList<>();
        for(Candidate c:candidates){List<String> reasons=new ArrayList<>();if(current.get("fingerprint").equals(c.fingerprint()))reasons.add("Exact event fingerprint");if(current.get("serviceId").equals(c.serviceId()))reasons.add("Same service");if(current.get("environmentId").equals(c.environmentId()))reasons.add("Same environment");
            List<String> matched=new ArrayList<>();for(Map<String,Object> e:evidence)for(Map<String,Object> old:evidenceByIncident.getOrDefault(c.id(),List.of())){
                if(!e.get("exception").toString().isBlank()&&e.get("exception").equals(old.get("exception")))matched.add("Same exception type: "+e.get("exception"));
                String msg=e.get("message").toString();String prior=old.get("message").toString();if(msg.length()>12&&(msg.equals(prior)||prior.contains(msg)||msg.contains(prior)))matched.add("Matching normalized error message pattern");
            }
            matched.stream().distinct().limit(3).forEach(reasons::add);
            if(reasons.stream().noneMatch(x->x.startsWith("Exact")||x.startsWith("Same exception")||x.startsWith("Matching")))continue;
            List<String> notes=List.of();
            result.add(new SimilarIncident(c.id(),c.number(),c.title(),c.status(),c.severity(),c.service(),c.environment(),c.lastSeen(),c.resolvedAt(),reasons.contains("Exact event fingerprint")?"HIGH":reasons.size()>=3?"MEDIUM":"LOW",reasons,notes));
        }
        return result.stream().sorted(Comparator.comparingInt((SimilarIncident x)->x.similarity().equals("HIGH")?0:x.similarity().equals("MEDIUM")?1:2).thenComparing(SimilarIncident::lastSeen,Comparator.reverseOrder())).limit(Math.max(1,Math.min(limit,50))).toList();
    }
    private String normalize(String input){return input==null?"":input.toLowerCase(Locale.ROOT).replaceAll("0x[0-9a-f]+","<hex>").replaceAll("\\b\\d+\\b","<n>").replaceAll("[a-f0-9]{8}-[a-f0-9-]{27,}","<uuid>").replaceAll("\\s+"," ").trim();}
    private record Candidate(UUID id,long number,String title,String status,String severity,java.time.Instant lastSeen,java.time.Instant resolvedAt,String fingerprint,UUID serviceId,UUID environmentId,String service,String environment){}
}
