package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.springframework.stereotype.Service;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ScheduleFailureSignatureService {

    private static final int MAX_STACK_TRACE_LENGTH = 12_000;
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern ISO_TIMESTAMP_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}[T ][0-9:.+-]+Z?");
    private static final Pattern IP_PORT_PATTERN = Pattern.compile("\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?\\b");
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\b\\d{2,}\\b");
    private static final Pattern ENDPOINT_PATTERN = Pattern.compile("https?://[^\\s\"'<>]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_ENDPOINT_PATTERN = Pattern.compile("\"endpoint\"\\s*:\\s*\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_SERVICE_PATTERN = Pattern.compile("\"service\"\\s*:\\s*\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    public FailureMetadata metadata(ScheduledJob job,
                                    String handlerClass,
                                    String failureType,
                                    String errorMessage,
                                    String resultData,
                                    Throwable error) {
        String resolvedHandler = firstNonBlank(handlerClass, job == null ? null : job.getHandlerClass(), "неизвестно");
        String resolvedFailureType = firstNonBlank(failureType, "HANDLER_ERROR");
        String source = firstNonBlank(errorMessage, resultData, error == null ? null : error.getMessage(), "");
        String endpoint = firstNonBlank(extractEndpoint(resultData), extractEndpoint(errorMessage));
        String service = firstNonBlank(extractService(resultData), serviceFromEndpoint(endpoint));
        String normalized = normalize(source);
        if (isTimeout(resolvedFailureType, normalized)) {
            normalized = "timeout";
        }
        String signature = resolvedHandler + "|" + resolvedFailureType + "|" + normalized + "|" + firstNonBlank(endpoint, "");
        String clusterId = "cluster-" + digest(signature).substring(0, 8);
        return new FailureMetadata(
                signature,
                clusterId,
                ownerTeam(job, resolvedHandler),
                service,
                endpoint,
                stackTrace(error)
        );
    }

    public String stackTrace(Throwable error) {
        if (error == null) {
            return null;
        }
        StringWriter stringWriter = new StringWriter();
        error.printStackTrace(new PrintWriter(stringWriter));
        String stackTrace = stringWriter.toString();
        if (stackTrace.length() <= MAX_STACK_TRACE_LENGTH) {
            return stackTrace;
        }
        return stackTrace.substring(0, MAX_STACK_TRACE_LENGTH) + "\n... стек вызовов сокращен";
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "no-message";
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        normalized = UUID_PATTERN.matcher(normalized).replaceAll("<uuid>");
        normalized = ISO_TIMESTAMP_PATTERN.matcher(normalized).replaceAll("<timestamp>");
        normalized = ENDPOINT_PATTERN.matcher(normalized).replaceAll("<endpoint>");
        normalized = IP_PORT_PATTERN.matcher(normalized).replaceAll("<ip>");
        normalized = NUMBER_PATTERN.matcher(normalized).replaceAll("<number>");
        normalized = normalized.replaceAll("\\s+", " ").trim();
        return normalized.length() > 240 ? normalized.substring(0, 240) : normalized;
    }

    private String extractEndpoint(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Matcher jsonMatcher = JSON_ENDPOINT_PATTERN.matcher(value);
        if (jsonMatcher.find()) {
            return jsonMatcher.group(1);
        }
        Matcher matcher = ENDPOINT_PATTERN.matcher(value);
        if (matcher.find()) {
            return matcher.group();
        }
        return null;
    }

    private String extractService(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Matcher matcher = JSON_SERVICE_PATTERN.matcher(value);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String serviceFromEndpoint(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return null;
        }
        String normalized = endpoint
                .replaceFirst("^https?://", "")
                .split("/", 2)[0]
                .split(":", 2)[0];
        if (normalized.isBlank()) {
            return null;
        }
        return normalized;
    }

    private boolean isTimeout(String failureType, String normalizedMessage) {
        return (failureType != null && failureType.toLowerCase(Locale.ROOT).contains("timeout"))
                || (normalizedMessage != null && normalizedMessage.contains("etimedout"));
    }

    private String ownerTeam(ScheduledJob job, String handlerClass) {
        if (job != null && job.getPipelineName() != null && !job.getPipelineName().isBlank()) {
            return job.getPipelineName();
        }
        if (handlerClass == null || handlerClass.isBlank()) {
            return "platform-team";
        }
        String simple = handlerClass;
        int lastDot = simple.lastIndexOf('.');
        if (lastDot > 0) {
            String packageTail = simple.substring(0, lastDot);
            int previousDot = packageTail.lastIndexOf('.');
            String segment = previousDot >= 0 ? packageTail.substring(previousDot + 1) : packageTail;
            if (!segment.isBlank() && !"schedule".equalsIgnoreCase(segment)) {
                return segment.toLowerCase(Locale.ROOT) + "-team";
            }
            simple = simple.substring(lastDot + 1);
        }
        String normalized = simple.replace("Handler", "").replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
        return normalized.isBlank() ? "platform-team" : normalized + "-team";
    }

    private String digest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 digest is unavailable", e);
        }
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    public record FailureMetadata(
            String failureSignature,
            String failureClusterId,
            String ownerTeam,
            String externalService,
            String externalEndpoint,
            String stackTrace
    ) {}
}
