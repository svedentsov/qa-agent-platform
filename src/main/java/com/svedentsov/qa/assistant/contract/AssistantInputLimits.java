package com.svedentsov.qa.assistant.contract;

/** Shared transport limits for user-authored assistant input. */
public final class AssistantInputLimits {

    /**
     * Maximum number of UTF-16 code units accepted for one user-authored chat message.
     *
     * <p>This replaces the legacy 4,096-character ceiling while keeping a bounded request contract for
     * predictable validation and resource use. PostgreSQL persists the value in a {@code TEXT} column,
     * so this is the single message-level ceiling across chat entry points.</p>
     */
    public static final int MAX_USER_MESSAGE_CHARACTERS = 65_536;
    public static final int MAX_CHAT_HISTORY_MESSAGES = 10;
    public static final int MAX_ASSISTANT_HTTP_REQUEST_BYTES = 4 * 1024 * 1024;
    public static final String USER_MESSAGE_TOO_LONG =
            "Сообщение не должно превышать " + MAX_USER_MESSAGE_CHARACTERS + " символов";
    public static final String CHAT_HISTORY_TOO_LONG =
            "История запроса не должна содержать более " + MAX_CHAT_HISTORY_MESSAGES + " сообщений";

    private AssistantInputLimits() {
    }
}
