package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .StrictnessCode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Resolves the explicit evaluator list stored by a profile draft. */
public final class PushEvaluatorSelectionResolver {

    private PushEvaluatorSelectionResolver() {
    }

    public static Resolution resolve(ConfigurableProfileForm form) {
        ConfigurableProfileForm requiredForm = Objects.requireNonNull(
                form,
                "form"
        );
        List<String> codes = requiredForm.evaluatorBindings().stream()
                .map(EvaluatorSelection::evaluatorCode)
                .toList();
        Map<String, StrictnessCode> strictness = new LinkedHashMap<>();
        codes.forEach(code -> strictness.put(code, StrictnessCode.REVIEW));
        return new Resolution(
                ResolutionMode.EXPLICIT,
                codes,
                Map.copyOf(strictness)
        );
    }

    public enum ResolutionMode {
        EXPLICIT
    }

    public record Resolution(
            ResolutionMode mode,
            List<String> ruleCodes,
            Map<String, StrictnessCode> strictnessByRule
    ) {

        public Resolution {
            mode = Objects.requireNonNull(mode, "mode");
            ruleCodes = List.copyOf(ruleCodes);
            strictnessByRule = Map.copyOf(strictnessByRule);
            if (!strictnessByRule.keySet().equals(Set.copyOf(ruleCodes))) {
                throw new IllegalArgumentException(
                        "Selection strictness must cover exact evaluators"
                );
            }
        }
    }

    /** Retained as a typed validation error for existing callers. */
    public static final class SelectionFailure extends IllegalArgumentException {

        private final String code;
        private final String field;

        public SelectionFailure(String code, String field) {
            super(code);
            this.code = Objects.requireNonNull(code, "code");
            this.field = Objects.requireNonNull(field, "field");
        }

        public String code() {
            return code;
        }

        public String field() {
            return field;
        }
    }
}
