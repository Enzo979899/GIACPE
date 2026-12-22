package dev.enzo.giacpe.shared.application.port;

import java.util.Optional;

public interface BinaryObjectStorage {

    boolean put(String key, String mediaType, byte[] content);

    Optional<byte[]> get(String key);

    boolean delete(String key);
}
