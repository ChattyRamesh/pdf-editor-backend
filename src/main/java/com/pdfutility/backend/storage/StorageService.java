package com.pdfutility.backend.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

public interface StorageService {
    String save(InputStream input, String fileName) throws IOException;
    InputStream load(String path) throws IOException;
    Path resolve(String path);
    void delete(String path) throws IOException;
}
