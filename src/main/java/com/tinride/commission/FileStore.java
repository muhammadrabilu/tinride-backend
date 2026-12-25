package com.tinride.commission;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Drivers' payment proofs, on disk (FILES_DIR). Not served as a folder: only through signed links (SignedLinks), as
 * they're bank documents.
 */
@Component
public class FileStore {

    private final Path dir;

    public FileStore(CommissionProperties properties) throws IOException {
        this.dir = Path.of(properties.filesDir(), "proofs");
        Files.createDirectories(dir);
    }

    public String save(byte[] bytes, String extension) {
        String key = UUID.randomUUID() + "." + extension;
        try {
            Files.write(dir.resolve(key), bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return key;
    }

    /** The file, or null when it's gone. Keys are only ever ours (UUID.ext), never from the request. */
    public byte[] read(String key) {
        try {
            Path file = dir.resolve(key).normalize();
            if (!file.startsWith(dir) || !Files.exists(file)) return null;
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
