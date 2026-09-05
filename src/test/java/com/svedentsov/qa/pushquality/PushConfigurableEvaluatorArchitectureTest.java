package com.svedentsov.qa.pushquality;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the production configurable-evaluator path after retirement of the
 * transitional fixed-five inventory. The assertions intentionally cover the
 * stored-version boundary, ordered execution and metadata-driven UI rather
 * than preserving removed V2/V3 implementation details.
 */
@Tag("push-quality-architecture")
class PushConfigurableEvaluatorArchitectureTest {

    private static final Path INVENTORY = Path.of(
        "src/test/resources/pushquality/"
            + "configurable-evaluator-inventory-v1.json"
    );
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> LAYERS = Set.of(
        "DOMAIN",
        "APPLICATION",
        "API",
        "INFRASTRUCTURE",
        "CONTRACT",
        "FRONTEND"
    );

    @Test
    void inventoryAnchorsEveryLayerOfTheGenericRuntime() throws IOException {
        JsonNode inventory = inventory();
        JsonNode components = inventory.path("components");
        Set<String> ids = new HashSet<>();
        Set<String> seenLayers = new HashSet<>();

        assertThat(inventory.path("schemaVersion").asText())
            .isEqualTo("pcqg-configurable-evaluator-inventory-v1");
        assertThat(components.isArray()).isTrue();
        assertThat(components.size()).isGreaterThanOrEqualTo(13);

        for (JsonNode component : components) {
            String id = requiredText(component, "id");
            String layer = requiredText(component, "layer");
            Path path = relativePath(component, "path");
            List<String> symbols = textList(
                component.path("requiredSymbols")
            );

            assertThat(ids.add(id)).as("unique component id %s", id).isTrue();
            assertThat(LAYERS).contains(layer);
            assertThat(path).as("component path for %s", id).isRegularFile();
            assertThat(symbols).as("required symbols for %s", id)
                .hasSizeGreaterThanOrEqualTo(2);
            assertThat(read(path)).as("architecture symbols for %s", id)
                .contains(symbols.toArray(String[]::new));
            seenLayers.add(layer);
        }

        assertThat(seenLayers).containsExactlyInAnyOrderElementsOf(LAYERS);
    }

