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
public class NotificationService {
    private final JdbcTemplate jdbc;
    public NotificationService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private Timestamp ts(Instant t){return Timestamp.from(t);}
    private void defaults(UUID org,UUID user){jdbc.update("INSERT INTO notification_preferences(id,organization_id,user_id,updated_at) VALUES(?,?,?,?) ON CONFLICT(organization_id,user_id) DO NOTHING",UUID.randomUUID(),org,user,ts(Instant.now()));}
    @Transactional(readOnly=true) public Page<NotificationView> list(UUID org,UUID user,int page,int size){String from=" FROM notifications WHERE organization_id=? AND user_id=? AND in_app_visible=true ";Long total=jdbc.queryForObject("SELECT count(*)"+from,Long.class,org,user);var rows=jdbc.query("SELECT *"+from+" ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",(r,n)->new NotificationView((UUID)r.getObject("id"),(UUID)r.getObject("incident_id"),r.getString("event_type"),r.getString("title"),r.getString("body"),r.getTimestamp("read_at")!=null,r.getTimestamp("created_at").toInstant()),org,user,size,(long)page*size);long count=total==null?0:total;return new Page<>(rows,page,size,count,(int)Math.ceil(count/(double)size));}
    @Transactional(readOnly=true) public long unread(UUID org,UUID user){Long count=jdbc.queryForObject("SELECT count(*) FROM notifications WHERE organization_id=? AND user_id=? AND in_app_visible AND read_at IS NULL",Long.class,org,user);return count==null?0:count;}
    @Transactional public void read(UUID org,UUID user,UUID id){int n=jdbc.update("UPDATE notifications SET read_at=COALESCE(read_at,?) WHERE organization_id=? AND user_id=? AND id=? AND in_app_visible=true",ts(Instant.now()),org,user,id);if(n==0)throw new ApiException(HttpStatus.NOT_FOUND,"NOTIFICATION_NOT_FOUND","Notification was not found");}
    @Transactional public void readAll(UUID org,UUID user){jdbc.update("UPDATE notifications SET read_at=? WHERE organization_id=? AND user_id=? AND in_app_visible=true AND read_at IS NULL",ts(Instant.now()),org,user);}
    @Transactional public PreferenceView preferences(UUID org,UUID user){return preference(org,user);}
    private PreferenceView preference(UUID org,UUID user){defaults(org,user);return jdbc.queryForObject("SELECT * FROM notification_preferences WHERE organization_id=? AND user_id=?",(r,n)->new PreferenceView(r.getBoolean("in_app_enabled"),r.getBoolean("email_enabled"),r.getBoolean("incident_triggered"),r.getBoolean("assignment_changed"),r.getBoolean("escalation"),r.getBoolean("incident_resolved"),r.getBoolean("incident_reopened"),r.getBoolean("comments"),r.getTimestamp("updated_at").toInstant()),org,user);}
    @Transactional public PreferenceView updatePreferences(UUID org,UUID user,PreferenceRequest r){defaults(org,user);jdbc.update("UPDATE notification_preferences SET in_app_enabled=?,email_enabled=?,incident_triggered=?,assignment_changed=?,escalation=?,incident_resolved=?,incident_reopened=?,comments=?,updated_at=? WHERE organization_id=? AND user_id=?",r.inAppEnabled(),r.emailEnabled(),r.incidentTriggered(),r.assignmentChanged(),r.escalation(),r.incidentResolved(),r.incidentReopened(),r.comments(),ts(Instant.now()),org,user);return preference(org,user);}
    @Transactional public void notifyUser(UUID org,UUID user,UUID incident,String event,String title,String body,String key){if(user==null)return;defaults(org,user);var p=jdbc.queryForMap("SELECT * FROM notification_preferences WHERE organization_id=? AND user_id=?",org,user);boolean enabled=switch(event){case "INCIDENT_TRIGGERED"->(boolean)p.get("incident_triggered");case "ASSIGNED"->(boolean)p.get("assignment_changed");case "ESCALATED"->(boolean)p.get("escalation");case "RESOLVED"->(boolean)p.get("incident_resolved");case "REOPENED"->(boolean)p.get("incident_reopened");case "COMMENT"->(boolean)p.get("comments");default->true;};if(!enabled)return;boolean inApp=(boolean)p.get("in_app_enabled"),email=(boolean)p.get("email_enabled");if(!inApp&&!email)return;UUID notification=UUID.randomUUID();int inserted=jdbc.update("INSERT INTO notifications(id,organization_id,user_id,incident_id,event_type,title,body,idempotency_key,in_app_visible,created_at) VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(organization_id,user_id,idempotency_key) DO NOTHING",notification,org,user,incident,event,title,body,key,inApp,ts(Instant.now()));if(inserted==0)return;Instant now=Instant.now();if(inApp)jdbc.update("INSERT INTO notification_deliveries(id,organization_id,notification_id,channel,status,attempts,delivered_at,updated_at) VALUES(?,?,?,'IN_APP','SENT',1,?,?)",UUID.randomUUID(),org,notification,ts(now),ts(now));if(email)jdbc.update("INSERT INTO notification_deliveries(id,organization_id,notification_id,channel,status,attempts,provider_response,updated_at) VALUES(?,?,?,'EMAIL','SUPPRESSED',0,'No email provider is configured',?)",UUID.randomUUID(),org,notification,ts(now));}
}
