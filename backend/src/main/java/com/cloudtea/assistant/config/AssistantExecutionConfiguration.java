package com.cloudtea.assistant.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class AssistantExecutionConfiguration {
    @Bean("assistantExecutor")
    ThreadPoolTaskExecutor assistantExecutor(AiProperties properties){
        int size=properties.worker().chatConcurrency();
        ThreadPoolTaskExecutor executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(size);executor.setMaxPoolSize(size);executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("assistant-worker-");executor.setWaitForTasksToCompleteOnShutdown(true);executor.setAwaitTerminationSeconds(25);
        executor.initialize();return executor;
    }
}
