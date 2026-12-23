package com.tinride.photo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Photos in a folder, served at /media/profile/<key>. A new name per upload, so a cached old photo never shows. */
@Component
public class LocalPhotoStorage implements PhotoStorage, WebMvcConfigurer {

    public static final String URL_PATH = "/media/profile/";

    private final Path dir;
    private final String baseUrl;

    public LocalPhotoStorage(PhotoProperties properties) throws IOException {
        this.dir = Path.of(properties.dir()).toAbsolutePath().normalize();
        this.baseUrl = properties.publicBaseUrl();
        Files.createDirectories(dir);
    }

    @Override
    public String save(byte[] jpeg) {
        String key = UUID.randomUUID() + ".jpg";
        try {
            Files.write(dir.resolve(key), jpeg);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return key;
    }

    @Override
    public void delete(String key) {
        if (key == null || !key.matches("[0-9a-f-]{36}\\.jpg")) return;
        try {
            Files.deleteIfExists(dir.resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public String url(String key) {
        return key == null ? null : baseUrl + URL_PATH + key;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // The names are random and never reused, so the files can be cached for good
        registry.addResourceHandler(URL_PATH + "**")
                .addResourceLocations(dir.toUri().toString())
                .setCachePeriod(365 * 24 * 3600);
    }
}
