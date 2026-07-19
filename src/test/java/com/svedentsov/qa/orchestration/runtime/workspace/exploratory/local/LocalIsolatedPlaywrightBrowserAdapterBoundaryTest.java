package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Request;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LoopbackTestAddressPolicy.ValidatedOrigins;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ActionEffect;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ActionIntent;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.CloseSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.OpenSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.PerformActionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

class LocalIsolatedPlaywrightBrowserAdapterBoundaryTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    @TempDir Path storageRoot;

    @Test
    void pureTimeOriginTokenAndEffectBoundariesAreDeterministic() {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        assertThat(remaining(adapter, NOW.plusSeconds(5))).isEqualTo(Duration.ofSeconds(5));
        assertThat(remaining(adapter, NOW.plusSeconds(20))).isEqualTo(Duration.ofSeconds(10));
        assertThatThrownBy(() -> remaining(adapter, NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> remaining(adapter, NOW.minusSeconds(1))).isInstanceOf(IllegalStateException.class);
        assertThatNoException().isThrownBy(() -> requireNotExpired(adapter, NOW.plusNanos(1)));
        assertThatThrownBy(() -> requireNotExpired(adapter, NOW)).isInstanceOf(IllegalStateException.class);

        assertThat(effect(adapter, BrowserActionKind.SCROLL)).isEqualTo(ActionEffect.EPHEMERAL_UI);
        assertThat(effect(adapter, BrowserActionKind.READ_PAGE)).isEqualTo(ActionEffect.READ_ONLY);
        assertThat(origin(adapter, URI.create("HTTP://LOCALHOST:8080/path"))).isEqualTo("http://localhost:8080");
        assertThat(origin(adapter, URI.create("https://LOCALHOST/path"))).isEqualTo("https://localhost:443");
        assertThat(origin(adapter, URI.create("http://LOCALHOST/path"))).isEqualTo("http://localhost:80");

        assertThat(token(adapter, null)).isEqualTo("unknown");
        assertThat(token(adapter, "")).isEqualTo("unknown");
        assertThat(token(adapter, "a b")).isEqualTo("a_b");
        assertThat(token(adapter, "x".repeat(100))).hasSize(80);
        assertThat(notBefore(adapter, NOW.minusSeconds(1), NOW)).isEqualTo(NOW);
        assertThat(notBefore(adapter, NOW.plusSeconds(1), NOW)).isEqualTo(NOW.plusSeconds(1));
    }

    @Test
    void screenshotSanitizationRejectsUndecodableBytesAndReencodesValidPixels() throws Exception {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        assertThatThrownBy(() -> screenshot(adapter, new byte[]{1, 2, 3}))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J4_LOCAL_SCREENSHOT_DECODE_INVALID");

        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        ImageIO.write(image, "png", source);
        byte[] sanitized = screenshot(adapter, source.toByteArray());
        assertThat(sanitized).isNotEmpty();
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(sanitized))).isNotNull();
    }

    @Test
    void networkEventsHandleAllowedBlockedAndMalformedUrisWithoutRawPaths() {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        Request valid = request("http://localhost/path?secret=value", "GET", "document");
        Object allowed = network(adapter, valid, true, "");
        Object blocked = network(adapter, valid, false, "outside");
        Request malformed = request("://", "POST value", "x y");
        Object invalid = network(adapter, malformed, true, "invalid");
        assertThat(allowed.toString()).contains("localhost").doesNotContain("secret=value");
        assertThat(blocked.toString()).contains("blocked-origin");
        assertThat(invalid.toString()).contains("invalid-origin", "POST_value", "x_y");
    }

    @Test
    void sessionBindingRejectsEveryCoordinateMismatchAndAcceptsExactCoordinates() {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        UUID sessionId = UUID.randomUUID();
        Scope scope = mock(Scope.class);
        UUID journeyId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        OpenSessionRequest open = open(scope, journeyId, runId);
        Object session = session(adapter, sessionId, open);
        try {
            assertBindingRejected(adapter, session, action(UUID.randomUUID(), scope, journeyId, runId, HASH_A, HASH_A));
            assertBindingRejected(adapter, session, action(sessionId, mock(Scope.class), journeyId, runId, HASH_A, HASH_A));
            assertBindingRejected(adapter, session, action(sessionId, scope, UUID.randomUUID(), runId, HASH_A, HASH_A));
            assertBindingRejected(adapter, session, action(sessionId, scope, journeyId, UUID.randomUUID(), HASH_A, HASH_A));
            assertBindingRejected(adapter, session, action(sessionId, scope, journeyId, runId, "b".repeat(64), HASH_A));
            assertBindingRejected(adapter, session, action(sessionId, scope, journeyId, runId, HASH_A, "b".repeat(64)));
            assertThatNoException().isThrownBy(() -> binding(adapter, session,
                action(sessionId, scope, journeyId, runId, HASH_A, HASH_A)));
        } finally {
            finish(adapter, session);
        }
    }

    @Test
    void accessibilitySettlingAndDestructionCoverEmptyAndPresentBrowserResources() throws Exception {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        UUID sessionId = UUID.randomUUID();
        OpenSessionRequest open = open(mock(Scope.class), UUID.randomUUID(), UUID.randomUUID());
        when(open.expiresAt()).thenReturn(NOW.plusSeconds(10));
        Object session = session(adapter, sessionId, open);
        Page page = mock(Page.class);
        when(page.evaluate(anyString())).thenReturn(Map.of("headings", 1)).thenReturn("not-a-map");
        set(session, "page", page);
        assertThat((byte[]) invoke(adapter, "encodeAccessibility", new Class<?>[]{session.getClass()}, session))
            .isNotEmpty();
        assertThat((byte[]) invoke(adapter, "encodeAccessibility", new Class<?>[]{session.getClass()}, session))
            .isNotEmpty();

        LocalExploratoryBrowserProperties properties = (LocalExploratoryBrowserProperties) field(adapter, "properties");
        when(properties.settleDelay()).thenReturn(Duration.ZERO);
        invoke(adapter, "settle", new Class<?>[]{session.getClass()}, session);
        when(properties.settleDelay()).thenReturn(Duration.ofMillis(1));
        invoke(adapter, "settle", new Class<?>[]{session.getClass()}, session);

        set(session, "context", null);
        set(session, "playwright", null);
        Object absent = invoke(adapter, "destroyBlocking", new Class<?>[]{session.getClass()}, session);
        assertThat(absent.toString()).contains("profileDestroyed=true", "storageDestroyed=true");
        finish(adapter, session);

        Object occupied = session(adapter, UUID.randomUUID(), open);
        set(occupied, "context", mock(BrowserContext.class));
        set(occupied, "playwright", mock(Playwright.class));
        Path runRoot = (Path) field(occupied, "runRoot");
        Files.createDirectories((Path) field(occupied, "profileRoot"));
        Object retained = invoke(adapter, "destroyBlocking", new Class<?>[]{occupied.getClass()}, occupied);
        assertThat(retained.toString()).contains("profileDestroyed=false", "storageDestroyed=false");
        assertThat(Files.exists(runRoot)).isTrue();
        finish(adapter, occupied);
    }

    @Test
    void publicOperationsRejectHashAddressAndMissingSessionBoundaries() {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        ExploratoryHashing hashing = (ExploratoryHashing) field(adapter, "hashing");
        LoopbackTestAddressPolicy address = (LoopbackTestAddressPolicy) field(adapter, "addressPolicy");
        ExploratoryBrowserReceiptLedger ledger = (ExploratoryBrowserReceiptLedger) field(adapter, "ledger");
        Scope scope = mock(Scope.class);
        when(scope.workspaceId()).thenReturn(UUID.randomUUID());

        OpenSessionRequest open = publicOpen(scope);
        when(hashing.openRequestHash(open)).thenReturn(HASH_B);
        StepVerifier.create(adapter.open(open)).expectErrorMessage("J4_LOCAL_OPEN_REQUEST_HASH_MISMATCH").verify();
        when(hashing.openRequestHash(open)).thenReturn(HASH_A);
        when(address.validate(open.allowedOrigins(), open.startUri()))
            .thenThrow(new IllegalStateException("address-rejected"));
        StepVerifier.create(adapter.open(open)).expectErrorMessage("address-rejected").verify();
        ValidatedOrigins origins = mock(ValidatedOrigins.class);
        List<?> allowedOrigins = open.allowedOrigins();
        String startUri = open.startUri();
        doReturn(origins).when(address).validate((List) allowedOrigins, startUri);
        when(ledger.findByKey(any(), any(), anyString())).thenReturn(Mono.empty());
        StepVerifier.create(adapter.open(open)).expectErrorMessage("J4_LOCAL_TIMEBOX_EXPIRED").verify();

        PerformActionRequest action = publicAction(scope);
        when(hashing.actionRequestHash(action)).thenReturn(HASH_B);
        StepVerifier.create(adapter.perform(action)).expectErrorMessage("J4_LOCAL_ACTION_REQUEST_HASH_MISMATCH").verify();
        when(hashing.actionRequestHash(action)).thenReturn(HASH_A);
        StepVerifier.create(adapter.perform(action)).expectErrorMessage("J4_LOCAL_SESSION_MISSING").verify();

        CloseSessionRequest close = publicClose(scope, UUID.randomUUID(), 0);
        when(hashing.closeRequestHash(close)).thenReturn(HASH_B);
        StepVerifier.create(adapter.close(close)).expectErrorMessage("J4_LOCAL_CLOSE_REQUEST_HASH_MISMATCH").verify();
        when(hashing.closeRequestHash(close)).thenReturn(HASH_A);
        StepVerifier.create(adapter.close(close)).expectErrorMessage("J4_LOCAL_SESSION_MISSING").verify();
    }

    @Test
    void executeActionCoversEverySupportedMaterialAndDefaultRejection() throws Exception {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        LoopbackTestAddressPolicy address = (LoopbackTestAddressPolicy) field(adapter, "addressPolicy");
        SanitizedExploratoryArtifactStore artifacts =
            (SanitizedExploratoryArtifactStore) field(adapter, "artifactStore");
        when(address.allows(any(), anyString())).thenReturn(true);
        when(artifacts.persist(any(), any(), any(byte[].class), any()))
            .thenReturn(mock(BrowserArtifactClaim.class));

        OpenSessionRequest open = open(mock(Scope.class), UUID.randomUUID(), UUID.randomUUID());
        when(open.expiresAt()).thenReturn(NOW.plusSeconds(10));
        when(open.allowedOrigins()).thenReturn(List.of());
        Object session = session(adapter, UUID.randomUUID(), open);
        Page page = mock(Page.class);
        when(page.url()).thenReturn("http://localhost:8080/");
        when(page.evaluate(anyString())).thenReturn(Map.of("headings", 1));
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        when(page.screenshot(any(Page.ScreenshotOptions.class))).thenReturn(png.toByteArray());
        set(session, "page", page);

        try {
            for (BrowserActionKind kind : List.of(
                BrowserActionKind.NAVIGATE, BrowserActionKind.READ_PAGE, BrowserActionKind.SCROLL,
                BrowserActionKind.TAKE_SCREENSHOT, BrowserActionKind.CAPTURE_HAR,
                BrowserActionKind.READ_CONSOLE, BrowserActionKind.ACCESSIBILITY_SCAN
            )) {
                PerformActionRequest request = actionWithIntent(kind, 1);
                assertThat((List<?>) invoke(adapter, "executeAction",
                    new Class<?>[]{session.getClass(), PerformActionRequest.class, Instant.class},
                    session, request, NOW)).isNotNull();
            }
            when(address.allows(any(), anyString())).thenReturn(false);
            assertThatThrownBy(() -> invoke(adapter, "executeAction",
                new Class<?>[]{session.getClass(), PerformActionRequest.class, Instant.class},
                session, actionWithIntent(BrowserActionKind.NAVIGATE, 1), NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("J4_LOCAL_NAVIGATION_OUTSIDE_ALLOWLIST");
            assertThatThrownBy(() -> invoke(adapter, "executeAction",
                new Class<?>[]{session.getClass(), PerformActionRequest.class, Instant.class},
                session, actionWithIntent(BrowserActionKind.CLICK, 1), NOW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("J4_LOCAL_ACTION_MATERIAL_UNAVAILABLE");
        } finally {
            finish(adapter, session);
        }
    }

    @Test
    void performAndCloseBlockingCoverSequenceOverflowAllowlistAndAllCoordinates() {
        LocalIsolatedPlaywrightBrowserAdapter adapter = adapter(NOW, Duration.ofSeconds(10));
        LoopbackTestAddressPolicy address = (LoopbackTestAddressPolicy) field(adapter, "addressPolicy");
        LocalBrowserReceiptCodec codec = (LocalBrowserReceiptCodec) field(adapter, "codec");
        when(address.allows(any(), anyString())).thenReturn(true);
        when(codec.claimHash(any(), any(), anyString(), any())).thenReturn(HASH_A);
        Scope scope = mock(Scope.class);
        when(scope.workspaceId()).thenReturn(UUID.randomUUID());
        UUID journeyId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        OpenSessionRequest open = open(scope, journeyId, runId);
        when(open.expiresAt()).thenReturn(NOW.plusSeconds(10));
        when(open.allowedOrigins()).thenReturn(List.of());
        Object session = session(adapter, UUID.randomUUID(), open);
        Page page = mock(Page.class);
        when(page.url()).thenReturn("http://localhost:8080/");
        set(session, "page", page);
        try {
            PerformActionRequest valid = boundAction(session, scope, journeyId, runId,
                BrowserActionKind.READ_PAGE, 1);
            assertThat(invoke(adapter, "performBlocking",
                new Class<?>[]{session.getClass(), PerformActionRequest.class}, session, valid)).isNotNull();
            PerformActionRequest wrongSequence = boundAction(session, scope, journeyId, runId,
                BrowserActionKind.READ_PAGE, 3);
            assertThatThrownBy(() -> invoke(adapter, "performBlocking",
                new Class<?>[]{session.getClass(), PerformActionRequest.class}, session, wrongSequence))
                .isInstanceOf(IllegalStateException.class).hasMessage("J4_LOCAL_ACTION_SEQUENCE_INVALID");
            set(session, "eventOverflow", true);
            PerformActionRequest overflow = boundAction(session, scope, journeyId, runId,
                BrowserActionKind.READ_PAGE, 2);
            assertThatThrownBy(() -> invoke(adapter, "performBlocking",
                new Class<?>[]{session.getClass(), PerformActionRequest.class}, session, overflow))
                .isInstanceOf(IllegalStateException.class).hasMessage("J4_LOCAL_EVENT_LIMIT_EXCEEDED");
            set(session, "eventOverflow", false);
            when(address.allows(any(), anyString())).thenReturn(false);
            assertThatThrownBy(() -> invoke(adapter, "performBlocking",
                new Class<?>[]{session.getClass(), PerformActionRequest.class}, session, overflow))
                .isInstanceOf(IllegalStateException.class).hasMessage("J4_LOCAL_ACTION_RESULT_OUTSIDE_ALLOWLIST");
        } finally {
            finish(adapter, session);
        }

        List<java.util.function.Function<Object, CloseSessionRequest>> closeMutations = List.of(
            value -> publicClose(scope, UUID.randomUUID(), 0),
            value -> closeRequest((UUID) field(value, "sessionId"), mock(Scope.class), journeyId, runId,
                HASH_A, HASH_A, 0),
            value -> closeRequest((UUID) field(value, "sessionId"), scope, UUID.randomUUID(), runId,
                HASH_A, HASH_A, 0),
            value -> closeRequest((UUID) field(value, "sessionId"), scope, journeyId, UUID.randomUUID(),
                HASH_A, HASH_A, 0),
            value -> closeRequest((UUID) field(value, "sessionId"), scope, journeyId, runId,
                HASH_B, HASH_A, 0),
            value -> closeRequest((UUID) field(value, "sessionId"), scope, journeyId, runId,
                HASH_A, HASH_B, 0),
            value -> closeRequest((UUID) field(value, "sessionId"), scope, journeyId, runId,
                HASH_A, HASH_A, 1)
        );
        for (java.util.function.Function<Object, CloseSessionRequest> mutation : closeMutations) {
            Object candidate = session(adapter, UUID.randomUUID(), open);
            try {
                CloseSessionRequest request = mutation.apply(candidate);
                assertThatThrownBy(() -> invoke(adapter, "closeBlocking",
                    new Class<?>[]{candidate.getClass(), CloseSessionRequest.class}, candidate, request))
                    .isInstanceOf(IllegalStateException.class).hasMessage("J4_LOCAL_CLOSE_COORDINATES_INVALID");
            } finally {
                finish(adapter, candidate);
            }
        }
        Object validCloseSession = session(adapter, UUID.randomUUID(), open);
        try {
            CloseSessionRequest validClose = closeRequest((UUID) field(validCloseSession, "sessionId"), scope,
                journeyId, runId, HASH_A, HASH_A, 0);
            assertThat(invoke(adapter, "closeBlocking",
                new Class<?>[]{validCloseSession.getClass(), CloseSessionRequest.class},
                validCloseSession, validClose)).isNotNull();
        } finally {
            finish(adapter, validCloseSession);
        }
    }

    private OpenSessionRequest publicOpen(Scope scope) {
        OpenSessionRequest request = mock(OpenSessionRequest.class);
        when(request.scope()).thenReturn(scope);
        when(request.requestHash()).thenReturn(HASH_A);
        when(request.startUri()).thenReturn("http://localhost:8080/");
        when(request.allowedOrigins()).thenReturn(List.of());
        when(request.idempotencyKey()).thenReturn("open-key");
        when(request.requestedAt()).thenReturn(NOW);
        when(request.expiresAt()).thenReturn(NOW);
        return request;
    }

    private PerformActionRequest publicAction(Scope scope) {
        PerformActionRequest request = mock(PerformActionRequest.class);
        when(request.scope()).thenReturn(scope);
        when(request.sessionId()).thenReturn(UUID.randomUUID());
        when(request.idempotencyKey()).thenReturn("action-key");
        when(request.requestHash()).thenReturn(HASH_A);
        return request;
    }

    private CloseSessionRequest publicClose(Scope scope, UUID sessionId, int recordedActions) {
        CloseSessionRequest request = closeRequest(
            sessionId, scope, UUID.randomUUID(), UUID.randomUUID(), HASH_A, HASH_A, recordedActions);
        when(request.requestHash()).thenReturn(HASH_A);
        return request;
    }

    private PerformActionRequest actionWithIntent(BrowserActionKind kind, int sequence) {
        PerformActionRequest request = mock(PerformActionRequest.class);
        ActionIntent intent = mock(ActionIntent.class);
        when(intent.kind()).thenReturn(kind);
        when(intent.sequence()).thenReturn(sequence);
        when(intent.actionId()).thenReturn(UUID.randomUUID());
        when(intent.targetUri()).thenReturn("http://localhost:8080/next");
        when(request.intent()).thenReturn(intent);
        when(request.scope()).thenReturn(mock(Scope.class));
        when(request.idempotencyKey()).thenReturn("action-" + kind);
        when(request.requestHash()).thenReturn(HASH_A);
        when(request.policyDecisionHash()).thenReturn(HASH_A);
        return request;
    }

    private PerformActionRequest boundAction(
        Object session,
        Scope scope,
        UUID journeyId,
        UUID runId,
        BrowserActionKind kind,
        int sequence
    ) {
        PerformActionRequest request = actionWithIntent(kind, sequence);
        when(request.sessionId()).thenReturn((UUID) field(session, "sessionId"));
        when(request.scope()).thenReturn(scope);
        when(request.journeyId()).thenReturn(journeyId);
        when(request.runId()).thenReturn(runId);
        when(request.planHash()).thenReturn(HASH_A);
        when(request.actionPlanHash()).thenReturn(HASH_A);
        return request;
    }

    private CloseSessionRequest closeRequest(
        UUID sessionId,
        Scope scope,
        UUID journeyId,
        UUID runId,
        String planHash,
        String actionPlanHash,
        int recordedActions
    ) {
        CloseSessionRequest request = mock(CloseSessionRequest.class);
        when(request.sessionId()).thenReturn(sessionId);
        when(request.scope()).thenReturn(scope);
        when(request.journeyId()).thenReturn(journeyId);
        when(request.runId()).thenReturn(runId);
        when(request.planHash()).thenReturn(planHash);
        when(request.actionPlanHash()).thenReturn(actionPlanHash);
        when(request.recordedActions()).thenReturn(recordedActions);
        when(request.finalEntryHash()).thenReturn(HASH_A);
        when(request.traceHash()).thenReturn(HASH_A);
        when(request.idempotencyKey()).thenReturn("close-key");
        when(request.requestedAt()).thenReturn(NOW);
        when(request.requestHash()).thenReturn(HASH_A);
        return request;
    }

    private LocalIsolatedPlaywrightBrowserAdapter adapter(Instant now, Duration actionTimeout) {
        try {
            Files.createDirectories(storageRoot.resolve("runs"));
        } catch (java.io.IOException error) {
            throw new AssertionError(error);
        }
        LocalExploratoryBrowserProperties properties = mock(LocalExploratoryBrowserProperties.class);
        when(properties.actionTimeout()).thenReturn(actionTimeout);
        when(properties.settleDelay()).thenReturn(Duration.ZERO);
        SanitizedExploratoryArtifactStore artifacts = mock(SanitizedExploratoryArtifactStore.class);
        when(artifacts.storageRoot()).thenReturn(storageRoot);
        OrchestrationTimeSource time = mock(OrchestrationTimeSource.class);
        when(time.now()).thenReturn(now);
        return new LocalIsolatedPlaywrightBrowserAdapter(
            properties, mock(LoopbackTestAddressPolicy.class), artifacts,
            mock(ExploratoryBrowserReceiptLedger.class), mock(LocalBrowserReceiptCodec.class),
            mock(ExploratoryHashing.class), new ObjectMapper().findAndRegisterModules(),
            time, mock(BackgroundTaskSupervisor.class));
    }

    private Request request(String url, String method, String resourceType) {
        Request request = mock(Request.class);
        when(request.url()).thenReturn(url);
        when(request.method()).thenReturn(method);
        when(request.resourceType()).thenReturn(resourceType);
        when(request.isNavigationRequest()).thenReturn(true);
        return request;
    }

    private OpenSessionRequest open(Scope scope, UUID journeyId, UUID runId) {
        OpenSessionRequest open = mock(OpenSessionRequest.class);
        when(open.scope()).thenReturn(scope);
        when(open.journeyId()).thenReturn(journeyId);
        when(open.runId()).thenReturn(runId);
        when(open.planHash()).thenReturn(HASH_A);
        when(open.actionPlanHash()).thenReturn(HASH_A);
        when(open.requestedAt()).thenReturn(NOW);
        return open;
    }

    private PerformActionRequest action(
        UUID sessionId, Scope scope, UUID journeyId, UUID runId, String planHash, String actionHash
    ) {
        PerformActionRequest request = mock(PerformActionRequest.class);
        when(request.sessionId()).thenReturn(sessionId);
        when(request.scope()).thenReturn(scope);
        when(request.journeyId()).thenReturn(journeyId);
        when(request.runId()).thenReturn(runId);
        when(request.planHash()).thenReturn(planHash);
        when(request.actionPlanHash()).thenReturn(actionHash);
        return request;
    }

    private Object session(LocalIsolatedPlaywrightBrowserAdapter adapter, UUID sessionId, OpenSessionRequest open) {
        try {
            LocalExploratoryRunStorage storage = new LocalExploratoryRunStorage(storageRoot);
            LocalExploratoryRunStorage.RunLayout layout = storage.layout(sessionId);
            Class<?> type = Class.forName(LocalIsolatedPlaywrightBrowserAdapter.class.getName() + "$LocalSession");
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(adapter, sessionId, UUID.randomUUID(), open,
                mock(ValidatedOrigins.class), layout);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private void assertBindingRejected(
        LocalIsolatedPlaywrightBrowserAdapter adapter, Object session, PerformActionRequest request
    ) {
        assertThatThrownBy(() -> binding(adapter, session, request))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J4_LOCAL_ACTION_COORDINATES_INVALID");
    }

    private void binding(LocalIsolatedPlaywrightBrowserAdapter adapter, Object session, PerformActionRequest request) {
        invoke(adapter, "requireSessionBinding", new Class<?>[]{session.getClass(), PerformActionRequest.class},
            session, request);
    }

    private void finish(LocalIsolatedPlaywrightBrowserAdapter adapter, Object session) {
        invoke(adapter, "finishSession", new Class<?>[]{session.getClass()}, session);
    }

    private Duration remaining(LocalIsolatedPlaywrightBrowserAdapter adapter, Instant expiresAt) {
        return (Duration) invoke(adapter, "remainingTimeout", new Class<?>[]{Instant.class}, expiresAt);
    }

    private void requireNotExpired(LocalIsolatedPlaywrightBrowserAdapter adapter, Instant expiresAt) {
        invoke(adapter, "requireNotExpired", new Class<?>[]{Instant.class}, expiresAt);
    }

    private ActionEffect effect(LocalIsolatedPlaywrightBrowserAdapter adapter, BrowserActionKind kind) {
        return (ActionEffect) invoke(adapter, "observedEffect", new Class<?>[]{BrowserActionKind.class}, kind);
    }

    private String origin(LocalIsolatedPlaywrightBrowserAdapter adapter, URI uri) {
        return (String) invoke(adapter, "normalizedOrigin", new Class<?>[]{URI.class}, uri);
    }

    private String token(LocalIsolatedPlaywrightBrowserAdapter adapter, String value) {
        return (String) invoke(adapter, "safeToken", new Class<?>[]{String.class}, value);
    }

    private Instant notBefore(LocalIsolatedPlaywrightBrowserAdapter adapter, Instant value, Instant minimum) {
        return (Instant) invoke(adapter, "notBefore", new Class<?>[]{Instant.class, Instant.class}, value, minimum);
    }

    private byte[] screenshot(LocalIsolatedPlaywrightBrowserAdapter adapter, byte[] value) {
        return (byte[]) invoke(adapter, "sanitizeScreenshot", new Class<?>[]{byte[].class}, value);
    }

    private Object network(LocalIsolatedPlaywrightBrowserAdapter adapter, Request request, boolean allowed, String reason) {
        return invoke(adapter, "safeNetworkEvent",
            new Class<?>[]{Request.class, boolean.class, String.class}, request, allowed, reason);
    }

    private Object invoke(
        LocalIsolatedPlaywrightBrowserAdapter adapter, String name, Class<?>[] types, Object... arguments
    ) {
        try {
            Method method = LocalIsolatedPlaywrightBrowserAdapter.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(adapter, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Object field(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private void set(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
