package com.thinkxecai.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "asyncEventExecutor")
    public Executor asyncEventExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("async-event-");
        executor.initialize();
        return executor;
    }

    /**
     * Runs benchmark imports (ADR 077), one at a time, on a thread of their own: an import embeds every document of a
     * release and takes minutes, which must not hold a thread that agent runs use.
     */
    @Bean(name = "benchmarkImportExecutor")
    public Executor benchmarkImportExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setThreadNamePrefix("benchmark-import-");
        executor.initialize();
        return executor;
    }

    /**
     * Runs retrieval-only evaluation runs (ADR 079), one at a time, on a thread of their own: a run embeds every
     * chosen question and takes minutes, which must not hold a thread that agent runs or imports use.
     */
    @Bean(name = "evalRunExecutor")
    public Executor evalRunExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setThreadNamePrefix("eval-run-");
        executor.initialize();
        return executor;
    }

}
