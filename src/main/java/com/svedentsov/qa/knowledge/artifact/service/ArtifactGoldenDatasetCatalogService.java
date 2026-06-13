package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenDatasetDto;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ArtifactGoldenDatasetCatalogService {

    private static final String RESOURCE_PATH = "knowledge/artifact/golden-datasets.json";

    private final ObjectMapper objectMapper;

    public Flux<ArtifactGoldenDatasetDto> listDatasets() {
        return Mono.fromCallable(this::loadDatasets)
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(Flux::fromIterable);
    }

    public List<ArtifactGoldenDatasetDto> loadDatasets() {
        try {
            ClassPathResource resource = new ClassPathResource(RESOURCE_PATH);
            return objectMapper.readValue(resource.getInputStream(), new TypeReference<>() {
            });
        } catch (IOException e) {
            return List.of();
        }
    }
}
