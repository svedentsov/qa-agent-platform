package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.api.dto.IssueSearchRequest;
import com.svedentsov.qa.issues.domain.entity.Issue;
import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.relational.core.query.Criteria;
import org.springframework.data.relational.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис поиска и фильтрации задач.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IssueSearchService {

    private final IssueRepository IssueRepository;
    private final R2dbcEntityTemplate r2dbcTemplate;

    /**
     * Подсчет задач по фильтрам.
     */
    public Mono<Long> countIssues(IssueSearchRequest request) {
        Criteria criteria = Criteria.empty();

        if (request.getProjectId() != null) {
            criteria = criteria.and("project_id").is(request.getProjectId());
        }
        if (request.getStatus() != null && !request.getStatus().isEmpty()) {
            criteria = criteria.and("status").in(request.getStatus());
        } else {
            criteria = criteria.and("status").notIn("ARCHIVED");
        }
        if (request.getPriority() != null && !request.getPriority().isEmpty()) {
            criteria = criteria.and("priority").in(request.getPriority());
        }
        if (request.getType() != null && !request.getType().isEmpty()) {
            criteria = criteria.and("type").in(request.getType());
        }
        if (request.getSeverity() != null && !request.getSeverity().isEmpty()) {
            criteria = criteria.and("severity").in(request.getSeverity());
        }
        if (request.getAssigneeId() != null) {
            criteria = criteria.and("assignee_id").is(request.getAssigneeId());
        }
        if (request.getAssigneeType() != null && !request.getAssigneeType().isBlank()) {
            criteria = criteria.and("assignee_type").is(request.getAssigneeType());
        }
        if (request.getReporterId() != null) {
            criteria = criteria.and("reporter_id").is(request.getReporterId());
        }
        if (request.getSearchText() != null && !request.getSearchText().isBlank()) {
            Criteria textCriteria = Criteria.where("title").like("%" + request.getSearchText() + "%")
                    .or("description").like("%" + request.getSearchText() + "%");
            criteria = criteria.and(textCriteria);
        }

        Query query = Query.query(criteria);

        return r2dbcTemplate.count(query, Issue.class);
    }

    /**
     * Поиск задач по фильтрам с пагинацией.
     */
    public Flux<Issue> searchIssues(IssueSearchRequest request, Pageable pageable) {
        Criteria criteria = Criteria.empty();

        if (request.getProjectId() != null) {
            criteria = criteria.and("project_id").is(request.getProjectId());
        }
        if (request.getStatus() != null && !request.getStatus().isEmpty()) {
            criteria = criteria.and("status").in(request.getStatus());
        } else {
            criteria = criteria.and("status").notIn("ARCHIVED");
        }
        if (request.getPriority() != null && !request.getPriority().isEmpty()) {
            criteria = criteria.and("priority").in(request.getPriority());
        }
        if (request.getType() != null && !request.getType().isEmpty()) {
            criteria = criteria.and("type").in(request.getType());
        }
        if (request.getSeverity() != null && !request.getSeverity().isEmpty()) {
            criteria = criteria.and("severity").in(request.getSeverity());
        }
        if (request.getAssigneeId() != null) {
            criteria = criteria.and("assignee_id").is(request.getAssigneeId());
        }
        if (request.getAssigneeType() != null && !request.getAssigneeType().isBlank()) {
            criteria = criteria.and("assignee_type").is(request.getAssigneeType());
        }
        if (request.getReporterId() != null) {
            criteria = criteria.and("reporter_id").is(request.getReporterId());
        }
        if (request.getSearchText() != null && !request.getSearchText().isBlank()) {
            Criteria textCriteria = Criteria.where("title").like("%" + request.getSearchText() + "%")
                    .or("description").like("%" + request.getSearchText() + "%");
            criteria = criteria.and(textCriteria);
        }

        Query query = Query.query(criteria).with(pageable);

        return r2dbcTemplate.select(query, Issue.class)
                .doOnSubscribe(s -> log.debug("Поиск задач по запросу: {}", request));
    }

    /**
     * Поиск задач назначенных на агент.
     */
    public Flux<Issue> findIssuesForAgent(String agentType) {
        return IssueRepository.findByAssigneeTypeAndStatus("AGENT", "OPEN", 100);
    }

    /**
     * Поиск просроченных задач.
     */
    public Flux<Issue> findOverdueIssues(UUID projectId) {
        return IssueRepository.findOverdueIssues(projectId);
    }
}
