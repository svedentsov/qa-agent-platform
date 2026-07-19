package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Проверяет серверные подписи людей; строки из запроса сами по себе полномочий не дают. */
public interface HumanApprovalVerifier {

    Mono<VerifiedHumanApproval> verify(PromotionApprovalClaim claim);
}
