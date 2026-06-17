package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgeSpace;
import com.svedentsov.qa.knowledge.repository.KnowledgeSpaceRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeSpaceServiceTest {

    @Mock
    private KnowledgeSpaceRepository spaceRepository;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    private KnowledgeSpaceService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeSpaceService(spaceRepository, securityContextAccessor);
    }

    @Test
    void getAllSpacesReturnsStoredSpacesWithoutCreatingHome() {
        when(spaceRepository.findAllOrdered()).thenReturn(Flux.empty());

        StepVerifier.create(service.getAllSpaces())
                .verifyComplete();

        verify(spaceRepository, never()).findByName(anyString());
        verify(spaceRepository, never()).save(any(KnowledgeSpace.class));
    }

    @Test
    void getActiveSpacesReturnsStoredSpacesWithoutCreatingHome() {
        when(spaceRepository.findByStatusOrdered("ACTIVE")).thenReturn(Flux.empty());

        StepVerifier.create(service.getActiveSpaces())
                .verifyComplete();

        verify(spaceRepository, never()).findByName(anyString());
        verify(spaceRepository, never()).save(any(KnowledgeSpace.class));
    }
}
