package com.ashutosh.core_service.service;

import com.ashutosh.core_service.repository.jpa.ProcessedMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProcessedMessageCleanupTask {

    private final ProcessedMessageRepository processedMessageRepository;

    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void purgeExpiredIdempotencyRecords() {
        Instant cutoff = Instant.now().minus(7, ChronoUnit.DAYS);
        int deleted = processedMessageRepository.deleteByCreatedAtBefore(cutoff);
        if (deleted > 0) {
            log.info("[ProcessedMessageCleanupTask] Purged {} idempotency records older than {}", deleted, cutoff);
        } else {
            log.debug("[ProcessedMessageCleanupTask] No expired idempotency records before {}", cutoff);
        }
    }
}
