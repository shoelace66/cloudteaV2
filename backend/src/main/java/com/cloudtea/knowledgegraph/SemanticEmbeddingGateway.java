package com.cloudtea.knowledgegraph;

import java.util.Optional;

/** A successful result is a real provider embedding, never a local hash fallback. */
public interface SemanticEmbeddingGateway {
    Optional<Embedding> embed(String text);
    boolean configured();
    String model();

    record Embedding(String model, float[] vector) {
        public Embedding {
            if (model == null || model.isBlank() || vector == null || vector.length != 1024)
                throw new IllegalArgumentException("Embedding must have a model and 1024 dimensions");
            double norm = 0;
            for (float value : vector) {
                if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite embedding");
                norm += value * (double)value;
            }
            if (norm == 0) throw new IllegalArgumentException("Zero embedding");
            vector = vector.clone();
        }
        @Override public float[] vector() { return vector.clone(); }
        public String pgVector() {
            var out = new StringBuilder("[");
            for (int i=0;i<vector.length;i++) { if(i>0)out.append(','); out.append(Float.toString(vector[i])); }
            return out.append(']').toString();
        }
    }
}
