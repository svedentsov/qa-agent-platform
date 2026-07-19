package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.Operation;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.LoopbackTestAddressPolicy.ValidatedOrigins;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryBrowserPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ActionEffect;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserSessionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserSessionClosedClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.CloseSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.OpenSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.PerformActionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import reactor.core.publisher.Mono;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Явно включаемый локальный Playwright-адаптер J4. Каждый запуск получает свой
 * persistent profile и свой единственный поток; сырые сетевые и console-данные в файл не пишутся.
 */
public final class LocalIsolatedPlaywrightBrowserAdapter implements ExploratoryBrowserPort, AutoCloseable {

    public static final String PROVIDER = "local-isolated-playwright-v1";
    private static final String PLACEHOLDER_HASH = LocalBrowserReceiptCodec.sha256(
            "j4-local-browser-receipt-placeholder-v1");
    private static final Set<String> READ_ONLY_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    private static final int MAX_EVENTS = 10_000;
    private static final String SCREENSHOT_MASK_SCRIPT = """
            () => {
              const style = document.createElement('style');
              style.setAttribute('data-j4-screenshot-redaction', 'true');
              style.textContent = `
                *, *::before, *::after {
                  color: transparent !important;
                  -webkit-text-fill-color: transparent !important;
                  text-shadow: none !important;
                  background-image: none !important;
                  caret-color: transparent !important;
                }
                *::before, *::after { content: '' !important; }
                ::placeholder { color: transparent !important; opacity: 0 !important; }
              `;
              document.documentElement.appendChild(style);
              const hidden = new Set(['IMG','VIDEO','CANVAS','SVG','IFRAME','OBJECT','EMBED']);
              document.querySelectorAll('*').forEach(element => {
                if (hidden.has(element.tagName)) {
                  element.style.setProperty('visibility', 'hidden', 'important');
                }
                element.style.setProperty('color', 'transparent', 'important');
                element.style.setProperty('text-shadow', 'none', 'important');
                element.style.setProperty('background-image', 'none', 'important');
                element.style.setProperty('caret-color', 'transparent', 'important');
                for (const name of ['value','placeholder','alt','title','aria-label']) {
                  if (element.hasAttribute(name)) element.setAttribute(name, '');
                }
              });
              const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
              const nodes = [];
              while (walker.nextNode()) nodes.push(walker.currentNode);
              nodes.forEach(node => { if (node.nodeValue) node.nodeValue = '█'.repeat(Math.min(node.nodeValue.length, 12)); });
              return true;
            }
            """;

    private final LocalExploratoryBrowserProperties properties;
    private final LoopbackTestAddressPolicy addressPolicy;
    private final SanitizedExploratoryArtifactStore artifactStore;
    private final ExploratoryBrowserReceiptLedger ledger;
    private final LocalBrowserReceiptCodec codec;
    private final ExploratoryHashing hashing;
    private final ObjectMapper mapper;
    private final OrchestrationTimeSource timeSource;
    private final BackgroundTaskSupervisor backgroundSupervisor;
    private final LocalExploratoryRunStorage runStorage;
    private final Map<UUID, LocalSession> sessions = new ConcurrentHashMap<>();

    public LocalIsolatedPlaywrightBrowserAdapter(
            LocalExploratoryBrowserProperties properties,
            LoopbackTestAddressPolicy addressPolicy,
            SanitizedExploratoryArtifactStore artifactStore,
            ExploratoryBrowserReceiptLedger ledger,
            LocalBrowserReceiptCodec codec,
            ExploratoryHashing hashing,
            ObjectMapper mapper,
            OrchestrationTimeSource timeSource,
            BackgroundTaskSupervisor backgroundSupervisor
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.addressPolicy = Objects.requireNonNull(addressPolicy, "addressPolicy");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.runStorage = new LocalExploratoryRunStorage(artifactStore.storageRoot());
        scrubOrphanRuns();
    }

