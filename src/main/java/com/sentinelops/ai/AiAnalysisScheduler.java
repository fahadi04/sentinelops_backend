package com.sentinelops.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

@Component
@ConditionalOnProperty(name="sentinelops.ai.worker.enabled",havingValue="true",matchIfMissing=true)
public class AiAnalysisScheduler {
    private final AiAnalysisService analyses;
    private final TaskExecutor executor;private final int concurrency;private final AtomicInteger inFlight=new AtomicInteger();
    public AiAnalysisScheduler(AiAnalysisService analyses,@Qualifier("aiAnalysisExecutor") TaskExecutor executor,@Value("${sentinelops.ai.max-concurrent-jobs:2}") int concurrency){this.analyses=analyses;this.executor=executor;this.concurrency=Math.max(1,Math.min(16,concurrency));}
    @Scheduled(fixedDelayString="${sentinelops.ai.poll-delay-ms:1000}") public void poll(){
        if(inFlight.incrementAndGet()>concurrency){inFlight.decrementAndGet();return;}
        try{executor.execute(()->{try{analyses.processOne();}finally{inFlight.decrementAndGet();}});}
        catch(RejectedExecutionException rejected){inFlight.decrementAndGet();}
    }
}
