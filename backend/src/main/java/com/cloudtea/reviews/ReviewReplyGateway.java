package com.cloudtea.reviews;

public interface ReviewReplyGateway {
    boolean available();
    GeneratedReply generate(int rating, String review, String products);
    record GeneratedReply(String content, String model) {}
    final class Failure extends RuntimeException {
        private final boolean retryable;
        public Failure(String message, boolean retryable) { super(message); this.retryable = retryable; }
        public boolean retryable() { return retryable; }
    }
}
