package com.sentinelops.analytics;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SlaScheduler {
    private final SlaEvaluationService service;
    public SlaScheduler(SlaEvaluationService service){this.service=service;}
    @Scheduled(fixedDelayString="${sentinelops.sla.poll-interval-ms:15000}") public void poll(){service.poll();}
}
