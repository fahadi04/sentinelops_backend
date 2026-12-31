package com.sentinelops.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class AiWorkerConfiguration {
    @Bean("aiAnalysisExecutor")
    ThreadPoolTaskExecutor aiAnalysisExecutor(@Value("${sentinelops.ai.max-concurrent-jobs:2}") int configuredConcurrency) {
        int concurrency=Math.max(1,Math.min(16,configuredConcurrency));
        ThreadPoolTaskExecutor executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(concurrency);executor.setMaxPoolSize(concurrency);executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("sentinelops-ai-");executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(45);return executor;
    }
}
