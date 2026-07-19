package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentCapabilityDiscoveryBoundaryTest {

    @Test
    void tokenPrefixOverlapAndCompactionHelpersCoverEveryScalarBoundary() {
        assertThat(bool("prefixMatch", new Class<?>[]{String.class, String.class}, null, "abcd")).isFalse();
        assertThat(bool("prefixMatch", new Class<?>[]{String.class, String.class}, "abcd", null)).isFalse();
        assertThat(bool("prefixMatch", new Class<?>[]{String.class, String.class}, "abc", "abcdef")).isFalse();
        assertThat(bool("prefixMatch", new Class<?>[]{String.class, String.class}, "abcdef", "abc")).isFalse();
        assertThat(bool("prefixMatch", new Class<?>[]{String.class, String.class}, "abcdefx", "abcdefy")).isTrue();
        assertThat(bool("prefixMatch", new Class<?>[]{String.class, String.class}, "abcd", "abce")).isFalse();

        assertThat(this.<Integer>invoke("overlap", new Class<?>[]{Set.class, Set.class, boolean.class},
                Set.of("exact", "prefixing"), Set.of("exact", "prefixable"), true)).isEqualTo(2);
        assertThat(this.<Integer>invoke("overlap", new Class<?>[]{Set.class, Set.class, boolean.class},
                Set.of("prefixing"), Set.of("prefixable"), false)).isZero();

        assertThat(this.<List<String>>invoke("tokens", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat(this.<List<String>>invoke("tokens", new Class<?>[]{String.class}, " and to ")).isEmpty();
        assertThat(this.<List<String>>invoke("tokens", new Class<?>[]{String.class}, "camelCase camelCase"))
                .containsExactly("camel", "case");
        assertThat(this.<String>invoke("normalize", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat(this.<String>invoke("normalize", new Class<?>[]{String.class}, " ")).isEmpty();
        assertThat(this.<String>invoke("normalize", new Class<?>[]{String.class}, " Café-Test "))
                .isEqualTo("cafe test");
        assertThat(this.<String>invoke("compactText", new Class<?>[]{String.class, int.class}, null, 4)).isEmpty();
        assertThat(this.<String>invoke("compactText", new Class<?>[]{String.class, int.class}, " a\n b ", 4))
                .isEqualTo("a b");
        assertThat(this.<String>invoke("compactText", new Class<?>[]{String.class, int.class}, "abcdef", 4))
                .startsWith("abcd").hasSizeGreaterThan(4);

        List<String> signals = new ArrayList<>();
        invoke("addSignal", new Class<?>[]{List.class, String.class, int.class}, signals, "ZERO", 0);
        invoke("addSignal", new Class<?>[]{List.class, String.class, int.class}, signals, "ONE", 1);
        assertThat(signals).containsExactly("ONE");
    }

    @Test
    void selectedObservationNamesCoverNullStatusDescribeSearchAndMalformedMatches() {
        assertThat(selected(null)).isEmpty();
        assertThat(selected(List.of())).isEmpty();
        List<AgentRuntimeObservation> observations = new ArrayList<>();
        observations.add(null);
        observations.add(observation("ignored", AgentRuntimeObservation.Status.FAILURE, Map.of()));
        observations.add(observation("CAPABILITY_DESCRIBE", AgentRuntimeObservation.Status.SUCCESS,
                Map.of("name", "  described  ")));
        observations.add(observation("CAPABILITY_DESCRIBE", AgentRuntimeObservation.Status.SUCCESS,
                Map.of("name", " ")));
        observations.add(observation("CAPABILITY_SEARCH", AgentRuntimeObservation.Status.SUCCESS,
                Map.of("matches", "not-a-list")));
        observations.add(observation("CAPABILITY_SEARCH", AgentRuntimeObservation.Status.SUCCESS,
                Map.of("matches", List.of("not-a-map", Map.of("name", " searched ")))));
        assertThat(selected(observations)).containsExactly("described", "searched");

        Set<String> names = new LinkedHashSet<>();
        invoke("addText", new Class<?>[]{Set.class, Object.class}, names, null);
        invoke("addText", new Class<?>[]{Set.class, Object.class}, names, " ");
        invoke("addText", new Class<?>[]{Set.class, Object.class}, names, " value ");
        assertThat(names).containsExactly("value");
    }

    @Test
    void capabilityNullAvailabilityMetadataCoreAndCanonicalHelpersCoverBothSides() {
        AgentCapability available = capability("tool-a", AgentCapabilityType.TOOL_AGENT,
                CapabilityAvailability.available(), Map.of("domain", "qa"), List.of("tag"));
        AgentCapability core = capability("runtime-a", AgentCapabilityType.RUNTIME_ACTION,
                CapabilityAvailability.available(), Map.of(), List.of());
        AgentCapability unavailable = capability("runtime-b", AgentCapabilityType.RUNTIME_ACTION,
                CapabilityAvailability.unavailable("offline"), Map.of(), List.of());
        AgentCapability nullAvailability = mock(AgentCapability.class);
        when(nullAvailability.availability()).thenReturn(null);
        AgentCapability nullMetadata = mock(AgentCapability.class);
        when(nullMetadata.metadata()).thenReturn(null);

        assertThat(this.<CapabilityAvailabilityStatus>invoke(
                "availabilityStatus", new Class<?>[]{AgentCapability.class}, (Object) null))
                .isEqualTo(CapabilityAvailabilityStatus.UNAVAILABLE);
        assertThat(this.<CapabilityAvailabilityStatus>invoke(
                "availabilityStatus", new Class<?>[]{AgentCapability.class}, nullAvailability))
                .isEqualTo(CapabilityAvailabilityStatus.UNAVAILABLE);
        assertThat(this.<CapabilityAvailabilityStatus>invoke(
                "availabilityStatus", new Class<?>[]{AgentCapability.class}, available))
                .isEqualTo(CapabilityAvailabilityStatus.AVAILABLE);
        assertThat(bool("isCore", new Class<?>[]{AgentCapability.class}, (Object) null)).isFalse();
        assertThat(bool("isCore", new Class<?>[]{AgentCapability.class}, available)).isFalse();
        assertThat(bool("isCore", new Class<?>[]{AgentCapability.class}, unavailable)).isFalse();
        assertThat(bool("isCore", new Class<?>[]{AgentCapability.class}, core)).isTrue();
        assertThat(this.<String>invoke("metadataText",
                new Class<?>[]{AgentCapability.class, String.class}, null, "domain")).isEmpty();
        assertThat(this.<String>invoke("metadataText",
                new Class<?>[]{AgentCapability.class, String.class}, nullMetadata, "domain")).isEmpty();
        assertThat(this.<String>invoke("metadataText",
                new Class<?>[]{AgentCapability.class, String.class}, available, "missing")).isEmpty();
        assertThat(this.<String>invoke("metadataText",
                new Class<?>[]{AgentCapability.class, String.class}, available, "domain")).isEqualTo("qa");
        assertThat(this.<String>invoke("canonicalName",
                new Class<?>[]{AgentCapability.class}, (Object) null)).isEmpty();
        assertThat(this.<String>invoke("canonicalName", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat(this.<AgentCapability>invoke(
                "canonicalWinner", new Class<?>[]{AgentCapability.class, AgentCapability.class},
                available, core)).isIn(available, core);
        assertThat(this.<AgentCapability>invoke(
                "canonicalWinner", new Class<?>[]{AgentCapability.class, AgentCapability.class},
                core, available)).isIn(available, core);
    }

    @Test
    void valueRecordsNormalizeNullCollectionsLimitsOptionalFieldsAndTypeFiltering() {
        AgentCapabilityDiscovery.Query empty = new AgentCapabilityDiscovery.Query(null, null, null, null, null, 0);
        AgentCapabilityDiscovery.Query facets = new AgentCapabilityDiscovery.Query("", "tool", "tag", "", "", 999);
        assertThat(empty.limit()).isEqualTo(AgentCapabilityDiscovery.TOP_K);
        assertThat(empty.isEmpty()).isTrue();
        assertThat(empty.hasExplicitFacet()).isFalse();
        assertThat(facets.limit()).isEqualTo(AgentCapabilityDiscovery.TOP_K);
        assertThat(facets.isEmpty()).isFalse();
        assertThat(facets.hasExplicitFacet()).isTrue();
        assertThat(facets.toMap()).containsKeys("type", "tag", "limit").doesNotContainKey("domain");

        AgentCapabilityDiscovery.RankedMatch ranked = new AgentCapabilityDiscovery.RankedMatch(null, 0, null);
        AgentCapabilityDiscovery.SearchResult search = new AgentCapabilityDiscovery.SearchResult(
                null, 0, 0, null, null);
        assertThat(ranked.signals()).isEmpty();
        assertThat(search.matches()).isEmpty();
        assertThat(search.excludedByAvailability()).isEmpty();
        assertThat(search.fingerprint()).isEmpty();

        AgentCapabilityDiscovery.CompactCapability compact = new AgentCapabilityDiscovery.CompactCapability(
                null, null, null, null, null, false, null, false);
        assertThat(compact.toMap()).containsKeys("name", "type", "requiresApproval", "core")
                .doesNotContainKeys("summary", "domain", "scope", "tags");
        AgentCapabilityDiscovery.Disclosure disclosure = new AgentCapabilityDiscovery.Disclosure(
                List.of(new AgentCapabilityDiscovery.CompactCapability(
                        "tool", AgentCapabilityType.TOOL_AGENT.name(), "summary", "qa", "agent",
                        false, List.of("tag"), false)),
                1000, 10, 1, 1, 0, 1, null, null);
        assertThat(disclosure.namesForTypes(null)).isEmpty();
        assertThat(disclosure.namesForTypes(Set.of())).isEmpty();
        assertThat(disclosure.namesForTypes(Set.of(AgentCapabilityType.RUNTIME_ACTION))).isEmpty();
        assertThat(disclosure.namesForTypes(Set.of(AgentCapabilityType.TOOL_AGENT))).containsExactly("tool");
        assertThat(disclosure.toPromptMap()).containsEntry("fullSchemasIncluded", false);
        assertThat(disclosure.traceSummary()).doesNotContainKey("capabilities");
        assertThatThrownBy(() -> new AgentCapabilityDiscovery.Disclosure(
                null, 1, 2, 0, 0, 0, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private AgentCapability capability(String name, AgentCapabilityType type,
                                       CapabilityAvailability availability,
                                       Map<String, Object> metadata, List<String> tags) {
        return new AgentCapability(name, type, "description", CapabilityProfile.AGENT,
                false, true, false, availability, metadata, tags);
    }

    private AgentRuntimeObservation observation(String name, AgentRuntimeObservation.Status status,
                                                Map<String, Object> details) {
        return new AgentRuntimeObservation(name, status, "summary", details);
    }

    private List<String> selected(List<AgentRuntimeObservation> observations) {
        return invoke("selectedCapabilityNames", new Class<?>[]{List.class}, observations);
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentCapabilityDiscovery.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(null, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
