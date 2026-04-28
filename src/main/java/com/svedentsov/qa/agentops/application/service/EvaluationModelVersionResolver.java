package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EvaluationModelVersionResolver {

    private final AgentOpsEvaluationModelVersionRepository versionRepository;

    @Value("${agentops.support-quality.default-metric-profile:support-eval}")
    private String supportQualityMetricProfile;

    public Mono<AgentOpsEvaluationModelVersion> resolvePublished(UUID requestedVersionId, UUID projectId) {
        if (requestedVersionId != null) {
            return versionRepository.findById(requestedVersionId)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + requestedVersionId)));
        }
        return versionRepository.findDefaultPublished(projectId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Опубликованная версия модели оценки не настроена")));
    }

    public Mono<AgentOpsEvaluationModelVersion> resolveSupportQuality(UUID requestedVersionId, UUID projectId) {
        if (requestedVersionId != null) {
            return versionRepository.findById(requestedVersionId)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + requestedVersionId)));
        }
        return versionRepository.findDefaultPublishedByMetricProfile(projectId, supportQualityMetricProfile)
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Опубликованная версия модели оценки качества поддержки не настроена для профиля: "
                                + supportQualityMetricProfile
                )));
    }
}
