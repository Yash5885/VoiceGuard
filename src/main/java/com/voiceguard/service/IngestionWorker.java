package com.voiceguard.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name="voiceguard.ingestion.worker-enabled", havingValue="true", matchIfMissing=false)
public class IngestionWorker {
    private static final Logger log = LoggerFactory.getLogger(IngestionWorker.class);
    private final IngestionService ingestion;
    public IngestionWorker(IngestionService ingestion) { this.ingestion = ingestion; }
    @Scheduled(fixedDelayString="${voiceguard.ingestion.poll-ms:500}", initialDelay=1000)
    public void poll() {
        try {
            // Bounded drain; each job is its own transaction.
            for(int i=0;i<20;i++) if(!ingestion.processOne()) break;
        } catch (RuntimeException ex) {
            log.warn("Ingestion poll unavailable; pending jobs retained ({}).", ex.getClass().getSimpleName());
        }
    }
}
