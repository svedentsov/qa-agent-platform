package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared integrity gate for source-free contract and authorized input preview. */
final class PushEvaluatorSavedBindingValidator {
    private PushEvaluatorSavedBindingValidator() { }

    static void require(StoredGlobalEvaluatorVersion version, EvaluatorBinding binding,
                        PushEvaluatorPromptCompiler compiler) {
        if (!version.versionId().equals(binding.evaluatorVersionId())
            || !version.definition().evaluatorCode().equals(binding.evaluatorCode())
            || version.version() != binding.evaluatorVersion()
            || !version.definition().familyCode().equals(binding.familyCode())) {
            throw new IllegalStateException("Exact evaluator identity changed");
        }
        Map<ReferenceType, UUID> selected = new LinkedHashMap<>();
        Map<ReferenceType, List<UUID>> entries = new LinkedHashMap<>();
        binding.executionConfiguration().inputs().stream().filter(input -> input.source() == InputSource.PROJECT_REFERENCE)
            .forEach(input -> {
                if (selected.put(input.referenceType(), input.referenceVersionId()) != null) {
                    throw new IllegalStateException("Ambiguous project reference");
                }
                entries.put(input.referenceType(), input.referenceEntryIds());
            });
        if (!PushGlobalEvaluatorBindingConfiguration.bind(version, selected, entries).equals(binding.executionConfiguration())) {
            throw new IllegalStateException("Exact evaluator runtime changed");
        }
        byte[] prompt = compiler.encode(version.compiledPrompt());
        try {
            if (!compiler.digest(prompt).equals(version.promptDigest())
                || binding.hasPromptLineage() && !binding.promptDigest().equals(version.promptDigest())) {
                throw new IllegalStateException("Saved prompt digest changed");
            }
        } finally {
            Arrays.fill(prompt, (byte) 0);
        }
        // Frozen definitionDigest historically included mutable definitionRevision.
        // Recomputing it now would reject valid immutable publication history.
    }
}
