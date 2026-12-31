package com.sentinelops.ai;

import com.sentinelops.ai.AiDtos.UsageView;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
public class AiUsageService {
    private final JdbcTemplate jdbc;private final long dailyLimit;private final int concurrentLimit;private final int contextLimit;
    public AiUsageService(JdbcTemplate jdbc,@Value("${sentinelops.ai.max-requests-per-organization-per-day:100}") long dailyLimit,@Value("${sentinelops.ai.max-concurrent-jobs:2}") int concurrentLimit,@Value("${sentinelops.ai.max-context-characters:12000}") int contextLimit){this.jdbc=jdbc;this.dailyLimit=dailyLimit;this.concurrentLimit=concurrentLimit;this.contextLimit=contextLimit;}
    @Transactional(readOnly=true)
    public UsageView get(UUID organizationId) {
        return jdbc.queryForObject("""
                SELECT count(*) total,
                       count(*) FILTER(WHERE status='SUCCEEDED') succeeded,
                       count(*) FILTER(WHERE status='FAILED') failed,
                       COALESCE(sum(input_tokens),0) input_tokens,
                       COALESCE(sum(output_tokens),0) output_tokens,
                       COALESCE(sum(total_tokens),0) total_tokens,
                       count(*) FILTER(WHERE created_at>=date_trunc('day',now())) today
                FROM ai_usage_records WHERE organization_id=?
                """,(r,n)->new UsageView(r.getLong("total"),r.getLong("succeeded"),r.getLong("failed"),r.getLong("input_tokens"),r.getLong("output_tokens"),r.getLong("total_tokens"),dailyLimit,r.getLong("today"),null,concurrentLimit,contextLimit),organizationId);
    }
}
