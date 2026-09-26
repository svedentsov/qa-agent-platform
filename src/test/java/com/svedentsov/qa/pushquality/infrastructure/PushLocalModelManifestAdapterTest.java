package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.inference.PushLocalModelManifestPort;
import com.svedentsov.qa.shared.llm.LocalModelManifestReader;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PushLocalModelManifestAdapterTest {

    @Test
    void mapsHostManifestFieldsIntoOwnedContract() {
        LocalModelManifestReader hostReader = mock(
            LocalModelManifestReader.class
        );
        when(hostReader.readLocalModels()).thenReturn(Mono.just(List.of(
            new LocalModelManifestReader.ModelManifest(
                "runtime-name",
                "runtime-alias",
                "sha256:metadata-digest"
            )
        )));

        var models = new PushLocalModelManifestAdapter(hostReader)
            .readLocalModels()
            .block();

        assertThat(models).containsExactly(
            new PushLocalModelManifestPort.ModelManifest(
                "runtime-name",
                "runtime-alias",
                "sha256:metadata-digest"
            )
        );
        verify(hostReader).readLocalModels();
    }

    @Test
    void preservesAnEmptyHostInventory() {
        LocalModelManifestReader hostReader = mock(
            LocalModelManifestReader.class
        );
        when(hostReader.readLocalModels()).thenReturn(Mono.just(List.of()));

        assertThat(new PushLocalModelManifestAdapter(hostReader)
            .readLocalModels()
            .block()).isEmpty();
    }
}
