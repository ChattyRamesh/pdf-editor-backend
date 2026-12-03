package com.pdfutility.backend.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LocalStorageService implements StorageService {
    private final Path root;

    public LocalStorageService(@Value("${pdf.storage.directory:./data/documents}") String directory) throws IOException {
        root = Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    @Override
    public String save(InputStream input, String fileName) throws IOException {
        Path destination = resolve(fileName);
        Files.createDirectories(destination.getParent());
        Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
        return destination.toString();
    }

    @Override
    public InputStream load(String path) throws IOException {
        return Files.newInputStream(resolve(path));
    }

    @Override
    public Path resolve(String path) {
        Path candidate = Path.of(path).isAbsolute()
                ? Path.of(path).toAbsolutePath().normalize()
                : root.resolve(path).normalize();
        if (!candidate.startsWith(root)) {
            throw new IllegalArgumentException("Invalid storage path.");
        }
        return candidate;
    }

    @Override
    public void delete(String path) throws IOException {
        Files.deleteIfExists(resolve(path));
    }
}