    @Override
    public Mono<BrowserSessionClaim> open(OpenSessionRequest request) {
        OpenSessionRequest value = Objects.requireNonNull(request, "request");
        if (!hashing.openRequestHash(value).equals(value.requestHash())) {
            return Mono.error(rejected("J4_LOCAL_OPEN_REQUEST_HASH_MISMATCH"));
        }
        ValidatedOrigins origins;
        try {
            origins = addressPolicy.validate(value.allowedOrigins(), value.startUri());
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        return existing(Operation.OPEN, value.scope().workspaceId(), value.idempotencyKey(),
                value, OpenSessionRequest.class, BrowserSessionClaim.class)
                .flatMap(claim -> sessions.containsKey(claim.sessionId())
                        ? Mono.just(claim)
                        : Mono.error(rejected("J4_LOCAL_OPEN_SESSION_NOT_RECOVERABLE")))
                .switchIfEmpty(Mono.defer(() -> openNew(value, origins)));
    }

    @Override
    public Mono<BrowserActionClaim> perform(PerformActionRequest request) {
        PerformActionRequest value = Objects.requireNonNull(request, "request");
        if (!hashing.actionRequestHash(value).equals(value.requestHash())) {
            return Mono.error(rejected("J4_LOCAL_ACTION_REQUEST_HASH_MISMATCH"));
        }
        return existing(Operation.ACTION, value.scope().workspaceId(), value.idempotencyKey(),
                value, PerformActionRequest.class, BrowserActionClaim.class)
                .switchIfEmpty(Mono.defer(() -> {
                    LocalSession session = sessions.get(value.sessionId());
                    if (session == null) return Mono.error(rejected("J4_LOCAL_SESSION_MISSING"));
                    return onSession(session, () -> performBlocking(session, value))
                            .flatMap(claim -> append(Operation.ACTION, value, claim, claim.finishedAt()))
                            .onErrorResume(error -> abort(session).then(Mono.error(error)));
                }));
    }

    @Override
    public Mono<BrowserSessionClosedClaim> close(CloseSessionRequest request) {
        CloseSessionRequest value = Objects.requireNonNull(request, "request");
        if (!hashing.closeRequestHash(value).equals(value.requestHash())) {
            return Mono.error(rejected("J4_LOCAL_CLOSE_REQUEST_HASH_MISMATCH"));
        }
        return existing(Operation.CLOSE, value.scope().workspaceId(), value.idempotencyKey(),
                value, CloseSessionRequest.class, BrowserSessionClosedClaim.class)
                .switchIfEmpty(Mono.defer(() -> {
                    LocalSession session = sessions.get(value.sessionId());
                    if (session == null) return Mono.error(rejected("J4_LOCAL_SESSION_MISSING"));
                    return onSession(session, () -> closeBlocking(session, value))
                            .doFinally(ignored -> finishSession(session))
                            .flatMap(claim -> append(Operation.CLOSE, value, claim, claim.closedAt()));
                }));
    }

    private Mono<BrowserSessionClaim> openNew(OpenSessionRequest request, ValidatedOrigins origins) {
        UUID sessionId = UUID.randomUUID();
        UUID isolationId = UUID.randomUUID();
        LocalExploratoryRunStorage.RunLayout layout = runStorage.layout(sessionId);
        LocalSession session = new LocalSession(sessionId, isolationId, request, origins, layout);
        if (sessions.putIfAbsent(sessionId, session) != null) {
            return Mono.error(rejected("J4_LOCAL_SESSION_ID_CONFLICT"));
        }
        return onSession(session, () -> openBlocking(session))
                .flatMap(claim -> append(Operation.OPEN, request, claim, claim.openedAt()))
                .onErrorResume(error -> abort(session).then(Mono.error(error)));
    }

    private BrowserSessionClaim openBlocking(LocalSession session) {
        OpenSessionRequest request = session.openRequest;
        requireNotExpired(request.expiresAt());
        try {
            LocalExploratoryRunStorage.RunLayout created = runStorage.create(session.sessionId);
            if (!created.equals(session.layout)) {
                throw rejected("J4_LOCAL_RUN_LAYOUT_MISMATCH");
            }

            session.playwright = Playwright.create();
            List<String> arguments = new ArrayList<>(List.of(
                    "--disable-background-networking",
                    "--disable-breakpad",
                    "--disable-component-update",
                    "--disable-client-side-phishing-detection",
                    "--disable-default-apps",
                    "--disable-domain-reliability",
                    "--disable-extensions",
                    "--disable-features=AutofillServerCommunication,DnsOverHttps,MediaRouter,OptimizationHints,Translate",
                    "--disable-sync",
                    "--dns-prefetch-disable",
                    "--metrics-recording-only",
                    "--no-proxy-server",
                    "--no-default-browser-check",
                    "--no-first-run"
            ));
            arguments.addAll(addressPolicy.chromiumResolverArguments(session.origins));
            BrowserType.LaunchPersistentContextOptions options =
                    new BrowserType.LaunchPersistentContextOptions()
                            .setHeadless(properties.headless())
                            .setAcceptDownloads(false)
                            .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                            .setDownloadsPath(session.downloadRoot)
                            .setArtifactsDir(session.temporaryRoot)
                            .setPermissions(List.of())
                            .setArgs(arguments)
                            .setTimeout(properties.launchTimeout().toMillis());
            session.context = session.playwright.chromium()
                    .launchPersistentContext(session.profileRoot, options);
            session.context.setDefaultTimeout(properties.actionTimeout().toMillis());
            session.context.setDefaultNavigationTimeout(properties.actionTimeout().toMillis());
            installGuards(session);
            session.page = session.context.pages().isEmpty()
                    ? session.context.newPage() : session.context.pages().getFirst();
            navigate(session, request.startUri());
            settle(session);
            if (session.externalAttempts.get() != 0 || session.mutationAttempts.get() != 0
                    || session.downloadAttempts.get() != 0 || session.webSocketAttempts.get() != 0
                    || session.backgroundPageAttempts.get() != 0
                    || session.eventOverflow) {
                throw rejected("J4_LOCAL_OPEN_POLICY_INTERVENTION");
            }
            if (!addressPolicy.allows(request.allowedOrigins(), session.page.url())) {
                throw rejected("J4_LOCAL_OPEN_RESULT_OUTSIDE_ALLOWLIST");
            }
            Instant openedAt = notBefore(timeSource.now(), request.requestedAt());
            session.lastFinished = openedAt;
            UUID receiptId = LocalBrowserReceiptCodec.stableReceiptId(
                    Operation.OPEN, request.scope().workspaceId(), request.idempotencyKey());
            BrowserSessionClaim draft = new BrowserSessionClaim(
                    session.sessionId, session.isolationId, request.requestHash(), request.planHash(),
                    PROVIDER, true, true, true, true, openedAt, request.expiresAt(),
                    receiptId.toString(), PLACEHOLDER_HASH);
            return new BrowserSessionClaim(
                    draft.sessionId(), draft.isolationId(), draft.requestHash(), draft.planHash(),
                    draft.provider(), draft.freshProfile(), draft.isolatedStorage(),
                    draft.networkMutationsBlocked(), draft.downloadsBlocked(), draft.openedAt(),
                    draft.expiresAt(), draft.serverReceiptId(),
                    codec.claimHash(Operation.OPEN, receiptId, request.requestHash(), draft));
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J4_LOCAL_BROWSER_OPEN_FAILED", error);
        }
    }

    private BrowserActionClaim performBlocking(LocalSession session, PerformActionRequest request) {
        requireSessionBinding(session, request);
        requireNotExpired(session.openRequest.expiresAt());
        if (request.intent().sequence() != session.recordedActions + 1) {
            throw rejected("J4_LOCAL_ACTION_SEQUENCE_INVALID");
        }
        Instant startedAt = notBefore(timeSource.now(), session.lastFinished);
        CounterSnapshot before = session.snapshot();
        List<BrowserArtifactClaim> artifacts = executeAction(session, request, startedAt);
        settle(session);
        if (session.eventOverflow) throw rejected("J4_LOCAL_EVENT_LIMIT_EXCEEDED");
        requireNotExpired(session.openRequest.expiresAt());
        Instant finishedAt = notBefore(timeSource.now(), startedAt);
        CounterSnapshot after = session.snapshot();
        boolean externalAttempted = after.external() > before.external();
        boolean mutationAttempted = after.mutation() > before.mutation()
                || after.download() > before.download() || after.webSocket() > before.webSocket()
                || after.backgroundPage() > before.backgroundPage();
        String resultingUri = session.page.url();
        if (!addressPolicy.allows(session.openRequest.allowedOrigins(), resultingUri)) {
            throw rejected("J4_LOCAL_ACTION_RESULT_OUTSIDE_ALLOWLIST");
        }
        session.recordedActions = request.intent().sequence();
        session.lastFinished = finishedAt;
        UUID receiptId = LocalBrowserReceiptCodec.stableReceiptId(
                Operation.ACTION, request.scope().workspaceId(), request.idempotencyKey());
        BrowserActionClaim draft = new BrowserActionClaim(
                session.sessionId, request.intent().actionId(), request.intent().sequence(),
                request.requestHash(), request.policyDecisionHash(), resultingUri,
                observedEffect(request.intent().kind()), externalAttempted, externalAttempted,
                mutationAttempted, mutationAttempted, artifacts, startedAt, finishedAt,
                receiptId.toString(), PLACEHOLDER_HASH);
        return new BrowserActionClaim(
                draft.sessionId(), draft.actionId(), draft.sequence(), draft.requestHash(),
                draft.policyDecisionHash(), draft.resultingUri(), draft.observedEffect(),
                draft.externalNavigationAttempted(), draft.externalNavigationBlocked(),
                draft.networkMutationAttempted(), draft.networkMutationBlocked(), draft.artifacts(),
                draft.startedAt(), draft.finishedAt(), draft.serverReceiptId(),
                codec.claimHash(Operation.ACTION, receiptId, request.requestHash(), draft));
    }

    private BrowserSessionClosedClaim closeBlocking(LocalSession session, CloseSessionRequest request) {
        boolean coordinatesMatch = request.sessionId().equals(session.sessionId)
                && request.scope().equals(session.openRequest.scope())
                && request.journeyId().equals(session.openRequest.journeyId())
                && request.runId().equals(session.openRequest.runId())
                && request.planHash().equals(session.openRequest.planHash())
                && request.actionPlanHash().equals(session.openRequest.actionPlanHash())
                && request.recordedActions() == session.recordedActions;
        Instant closedAt = notBefore(timeSource.now(), notBefore(request.requestedAt(), session.lastFinished));
        Destruction destruction = destroyBlocking(session);
        if (!coordinatesMatch) throw rejected("J4_LOCAL_CLOSE_COORDINATES_INVALID");
        UUID receiptId = LocalBrowserReceiptCodec.stableReceiptId(
                Operation.CLOSE, request.scope().workspaceId(), request.idempotencyKey());
        BrowserSessionClosedClaim draft = new BrowserSessionClosedClaim(
                session.sessionId, request.requestHash(), request.traceHash(), request.recordedActions(),
                destruction.profileDestroyed(), destruction.storageDestroyed(), closedAt,
                receiptId.toString(), PLACEHOLDER_HASH);
        return new BrowserSessionClosedClaim(
                draft.sessionId(), draft.requestHash(), draft.traceHash(), draft.recordedActions(),
                draft.profileDestroyed(), draft.storageDestroyed(), draft.closedAt(),
                draft.serverReceiptId(),
                codec.claimHash(Operation.CLOSE, receiptId, request.requestHash(), draft));
    }

    private List<BrowserArtifactClaim> executeAction(
            LocalSession session,
            PerformActionRequest request,
            Instant capturedAt
    ) {
        BrowserActionKind kind = request.intent().kind();
        return switch (kind) {
            case NAVIGATE -> {
                if (!addressPolicy.allows(session.openRequest.allowedOrigins(), request.intent().targetUri())) {
                    throw rejected("J4_LOCAL_NAVIGATION_OUTSIDE_ALLOWLIST");
                }
                navigate(session, request.intent().targetUri());
                yield List.of();
            }
            case READ_PAGE -> {
                session.page.evaluate("() => document.readyState");
                yield List.of();
            }
            case SCROLL -> {
                session.page.evaluate("() => window.scrollBy(0, Math.min(window.innerHeight, 800))");
                yield List.of();
            }
            case TAKE_SCREENSHOT -> {
                session.page.evaluate(SCREENSHOT_MASK_SCRIPT);
                byte[] sourceScreenshot = session.page.screenshot(new Page.ScreenshotOptions()
                        .setTimeout(remainingTimeout(session.openRequest.expiresAt()).toMillis()));
                byte[] screenshot = sanitizeScreenshot(sourceScreenshot);
                yield List.of(artifactStore.persist(
                        artifactId(session, request, EvidenceKind.SCREENSHOT),
                        EvidenceKind.SCREENSHOT, screenshot, capturedAt));
            }
            case CAPTURE_HAR -> List.of(artifactStore.persist(
                    artifactId(session, request, EvidenceKind.HAR), EvidenceKind.HAR,
                    encodeHar(session), capturedAt));
            case READ_CONSOLE -> List.of(artifactStore.persist(
                    artifactId(session, request, EvidenceKind.CONSOLE), EvidenceKind.CONSOLE,
                    encodeConsole(session), capturedAt));
            case ACCESSIBILITY_SCAN -> List.of(artifactStore.persist(
                    artifactId(session, request, EvidenceKind.ACCESSIBILITY), EvidenceKind.ACCESSIBILITY,
                    encodeAccessibility(session), capturedAt));
            default -> throw rejected("J4_LOCAL_ACTION_MATERIAL_UNAVAILABLE");
        };
    }

    private void installGuards(LocalSession session) {
        session.context.route("**/*", route -> {
            Request request = route.request();
            boolean allowed = addressPolicy.allowsNetworkRequest(
                    session.openRequest.allowedOrigins(), request.url());
            String method = request.method().toUpperCase(Locale.ROOT);
            String blockedReason = "NONE";
            if (!allowed) {
                session.externalAttempts.incrementAndGet();
                blockedReason = "ORIGIN";
            } else if (!READ_ONLY_METHODS.contains(method)) {
                session.mutationAttempts.incrementAndGet();
                blockedReason = "METHOD";
            }
            session.addNetworkEvent(safeNetworkEvent(request, allowed, blockedReason));
            if (!"NONE".equals(blockedReason)) route.abort("blockedbyclient");
            else route.resume();
        });
        session.context.routeWebSocket("**", socket -> {
            session.webSocketAttempts.incrementAndGet();
            socket.close();
        });
        session.context.onDownload(download -> {
            session.downloadAttempts.incrementAndGet();
            download.cancel();
        });
        session.context.onPage(page -> {
            if (session.page != null && page != session.page) {
                session.backgroundPageAttempts.incrementAndGet();
                try {
                    page.close();
                } catch (RuntimeException ignored) {
                    // The intervention counter stops the journey and the context is then destroyed.
                }
            }
        });
        session.context.onDialog(dialog -> dialog.dismiss());
        session.context.onConsoleMessage(message -> {
            String text = Objects.toString(message.text(), "");
            session.addConsoleEvent(new SafeConsoleEvent(
                    session.nextConsoleSequence(), safeToken(message.type()),
                    LocalBrowserReceiptCodec.sha256(text),
                    text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                    timeSource.now()));
        });
    }

    private SafeNetworkEvent safeNetworkEvent(Request request, boolean allowed, String blockedReason) {
        URI uri;
        String origin;
        String pathHash;
        try {
            uri = URI.create(request.url());
            origin = allowed ? normalizedOrigin(uri) : "blocked-origin";
            pathHash = LocalBrowserReceiptCodec.sha256(
                    Objects.toString(uri.getRawPath(), "/") + "?" + Objects.toString(uri.getRawQuery(), ""));
        } catch (RuntimeException error) {
            origin = "invalid-origin";
            pathHash = LocalBrowserReceiptCodec.sha256(request.url());
        }
        return new SafeNetworkEvent(0, safeToken(request.method()), origin, pathHash,
                safeToken(request.resourceType()), request.isNavigationRequest(), blockedReason, timeSource.now());
    }

    private byte[] encodeHar(LocalSession session) {
        List<Map<String, Object>> entries = session.networkEvents.stream().map(event -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sequence", event.sequence());
            item.put("method", event.method());
            item.put("origin", event.origin());
            item.put("pathHash", event.pathHash());
            item.put("resourceType", event.resourceType());
            item.put("navigation", event.navigation());
            item.put("blockedReason", event.blockedReason());
            item.put("observedAt", event.observedAt().toString());
            return Map.copyOf(item);
        }).toList();
        return jsonBytes(Map.of("schemaVersion", "j4-sanitized-har-v1", "entries", entries));
    }

