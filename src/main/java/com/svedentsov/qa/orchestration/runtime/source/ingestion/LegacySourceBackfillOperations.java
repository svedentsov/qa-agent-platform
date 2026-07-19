package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import reactor.core.publisher.Mono;

/**
 * Stable operations boundary exposed to the runtime API.
 *
 * <p>The runtime deliberately knows nothing about advisory locks, batches or the
 * concrete legacy backfill implementation.</p>
 */
public interface LegacySourceBackfillOperations {

    Mono<LegacySourceBackfillExecution> triggerStartup();

    Mono<LegacySourceBackfillExecution> triggerManual();

    Mono<LegacySourceBackfillDiagnostics> status();
}
