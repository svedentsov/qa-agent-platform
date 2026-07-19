package com.svedentsov.qa.orchestration.runtime.state;

/** Closed transition vocabulary for deterministic replay and exhaustive validation. */
public sealed interface RuntimeTransition {
    record StartPlanning() implements RuntimeTransition { }
    record BeginExecution() implements RuntimeTransition { }
    record RecordObservation(boolean capabilityCall) implements RuntimeTransition { }
    record AwaitApproval() implements RuntimeTransition { }
    record ResumeApproval() implements RuntimeTransition { }
    record Finish(RuntimeTerminalOutcome outcome) implements RuntimeTransition {
        public Finish {
            if (outcome == null) throw new IllegalArgumentException("terminal outcome is required");
        }
    }
}