    private byte[] encodeConsole(LocalSession session) {
        List<Map<String, Object>> entries = session.consoleEvents.stream().map(event -> Map.<String, Object>of(
                "sequence", event.sequence(), "level", event.level(),
                "messageHash", event.messageHash(), "byteLength", event.byteLength(),
                "observedAt", event.observedAt().toString())).toList();
        return jsonBytes(Map.of("schemaVersion", "j4-sanitized-console-v1", "entries", entries));
    }

    /** Re-encoding strips all optional PNG chunks before the durable write. */
    private byte[] sanitizeScreenshot(byte[] source) {
        try {
            var image = ImageIO.read(new ByteArrayInputStream(source));
            if (image == null || image.getWidth() < 1 || image.getHeight() < 1
                    || (long) image.getWidth() * image.getHeight() > 20_000_000L) {
                throw rejected("J4_LOCAL_SCREENSHOT_DECODE_INVALID");
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", output)) {
                throw rejected("J4_LOCAL_SCREENSHOT_ENCODER_MISSING");
            }
            return output.toByteArray();
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J4_LOCAL_SCREENSHOT_SANITIZATION_FAILED", error);
        }
    }

    @SuppressWarnings("unchecked")
    private byte[] encodeAccessibility(LocalSession session) {
        Object result = session.page.evaluate("""
                () => ({
                  imagesWithoutAlt: document.querySelectorAll('img:not([alt])').length,
                  inputsWithoutLabel: [...document.querySelectorAll('input,select,textarea')]
                    .filter(element => !element.labels || element.labels.length === 0).length,
                  buttonsWithoutName: [...document.querySelectorAll('button')]
                    .filter(element => !(element.getAttribute('aria-label') || element.textContent || '').trim()).length,
                  headings: document.querySelectorAll('h1,h2,h3,h4,h5,h6').length,
                  landmarks: document.querySelectorAll('main,nav,header,footer,aside,[role=main],[role=navigation]').length
                })
                """);
        Map<String, Object> counts = result instanceof Map<?, ?> map
                ? mapper.convertValue(map, LinkedHashMap.class) : Map.of();
        return jsonBytes(Map.of("schemaVersion", "j4-sanitized-accessibility-v1",
                "entries", List.of(Map.of("counts", counts))));
    }

