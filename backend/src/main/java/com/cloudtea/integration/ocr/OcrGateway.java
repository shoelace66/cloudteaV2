package com.cloudtea.integration.ocr;

import java.util.List;

public interface OcrGateway {
    boolean configured();
    Result recognize(byte[] image, String mediaType);

    record Result(String providerRequestId, String text, List<TextBlock> blocks) {}
    record TextBlock(String text, int x, int y, int width, int height, double confidence) {}
}
