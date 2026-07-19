package com.svedentsov.qa.audit.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.OpenAPIV3Parser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.LinkedHashSet;
import java.lang.reflect.Method;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import com.svedentsov.qa.audit.export.AuditExportController;

import static org.assertj.core.api.Assertions.assertThat;

class AuditOpenApiContractTest {

    private static final Path CONTRACT = Path.of("src/main/resources/openapi/audit-v1.yaml");

    @Test
    void versionedContractCoversEveryAuditReadRouteAndNeverDefinesStoragePayloadFields() throws Exception {
        OpenAPI openApi = new OpenAPIV3Parser().read(CONTRACT.toString());
        assertThat(openApi).isNotNull();
        assertThat(openApi.getInfo().getVersion()).isEqualTo("1.1.0");
        assertThat(openApi.getPaths().keySet()).containsExactlyInAnyOrderElementsOf(Set.of(
                "/api/v1/audit/events",
                "/api/v1/audit/events/new",
                "/api/v1/audit/events/{eventId}",
                "/api/v1/audit/events/{eventId}/related",
                "/api/v1/audit/events/{eventId}/sensitive-view",
                "/api/v1/audit/facets",
                "/api/v1/audit/summary",
                "/api/v1/audit/event-types",
                "/api/v1/audit/capabilities",
                "/api/v1/audit/exports",
                "/api/v1/audit/exports/{jobId}",
                "/api/v1/audit/exports/{jobId}/download"
        ));
        assertThat(openApi.getPaths().get("/api/v1/audit/events/{eventId}/sensitive-view").getPost())
                .isNotNull();
        Schema<?> sourceHealthStatus = (Schema<?>) openApi.getComponents().getSchemas()
                .get("SourceHealth").getProperties().get("status");
        assertThat(sourceHealthStatus.getEnum().stream().map(String::valueOf).toList())
                .containsExactly("CURRENT", "PARTIAL", "DEGRADED", "UNKNOWN");
        Schema<?> capabilities = openApi.getComponents().getSchemas().get("Capabilities");
        assertThat(capabilities.getRequired()).contains(
                "uiEnabled", "view", "viewSensitive", "export", "administer",
                "instanceScopeOnly", "maxPageSize", "maxRangeDays"
        );
        assertThat(((Schema<?>) capabilities.getProperties().get("uiEnabled")).getType())
                .isEqualTo("boolean");
        assertThat(openApi.getPaths().get("/api/v1/audit/events").getGet().getParameters())
                .extracting(parameter -> parameter.get$ref() == null ? parameter.getName() : parameter.get$ref())
                .contains("cursor", "limit");

        Set<String> controllerPaths = new LinkedHashSet<>();
        collectControllerPaths(AuditQueryController.class, controllerPaths);
        collectControllerPaths(AuditExportController.class, controllerPaths);
        assertThat(controllerPaths).containsExactlyInAnyOrderElementsOf(openApi.getPaths().keySet());

        assertThat(openApi.getPaths().get("/api/v1/audit/exports").getPost()).isNotNull();
        assertThat(openApi.getPaths().get("/api/v1/audit/exports").getPost().getParameters())
                .extracting(parameter -> parameter.getName()).contains("X-XSRF-TOKEN");
        assertThat(openApi.getPaths().get("/api/v1/audit/exports/{jobId}").getDelete()).isNotNull();
        assertThat(openApi.getPaths().get("/api/v1/audit/exports/{jobId}/download").getGet()
                .getParameters()).extracting(parameter -> parameter.getName())
                .contains("X-Audit-Download-Token");

        String source = Files.readString(CONTRACT, StandardCharsets.UTF_8);
        assertThat(source).doesNotContain(
                "canonicalPayload", "integrityHash", "remoteAddress", "userAgent", "tokenFingerprint",
                "artifactRef", "download_token"
        );
    }

    private static void collectControllerPaths(Class<?> controller, Set<String> paths) {
        RequestMapping root = controller.getAnnotation(RequestMapping.class);
        for (Method method : controller.getDeclaredMethods()) {
            GetMapping get = method.getAnnotation(GetMapping.class);
            PostMapping post = method.getAnnotation(PostMapping.class);
            DeleteMapping delete = method.getAnnotation(DeleteMapping.class);
            if (get != null) {
                paths.add(root.value()[0] + first(get.value()));
            }
            if (post != null) {
                paths.add(root.value()[0] + first(post.value()));
            }
            if (delete != null) {
                paths.add(root.value()[0] + first(delete.value()));
            }
        }
    }

    private static String first(String[] values) {
        return values.length == 0 ? "" : values[0];
    }
}