    private <R, C> Mono<C> existing(
            Operation operation,
            UUID workspaceId,
            String key,
            R request,
            Class<R> requestType,
            Class<C> claimType
    ) {
        return ledger.findByKey(operation, workspaceId, key).map(stored -> {
            R sourceRequest = codec.decodeRequest(stored, requestType);
            if (!request.equals(sourceRequest)
                    || !stored.documentHash().equals(codec.documentHash(stored.requestJson(), stored.claimJson()))) {
                throw rejected("J4_LOCAL_RECEIPT_IDEMPOTENCY_CONFLICT");
            }
            C sourceClaim = codec.decodeClaim(stored, claimType);
            if (!stored.claimHash().equals(codec.claimHash(operation, stored.receiptId(),
                    stored.requestHash(), sourceClaim))) {
                throw rejected("J4_LOCAL_RECEIPT_SOURCE_MISMATCH");
            }
            return sourceClaim;
        });
    }

    private <T> Mono<T> append(Operation operation, Object request, T claim, Instant createdAt) {
        return ledger.append(codec.encode(operation, request, claim, createdAt))
                .map(stored -> {
                    @SuppressWarnings("unchecked")
                    Class<T> type = (Class<T>) claim.getClass();
                    T source = codec.decodeClaim(stored, type);
                    if (!claim.equals(source)) throw rejected("J4_LOCAL_RECEIPT_APPEND_MISMATCH");
                    return source;
                });
    }

