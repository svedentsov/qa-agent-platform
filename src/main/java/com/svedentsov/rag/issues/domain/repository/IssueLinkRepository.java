package com.svedentsov.rag.issues.domain.repository;

import com.svedentsov.rag.issues.domain.entity.IssueLink;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface IssueLinkRepository extends R2dbcRepository<IssueLink, UUID> {

    Flux<IssueLink> findAllBySourceIssueId(UUID sourceIssueId);

    Flux<IssueLink> findAllByTargetIssueId(UUID targetIssueId);

    @Query("SELECT * FROM Issue_links WHERE source_Issue_id = :IssueId OR target_Issue_id = :IssueId")
    Flux<IssueLink> findBySourceIssueIdOrTargetIssueId(@Param("IssueId") UUID IssueId);

    Flux<IssueLink> findAllBySourceIssueIdAndLinkType(UUID sourceIssueId, IssueLink.IssueLinkType linkType);

    Flux<IssueLink> findAllByTargetIssueIdAndLinkType(UUID targetIssueId, IssueLink.IssueLinkType linkType);
}
