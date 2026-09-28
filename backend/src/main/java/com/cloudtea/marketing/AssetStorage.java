package com.cloudtea.marketing;

import java.io.IOException;

public interface AssetStorage {
    String store(String tenant,String store,String category,String extension,byte[] bytes) throws IOException;
    byte[] read(String key) throws IOException;
    void discard(String key) throws IOException;
}
