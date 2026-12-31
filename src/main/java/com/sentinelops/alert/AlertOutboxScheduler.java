package com.sentinelops.alert;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="sentinel.alerts.scheduling.enabled", havingValue="true", matchIfMissing=true)
public class AlertOutboxScheduler {
    private final AlertOutboxWorker worker;
    public AlertOutboxScheduler(AlertOutboxWorker worker) { this.worker=worker; }
    @Scheduled(fixedDelayString="${sentinel.alerts.poll-delay-ms:1000}")
    public void poll() { worker.poll(); }
}
