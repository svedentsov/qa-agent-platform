package com.svedentsov.qa.rag.fast;

import java.util.Set;

record FastRagAnswerDraft(
        String text,
        int score,
        int termScore,
        double confidence,
        boolean structured,
        Set<String> attributes,
        boolean conflicting
) {
}
