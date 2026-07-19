package com.svedentsov.qa.orchestration.runtime.evidence;

/** How an evidence excerpt was obtained before it was supplied to the runtime. */
public enum EvidenceRetrievalMethod {
    RAW,
    FTS,
    VECTOR,
    SOURCE_READ,
    SOURCE_SEARCH,
    CHILD
}
