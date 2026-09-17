package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.asm.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

/** Checks compiled production classes, not a disabled switch or source-code promise. */
class PushGoldenNativeOnlyBoundaryTest {
    @Test void obsoleteDatasetPublicationRoutesAreAbsent() throws Exception {
        var contract = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
            Files.readString(Path.of("src/main/resources/openapi/push-evaluator-quality-v1.json")));
        var paths = contract.path("paths");
        String dataset = "/api/v1/projects/{projectId}/push-quality/golden-datasets/{goldenDatasetId}";
        for (String suffix : List.of("/release-status", "/release-candidates",
                "/release-candidates/{candidateId}/decision",
                "/release-candidates/{candidateId}/independent-control-evidence"))
            assertThat(paths.has(dataset + suffix)).as(suffix).isFalse();
        assertThat(paths.has("/api/v1/projects/{projectId}/push-quality/golden-programs/{programId}/manifest")).isFalse();
        assertThat(paths.has(dataset + "/overlap-candidates/{candidateId}/decision")).isTrue();
        assertThat(paths.has(dataset + "/release-candidates/{candidateId}/control-isolation")).isTrue();
        var schemas = contract.path("components").path("schemas");
        for (String schema : List.of("MaterializePushQualityGoldenDatasetReleaseRequestV1",
                "RecordPushQualityGoldenIndependentControlRequestV1", "PushQualityGoldenIndependentControlEvidenceV1",
                "PushQualityGoldenDatasetReleaseStatusV1", "PushQualityGoldenDatasetReleaseCandidateV1",
                "DecidePushQualityGoldenDatasetReleaseRequestV1", "PushQualityGoldenDatasetReleaseDecisionV1",
                "PushQualityGoldenManifestEntryV1", "PushQualityGoldenManifestV1"))
            assertThat(schemas.has(schema)).as(schema).isFalse();
        assertThat(schemas.has("PushQualityGoldenControlIsolationReceiptV1")).isTrue();
    }

    @Test void obsoleteOperatorComponentsAndLaunchersAreAbsent() throws Exception {
        for (String name : List.of(
            "api/PushGoldenOperatorArtifactController", "application/PushGoldenOperatorArtifactPort",
            "application/PushGoldenOperatorArtifactService", "infrastructure/PostgresPushGoldenOperatorArtifactRepository",
            "api/PushGoldenReleaseController", "api/PushGoldenDatasetReleaseController", "application/PushGoldenReleaseService",
            "application/PushGoldenReleasePort", "infrastructure/PostgresPushGoldenReleaseRepository",
            "api/PushGoldenEvidenceController", "application/PushGoldenEvidenceReadService", "application/PushGoldenEvidencePort",
            "application/PushGoldenLifecycleEvidence", "infrastructure/PostgresPushGoldenEvidenceRepository")) {
            assertThat(getClass().getClassLoader().getResource("com/svedentsov/qa/pushquality/evaluatorquality/" + name + ".class"))
                .as(name).isNull();
        }
        for (String name : List.of("golden-lifecycle-evidence.sql", "golden-manifest-evidence.sql"))
            assertThat(getClass().getClassLoader().getResource("db/query/" + name)).as(name).isNull();
        try (var paths = Files.walk(Path.of("scripts/push-quality"))) {
            assertThat(paths.filter(Files::isRegularFile).filter(path ->
                path.toString().toLowerCase().matches(".*\\.(ps1|java|mjs|cjs|sh|bat|cmd|cs)$")
                    || path.startsWith(Path.of("scripts/push-quality/tests/fixtures"))
                    || (path.getFileName().toString().startsWith("ai-operated-golden-")
                        && (path.startsWith(Path.of("scripts/push-quality/schemas"))
                            || path.startsWith(Path.of("scripts/push-quality/templates")))))
                .toList()).isEmpty();
        }
    }

    @Test void compiledPushQualityRuntimeCannotDispatchShellsOrReadOperatorArtifacts() throws Exception {
        var violations = new ArrayList<String>();
        var classes = new PathMatchingResourcePatternResolver().getResources(
            "classpath*:com/svedentsov/qa/pushquality/**/*.class");
        String productionRoot = com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetService.class
            .getProtectionDomain().getCodeSource().getLocation().toExternalForm();
        var productionClasses = new ArrayList<org.springframework.core.io.Resource>();
        for (var resource : classes)
            if (resource.getURL().toExternalForm().startsWith(productionRoot)) productionClasses.add(resource);
        assertThat(productionClasses.size()).isGreaterThan(500);
        for (var resource : productionClasses) {
            try (var input = resource.getInputStream()) {
                new ClassReader(input).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                            String signature, String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override public void visitLdcInsn(Object value) {
                                if(value instanceof Handle handle) inspectHandle(handle);
                                if (value instanceof String text && (text.contains("operator-artifacts")
                                    || text.contains("push_quality_golden_operator_artifact")
                                    || text.contains("operator-checkpoint") || text.contains("private-inference/")))
                                    violations.add(resource.getFilename() + "#" + name + ":retired-store");
                            }
                            @Override public void visitMethodInsn(int opcode, String owner, String method,
                                    String desc, boolean isInterface) {
                                if (forbiddenRuntimeAccess(owner,method))
                                    violations.add(resource.getFilename() + "#" + name + ":" + owner);
                            }
                            @Override public void visitInvokeDynamicInsn(String invokedName,String desc,Handle bootstrap,Object... arguments) {
                                inspectHandle(bootstrap);
                                for(Object argument:arguments) if(argument instanceof Handle handle) inspectHandle(handle);
                            }
                            private void inspectHandle(Handle handle) {
                                if(forbiddenRuntimeAccess(handle.getOwner(),handle.getName()))
                                    violations.add(resource.getFilename()+"#"+name+":method-reference:"+handle.getOwner());
                            }
                        };
                    }
                }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test void forbiddenApisPreservePureFilenameValidationAndIntegrityChecks() {
        for(String owner:List.of("java/lang/ProcessBuilder","java/nio/file/Files",
                "java/io/FileInputStream","java/io/FileOutputStream","java/io/RandomAccessFile",
                "java/nio/channels/FileChannel","javax/crypto/Cipher"))
            assertThat(forbiddenRuntimeAccess(owner,"open")).as(owner).isTrue();
        assertThat(forbiddenRuntimeAccess("java/lang/Runtime","exec")).isTrue();
        assertThat(forbiddenRuntimeAccess("java/lang/Runtime","availableProcessors")).isFalse();
        // Path parsing validates an uploaded filename; it neither reads nor writes a file.
        assertThat(forbiddenRuntimeAccess("java/nio/file/Path","of")).isFalse();
        assertThat(forbiddenRuntimeAccess("java/nio/file/Path","getFileName")).isFalse();
        assertThat(forbiddenRuntimeAccess("java/nio/file/Path","toRealPath")).isTrue();
        assertThat(forbiddenRuntimeAccess("java/io/File","delete")).isTrue();
        assertThat(forbiddenRuntimeAccess("javax/crypto/Mac","getInstance")).isFalse();
    }

    @Test void compiledApplicationLimitsEncryptionToIntegrationCredentials() throws Exception {
        String root=com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetService.class
            .getProtectionDomain().getCodeSource().getLocation().toExternalForm();
        String encryption="com/svedentsov/qa/shared/security/EncryptionService";
        var credentialConsumers=List.of("com/svedentsov/qa/integrations/service/IntegrationService",
            "com/svedentsov/qa/integrations/service/IntegrationMigrationService",
            "com/svedentsov/qa/crawler/confluence/ConfluenceCrawlerService");
        var violations=new ArrayList<String>();
        int scanned=0;
        for(var resource:new PathMatchingResourcePatternResolver().getResources("classpath*:com/svedentsov/qa/**/*.class")) {
            if(!resource.getURL().toExternalForm().startsWith(root)) continue;
            scanned++;
            try(var input=resource.getInputStream()) {
                var reader=new ClassReader(input);
                String caller=reader.getClassName();
                reader.accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            private void inspect(String owner,String method) {
                                if(owner.equals("javax/crypto/Cipher") && !caller.equals(encryption))
                                    violations.add(caller+"#"+name+":Cipher");
                                if(owner.equals(encryption) && !caller.equals(encryption) && !credentialConsumers.contains(caller))
                                    violations.add(caller+"#"+name+":credential-service:"+method);
                            }
                            @Override public void visitMethodInsn(int opcode,String owner,String method,String desc,boolean isInterface) {
                                inspect(owner,method);
                            }
                            @Override public void visitLdcInsn(Object value) {
                                if(value instanceof Handle handle) inspect(handle.getOwner(),handle.getName());
                            }
                            @Override public void visitInvokeDynamicInsn(String invoked,String desc,Handle bootstrap,Object... arguments) {
                                inspect(bootstrap.getOwner(),bootstrap.getName());
                                for(Object argument:arguments) if(argument instanceof Handle handle) inspect(handle.getOwner(),handle.getName());
                            }
                        };
                    }
                },ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        assertThat(scanned).isGreaterThan(5000);
        assertThat(violations).isEmpty();
    }

    private static boolean forbiddenRuntimeAccess(String owner,String method) {
        return owner.equals("java/lang/ProcessBuilder")
            || (owner.equals("java/lang/Runtime") && method.equals("exec"))
            || (owner.equals("java/nio/file/Path") && !List.of("of","getFileName","toString",
                "normalize","isAbsolute","getParent","resolve","resolveSibling","relativize",
                "getName","getNameCount","getRoot","startsWith","endsWith","compareTo",
                "equals","hashCode","iterator","subpath").contains(method))
            || (owner.equals("java/nio/file/Paths") && !method.equals("get"))
            || (owner.startsWith("java/nio/file/") && !List.of("java/nio/file/Path",
                "java/nio/file/Paths","java/nio/file/InvalidPathException").contains(owner))
            || List.of("java/io/File","java/io/FileInputStream","java/io/FileOutputStream","java/io/RandomAccessFile",
                "java/nio/channels/FileChannel","java/nio/channels/AsynchronousFileChannel",
                "javax/crypto/Cipher").contains(owner);
    }
}
