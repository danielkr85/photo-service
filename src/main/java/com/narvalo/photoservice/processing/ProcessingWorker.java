package com.narvalo.photoservice.processing;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * Polls the job queue and runs up to {@code app.processing.workers} jobs at once on virtual threads. Several
 * instances can run side by side: claiming uses {@code SKIP LOCKED}.
 */
@Slf4j
@Component
public class ProcessingWorker {

    private final JobService jobService;
    private final MediaProcessor processor;
    private final ProcessingProperties properties;
    private final Semaphore slots;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public ProcessingWorker(JobService jobService, MediaProcessor processor, ProcessingProperties properties) {
        this.jobService = jobService;
        this.processor = processor;
        this.properties = properties;
        this.slots = new Semaphore(properties.workers());
    }

    /** Videos processed before hover previews existed get one, in the background, after startup. */
    @EventListener(ApplicationReadyEvent.class)
    public void queueMissingClips() {
        if (!properties.enabled()) {
            return;
        }
        try {
            jobService.queueMissingClips();
        } catch (RuntimeException e) {
            log.warn("Could not queue hover previews: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${app.processing.poll-interval:PT2S}")
    public void poll() {
        if (!properties.enabled()) {
            return;
        }
        int free = slots.availablePermits();
        if (free == 0) {
            return;
        }
        List<Long> claimed;
        try {
            claimed = jobService.claim(free);
        } catch (RuntimeException e) {
            log.warn("Could not claim processing jobs: {}", e.getMessage());
            return;
        }
        for (Long jobId : claimed) {
            slots.acquireUninterruptibly();
            executor.submit(() -> {
                try {
                    processor.run(jobId);
                } finally {
                    slots.release();
                }
            });
        }
    }

    /**
     * Runs every runnable job on the calling thread until the queue is empty (tests and admin tools).
     *
     * @return the number of jobs run
     */
    public int drain() {
        int count = 0;
        for (List<Long> batch = jobService.claim(1); !batch.isEmpty(); batch = jobService.claim(1)) {
            batch.forEach(processor::run);
            count += batch.size();
        }
        return count;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
