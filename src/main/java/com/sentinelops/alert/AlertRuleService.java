package com.sentinelops.alert;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sentinelops.alert.AlertRuleDtos.*;
import com.sentinelops.common.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class AlertRuleService {
    private final JdbcTemplate jdbc; private final ObjectMapper mapper;
    public AlertRuleService(JdbcTemplate jdbc,ObjectMapper mapper){this.jdbc=jdbc;this.mapper=mapper;}
    private final RowMapper<RuleView> row=(rs,n)->new RuleView((UUID)rs.getObject("id"),(UUID)rs.getObject("organization_id"),rs.getString("name"),rs.getString("description"),rs.getBoolean("enabled"),ConditionType.valueOf(rs.getString("condition_type")),rs.getInt("threshold"),rs.getInt("window_seconds"),rs.getInt("grouping_window_seconds"),readList(rs.getString("service_ids"),UUID.class),readList(rs.getString("environment_ids"),UUID.class),readList(rs.getString("event_types"),EventType.class),readList(rs.getString("severities"),EventSeverity.class),IncidentSeverity.valueOf(rs.getString("incident_severity")),(UUID)rs.getObject("escalation_policy_id"),(UUID)rs.getObject("created_by"),(UUID)rs.getObject("updated_by"),rs.getTimestamp("created_at").toInstant(),rs.getTimestamp("updated_at").toInstant());
    private static Timestamp ts(Instant t){return Timestamp.from(t);}
    private String json(Object value){try{return mapper.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalStateException(e);}}
    private <T> List<T> readList(String json,Class<T> type){try{return mapper.readerForListOf(type).readValue(json);}catch(Exception e){return List.of();}}
    private ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"ALERT_RULE_NOT_FOUND","Alert rule was not found");}
    private void validateScope(UUID org,RuleRequest r){
        Set<UUID> serviceIds=new HashSet<>(r.serviceIds()==null?List.of():r.serviceIds()); Set<UUID> envIds=new HashSet<>(r.environmentIds()==null?List.of():r.environmentIds());
        if(serviceIds.size()!=(r.serviceIds()==null?0:r.serviceIds().size())||envIds.size()!=(r.environmentIds()==null?0:r.environmentIds().size())) throw new ApiException(HttpStatus.BAD_REQUEST,"DUPLICATE_SCOPE","Rule scope contains duplicate IDs");
        for(UUID id:serviceIds) if(jdbc.queryForList("SELECT id FROM services WHERE organization_id=? AND id=?",UUID.class,org,id).isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_SERVICE_SCOPE","All selected services must belong to the active organization");
        for(UUID id:envIds) {
            List<UUID> owners=jdbc.queryForList("SELECT service_id FROM environments WHERE organization_id=? AND id=?",UUID.class,org,id);
            if(owners.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_ENVIRONMENT_SCOPE","All selected environments must belong to the active organization");
            if(!serviceIds.isEmpty()&&!serviceIds.contains(owners.getFirst())) throw new ApiException(HttpStatus.BAD_REQUEST,"CONFLICTING_SCOPE","Every selected environment must belong to a selected service");
        }
        if(r.conditionType()==ConditionType.ERROR_RATE_THRESHOLD&&r.threshold()>100) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_ERROR_RATE","Error rate threshold must be between 1 and 100 percent");
        if(r.conditionType()==ConditionType.REPEATED_FINGERPRINT&&r.threshold()<2) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_FINGERPRINT_THRESHOLD","Repeated fingerprint threshold must be at least 2");
        if(r.eventTypes()!=null&&new HashSet<>(r.eventTypes()).size()!=r.eventTypes().size()) throw new ApiException(HttpStatus.BAD_REQUEST,"DUPLICATE_CONDITION","Event types must be unique");
        if(r.severities()!=null&&new HashSet<>(r.severities()).size()!=r.severities().size()) throw new ApiException(HttpStatus.BAD_REQUEST,"DUPLICATE_CONDITION","Severities must be unique");
    }
    @Transactional public RuleView create(UUID org,UUID actor,RuleRequest request){validateScope(org,request);UUID id=UUID.randomUUID();Instant now=Instant.now();
        jdbc.update("INSERT INTO alert_rules(id,organization_id,name,description,enabled,condition_type,threshold,window_seconds,grouping_window_seconds,event_types,severities,incident_severity,created_by,updated_by,created_at,updated_at) VALUES(?,?,?,?,true,?,?,?, ?,?::jsonb,?::jsonb,?,?,?,?,?)",id,org,request.name().trim(),request.description(),request.conditionType().name(),request.threshold(),request.windowSeconds(),request.groupingWindowSeconds(),json(request.eventTypes()==null?List.of():request.eventTypes()),json(request.severities()==null?List.of():request.severities()),request.incidentSeverity().name(),actor,actor,ts(now),ts(now));
        replaceScope(org,id,request);return get(org,id);
    }
    private void replaceScope(UUID org,UUID id,RuleRequest r){jdbc.update("DELETE FROM alert_rule_services WHERE organization_id=? AND rule_id=?",org,id);jdbc.update("DELETE FROM alert_rule_environments WHERE organization_id=? AND rule_id=?",org,id);
        if(r.serviceIds()!=null) for(UUID service:r.serviceIds()) jdbc.update("INSERT INTO alert_rule_services(organization_id,rule_id,service_id) VALUES(?,?,?)",org,id,service);
        if(r.environmentIds()!=null) for(UUID env:r.environmentIds()){UUID service=jdbc.queryForObject("SELECT service_id FROM environments WHERE organization_id=? AND id=?",UUID.class,org,env);jdbc.update("INSERT INTO alert_rule_environments(organization_id,rule_id,service_id,environment_id) VALUES(?,?,?,?)",org,id,service,env);}
    }
    private String selected(String alias,String column){return "COALESCE((SELECT jsonb_agg(x."+column+" ORDER BY x."+column+") FROM "+alias+" x WHERE x.organization_id=r.organization_id AND x.rule_id=r.id),'[]'::jsonb)::text";}
    private String select(){return "SELECT r.*,"+selected("alert_rule_services","service_id")+" AS service_ids,"+selected("alert_rule_environments","environment_id")+" AS environment_ids FROM alert_rules r";}
    @Transactional(readOnly=true) public List<RuleView> list(UUID org){return jdbc.query(select()+" WHERE r.organization_id=? ORDER BY r.updated_at DESC,r.id",row,org);}
    @Transactional(readOnly=true) public RuleView get(UUID org,UUID id){return jdbc.query(select()+" WHERE r.organization_id=? AND r.id=?",row,org,id).stream().findFirst().orElseThrow(this::missing);}
    @Transactional public RuleView update(UUID org,UUID actor,UUID id,RuleRequest request){get(org,id);validateScope(org,request);Instant now=Instant.now();jdbc.update("UPDATE alert_rules SET name=?,description=?,condition_type=?,threshold=?,window_seconds=?,grouping_window_seconds=?,event_types=?::jsonb,severities=?::jsonb,incident_severity=?,updated_by=?,updated_at=? WHERE organization_id=? AND id=?",request.name().trim(),request.description(),request.conditionType().name(),request.threshold(),request.windowSeconds(),request.groupingWindowSeconds(),json(request.eventTypes()==null?List.of():request.eventTypes()),json(request.severities()==null?List.of():request.severities()),request.incidentSeverity().name(),actor,ts(now),org,id);replaceScope(org,id,request);return get(org,id);}
    @Transactional public RuleView setEnabled(UUID org,UUID actor,UUID id,boolean enabled){get(org,id);jdbc.update("UPDATE alert_rules SET enabled=?,updated_by=?,updated_at=? WHERE organization_id=? AND id=?",enabled,actor,ts(Instant.now()),org,id);return get(org,id);}
    @Transactional public void delete(UUID org,UUID id){if(jdbc.update("DELETE FROM alert_rules WHERE organization_id=? AND id=?",org,id)==0)throw missing();}
    @Transactional public RuleView associatePolicy(UUID org,UUID actor,UUID id,UUID policyId){get(org,id);if(policyId!=null&&jdbc.queryForList("SELECT id FROM escalation_policies WHERE organization_id=? AND id=? AND enabled",UUID.class,org,policyId).isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_ESCALATION_POLICY","Select an enabled policy in the active organization");jdbc.update("UPDATE alert_rules SET escalation_policy_id=?,updated_by=?,updated_at=now() WHERE organization_id=? AND id=?",policyId,actor,org,id);return get(org,id);}
}
