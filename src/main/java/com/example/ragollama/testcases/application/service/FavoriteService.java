package com.example.ragollama.testcases.application.service;

import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.FavoriteResponse;
import com.example.ragollama.testcases.domain.entity.TestCaseFavorite;
import com.example.ragollama.testcases.domain.repository.TestCaseFavoriteRepository;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис для управления избранными тест-кейсами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FavoriteService {

    private final TestCaseFavoriteRepository favoriteRepository;
    private final TestCaseRepository testCaseRepository;

    @Transactional
    public Mono<FavoriteResponse> addToFavorites(UUID testCaseId, String userId) {
        return favoriteRepository.existsByTestCaseIdAndUserId(testCaseId, userId)
                .flatMap(exists -> {
                    if (exists) {
                        return favoriteRepository.findByTestCaseIdAndUserId(testCaseId, userId);
                    }
                    TestCaseFavorite favorite = TestCaseFavorite.builder()
                            .testCaseId(testCaseId)
                            .userId(userId)
                            .build();
                    return favoriteRepository.save(favorite);
                })
                .flatMap(favorite -> getFavoriteResponse(favorite, testCaseId));
    }

    @Transactional
    public Mono<Void> removeFromFavorites(UUID testCaseId, String userId) {
        return favoriteRepository.deleteByTestCaseIdAndUserId(testCaseId, userId).then();
    }

    public Flux<FavoriteResponse> getUserFavorites(String userId) {
        return favoriteRepository.findByUserId(userId)
                .flatMap(favorite -> getFavoriteResponse(favorite, favorite.getTestCaseId()));
    }

    public Flux<FavoriteResponse> getUserFavoritesInProject(UUID projectId, String userId) {
        return favoriteRepository.findByUserIdAndProjectId(userId, projectId)
                .flatMap(favorite -> getFavoriteResponse(favorite, favorite.getTestCaseId()));
    }

    public Mono<Boolean> isFavorite(UUID testCaseId, String userId) {
        return favoriteRepository.existsByTestCaseIdAndUserId(testCaseId, userId);
    }

    private Mono<FavoriteResponse> getFavoriteResponse(TestCaseFavorite favorite, UUID testCaseId) {
        return testCaseRepository.findById(testCaseId)
                .map(tc -> new FavoriteResponse(
                        favorite.getId(),
                        favorite.getTestCaseId(),
                        tc.getTitle(),
                        favorite.getUserId(),
                        favorite.getCreatedAt()
                ));
    }
}