    @Test
    void v1ContractPinsExactVersionsWithoutFixedEvaluatorCodes()
        throws IOException {
        JsonNode inventory = inventory();
        Path openApiPath = relativePath(inventory, "openApiPath");
        Path clientPath = relativePath(inventory, "generatedClientPath");
        String openApiText = read(openApiPath);
        String client = read(clientPath);
        JsonNode openApi = JSON.readTree(openApiText);
        JsonNode schemas = openApi.at("/components/schemas");
        JsonNode requested = schemas.path(
            "PushEvaluatorProfileV1RequestedBinding"
        );
        JsonNode stored = schemas.path(
            "PushEvaluatorProfileV1EvaluatorBinding"
        );
        JsonNode publication = schemas.path(
            "PushEvaluatorProfileV1Publication"
        );

        assertThat(textList(requested.path("required"))).containsExactly(
            "evaluatorCode",
            "evaluatorVersionId"
        );
        assertThat(fieldNames(requested.path("properties")))
            .containsExactlyInAnyOrder(
                "evaluatorCode",
                "evaluatorVersionId",
                "referenceBindings",
                "referenceEntryBindings"
            );
        assertThat(requested.at("/properties/evaluatorCode/type").asText())
            .isEqualTo("string");
        assertThat(requested.at("/properties/evaluatorCode/enum")
            .isMissingNode()).isTrue();
        assertThat(requested.at("/properties/evaluatorVersionId/format")
            .asText()).isEqualTo("uuid");
        assertThat(requested.path("additionalProperties").asBoolean(true))
            .isFalse();

        assertThat(textList(stored.path("required"))).contains(
            "evaluatorCode",
            "familyCode",
            "evaluatorVersionId",
            "evaluatorVersion",
            "definitionDigest",
            "executionConfiguration"
        );
        assertThat(stored.at("/properties/evaluatorCode/enum")
            .isMissingNode()).isTrue();
        assertThat(stored.at("/properties/familyCode/enum")
            .isMissingNode()).isTrue();
        assertThat(stored.at("/properties/evaluatorVersionId/format")
            .asText()).isEqualTo("uuid");
        assertThat(stored.at("/properties/evaluatorVersion/minimum").asInt())
            .isEqualTo(1);
        assertThat(stored.at("/properties/definitionDigest/pattern").asText())
            .isEqualTo("^[0-9a-f]{64}$");

        JsonNode bindings = publication.at("/properties/bindings");
        assertThat(bindings.path("type").asText()).isEqualTo("array");
        assertThat(bindings.path("minItems").asInt()).isEqualTo(1);
        assertThat(bindings.at("/items/$ref").asText()).isEqualTo(
            "#/components/schemas/PushEvaluatorProfileV1EvaluatorBinding"
        );
        assertThat(publication.at("/properties/executionPlanDigest/pattern")
            .asText()).isEqualTo("^[0-9a-f]{64}$");

        List<String> paths = fieldNames(openApi.path("paths"));
        assertThat(paths).isNotEmpty()
            .allMatch(path -> path.startsWith("/api/v1/"));
        assertThat(openApiText).doesNotContain(
            "/api/v3",
            "/api/v4",
            "TOV_",
            "PushProfileCheckType"
        );
        assertThat(client).contains(
                "evaluatorCode: string;",
                "evaluatorVersionId: string;",
                "evaluatorVersion: number;",
                "familyCode: string;",
                "bindings: Array<PushEvaluatorProfileV1EvaluatorBinding>;"
            )
            .doesNotContain(
                "TOV_",
                "PushProfileCheckType",
                "/api/v3",
                "/api/v4",
                "V3_CATALOG_DRIVEN",
                "V1_V2_FIXED_FIVE"
            );
    }

