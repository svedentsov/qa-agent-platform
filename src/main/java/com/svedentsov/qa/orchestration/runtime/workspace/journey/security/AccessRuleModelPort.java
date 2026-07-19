package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import reactor.core.publisher.Mono;

/** Адаптер существующего извлечения RBAC/ACL к строгой модели правил и гипотез. */
public interface AccessRuleModelPort {

    Mono<SecurityJourneyContracts.AccessRuleModel> analyze(
        SecurityJourneyContracts.DataScope scope,
        SecurityJourneyContracts.AuthoritativeSourceBundle sources
    );
}
