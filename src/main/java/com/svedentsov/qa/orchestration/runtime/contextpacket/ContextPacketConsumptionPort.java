package com.svedentsov.qa.orchestration.runtime.contextpacket;

import reactor.core.publisher.Mono;

/** Durable replay-protection boundary. */
interface ContextPacketConsumptionPort {
    Mono<Void> claim(ContextPacketConsumptionClaim claim);
}
