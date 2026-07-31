package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageSignal;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageSignalRequest;

/**
 * Internal algorithm boundary for an advisory semantic language pre-signal.
 *
 * <p>This port is not a platform agent and does not own semantic findings.</p>
 */
@FunctionalInterface
public interface PushLanguageSignalPort {

    LanguageSignal analyze(LanguageSignalRequest request);
}
