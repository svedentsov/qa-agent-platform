package com.svedentsov.qa.audit.api;

import com.svedentsov.qa.audit.application.AuditQueryService;
import com.svedentsov.qa.audit.application.AuditSensitiveViewService;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.security.AuditQueryRateLimiter;
import com.svedentsov.qa.audit.security.AuditRecentAuthenticationPolicy;
import com.svedentsov.qa.audit.security.AuditScopeAuthorizer;
import com.svedentsov.qa.iam.api.IamAdminPermission;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.function.Supplier;

@RestController
@RequestMapping("/api/v1/audit")
public final class AuditQueryController {

    private final AuditQueryService queries;
    private final AuditScopeAuthorizer scopes;
    private final PermissionDecisionService permissions;
    private final AuditSensitiveViewService sensitiveViews;
    private final AuditTargetDeepLinkService targetLinks;
    private final AuditRecentAuthenticationPolicy recentAuthentication;
    private final AuditQueryRateLimiter rateLimiter;

    private final boolean uiEnabled;
    private final boolean exportEnabled;

    public AuditQueryController(
            AuditQueryService queries,
            AuditScopeAuthorizer scopes,
            PermissionDecisionService permissions,
            AuditSensitiveViewService sensitiveViews,
            AuditTargetDeepLinkService targetLinks,
            AuditRecentAuthenticationPolicy recentAuthentication,
            AuditQueryRateLimiter rateLimiter,
            @Value("${app.audit.ui.enabled:true}") boolean uiEnabled,
            @Value("${app.audit.export.enabled:false}") boolean exportEnabled
    ) {
        this.queries = queries;
        this.scopes = scopes;
        this.permissions = permissions;
        this.sensitiveViews = sensitiveViews;
        this.targetLinks = targetLinks;
        this.recentAuthentication = recentAuthentication;
        this.rateLimiter = rateLimiter;
        this.uiEnabled = uiEnabled;
        this.exportEnabled = exportEnabled;
    }

    @GetMapping("/events")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_VIEW)
    public Mono<ResponseEntity<AuditApiDtos.EventPage>> events(
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return scopes.requireViewScope()
                .flatMap(scope -> whenUiEnabled(() -> rate(scope, AuditQueryRateLimiter.Operation.QUERY)
                        .then(queries.list(parameters, scope))))
                .map(this::noStore);
    }

    @GetMapping("/events/{eventId}")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_VIEW)
    public Mono<ResponseEntity<AuditApiDtos.EventDetail>> event(@PathVariable String eventId) {
        return scopes.requireViewScope()
                .flatMap(scope -> whenUiEnabled(() -> rate(scope, AuditQueryRateLimiter.Operation.QUERY)
                        .then(queries.detail(eventId, scope))))
                .flatMap(targetLinks::authorize)
                .map(this::noStore);
    }

    @GetMapping("/events/{eventId}/related")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_VIEW)
    public Mono<ResponseEntity<AuditApiDtos.RelatedEvents>> related(
            @PathVariable String eventId,
            @RequestParam(required = false) String limit
    ) {
        return scopes.requireViewScope()
                .flatMap(scope -> whenUiEnabled(() -> rate(scope, AuditQueryRateLimiter.Operation.QUERY)
                        .then(queries.related(eventId, limit, scope))))
                .map(this::noStore);
    }

    @GetMapping("/facets")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_VIEW)
    public Mono<ResponseEntity<AuditApiDtos.Facets>> facets(
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return scopes.requireViewScope()
                .flatMap(scope -> whenUiEnabled(() -> rate(scope, AuditQueryRateLimiter.Operation.METADATA)
                        .then(queries.facets(parameters, scope))))
                .map(this::noStore);
    }

    @GetMapping("/summary")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_VIEW)
    public Mono<ResponseEntity<AuditApiDtos.Summary>> summary(
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return scopes.requireViewScope()
                .flatMap(scope -> whenUiEnabled(() -> rate(scope, AuditQueryRateLimiter.Operation.METADATA)
                        .then(queries.summary(parameters, scope))))
                .map(this::noStore);
    }

    @GetMapping("/events/new")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_VIEW)
    public Mono<ResponseEntity<AuditApiDtos.NewEventsProbe>> newEvents(
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return scopes.requireViewScope()
                .flatMap(scope -> whenUiEnabled(() -> rate(scope, AuditQueryRateLimiter.Operation.METADATA)
                        .then(queries.newEvents(parameters, scope))))
                .map(this::noStore);
    }

    @PostMapping("/events/{eventId}/sensitive-view")
    @IamAdminPermission(value = IamPermissionCatalog.AUDIT_VIEW_SENSITIVE, freshAuthentication = true)
    public Mono<ResponseEntity<AuditApiDtos.EventDetail>> sensitiveView(
            @PathVariable String eventId,
            Authentication authentication
    ) {
        return scopes.requireSensitiveScope()
                .flatMap(scope -> whenUiEnabled(() -> recentAuthentication.require(authentication)
                        .then(rate(scope, AuditQueryRateLimiter.Operation.SENSITIVE))
                        .then(sensitiveViews.reveal(eventId, scope))))
                .flatMap(targetLinks::authorize)
                .map(this::noStore);
    }

    @GetMapping("/event-types")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_VIEW)
    public Mono<ResponseEntity<List<AuditApiDtos.EventType>>> eventTypes() {
        return scopes.requireViewScope()
                .flatMap(scope -> whenUiEnabled(() -> rate(scope, AuditQueryRateLimiter.Operation.METADATA)
                        .then(Mono.fromSupplier(queries::eventTypes))))
                .map(this::noStore);
    }

    @GetMapping("/capabilities")
    public Mono<ResponseEntity<AuditApiDtos.Capabilities>> capabilities() {
        return scopes.authenticatedHuman()
                .then(Mono.zip(
                        allowedControlPlane(IamPermissionCatalog.AUDIT_VIEW),
                        permissions.can(IamPermissionCatalog.AUDIT_VIEW_SENSITIVE),
                        permissions.can(IamPermissionCatalog.AUDIT_EXPORT),
                        permissions.can(IamPermissionCatalog.AUDIT_ADMIN)
                ))
                .map(result -> new AuditApiDtos.Capabilities(
                        uiEnabled, result.getT1(), result.getT1() && result.getT2(),
                        result.getT1() && result.getT3() && exportEnabled, result.getT1() && result.getT4(),
                        true, AuditQueryService.MAX_LIMIT, 31
                ))
                .map(this::noStore);
    }

    private Mono<Boolean> allowedControlPlane(String permission) {
        return permissions.requireAdminControlPlane(permission)
                .thenReturn(true)
                .onErrorReturn(false);
    }

    private Mono<Void> rate(AuditAuthorizedScope scope, AuditQueryRateLimiter.Operation operation) {
        return Mono.fromRunnable(() -> rateLimiter.require(scope.subjectId(), operation));
    }

    private <T> Mono<T> whenUiEnabled(Supplier<Mono<T>> action) {
        return Mono.defer(() -> uiEnabled
                ? action.get()
                : Mono.error(AuditQueryException.accessDenied()));
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(body);
    }
}
