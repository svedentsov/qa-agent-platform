package com.svedentsov.qa.web.domain.repository;

import com.svedentsov.qa.web.domain.model.FileMetadata;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.UUID;

@Repository
public interface FileMetadataRepository extends ReactiveCrudRepository<FileMetadata, UUID> {

    Mono<FileMetadata> findFirstByUserNameAndFileNameOrderByCreatedAtDesc(String userName, String fileName);

    @Query("SELECT COUNT(*) FROM file_metadata WHERE user_name = :userName AND file_name ILIKE :query")
    Mono<Long> countByUserNameWithFilter(String userName, String query);

    Flux<FileMetadata> findByUserNameOrderByCreatedAtDesc(String userName);

    Flux<FileMetadata> findAllByOrderByCreatedAtDesc();

    @Query("SELECT * FROM file_metadata WHERE space_id IS NOT NULL ORDER BY created_at DESC")
    Flux<FileMetadata> findAllWithSpaceIdOrderByCreatedAtDesc();

    Flux<FileMetadata> findBySpaceIdOrderByCreatedAtDesc(UUID spaceId);

    Mono<Void> deleteAllByIdIn(Collection<UUID> ids);

    Flux<FileMetadata> findByProjectId(UUID projectId);

    @Modifying
    @Query("UPDATE file_metadata SET space_id = :spaceId, updated_at = NOW() WHERE id = :id")
    Mono<Integer> updateSpaceId(@Param("id") UUID id, @Param("spaceId") UUID spaceId);

}
