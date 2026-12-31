package com.sentinelops.notification;

import com.sentinelops.common.ApiException;
import com.sentinelops.notification.EscalationDtos.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class EscalationPolicyService {
    private final JdbcTemplate jdbc;
    public EscalationPolicyService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"ESCALATION_POLICY_NOT_FOUND","Escalation policy was not found");}
    private Timestamp ts(Instant t){return Timestamp.from(t);}
    private final org.springframework.jdbc.core.RowMapper<PolicyView> mapper=(r,n)->new PolicyView((UUID)r.getObject("id"),(UUID)r.getObject("organization_id"),r.getString("name"),r.getString("description"),(UUID)r.getObject("service_id"),r.getBoolean("enabled"),r.getBoolean("is_default"),r.getBoolean("repeat_enabled"),r.getInt("max_attempts"),steps((UUID)r.getObject("organization_id"),(UUID)r.getObject("id")),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());
    private List<StepView> steps(UUID org,UUID id){return jdbc.query("SELECT x.id,x.step_order,x.delay_seconds,x.target_user_id,u.name,u.email FROM escalation_policy_steps x JOIN users u ON u.id=x.target_user_id WHERE x.organization_id=? AND x.policy_id=? ORDER BY x.step_order",(r,n)->new StepView((UUID)r.getObject(1),r.getInt(2),r.getInt(3),(UUID)r.getObject(4),r.getString(5),r.getString(6)),org,id);}
    @Transactional(readOnly=true) public List<PolicyView> list(UUID org){return jdbc.query("SELECT * FROM escalation_policies WHERE organization_id=? ORDER BY is_default DESC,name",mapper,org);}
    @Transactional(readOnly=true) public PolicyView get(UUID org,UUID id){return jdbc.query("SELECT * FROM escalation_policies WHERE organization_id=? AND id=?",mapper,org,id).stream().findFirst().orElseThrow(this::missing);}
    private void validate(UUID org,PolicyRequest r){if(r.steps()==null||r.steps().isEmpty()||r.steps().size()>20)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_ESCALATION_STEPS","Provide between 1 and 20 escalation steps");if(r.steps().getFirst().delaySeconds()!=0)throw new ApiException(HttpStatus.BAD_REQUEST,"FIRST_STEP_MUST_BE_IMMEDIATE","The first escalation step must have zero delay");if(r.serviceId()!=null&&jdbc.queryForList("SELECT 1 FROM services WHERE organization_id=? AND id=?",Integer.class,org,r.serviceId()).isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_SERVICE","Service must belong to this organization");Set<UUID> users=new HashSet<>();for(StepRequest s:r.steps()){if(!users.add(s.userId()))throw new ApiException(HttpStatus.BAD_REQUEST,"DUPLICATE_ESCALATION_TARGET","A user may appear only once in a policy");if(jdbc.queryForList("SELECT 1 FROM organization_memberships m JOIN users u ON u.id=m.user_id WHERE m.organization_id=? AND m.user_id=? AND m.status='ACTIVE' AND u.status='ACTIVE'",Integer.class,org,s.userId()).isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_ESCALATION_TARGET","Every target must be an active organization member");}}
    @Transactional public PolicyView create(UUID org,UUID actor,PolicyRequest r){validate(org,r);UUID id=UUID.randomUUID();Instant now=Instant.now();jdbc.update("INSERT INTO escalation_policies(id,organization_id,service_id,name,description,enabled,is_default,repeat_enabled,max_attempts,created_by,updated_by,created_at,updated_at) VALUES(?,?,?,?,?,true,?,?,?,?,?,?,?)",id,org,r.serviceId(),r.name().trim(),r.description(),r.defaultPolicy(),r.repeatEnabled(),r.maxAttempts(),actor,actor,ts(now),ts(now));replaceSteps(org,id,r.steps(),now);return get(org,id);}
    @Transactional public PolicyView update(UUID org,UUID actor,UUID id,PolicyRequest r){get(org,id);validate(org,r);Instant now=Instant.now();jdbc.update("UPDATE escalation_policies SET service_id=?,name=?,description=?,is_default=?,repeat_enabled=?,max_attempts=?,updated_by=?,updated_at=? WHERE organization_id=? AND id=?",r.serviceId(),r.name().trim(),r.description(),r.defaultPolicy(),r.repeatEnabled(),r.maxAttempts(),actor,ts(now),org,id);replaceSteps(org,id,r.steps(),now);return get(org,id);}
    private void replaceSteps(UUID org,UUID policy,List<StepRequest> steps,Instant now){jdbc.update("DELETE FROM escalation_policy_steps WHERE organization_id=? AND policy_id=?",org,policy);int order=1;for(StepRequest step:steps)jdbc.update("INSERT INTO escalation_policy_steps(id,organization_id,policy_id,step_order,delay_seconds,target_user_id,created_at) VALUES(?,?,?,?,?,?,?)",UUID.randomUUID(),org,policy,order++,step.delaySeconds(),step.userId(),ts(now));}
    @Transactional public PolicyView enable(UUID org,UUID id,boolean on){get(org,id);jdbc.update("UPDATE escalation_policies SET enabled=?,updated_at=? WHERE organization_id=? AND id=?",on,ts(Instant.now()),org,id);return get(org,id);}
    @Transactional public void delete(UUID org,UUID id){if(jdbc.update("DELETE FROM escalation_policies WHERE organization_id=? AND id=?",org,id)==0)throw missing();}
}
