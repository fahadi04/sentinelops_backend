package com.sentinelops.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name="sentinelops.ai.retention.enabled",havingValue="true",matchIfMissing=true)
public class AiRetentionScheduler {
    private final JdbcTemplate jdbc;private final int retentionDays;
    public AiRetentionScheduler(JdbcTemplate jdbc,@Value("${sentinelops.ai.retention-days:90}") int retentionDays){this.jdbc=jdbc;this.retentionDays=Math.max(0,Math.min(3650,retentionDays));}
    @Scheduled(cron="${sentinelops.ai.retention-cron:0 30 3 * * *}")
    @Transactional
    public void purgeExpiredData(){
        if(retentionDays==0)return;
        jdbc.update("DELETE FROM ai_conversations WHERE updated_at < now() - make_interval(days => ?)",retentionDays);
        jdbc.update("DELETE FROM ai_analyses WHERE created_at < now() - make_interval(days => ?) AND status IN ('COMPLETED','FAILED','CANCELLED')",retentionDays);
        jdbc.update("DELETE FROM ai_usage_records WHERE created_at < now() - make_interval(days => ?)",retentionDays);
    }
}