    @Test
    void exactBindingsBecomeIndependentSequentialModelCalls()
        throws IOException {
        String selector = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushConfigurableEvaluatorSelector.java"
        ));
        String executor = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushConfigurableEvaluatorExecutionService.java"
        ));
        String planner = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushSemanticStagePlanner.java"
        ));
        String compiler = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushEvaluatorProfilePublicationCompiler.java"
        ));
        String runtimeSelector = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushEvaluatorProfileRuntimeSelector.java"
        ));

        assertThat(compiler)
            .contains(
                "PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan",
                ".compileBindings(bindings)",
                "orderedBindings",
                "plan.digest()"
            )
            .doesNotContain("findLatest", "workingVersion");
        assertThat(runtimeSelector).contains(
            ".flatMap(event -> publications.findById(",
            "event.publicationId()",
            ".hasStandaloneRuntimeConfiguration()"
        );
        assertThat(selector).contains(
                ".sorted(Comparator.comparing(EvaluatorBinding::evaluatorCode))",
                "\"evaluator-version:\" + binding.evaluatorVersionId()",
                "+ \":\" + binding.evaluatorVersion()",
                "calls.add(new ConfigurableEvaluatorTaskInput(",
                "One evaluator call must contain exactly one check"
            )
            .doesNotContain("grouped call", "combined prompt");
        assertThat(planner).contains(
            "canonicalEvaluatorInputs(",
            "MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW",
            "StageDependency.CONFIGURABLE_EVALUATOR_CHECK"
        );
        assertThat(executor).contains(
                "Flux.range(0, materialized.stagePlan().calls().size())",
                ".concatMap(index -> attempts.execute("
            )
            .doesNotContain(".flatMap(index -> attempts.execute(");
    }

    @Test
    void projectReferencesDoNotImplicitlySuppressEvaluatorCalls()
        throws IOException {
        String inputResolver = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushEvaluatorInputResolver.java"
        ));
        String bindingConfiguration = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushGlobalEvaluatorBindingConfiguration.java"
        ));
        String selector = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushConfigurableEvaluatorSelector.java"
        ));

        assertThat(bindingConfiguration)
            .contains(
                "InputSource.PROJECT_REFERENCE",
                "runtime.applicabilityPolicy()"
            )
            .doesNotContain(
                "ApplicabilityOperator.MATCHED",
                "referenceConditions"
            );
        assertThat(selector).contains(
            "PushEvaluatorInputResolver.resolve(",
            "resolved.applicability()"
        );
        // Required availability and explicit ALL applicability moved into the
        // shared resolver. A lexical reference match must not become implicit.
        assertThat(inputResolver).contains(
            "requiredUnavailable |= input.required() && !available",
            "case PRESENT -> true",
            "references.applicabilityMatchPresent(",
            "configuration.applicabilityPolicy().conditions()",
            "conditions.stream().allMatch(condition -> Boolean.TRUE.equals(condition.matched()))"
        );
    }

    @Test
    void retiredCampaignContextChecksRemainAlwaysCalledLlmEvaluators()
        throws IOException {
        String runtimePolicy = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushEvaluatorRuntimePolicy.java"
        ));
        String evaluatorService = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushGlobalEvaluatorService.java"
        ));
        String bindingConfiguration = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                + "PushGlobalEvaluatorBindingConfiguration.java"
        ));

        assertThat(runtimePolicy).contains(
            "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
            "TOV_DARKSTORE_TERMINOLOGY",
            "TOV_POSITIONING_CLAIM",
            "TOV_PRODUCT_PROPERTY_GROUNDING",
            "TOV_PRODUCT_SCENARIO_FIT",
            "TOV_SITUATIONAL_FACT_GROUNDING",
            "runtime.mechanism() != ExecutionMechanism.LLM",
            "InputSource.CAMPAIGN_CONTEXT",
            "runtime.applicabilityPolicy() != null",
            "InputSource.TITLE",
            "InputSource.DESCRIPTION",
            "PUSH_EVALUATOR_LLM_EXECUTION_REQUIRED",
            "PUSH_EVALUATOR_CAMPAIGN_CONTEXT_RETIRED",
            "PUSH_EVALUATOR_PRE_LLM_APPLICABILITY_RETIRED",
            "PUSH_EVALUATOR_TEXT_INPUTS_REQUIRED"
        );
        assertThat(evaluatorService).containsSubsequence(
            "PushEvaluatorRuntimePolicy.requirePublishable(",
            "PushEvaluatorRuntimePolicy.requirePublishable("
        );
        assertThat(bindingConfiguration).contains(
            "PushEvaluatorRuntimePolicy.requirePublishable("
        );
    }

    @Test
    void genericRuntimeAndMetadataUiCannotAddLegacyFamilyBranches()
        throws IOException {
        JsonNode inventory = inventory();
        List<Path> guardedPaths = new ArrayList<>();
        inventory.path("guardedRuntimePaths").forEach(node ->
            guardedPaths.add(relativePath(node.asText())));
        inventory.path("guardedFrontendPaths").forEach(node ->
            guardedPaths.add(relativePath(node.asText())));
        assertThat(guardedPaths).hasSizeGreaterThanOrEqualTo(8);

        guardedPaths.forEach(path -> assertThat(path)
            .as("guarded configurable-runtime path")
            .isRegularFile());
        inventory.path("forbiddenPatterns").forEach(rule -> {
            String id = requiredText(rule, "id");
            Pattern pattern = Pattern.compile(
                requiredText(rule, "regex"),
                Pattern.MULTILINE | Pattern.UNICODE_CASE
            );
            guardedPaths.forEach(path -> {
                String source;
                try {
                    source = read(path);
                } catch (IOException error) {
                    throw new AssertionError(error);
                }
                assertThat(pattern.matcher(source).find())
                    .as("forbidden %s in %s", id, path)
                    .isFalse();
            });
        });

        String profileWorkspace = read(Path.of(
            "src/main/resources/frontend/src/features/push-quality/profile/"
                + "PushProfileDraftEditor.tsx"
        ));
        String libraryWorkspace = read(Path.of(
            "src/main/resources/frontend/src/features/push-quality/"
                + "PushEvaluatorLibraryWorkspace.tsx"
        ));
        String libraryCatalog = read(Path.of(
            "src/main/resources/frontend/src/features/push-quality/"
                + "usePushEvaluatorCatalog.ts"
        ));
        assertThat(profileWorkspace).contains(
                "listPushEvaluators(projectId",
                "form.evaluatorBindings.map(binding =>",
                "evaluator.versionRef.evaluatorVersionId",
                "evaluator.familyCode"
            )
            .doesNotContain("const CHECK_TYPES", "TOV_");
        assertThat(libraryWorkspace).contains(
                "usePushEvaluatorCatalog({ canManageGlobalCatalog })",
                "<PushEvaluatorCatalogTable",
                "<PushEvaluatorDetailsDrawer"
            )
            .doesNotContain(
                "const TOV",
                "TOV_",
                "listPushEvaluatorPromptVersions",
                "sourceTemplateVersionId"
            );
        assertThat(libraryCatalog).contains(
                "pushEvaluatorCatalogQuery(",
                "catalog.data?.evaluators ?? []",
                "projectPushEvaluatorCatalog("
            )
            .doesNotContain(
                "const TOV",
                "TOV_",
                "listPushEvaluatorPromptVersions",
                "sourceTemplateVersionId"
            );
        String catalogQuery = read(Path.of(
            "src/main/resources/frontend/src/features/push-quality/pushEvaluatorCatalogQuery.ts"
        ));
        assertThat(catalogQuery).contains(
            "canManage ? listGlobalPushEvaluators()",
            "listProjectPushEvaluatorDefinitions(projectId)",
            "user?.authorizationStamp",
            "canManage ? 'admin' : 'project'"
        );
    }

    @Test
    void retiredStandaloneProfileScreenAndToneOfVoiceCssCannotReturn()
        throws IOException {
        Path frontend = Path.of(
            "src/main/resources/frontend/src/features/push-quality"
        );
        Path standaloneScreen = frontend.resolve(
            "PushProfileVersionDetail.tsx"
        );
        Path standaloneStyles = frontend.resolve(
            "PushProfileBuilderWorkspace.module.css"
        );

        assertThat(standaloneScreen)
            .as("retired standalone fixed-form profile screen")
            .doesNotExist();
        assertThat(standaloneStyles)
            .as("styles reachable only from the retired screen")
            .doesNotExist();

        String main = read(Path.of(
            "src/main/resources/frontend/src/main.tsx"
        ));
        String lazyPages = read(Path.of(
            "src/main/resources/frontend/src/routing/lazyPages.ts"
        ));
        String routeManifest = read(frontend.resolve(
            "pushQualityRouteManifest.ts"
        ));
        String profilePage = read(frontend.resolve(
            "PushProfileBuilderPage.tsx"
        ));
        assertThat(main).contains(
            "path: '/ai-agent-testing/push-quality', "
                + "PageComponent: PushQualityFeaturePage"
        ).doesNotContain("path: '/ai-agent-testing/push-quality/profiles'");
        assertThat(lazyPages).contains(
            "import('../features/push-quality/PushQualityFeature')"
        ).doesNotContain(
            "import('../features/push-quality/PushProfileBuilderPage')"
        );
        assertThat(routeManifest).contains(
            "import('./PushProfileBuilderPage')"
        ).containsPattern(
            "(?s)\\bid\\s*:\\s*['\"]profiles['\"]\\s*,\\s*"
                + "path\\s*:\\s*`\\$\\{root}/profiles`"
        );
        assertThat(profilePage)
            .contains(
                "import { PushProfileWorkspace } "
                    + "from './PushProfileWorkspace'",
                "<PushProfileWorkspace />"
            )
            .doesNotContain(
                "./PushProfileVersionDetail",
                "./PushProfileBuilderWorkspace.module.css"
            );

        try (var paths = Files.walk(frontend)) {
            for (Path css : paths
                .filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString()
                    .endsWith(".module.css"))
                .toList()) {
                assertThat(read(css))
                    .as("family-agnostic profile CSS in %s", css)
                    .doesNotContainPattern(
                        "(?m)\\.toneOfVoice[A-Za-z0-9_-]*\\b"
                    );
            }
        }
    }

    @Test
    void evaluatorBusinessPromptsComeOnlyFromDatabaseTemplateVersions()
        throws IOException {
        Path application = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application"
        );
        Path domain = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/domain"
        );
        Path resources = Path.of(
            "src/main/resources/pushquality/evaluators"
        );
        Path tests = Path.of(
            "src/test/java/com/svedentsov/qa/pushquality"
        );

        assertThat(tests.resolve(
            "PushGlobalEvaluatorTestFixtures.java"
        )).doesNotExist();
        assertThat(tests.resolve(
            "domain/PushEvaluatorPromptCompilerFixture.java"
        )).doesNotExist();
        try (var paths = Files.walk(tests)) {
            for (Path fixture : paths
                .filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString()
                    .contains("Fixture"))
                .toList()) {
                assertThat(fixture.getFileName().toString())
                    .as("prompt/template fixture class %s", fixture)
                    .doesNotMatch(
                        "(?i).*(prompt|template).*fixture.*\\.java"
                    );
                assertThat(read(fixture))
                    .as("fixture must not own evaluator prompt data %s", fixture)
                    .doesNotContain(
                        "new RendererConfiguration(",
                        "PushGlobalEvaluatorContracts.RendererConfiguration"
                    );
            }
        }

        assertThat(application.resolve(
            "PushSemanticRulePromptCardRegistry.java"
        )).doesNotExist();
        assertThat(application.resolve(
            "PushEvaluatorSeedCatalog.java"
        )).doesNotExist();
        assertThat(application.resolve(
            "PushEvaluatorPolicyRegistry.java"
        )).doesNotExist();
        List.of(
            "PushRowSemanticInitialEvaluationService.java",
            "PushSemanticInitialStageOrchestrator.java",
            "PushSemanticVerificationStageOrchestrator.java",
            "PushSemanticRemediationStageOrchestrator.java",
            "PushRowSemanticInitialResultValidator.java",
            "PushRowSemanticVerificationResultValidator.java",
            "PushRowSemanticRemediationResultValidator.java",
            "PushRowSemanticReductionService.java",
            "PushRowSemanticFindingPersistenceService.java",
            "PushRowSemanticCacheCoordinator.java",
            "PushSemanticCandidateExtractor.java"
        ).forEach(retired -> assertThat(application.resolve(retired))
            .as("retired grouped semantic path %s", retired)
            .doesNotExist());
        assertThat(domain.resolve(
            "PushSemanticRulePromptCardContracts.java"
        )).doesNotExist();
        assertThat(resources.resolve(
            "evaluator-seed-catalog-ru-v1.json"
        )).doesNotExist();
        assertThat(resources.resolve(
            "bootstrap/ru-v1/tov-policy-ru-RU-rollout-v1.json"
        )).doesNotExist();
        assertThat(resources.resolve(
            "bootstrap/ru-v1/tov-source-clause-catalog-ru-v1.json"
        )).doesNotExist();
        assertThat(resources.resolve(
            "bootstrap/ru-v1/tov-visible-text-clause-catalog-ru-v1.json"
        )).doesNotExist();

        assertThat(application.resolve(
            "PushEvaluatorSeedProvisioner.java"
        )).doesNotExist();
        assertThat(application.resolve(
            "PushEvaluatorDefinitionService.java"
        )).doesNotExist();
        assertThat(application.resolve(
            "PushEvaluatorPromptVersionService.java"
        )).doesNotExist();
        assertThat(application.resolve(
            "PushEvaluatorDefinitionPort.java"
        )).doesNotExist();
        assertThat(application.resolve(
            "PushEvaluatorPromptVersionPort.java"
        )).doesNotExist();
        assertThat(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                + "PostgresPushEvaluatorDefinitionRepository.java"
        )).doesNotExist();
        assertThat(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                + "PostgresPushEvaluatorPromptVersionRepository.java"
        )).doesNotExist();
        String globalPromptResolver = read(application.resolve(
            "PushGlobalEvaluatorPromptMaterialResolver.java"
        ));
        assertThat(application.resolve(
            "PushProfilePromptCompiler.java"
        )).doesNotExist();
        String promptLint = read(application.resolve(
            "PushEvaluatorPromptLintValidator.java"
        ));
        String promptEnvelope = read(application.resolve(
            "PushSemanticPromptEnvelopeFactory.java"
        ));
        String requestFactory = read(application.resolve(
            "PushSemanticProviderRequestFactory.java"
        ));
        String stagePlanner = read(application.resolve(
            "PushSemanticStagePlanner.java"
        ));
        String stageAttemptExecutor = read(application.resolve(
            "PushSemanticStageAttemptExecutor.java"
        ));
        String runtimeAgent = read(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/agent/"
                + "PushMessageSemanticEvaluatorAgent.java"
        ));
        String agentExecution = read(application.resolve(
            "PushSemanticAgentExecutionService.java"
        ));
        String rubricRegistry = read(application.resolve(
            "PushSemanticRubricRegistry.java"
        ));
        String taskContractRegistry = read(application.resolve(
            "PushSemanticTaskContractRegistry.java"
        ));
        String rubricContracts = read(domain.resolve(
            "PushSemanticRubricContracts.java"
        ));
        String renderer = read(application.resolve(
            "PushGlobalEvaluatorRenderer.java"
        ));
        String templateStorageMigration = read(Path.of(
            "src/main/resources/db/migration/"
                + "V587__Create_database_managed_evaluator_templates.sql"
        ));
        String rendererConfigurationMigration = read(Path.of(
            "src/main/resources/db/migration/"
                + "V588__Version_evaluator_template_renderer_"
                + "configuration.sql"
        ));

        assertThat(globalPromptResolver)
            .contains(
                "evaluators.findVersion(code, evaluatorVersionId)",
                "global-evaluator-version:"
            )
            .doesNotContain(
                "sourceTemplateVersionId",
                "PushEvaluatorSeedProvisioner",
                "findProduction("
            );
        assertThat(promptLint)
            .contains("Server-owned structural and security lint")
            .doesNotContain(
                "builtInPrompt",
                "BUILT_IN_PROMPT_VERSION",
                "TOV_",
                "compiledPrompt(",
                "profileSystemInstruction(",
                "ProfileTaskInstruction"
            );
        assertThat(promptEnvelope)
            .contains(
                "ProfileTaskInstruction requiredInstruction",
                "instruction.rawInstruction()",
                "requiredInstruction.versionBinding()"
            )
            .doesNotContain(
                "EXACT_STORED_PROMPT_REQUIRED",
                "\"BUILT_IN\"",
                "return create(stageAttemptRef, taskInput, null)",
                "profileSystemInstruction("
            );
        assertThat(requestFactory).doesNotContain(
            "return create(stageAttemptId, taskInput, null)",
            "profileInstruction == null"
        );
        assertThat(stagePlanner)
            .contains("promptEnvelopes.planningProjection(input)")
            .doesNotContain("promptEnvelopes.create(attemptRef, input)");
        assertThat(stageAttemptExecutor)
            .contains("PushConfigurableEvaluatorExecutionContext.validAccess")
            .doesNotContain("PushRowSemanticInitialEvaluationService");
        assertThat(runtimeAgent).contains(
            "this.execution = Objects.requireNonNull(execution, \"execution\")",
            ".flatMap(authority -> execution.execute("
        );
        assertThat(agentExecution)
            .contains(
                "Exact stored evaluator prompt is unavailable",
                "this.profilePrompts = Objects.requireNonNull(",
                "profileInstruction.versionBinding()"
            )
            .doesNotContain(
                ".switchIfEmpty(Mono.defer(() ->",
                "? access.versions().promptVersion()"
            );
        assertThat(rubricRegistry)
            .contains(
                "Prompt-free semantic contract registry",
                "allowedOutputConcepts",
                "COMMON_FORBIDDEN"
            )
            .doesNotContain(
                "systemInstruction",
                "rawPrompt",
                "\"\"\"",
                "Цель проверки",
                "Верни только",
                "Не додумывай"
            );
        assertThat(rubricContracts)
            .contains(
                "List<String> allowedOutputConcepts",
                "List<ForbiddenCapability> forbiddenCapabilities",
                "String rubricDigest"
            )
            .doesNotContain(
                "String systemInstruction",
                "String rawPrompt"
            );
        assertThat(taskContractRegistry)
            .contains(
                "ForbiddenCapability.TOOL_CALL",
                "ForbiddenCapability.CHAIN_OF_THOUGHT",
                "ForbiddenCapability.POLICY_LOOKUP",
                "ForbiddenCapability.INVENTED_FACT"
            )
            .doesNotContain(
                "systemInstruction()",
                "toLowerCase(Locale"
            );
        assertThat(renderer)
            .contains(
                "content.rendererConfiguration()",
                "substitute(configuration.promptTemplate(), values)"
            )
            .doesNotContain(
                "Цель проверки",
                "Решение при отсутствии обязательного контекста",
                "Точный фрагмент",
                "— Нет."
            );
        assertThat(templateStorageMigration).contains(
            "CREATE TABLE push_evaluator_template_definitions",
            "CREATE TABLE push_evaluator_template_versions",
            "source_template_version_id"
        );
        assertThat(rendererConfigurationMigration).contains(
            "push-evaluator-template-content-v2",
            "rendererConfiguration",
            "replacement_content_json",
            "Historical v1 rows stay byte-for-byte unchanged"
        ).doesNotContain(
            "UPDATE push_evaluator_template_versions"
        );

        List<Path> storedOnlyPublicSurface = List.of(
            domain.resolve("PushEvaluatorPromptContracts.java"),
            domain.resolve("PushProfilePromptContracts.java"),
            domain.resolve("PushProfileBuilderContracts.java"),
            domain.resolve("PushEvaluatorCatalogContracts.java"),
            domain.resolve("PushProfilePublicationContracts.java"),
            Path.of("src/main/resources/openapi/push-quality-v1.json"),
            Path.of("src/main/resources/openapi/push-quality-audit.json"),
            Path.of(
                "src/main/resources/frontend/src/features/push-quality/"
                    + "pushQualityApiContract.generated.ts"
            ),
            Path.of(
                "src/main/resources/frontend/src/features/push-quality/"
                    + "pushQualityAuditApiContract.generated.ts"
            )
        );
        for (Path surface : storedOnlyPublicSurface) {
            assertThat(read(surface))
                .as("stored-only public prompt contract %s", surface)
                .doesNotContain(
                    "PACKAGED_" + "BUILT_IN",
                    "builtIn" + "Version",
                    "rulePrompt" + "Card"
                );
        }
    }

    private static List<String> fieldNames(JsonNode object) {
        List<String> names = new ArrayList<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> textList(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    private static String requiredText(JsonNode object, String field) {
        String value = object.path(field).asText();
        assertThat(value).as("required text field %s", field).isNotBlank();
        return value;
    }

    private static Path relativePath(JsonNode object, String field) {
        return relativePath(requiredText(object, field));
    }

    private static Path relativePath(String value) {
        Path path = Path.of(value);
        assertThat(path.isAbsolute()).as("repository-relative path %s", value)
            .isFalse();
        assertThat(value).doesNotContain("\\");
        return path;
    }

    private static String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static JsonNode inventory() throws IOException {
        assertThat(INVENTORY).isRegularFile();
        return JSON.readTree(read(INVENTORY));
    }
}
