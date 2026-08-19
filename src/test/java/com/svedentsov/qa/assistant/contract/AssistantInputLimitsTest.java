package com.svedentsov.qa.assistant.contract;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.chat.api.dto.UpdateMessageRequest;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.chat.mappers.ChatHistoryMapper;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import io.swagger.v3.oas.annotations.media.Schema;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.unit.DataSize;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.svedentsov.qa.assistant.contract.AssistantInputLimits.MAX_ASSISTANT_HTTP_REQUEST_BYTES;
import static com.svedentsov.qa.assistant.contract.AssistantInputLimits.MAX_CHAT_HISTORY_MESSAGES;
import static com.svedentsov.qa.assistant.contract.AssistantInputLimits.MAX_USER_MESSAGE_CHARACTERS;
import static org.assertj.core.api.Assertions.assertThat;

class AssistantInputLimitsTest {

    @Test
    void acceptsMessagesBeyondTheLegacy4096CharacterLimitAcrossChatEntryPoints() {
        String content = "я".repeat(4_097);

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(chatRequest(content))).isEmpty();
            assertThat(validator.validate(universalRequest(content))).isEmpty();
            assertThat(validator.validate(new UpdateMessageRequest(content))).isEmpty();
        }
    }

    @Test
    void enforcesTheShared65536CharacterSafetyCeiling() {
        String accepted = "я".repeat(MAX_USER_MESSAGE_CHARACTERS);
        String rejected = accepted + "я";

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(chatRequest(accepted))).isEmpty();
            assertThat(validator.validate(universalRequest(accepted))).isEmpty();
            assertThat(validator.validate(new UpdateMessageRequest(accepted))).isEmpty();

            assertThat(validator.validate(chatRequest(rejected)))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactly("message");
            assertThat(validator.validate(universalRequest(rejected)))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactly("query");
            assertThat(validator.validate(new UpdateMessageRequest(rejected)))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactly("newContent");
        }
    }

    @Test
    void preservesTheCompleteLongMessageOnThePersistenceEntityPath() {
        String content = "Длинное сообщение\n" + "я".repeat(MAX_USER_MESSAGE_CHARACTERS - 18);

        var entity = new ChatHistoryMapper().toChatMessageEntity(
                UUID.randomUUID(),
                MessageRole.USER,
                content,
                null,
                null,
                null
        );

        assertThat(entity.getContent()).isSameAs(content);
        assertThat(entity.getContent()).hasSize(MAX_USER_MESSAGE_CHARACTERS);
    }

    @Test
    void exposesTheSameCeilingInOpenApiMetadata() {
        assertThat(schemaMaxLength(ChatRequest.class, "message"))
                .isEqualTo(MAX_USER_MESSAGE_CHARACTERS);
        assertThat(schemaMaxLength(UniversalRequest.class, "query"))
                .isEqualTo(MAX_USER_MESSAGE_CHARACTERS);
        assertThat(schemaMaxLength(UpdateMessageRequest.class, "newContent"))
                .isEqualTo(MAX_USER_MESSAGE_CHARACTERS);
        assertThat(schemaMaxLength(MessageDto.class, "content"))
                .isEqualTo(MAX_USER_MESSAGE_CHARACTERS);
        assertThat(arraySchemaMaxItems(UniversalRequest.class, "history"))
                .isEqualTo(MAX_CHAT_HISTORY_MESSAGES);
    }

    @Test
    void boundsPriorHistoryCountAndEveryHistoryMessage() {
        List<MessageDto> acceptedHistory = history(MAX_CHAT_HISTORY_MESSAGES, "я".repeat(MAX_USER_MESSAGE_CHARACTERS));
        List<MessageDto> excessiveHistory = history(MAX_CHAT_HISTORY_MESSAGES + 1, "ok");
        List<MessageDto> oversizedMessage = history(1, "я".repeat(MAX_USER_MESSAGE_CHARACTERS + 1));

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(universalRequest("current", acceptedHistory))).isEmpty();
            assertThat(validator.validate(universalRequest("current", excessiveHistory)))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .contains("history");
            assertThat(validator.validate(universalRequest("current", oversizedMessage)))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .contains("history[0].content");
        }
    }

    @Test
    void explicitWebFluxCeilingFitsWorstCaseValidChatBody() throws Exception {
        MutablePropertySources propertySources = new MutablePropertySources();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(propertySources::addLast);
        String configuredLimit = new PropertySourcesPropertyResolver(propertySources)
                .getRequiredProperty("spring.codec.max-in-memory-size");

        assertThat(DataSize.parse(configuredLimit).toBytes())
                .isEqualTo(MAX_ASSISTANT_HTTP_REQUEST_BYTES);

        String threeByteUtf8Content = "界".repeat(MAX_USER_MESSAGE_CHARACTERS);
        byte[] requestBody = new ObjectMapper()
                .writeValueAsString(universalRequest(
                        threeByteUtf8Content,
                        history(MAX_CHAT_HISTORY_MESSAGES, threeByteUtf8Content)
                ))
                .getBytes(StandardCharsets.UTF_8);

        assertThat(requestBody.length).isLessThan(MAX_ASSISTANT_HTTP_REQUEST_BYTES);
    }

    private static ChatRequest chatRequest(String content) {
        return new ChatRequest(
                content,
                null,
                null,
                null,
                null,
                null,
                null,
                UUID.randomUUID()
        );
    }

    private static UniversalRequest universalRequest(String content) {
        return universalRequest(content, null);
    }

    private static UniversalRequest universalRequest(String content, List<MessageDto> history) {
        return new UniversalRequest(
                content,
                null,
                null,
                null,
                history,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                UUID.randomUUID()
        );
    }

    private static List<MessageDto> history(int size, String content) {
        return IntStream.range(0, size)
                .mapToObj(index -> new MessageDto(index % 2 == 0 ? "USER" : "ASSISTANT", content))
                .toList();
    }

    private static int schemaMaxLength(Class<?> type, String componentName) {
        try {
            return type.getDeclaredField(componentName).getAnnotation(Schema.class).maxLength();
        } catch (NoSuchFieldException error) {
            throw new AssertionError("Missing record field " + componentName, error);
        }
    }

    private static int arraySchemaMaxItems(Class<?> type, String componentName) {
        try {
            return type.getDeclaredField(componentName).getAnnotation(ArraySchema.class).maxItems();
        } catch (NoSuchFieldException error) {
            throw new AssertionError("Missing record field " + componentName, error);
        }
    }
}
