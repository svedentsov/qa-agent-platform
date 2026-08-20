package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.CreateCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.CancelCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.RetryCommand;
import reactor.core.publisher.Mono;

/**
 * User-command boundary for creating and retrying immutable row revisions.
 */
public interface PushRowEvaluationCommandPort {

    Mono<Resource> findReplay(ReplayQuery query);

    Mono<Resource> create(CreateCommand command);

    Mono<Resource> retry(RetryCommand command);

    Mono<Resource> cancel(CancelCommand command);
}
