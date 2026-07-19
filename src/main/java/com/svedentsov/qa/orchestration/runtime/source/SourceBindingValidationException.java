package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;

/** Typed, user-safe validation failure raised before a binding write reaches PostgreSQL. */
public final class SourceBindingValidationException extends IllegalArgumentException {

    public enum Code {
        ALIAS_BLANK("Source alias must not be blank when provided."),
        ALIAS_TOO_LONG("Source alias exceeds 1024 characters."),
        ACTOR_ID_TOO_LONG("Source binding actor id exceeds 255 characters."),
        BRANCH_NOT_IN_SESSION("Source binding branch does not belong to the selected session."),
        TURN_NOT_IN_SESSION("Source binding turn does not belong to the selected session."),
        TURN_BINDING_CONFLICT("The accepted turn is already pinned to a different source selection.");

        private final String publicMessage;

        Code(String publicMessage) {
            this.publicMessage = publicMessage;
        }

        public String publicMessage() {
            return publicMessage;
        }
    }

    private final Code code;

    public SourceBindingValidationException(Code code) {
        super(Objects.requireNonNull(code, "code").publicMessage());
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
