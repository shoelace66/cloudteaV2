package com.cloudtea.integration.asr;

public interface AsrGateway {
    boolean configured();
    Result transcribe(byte[] audio, String mediaType, String language);
    record Result(String providerRequestId, String transcript, Double confidence) {}
}
