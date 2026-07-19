package com.svedentsov.qa.web.api.dto;

import com.svedentsov.qa.assistant.contract.AssistantSourceAccessContext;
import com.svedentsov.qa.assistant.contract.AssistantSourceRegistryPort;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileResponseAssemblerTest {

    @Mock
    private AssistantSourceRegistryPort sourceRegistry;

    @Test
    void passesExplicitAuthenticatedScopeAcrossFlowBoundary() {
        UUID fileId = UUID.randomUUID();
        when(sourceRegistry.findCurrentForFile(
                org.mockito.ArgumentMatchers.eq(fileId),
                org.mockito.ArgumentMatchers.any(AssistantSourceAccessContext.class)))
                .thenReturn(reactor.adapter.JdkFlowAdapter.publisherToFlowPublisher(Flux.empty()));
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName("owner@example.test")
                .fileName("requirements.txt")
                .filePath("uploads/requirements.txt")
                .mimeType("text/plain")
                .fileSize(42L)
                .build();
        RequestIdentity identity = RequestIdentity.authenticated(
                "owner@example.test", "user-42", List.of("ADMIN"), List.of(),
                List.of("11111111-1111-1111-1111-111111111111"), List.of("tenant-a"));

        StepVerifier.create(new FileResponseAssembler(sourceRegistry).toResponse(metadata)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .assertNext(response -> {
                    assertThat(response.id()).isEqualTo(fileId);
                    assertThat(response.fileName()).isEqualTo("requirements.txt");
                    assertThat(response.source()).isNull();
                })
                .verifyComplete();

        ArgumentCaptor<AssistantSourceAccessContext> access =
                ArgumentCaptor.forClass(AssistantSourceAccessContext.class);
        verify(sourceRegistry).findCurrentForFile(
                org.mockito.ArgumentMatchers.eq(fileId), access.capture());
        assertThat(access.getValue().username()).isEqualTo("owner@example.test");
        assertThat(access.getValue().userId()).isEqualTo("user-42");
        assertThat(access.getValue().projectIds())
                .containsExactly("11111111-1111-1111-1111-111111111111");
        assertThat(access.getValue().tenantIds()).containsExactly("tenant-a");
    }
}
