package com.example.ragollama.ingestion.domain;

import com.example.ragollama.ingestion.domain.model.DocumentJob;
import com.example.ragollama.ingestion.domain.model.JobStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentJobService {

    private final DocumentJobRepository jobRepository;

    @Transactional
    public Mono<List<DocumentJob>> claimNextPendingJobBatch(int batchSize) {
        return jobRepository.claimJobs(batchSize)
                .collectList()
                .doOnNext(jobs -> {
                    if (!jobs.isEmpty()) {
                        log.info("Атомарно захвачен пакет из {} задач. IDs: {}",
                                jobs.size(),
                                jobs.stream().map(DocumentJob::getId).toList());
                    }
                });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> markBatchAsCompleted(List<UUID> jobIds) {
        if (jobIds.isEmpty()) {
            return Mono.empty();
        }
        return jobRepository.updateStatusForIds(jobIds, JobStatus.COMPLETED)
                .doOnSuccess(count -> log.info("Пакет из {} задач успешно завершен.", jobIds.size()))
                .then();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> markAsFailed(UUID jobId, String message) {
        return jobRepository.findById(jobId)
                .doOnNext(job -> {
                    log.error("Задача {} провалена. Причина: {}", jobId, message);
                    job.markAsFailed(message);
                })
                .flatMap(jobRepository::save)
                .then();
    }
}
