package com.sentinelops.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="sentinel.alerts.scheduling.enabled",havingValue="true",matchIfMissing=true)
public class EscalationScheduler {
    private final EscalationEngine engine;
    public EscalationScheduler(EscalationEngine engine){this.engine=engine;}
    @Scheduled(fixedDelayString="${sentinel.escalations.poll-delay-ms:1000}") public void poll(){engine.poll();}
}
