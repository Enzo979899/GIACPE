package dev.enzo.giacpe.shared.infrastructure.storage;

import java.io.IOException;
import java.io.InputStream;

public interface ObjectStorage {
    void put(String key, InputStream content, long size, String contentType) throws IOException;
    InputStream open(String key) throws IOException;
    long size(String key) throws IOException;
    void delete(String key) throws IOException;
}
