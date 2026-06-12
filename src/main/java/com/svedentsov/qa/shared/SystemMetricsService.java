package com.svedentsov.qa.shared;

import com.svedentsov.qa.web.api.dto.SystemMetricsResponse;
import com.svedentsov.qa.web.api.dto.SystemMetricsResponse.GpuInfo;
import com.svedentsov.qa.web.api.dto.SystemMetricsResponse.MemoryInfo;
import io.micrometer.core.annotation.Timed;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Сервис для сбора метрик системы: CPU, Memory, GPU.
 */
@Slf4j
@Service
public class SystemMetricsService {

    private final OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();

    /**
     * Получает текущие метрики системы.
     */
    @Timed(value = "system.metrics.collection", description = "Time to collect system metrics")
    public SystemMetricsResponse getMetrics() {
        return new SystemMetricsResponse(
                getCpuUsage(),
                getCpuTemperature(),
                getMemoryInfo(),
                getGpuInfo()
        );
    }

    /**
     * Получает загрузку CPU в процентах.
     */
    private double getCpuUsage() {
        try {
            // Для Java 17+ используем com.sun.management.OperatingSystemMXBean
            if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
                double cpuLoad = sunOsBean.getCpuLoad() * 100;
                if (cpuLoad >= 0) {
                    return Math.round(cpuLoad * 10.0) / 10.0;
                }
            }
            // Fallback: средняя загрузка системы
            double systemLoadAverage = osBean.getSystemLoadAverage();
            int processors = osBean.getAvailableProcessors();
            if (systemLoadAverage >= 0 && processors > 0) {
                double load = (systemLoadAverage / processors) * 100;
                return Math.round(load * 10.0) / 10.0;
            }
        } catch (Exception e) {
            log.debug("Failed to get CPU usage: {}", e.getMessage());
        }
        return 0.0;
    }

    /**
     * Best-effort сбор температуры CPU. Не все ОС и драйверы отдают этот датчик без доп. прав.
     */
    private Double getCpuTemperature() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (osName.contains("win")) {
                return getWindowsCpuTemperature();
            }
            if (osName.contains("linux")) {
                return getLinuxCpuTemperature();
            }
            if (osName.contains("mac") || osName.contains("darwin")) {
                return getMacCpuTemperature();
            }
        } catch (Exception e) {
            log.debug("Failed to get CPU temperature: {}", e.getMessage());
        }
        return null;
    }

    private Double getWindowsCpuTemperature() {
        return runCommand(
                2,
                "wmic",
                "/namespace:\\\\root\\wmi",
                "PATH",
                "MSAcpi_ThermalZoneTemperature",
                "get",
                "CurrentTemperature",
                "/value"
        )
                .flatMap(this::parseWindowsTemperature)
                .orElse(null);
    }

    private Optional<Double> parseWindowsTemperature(String output) {
        return output.lines()
                .map(String::trim)
                .filter(line -> line.startsWith("CurrentTemperature="))
                .map(line -> line.substring("CurrentTemperature=".length()).trim())
                .map(value -> parseDouble(value, Double.NaN))
                .filter(Double::isFinite)
                .map(value -> (value / 10.0) - 273.15)
                .filter(this::isReasonableTemperature)
                .map(this::roundOneDecimal)
                .findFirst();
    }

    private Double getLinuxCpuTemperature() throws IOException {
        Path thermalRoot = Path.of("/sys/class/thermal");
        if (!Files.isDirectory(thermalRoot)) {
            return null;
        }

        try (var paths = Files.list(thermalRoot)) {
            return paths
                    .filter(path -> path.getFileName().toString().startsWith("thermal_zone"))
                    .map(path -> path.resolve("temp"))
                    .filter(Files::isRegularFile)
                    .map(this::readLinuxTemperature)
                    .flatMap(Optional::stream)
                    .max(Comparator.naturalOrder())
                    .orElse(null);
        }
    }

    private Optional<Double> readLinuxTemperature(Path tempPath) {
        try {
            String raw = Files.readString(tempPath).trim();
            double value = parseDouble(raw, Double.NaN);
            if (!Double.isFinite(value)) {
                return Optional.empty();
            }
            double celsius = value > 1000 ? value / 1000.0 : value;
            if (!isReasonableTemperature(celsius)) {
                return Optional.empty();
            }
            return Optional.of(roundOneDecimal(celsius));
        } catch (Exception e) {
            log.debug("Failed to read Linux temperature from {}: {}", tempPath, e.getMessage());
            return Optional.empty();
        }
    }

    private Double getMacCpuTemperature() {
        return runCommand(2, "osx-cpu-temp")
                .flatMap(output -> output.lines()
                        .map(line -> line.replace("°C", "").replace("C", "").trim())
                        .map(value -> parseDouble(value, Double.NaN))
                        .filter(Double::isFinite)
                        .filter(this::isReasonableTemperature)
                        .map(this::roundOneDecimal)
                        .findFirst())
                .orElse(null);
    }

    /**
     * Получает информацию о памяти.
     */
    private MemoryInfo getMemoryInfo() {
        try {
            if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOsBean) {
                long totalMemory = sunOsBean.getTotalMemorySize();
                long freeMemory = sunOsBean.getFreeMemorySize();
                long usedMemory = totalMemory - freeMemory;

                long totalMb = totalMemory / (1024 * 1024);
                long usedMb = usedMemory / (1024 * 1024);
                double usagePercent = totalMemory > 0
                        ? Math.round((double) usedMemory / totalMemory * 1000.0) / 10.0
                        : 0.0;

                return new MemoryInfo(usedMb, totalMb, usagePercent);
            }
        } catch (Exception e) {
            log.debug("Failed to get memory info: {}", e.getMessage());
        }

        // Fallback через Runtime
        Runtime runtime = Runtime.getRuntime();
        long totalMemory = runtime.totalMemory();
        long freeMemory = runtime.freeMemory();
        long usedMemory = totalMemory - freeMemory;

        long totalMb = totalMemory / (1024 * 1024);
        long usedMb = usedMemory / (1024 * 1024);
        double usagePercent = totalMemory > 0
                ? Math.round((double) usedMemory / totalMemory * 1000.0) / 10.0
                : 0.0;

        return new MemoryInfo(usedMb, totalMb, usagePercent);
    }

    /**
     * Получает информацию о GPU через nvidia-smi.
     */
    private GpuInfo getGpuInfo() {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "nvidia-smi",
                    "--query-gpu=name,utilization.gpu,memory.used,memory.total,temperature.gpu",
                    "--format=csv,noheader,nounits"
            );
            pb.redirectErrorStream(true);

            Process process = pb.start();
            boolean finished = process.waitFor(2, TimeUnit.SECONDS);

            if (!finished) {
                process.destroyForcibly();
                log.debug("nvidia-smi timeout");
                return null;
            }

            if (process.exitValue() != 0) {
                log.debug("nvidia-smi exited with code {}", process.exitValue());
                return null;
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line = reader.readLine();
                if (line != null) {
                    String[] parts = line.split(",");
                    if (parts.length >= 5) {
                        String name = parts[0].trim();
                        double usagePercent = parseDouble(parts[1].trim(), 0.0);
                        long usedMb = parseLong(parts[2].trim(), 0L);
                        long totalMb = parseLong(parts[3].trim(), 0L);
                        double temperature = parseDouble(parts[4].trim(), 0.0);

                        return new GpuInfo(name, usagePercent, usedMb, totalMb, temperature);
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Failed to get GPU info: {}", e.getMessage());
        }
        return null;
    }

    private Optional<String> runCommand(int timeoutSeconds, String... command) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);

            Process process = pb.start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);

            if (!finished) {
                process.destroyForcibly();
                log.debug("{} timeout", command[0]);
                return Optional.empty();
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String output = reader.lines().reduce("", (left, right) -> left + System.lineSeparator() + right);
                if (process.exitValue() != 0) {
                    log.debug("{} exited with code {}", command[0], process.exitValue());
                    return Optional.empty();
                }
                return Optional.of(output);
            }
        } catch (Exception e) {
            log.debug("Failed to run {}: {}", command.length > 0 ? command[0] : "command", e.getMessage());
            return Optional.empty();
        }
    }

    private boolean isReasonableTemperature(double value) {
        return value > 0.0 && value < 130.0;
    }

    private double roundOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double parseDouble(String value, double defaultValue) {
        try {
            return Math.round(Double.parseDouble(value) * 10.0) / 10.0;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private long parseLong(String value, long defaultValue) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
