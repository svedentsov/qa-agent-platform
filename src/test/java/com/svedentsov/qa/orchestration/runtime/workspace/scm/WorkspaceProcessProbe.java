package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;

/** Отдельный JVM-процесс для атакующих проверок исполнителя процессов. */
public final class WorkspaceProcessProbe {

    private WorkspaceProcessProbe() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "environment" : args[0];
        switch (mode) {
            case "environment" -> printEnvironment();
            case "large-output" -> printLargeOutput();
            case "spawn-child" -> spawnChild(true);
            case "spawn-child-and-exit" -> spawnChild(false);
            case "sleep" -> Thread.sleep(Duration.ofMinutes(5).toMillis());
            default -> throw new IllegalArgumentException("Unknown probe mode: " + mode);
        }
    }

    private static void printEnvironment() {
        System.out.println("SECRET=" + System.getenv("ORCH_SECRET_SHOULD_NOT_LEAK"));
        System.out.println("PROMPT=" + System.getenv("GIT_TERMINAL_PROMPT"));
        System.out.println("INTERACTIVE=" + System.getenv("GCM_INTERACTIVE"));
        System.out.println("NOSYSTEM=" + System.getenv("GIT_CONFIG_NOSYSTEM"));
        System.out.println("GLOBAL=" + System.getenv("GIT_CONFIG_GLOBAL"));
        System.out.println("LFS_SKIP=" + System.getenv("GIT_LFS_SKIP_SMUDGE"));
        System.out.println("ASKPASS=" + System.getenv("SSH_ASKPASS_REQUIRE"));
    }

    private static void printLargeOutput() {
        System.out.print("OUT-BEGIN\n" + "O".repeat(256 * 1024));
        System.out.flush();
        System.err.print("ERR-BEGIN\n" + "E".repeat(256 * 1024));
        System.err.flush();
    }

    private static void spawnChild(boolean keepParentAlive) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", executable("java")).toString();
        Process child = new ProcessBuilder(
            java,
            "-cp",
            System.getProperty("java.class.path"),
            WorkspaceProcessProbe.class.getName(),
            "sleep"
        ).start();
        System.out.println("CHILD_PID=" + child.pid());
        System.out.flush();
        Thread.sleep(keepParentAlive ? Duration.ofMinutes(5).toMillis() : 250);
    }

    private static String executable(String name) {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
            ? name + ".exe"
            : name;
    }
}
