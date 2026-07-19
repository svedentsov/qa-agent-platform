package com.svedentsov.qa.orchestration.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationEndpointAuthorizationBoundaryTest {

    private static final Pattern BASE_MAPPING = Pattern.compile("@RequestMapping\\(\"([^\"]+)\"\\)");
    private static final Pattern REST_CONTROLLER = Pattern.compile("(?m)^\\s*@RestController\\b");
    private final OrchestrationEndpointPermissionPolicy policy = new OrchestrationEndpointPermissionPolicy();

    @Test
    void everyOrchestrationRestControllerLivesInsidePermissionBoundary() throws IOException {
        Path root = Path.of("src/main/java/com/svedentsov/qa/orchestration");
        List<Path> controllers;
        try (var files = Files.walk(root)) {
            controllers = files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(this::isRestController)
                    .toList();
        }

        // The boundary must grow with the controller catalog.  An exact count made every
        // protected J1-J7 endpoint look like an architecture regression merely because a
        // new controller was added; the loop below already proves every discovered
        // controller is classified by the permission policy.
        assertThat(controllers).hasSizeGreaterThanOrEqualTo(20);
        for (Path controller : controllers) {
            String source = Files.readString(controller);
            Matcher mapping = BASE_MAPPING.matcher(source);
            assertThat(mapping.find())
                    .as("class-level @RequestMapping in %s", controller)
                    .isTrue();
            String probePath = mapping.group(1) + "/__authorization_boundary_probe";
            assertThat(policy.requiredPermission(HttpMethod.GET, probePath))
                    .as("GET permission boundary for %s", controller)
                    .contains("ORCHESTRATION_VIEW");
            assertThat(policy.requiredPermission(HttpMethod.POST, probePath))
                    .as("mutation permission boundary for %s", controller)
                    .isPresent();
        }
    }

    private boolean isRestController(Path path) {
        try {
            return REST_CONTROLLER.matcher(Files.readString(path)).find();
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
