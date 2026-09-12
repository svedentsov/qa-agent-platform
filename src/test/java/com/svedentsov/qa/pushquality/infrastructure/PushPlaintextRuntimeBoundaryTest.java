package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** No payload fixtures or filesystem writes: validates the real runtime classes. */
class PushPlaintextRuntimeBoundaryTest {
    @Test
    void obsoleteEncryptionSettingsCannotEnableRuntimeCryptography() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("removed-settings", Map.of(
                "app.pushquality.storage.encryption-key", "not-a-key",
                "app.pushquality.storage.legacy-encryption-key", "not-a-key",
                "app.pushquality.storage.root", "/unused-plaintext-boundary")));
            context.registerBean(org.springframework.r2dbc.core.DatabaseClient.class, () -> {
                var database = org.mockito.Mockito.mock(org.springframework.r2dbc.core.DatabaseClient.class);
                org.mockito.Mockito.when(database.getConnectionFactory())
                    .thenReturn(org.mockito.Mockito.mock(io.r2dbc.spi.ConnectionFactory.class));
                return database;
            });
            context.register(PushQualityStorageProperties.class, PushProjectDictionaryCodec.class,
                PostgresPushQualityDatasetArtifactStore.class, PostgresPushDatasetSemanticArtifactStore.class);
            context.refresh();
            assertThat(context.getBean(PushQualityStorageProperties.class).integritySigningKey()).hasSizeGreaterThanOrEqualTo(32);
            assertThat(context.getBeansOfType(PushProjectDictionaryCodec.class)).hasSize(1);
            assertThat(context.getBeansOfType(com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort.class))
                .hasSize(1);
            assertThat(context.getBeansOfType(com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.class))
                .hasSize(1);
        }
    }

    @Test
    void runtimeStorageHasNoCipherCallsOrMaintenanceDependency() throws Exception {
        var violations = new ArrayList<String>();
        for (Class<?> type : List.of(PushQualityStorageProperties.class, PushProjectDictionaryCodec.class,
                com.svedentsov.qa.shared.security.ProductionSecurityStartupValidator.class,
                PostgresPushQualityDatasetArtifactStore.class, PostgresPushDatasetRunArtifactStore.class,
                PostgresPushDatasetSemanticArtifactStore.class, PushDatasetRunDatabaseArtifacts.class,
                PushNormalizedContentCodec.class,
                com.svedentsov.qa.audit.export.PostgresAuditExportArtifactStore.class,
                com.svedentsov.qa.audit.export.AuditExportProperties.class,
                com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.PostgresLocalJ6TestDataGateway.class,
                com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.LocalJ6TestDataProperties.class,
                com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.PostgresJ6TestDataContextRepository.class,
                com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextService.class)) {
            try (var input = type.getResourceAsStream(type.getSimpleName() + ".class")) {
                assertThat(input).isNotNull();
                new ClassReader(input).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                               String signature, String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override public void visitLdcInsn(Object value) {
                                if (value instanceof String text
                                        && (text.contains("pgp_sym_encrypt") || text.contains("pgp_sym_decrypt")
                                            || text.contains("encryption-key") || text.contains("ENCRYPTION_KEY")))
                                    violations.add(type.getSimpleName() + "#" + name + "->crypto setting/SQL");
                            }
                            @Override public void visitMethodInsn(int opcode, String owner, String method,
                                                                  String desc, boolean isInterface) {
                                if (owner.startsWith("javax/crypto/Cipher")
                                        || owner.endsWith("/PushQualityAesGcmCipher")
                                        || owner.endsWith("/PushAuditLegacyPayloadReader")
                                        || owner.endsWith("/PushAuditRunPlaintextMigration")
                                        || owner.endsWith("/PushRetiredPromptMigration")
                                        || owner.endsWith("/PushLegacyPromptInventory")
                                        || owner.endsWith("/PushProjectDictionaryPlaintextMigration")
                                        || owner.startsWith("java/nio/file/")
                                        || owner.equals("java/io/FileInputStream")
                                        || owner.equals("java/io/FileOutputStream")
                                        || owner.equals("java/lang/ProcessBuilder"))
                                    violations.add(type.getSimpleName() + "#" + name + "->" + owner);
                            }
                        };
                    }
                }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        assertThat(violations).isEmpty();
    }
}
