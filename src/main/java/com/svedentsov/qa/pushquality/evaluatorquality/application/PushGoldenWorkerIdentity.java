package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.springframework.stereotype.Component;
import java.util.UUID;

/** One process identity shared by admission and the scheduler; never supplied by a browser. */
@Component
public final class PushGoldenWorkerIdentity {
    private final String value="native-golden-"+UUID.randomUUID();
    public String value() { return value; }
}
