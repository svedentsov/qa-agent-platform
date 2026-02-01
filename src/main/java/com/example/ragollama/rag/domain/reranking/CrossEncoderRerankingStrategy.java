package com.example.ragollama.rag.domain.reranking;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDArray;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.translate.Batchifier;
import ai.djl.translate.TranslateException;
import ai.djl.translate.Translator;
import ai.djl.translate.TranslatorContext;

import java.util.Objects;

public class CrossEncoderRerankingStrategy {

    private final Predictor<String[], Float> predictor;
    private final HuggingFaceTokenizer tokenizer;

    public CrossEncoderRerankingStrategy(Predictor<String[], Float> predictor,
                                         HuggingFaceTokenizer tokenizer) {
        this.predictor = Objects.requireNonNull(predictor, "predictor must not be null");
        this.tokenizer = Objects.requireNonNull(tokenizer, "tokenizer must not be null");
    }

    public float[] rerank(String[][] pairs) throws TranslateException {
        if (pairs == null) {
            return new float[0];
        }
        float[] scores = new float[pairs.length];
        for (int i = 0; i < pairs.length; i++) {
            String[] pair = pairs[i];
            if (pair == null || pair.length < 2) {
                scores[i] = 0f;
                continue;
            }
            Float s = predictor.predict(pair);
            scores[i] = (s != null) ? s : 0f;
        }
        return scores;
    }

    public static class CrossEncoderTranslator implements Translator<String[], Float> {

        private final HuggingFaceTokenizer tokenizer;
        private final int maxLength;

        public CrossEncoderTranslator(HuggingFaceTokenizer tokenizer, int maxLength) {
            this.tokenizer = Objects.requireNonNull(tokenizer, "tokenizer must not be null");
            this.maxLength = maxLength;
        }

        @Override
        public NDList processInput(TranslatorContext ctx, String[] input) throws Exception {
            if (input == null || input.length < 2) {
                throw new IllegalArgumentException("input must be a String[] with two elements: {first, second}");
            }
            String first = input[0];
            String second = input[1];

            Encoding encoding;
            if (maxLength > 0) {
                encoding = tokenizer.encode(first, second);
            } else {
                encoding = tokenizer.encode(first, second);
            }

            long[] ids = encoding.getIds();
            long[] attention = encoding.getAttentionMask();
            long[] typeIds = encoding.getTypeIds();

            NDManager mgr = ctx.getNDManager();

            NDArray idsArray = mgr.create(ids).reshape(1, ids.length);
            NDArray attentionArray = mgr.create(attention).reshape(1, attention.length);

            NDList ndList = new NDList();
            ndList.add(idsArray);
            ndList.add(attentionArray);

            if (typeIds != null && typeIds.length == ids.length) {
                NDArray typeIdsArray = mgr.create(typeIds).reshape(1, typeIds.length);
                ndList.add(typeIdsArray);
            }

            return ndList;
        }

        @Override
        public Float processOutput(TranslatorContext ctx, NDList list) throws Exception {
            if (list == null || list.isEmpty()) {
                return 0f;
            }
            NDArray out = list.get(0);

            float[] arr = out.toFloatArray();

            if (arr.length == 0) {
                return 0f;
            } else if (arr.length == 1) {
                return arr[0];
            } else if (arr.length == 2) {
                double e0 = Math.exp(arr[0]);
                double e1 = Math.exp(arr[1]);
                double sum = e0 + e1;
                if (sum == 0.0) {
                    return 0f;
                }
                double prob1 = e1 / sum;
                return (float) prob1;
            } else {
                return arr[0];
            }
        }

        @Override
        public Batchifier getBatchifier() {
            return null;
        }
    }
}
