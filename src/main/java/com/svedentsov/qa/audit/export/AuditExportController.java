package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.security.AuditQueryRateLimiter;
import com.svedentsov.qa.audit.security.AuditRecentAuthenticationPolicy;
import com.svedentsov.qa.audit.security.AuditScopeAuthorizer;
import com.svedentsov.qa.iam.api.IamAdminPermission;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/audit/exports")
public final class AuditExportController {

    public static final String DOWNLOAD_TOKEN_HEADER = "X-Audit-Download-Token";

    private final AuditExportService exports;
    private final AuditScopeAuthorizer scopes;
    private final AuditRecentAuthenticationPolicy recentAuthentication;
    private final AuditQueryRateLimiter rateLimiter;

    public AuditExportController(
            AuditExportService exports,
            AuditScopeAuthorizer scopes,
            AuditRecentAuthenticationPolicy recentAuthentication,
            AuditQueryRateLimiter rateLimiter
    ) {
        this.exports = exports;
        this.scopes = scopes;
        this.recentAuthentication = recentAuthentication;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping
    @IamAdminPermission(value = IamPermissionCatalog.AUDIT_EXPORT, freshAuthentication = true)
    public Mono<ResponseEntity<AuditExportApiDtos.Created>> create(
            @RequestBody AuditExportApiDtos.CreateRequest request,
            Authentication authentication
    ) {
        return scopes.requireExportScope()
                .flatMap(scope -> recentAuthentication.require(authentication)
                        .then(rate(scope))
                        .then(exports.create(request, scope)))
                .map(created -> ResponseEntity.accepted()
                        .location(URI.create("/api/v1/audit/exports/" + created.jobId()))
                        .cacheControl(CacheControl.noStore().mustRevalidate())
                        .body(created));
    }

    @GetMapping("/{jobId}")
    @IamAdminPermission(IamPermissionCatalog.AUDIT_EXPORT)
    public Mono<ResponseEntity<AuditExportApiDtos.Status>> status(@PathVariable String jobId) {
        return scopes.requireExportScope()
                .flatMap(scope -> rate(scope).then(exports.status(jobId(jobId), scope)))
                .map(this::noStore);
    }

    @DeleteMapping("/{jobId}")
    @IamAdminPermission(value = IamPermissionCatalog.AUDIT_EXPORT, freshAuthentication = true)
    public Mono<ResponseEntity<AuditExportApiDtos.Status>> cancel(
            @PathVariable String jobId,
            Authentication authentication
    ) {
        return scopes.requireExportScope()
                .flatMap(scope -> recentAuthentication.require(authentication)
                        .then(rate(scope))
                        .then(exports.cancel(jobId(jobId), scope)))
                .map(this::noStore);
    }

    @GetMapping("/{jobId}/download")
    @IamAdminPermission(value = IamPermissionCatalog.AUDIT_EXPORT, freshAuthentication = true)
    public Mono<ResponseEntity<byte[]>> download(
            @PathVariable String jobId,
            @RequestHeader(DOWNLOAD_TOKEN_HEADER) String downloadToken,
            Authentication authentication
    ) {
        return scopes.requireExportScope()
                .flatMap(scope -> recentAuthentication.require(authentication)
                        .then(rate(scope))
                        .then(exports.download(jobId(jobId), downloadToken, scope)))
                .map(download -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore().mustRevalidate())
                        .header(HttpHeaders.PRAGMA, "no-cache")
                        .header("X-Content-Type-Options", "nosniff")
                        .header(HttpHeaders.CONTENT_DISPOSITION,
                                ContentDisposition.attachment().filename(download.filename()).build().toString())
                        .contentType(MediaType.parseMediaType(download.contentType()))
                        .body(download.bytes()));
    }

    private Mono<Void> rate(AuditAuthorizedScope scope) {
        return Mono.fromRunnable(() -> rateLimiter.require(scope.subjectId(), AuditQueryRateLimiter.Operation.EXPORT));
    }

    private UUID jobId(String value) {
        try {
            return UUID.fromString(value);
        } catch (RuntimeException exception) {
            throw AuditExportException.notFound();
        }
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }
}
