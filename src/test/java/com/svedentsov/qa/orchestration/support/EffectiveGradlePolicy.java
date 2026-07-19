package com.svedentsov.qa.orchestration.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads only the Gradle policy fragments that are explicitly connected to the root project.
 */
public final class EffectiveGradlePolicy {

    private static final Path ROOT = Path.of("").toAbsolutePath().normalize();
    private static final String BOOTSTRAP = "gradle/qa-platform-bootstrap.settings.gradle";
    private static final List<String> REQUIRED_FRAGMENTS = List.of(
            "qa-platform-base.gradle",
            "qa-platform-assistant-contracts.gradle",
            "qa-platform-verification.gradle",
            "qa-platform-quality.gradle",
            "qa-platform-lifecycle.gradle"
    );
    private static final Pattern SETTINGS_CONNECTION = Pattern.compile(
            "(?m)^\\s*apply\\s+from:\\s*file\\(\\s*['\"]"
                    + Pattern.quote(BOOTSTRAP)
                    + "['\"]\\s*\\)\\s*$"
    );
    private static final Pattern ROOT_PROJECT_GUARD = Pattern.compile(
            "(?s)gradle\\.beforeProject\\s*\\{\\s*project\\s*->.*?"
                    + "if\\s*\\(\\s*project\\.path\\s*!=\\s*':'\\s*\\)\\s*\\{\\s*return\\s*\\}"
    );
    private static final Pattern FRAGMENT_CONNECTION = Pattern.compile(
            "(?s)project\\.afterEvaluate\\s*\\{\\s*\\[\\s*"
                    + REQUIRED_FRAGMENTS.stream()
                    .map(name -> Pattern.quote("'" + name + "'"))
                    .collect(Collectors.joining("\\s*,\\s*"))
                    + "\\s*\\]\\s*\\.each\\s*\\{\\s*scriptName\\s*->\\s*"
                    + "project\\.apply\\s+from:\\s*project\\.rootProject\\.file"
                    + "\\(\\s*\"gradle/\\$\\{scriptName}\"\\s*\\)"
    );

    private final String bootstrapSource;
    private final Map<String, String> fragments;

    private EffectiveGradlePolicy(String bootstrapSource, Map<String, String> fragments) {
        this.bootstrapSource = bootstrapSource;
        this.fragments = Collections.unmodifiableMap(new LinkedHashMap<>(fragments));
    }

    public static EffectiveGradlePolicy load() throws IOException {
        String settings = readRequired(ROOT.resolve("settings.gradle"));
        String executableSettings = withoutComments(settings);
        requireExactlyOne(
                SETTINGS_CONNECTION,
                executableSettings,
                "settings.gradle must apply " + BOOTSTRAP + " exactly once"
        );

        String bootstrap = readRequired(ROOT.resolve(BOOTSTRAP));
        String executableBootstrap = withoutComments(bootstrap);
        requireExactlyOne(
                ROOT_PROJECT_GUARD,
                executableBootstrap,
                BOOTSTRAP + " must attach policy only to the root project"
        );
        requireExactlyOne(
                FRAGMENT_CONNECTION,
                executableBootstrap,
                BOOTSTRAP + " must explicitly apply every required policy fragment in the reviewed order"
        );
        requireContains(executableBootstrap, "project.pluginManager.apply('jacoco')");
        requireContains(executableBootstrap, "project.pluginManager.apply('info.solidsoft.pitest')");

        Map<String, String> fragments = new LinkedHashMap<>();
        for (String fragment : REQUIRED_FRAGMENTS) {
            fragments.put(fragment, readRequired(ROOT.resolve("gradle").resolve(fragment)));
        }
        return new EffectiveGradlePolicy(bootstrap, fragments);
    }

    public String source() {
        StringBuilder source = new StringBuilder(bootstrapSource);
        fragments.forEach((name, content) -> source
                .append("\n/* connected policy fragment: ")
                .append(name)
                .append(" */\n")
                .append(content));
        return source.toString();
    }

    public String fragment(String name) {
        String source = fragments.get(name);
        if (source == null) {
            throw new IllegalArgumentException("Gradle policy fragment is not connected: " + name);
        }
        return source;
    }

    private static String readRequired(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException("Required Gradle policy file is missing: " + ROOT.relativize(path));
        }
        String source = Files.readString(path);
        if (source.isBlank()) {
            throw new IllegalStateException("Required Gradle policy file is empty: " + ROOT.relativize(path));
        }
        return source.replace("\r\n", "\n");
    }

    private static String withoutComments(String source) {
        return source
                .replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)//.*$", "");
    }

    private static void requireExactlyOne(Pattern pattern, String source, String message) {
        Matcher matcher = pattern.matcher(source);
        if (!matcher.find() || matcher.find()) {
            throw new IllegalStateException(message);
        }
    }

    private static void requireContains(String source, String expected) {
        if (!source.contains(expected)) {
            throw new IllegalStateException(BOOTSTRAP + " is missing required connection: " + expected);
        }
    }
}