    private void requireSessionBinding(LocalSession session, PerformActionRequest request) {
        OpenSessionRequest open = session.openRequest;
        if (!request.sessionId().equals(session.sessionId)
                || !request.scope().equals(open.scope())
                || !request.journeyId().equals(open.journeyId())
                || !request.runId().equals(open.runId())
                || !request.planHash().equals(open.planHash())
                || !request.actionPlanHash().equals(open.actionPlanHash())) {
            throw rejected("J4_LOCAL_ACTION_COORDINATES_INVALID");
        }
    }

    private void navigate(LocalSession session, String target) {
        session.page.navigate(target, new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                .setTimeout(remainingTimeout(session.openRequest.expiresAt()).toMillis()));
    }

    private void settle(LocalSession session) {
        long millis = Math.min(properties.settleDelay().toMillis(),
                remainingTimeout(session.openRequest.expiresAt()).toMillis());
        if (millis > 0) session.page.waitForTimeout(millis);
    }

    private Duration remainingTimeout(Instant expiresAt) {
        Duration remaining = Duration.between(timeSource.now(), expiresAt);
        if (remaining.isZero() || remaining.isNegative()) throw rejected("J4_LOCAL_TIMEBOX_EXPIRED");
        return remaining.compareTo(properties.actionTimeout()) < 0 ? remaining : properties.actionTimeout();
    }

