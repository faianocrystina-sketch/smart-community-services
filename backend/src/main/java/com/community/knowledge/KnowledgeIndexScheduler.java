package com.community.knowledge;

import com.community.assistant.BackgroundJobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;

@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "app.ai.index-scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class KnowledgeIndexScheduler {
    private final KnowledgeRetrieval knowledge;
    private final BackgroundJobs jobs;

    public KnowledgeIndexScheduler(KnowledgeRetrieval knowledge, BackgroundJobs jobs) {
        this.knowledge = knowledge;
        this.jobs = jobs;
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 30000)
    public void tick() {
        if (knowledge.indexingConfigured()) jobs.run("knowledge-index", knowledge::indexPending);
    }
}
