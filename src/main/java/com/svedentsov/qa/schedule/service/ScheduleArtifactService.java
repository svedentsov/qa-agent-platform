package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.JobExecutionArtifact;
import com.svedentsov.qa.schedule.repository.JobExecutionArtifactRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;

@Service
public class ScheduleArtifactService {

    private final JobExecutionArtifactRepository repository;
    private final Clock clock;

    public ScheduleArtifactService(JobExecutionArtifactRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public Mono<JobExecutionArtifact> registerArtifact(Long executionId,
                                                       String fileName,
                                                       String contentType,
                                                       Long sizeBytes,
                                                       String storageUri,
                                                       String checksum) {
        if (executionId == null || fileName == null || fileName.isBlank()) {
            return Mono.empty();
        }
        JobExecutionArtifact artifact = new JobExecutionArtifact();
        artifact.setJobExecutionId(executionId);
        artifact.setFileName(fileName);
        artifact.setContentType(contentType);
        artifact.setSizeBytes(sizeBytes);
        artifact.setStorageUri(storageUri);
        artifact.setChecksum(checksum);
        artifact.setCreatedAt(clock.instant());
        return repository.save(artifact);
    }

    public Flux<JobExecutionArtifact> findArtifacts(Long executionId) {
        return repository.findAllByJobExecutionIdOrderByCreatedAtAsc(executionId);
    }
}