    private void requireNotExpired(Instant expiresAt) {
        if (!timeSource.now().isBefore(expiresAt)) throw rejected("J4_LOCAL_TIMEBOX_EXPIRED");
    }

    private ActionEffect observedEffect(BrowserActionKind kind) {
        return kind == BrowserActionKind.SCROLL ? ActionEffect.EPHEMERAL_UI : ActionEffect.READ_ONLY;
    }

    private UUID artifactId(LocalSession session, PerformActionRequest request, EvidenceKind kind) {
        String seed = "j4-local-artifact-v1\n" + session.sessionId + "\n"
                + request.intent().actionId() + "\n" + kind;
        return UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String normalizedOrigin(URI uri) {
        int port = uri.getPort() > 0 ? uri.getPort()
                : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
        return uri.getScheme().toLowerCase(Locale.ROOT) + "://"
                + uri.getHost().toLowerCase(Locale.ROOT) + ":" + port;
    }

    private String safeToken(String value) {
        String result = Objects.toString(value, "unknown").replaceAll("[^A-Za-z0-9._:-]", "_");
        if (result.isBlank()) return "unknown";
        return result.length() > 80 ? result.substring(0, 80) : result;
    }

    private byte[] jsonBytes(Object value) {
        try {
            return mapper.writeValueAsBytes(value);
        } catch (Exception error) {
            throw new IllegalStateException("J4_LOCAL_SANITIZED_JSON_ENCODING_FAILED", error);
        }
    }

    private <T> Mono<T> onSession(LocalSession session, Callable<T> action) {
        return Mono.defer(() -> Mono.fromFuture(CompletableFuture.supplyAsync(() -> {
            try {
                return action.call();
            } catch (RuntimeException error) {
                throw error;
            } catch (Exception error) {
                throw new CompletionException(error);
            }
        }, session.executor)));
    }

    private Mono<Void> abort(LocalSession session) {
        if (session.executor.isShutdown()) {
            finishSession(session);
            return Mono.empty();
        }
        return onSession(session, () -> {
            destroyBlocking(session);
            return Boolean.TRUE;
        }).onErrorResume(ignored -> Mono.empty()).then()
                .doFinally(ignored -> finishSession(session));
    }

    private Destruction destroyBlocking(LocalSession session) {
        try {
            if (session.context != null) session.context.close();
        } catch (RuntimeException ignored) {
            // Deletion below is the authoritative result; a failed close can only make it false.
        } finally {
            session.context = null;
        }
        try {
            if (session.playwright != null) session.playwright.close();
        } catch (RuntimeException ignored) {
            // Deletion below is the authoritative result.
        } finally {
            session.playwright = null;
            session.page = null;
        }
        boolean storageDestroyed = runStorage.deleteOwned(session.sessionId);
        return new Destruction(!Files.exists(session.profileRoot, LinkOption.NOFOLLOW_LINKS),
                storageDestroyed && !Files.exists(session.runRoot, LinkOption.NOFOLLOW_LINKS));
    }

    private void finishSession(LocalSession session) {
        sessions.remove(session.sessionId, session);
        session.executor.shutdown();
    }

    private void scrubOrphanRuns() {
        runStorage.scrubOwnedOrphans();
    }

    private Instant notBefore(Instant candidate, Instant minimum) {
        return candidate.isBefore(minimum) ? minimum : candidate;
    }

    private IllegalStateException rejected(String code) {
        return new IllegalStateException(code);
    }

    @Override
    public void close() {
        List<LocalSession> active = List.copyOf(sessions.values());
        for (LocalSession session : active) {
            try {
                backgroundSupervisor.await(
                        "j4-local-browser-abort",
                        abort(session),
                        Duration.ofSeconds(30));
            } catch (RuntimeException ignored) {
                finishSession(session);
            }
        }
    }

    private final class LocalSession {
        private final UUID sessionId;
        private final UUID isolationId;
        private final OpenSessionRequest openRequest;
        private final ValidatedOrigins origins;
        private final LocalExploratoryRunStorage.RunLayout layout;
        private final Path runRoot;
        private final Path profileRoot;
        private final Path temporaryRoot;
        private final Path downloadRoot;
        private final ExecutorService executor;
        private final AtomicInteger externalAttempts = new AtomicInteger();
        private final AtomicInteger mutationAttempts = new AtomicInteger();
        private final AtomicInteger downloadAttempts = new AtomicInteger();
        private final AtomicInteger webSocketAttempts = new AtomicInteger();
        private final AtomicInteger backgroundPageAttempts = new AtomicInteger();
        private final List<SafeNetworkEvent> networkEvents = new ArrayList<>();
        private final List<SafeConsoleEvent> consoleEvents = new ArrayList<>();
        private Playwright playwright;
        private BrowserContext context;
        private Page page;
        private int recordedActions;
        private int networkSequence;
        private int consoleSequence;
        private boolean eventOverflow;
        private Instant lastFinished;

        private LocalSession(
                UUID sessionId,
                UUID isolationId,
                OpenSessionRequest openRequest,
                ValidatedOrigins origins,
                LocalExploratoryRunStorage.RunLayout layout
        ) {
            this.sessionId = sessionId;
            this.isolationId = isolationId;
            this.openRequest = openRequest;
            this.origins = origins;
            this.layout = layout;
            this.runRoot = layout.runRoot();
            this.profileRoot = layout.profileRoot();
            this.temporaryRoot = layout.temporaryRoot();
            this.downloadRoot = layout.downloadRoot();
            this.lastFinished = openRequest.requestedAt();
            this.executor = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "j4-playwright-" + sessionId);
                thread.setDaemon(true);
                return thread;
            });
        }

        private CounterSnapshot snapshot() {
            return new CounterSnapshot(externalAttempts.get(), mutationAttempts.get(),
                    downloadAttempts.get(), webSocketAttempts.get(), backgroundPageAttempts.get());
        }

        private void addNetworkEvent(SafeNetworkEvent event) {
            if (networkEvents.size() >= MAX_EVENTS) {
                eventOverflow = true;
                return;
            }
            networkEvents.add(new SafeNetworkEvent(++networkSequence, event.method(), event.origin(),
                    event.pathHash(), event.resourceType(), event.navigation(),
                    event.blockedReason(), event.observedAt()));
        }

        private int nextConsoleSequence() {
            return ++consoleSequence;
        }

        private void addConsoleEvent(SafeConsoleEvent event) {
            if (consoleEvents.size() >= MAX_EVENTS) {
                eventOverflow = true;
                return;
            }
            consoleEvents.add(event);
        }
    }

    private record CounterSnapshot(
            int external, int mutation, int download, int webSocket, int backgroundPage
    ) { }
    private record Destruction(boolean profileDestroyed, boolean storageDestroyed) { }
    private record SafeNetworkEvent(
            int sequence, String method, String origin, String pathHash, String resourceType,
            boolean navigation, String blockedReason, Instant observedAt
    ) { }
    private record SafeConsoleEvent(
            int sequence, String level, String messageHash, int byteLength, Instant observedAt
    ) { }
}
