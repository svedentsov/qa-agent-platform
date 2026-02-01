package com.example.ragollama.shared.util;

import lombok.experimental.UtilityClass;

@UtilityClass
public final class EmbeddingUtils {

    public static float[] normalize(float[] v) {
        if (v == null || v.length == 0) {
            return v;
        }
        float normSq = 0.0f;
        for (float value : v) {
            normSq += value * value;
        }
        if (normSq == 0.0f) {
            return v;
        }
        final float norm = (float) Math.sqrt(normSq);
        for (int i = 0; i < v.length; i++) {
            v[i] /= norm;
        }
        return v;
    }
}
