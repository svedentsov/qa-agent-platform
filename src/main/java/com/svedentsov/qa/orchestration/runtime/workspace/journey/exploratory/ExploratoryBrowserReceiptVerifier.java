package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/** Проверяет подпись и авторитетность квитанций изолированного браузерного сервера. */
public interface ExploratoryBrowserReceiptVerifier {
    Mono<VerifiedSessionReceipt> verifyOpen(OpenSessionRequest request, BrowserSessionClaim claim);

    Mono<VerifiedActionReceipt> verifyAction(PerformActionRequest request, BrowserActionClaim claim);

    Mono<VerifiedSessionClosedReceipt> verifyClose(
        CloseSessionRequest request,
        BrowserSessionClosedClaim claim
    );
}
