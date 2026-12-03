package com.pdfutility.backend.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pdfutility.backend.audit.AuditLogService;
import com.pdfutility.backend.storage.StorageService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DocumentService {
    private static final Logger logger = LoggerFactory.getLogger(DocumentService.class);
    private static final int MAX_ANNOTATIONS = 500;
    private static final int MAX_UPLOADS = 20;

    private final DocumentRepository documents;
    private final StorageService storage;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLog;

    public DocumentService(DocumentRepository documents, StorageService storage, ObjectMapper objectMapper,
                           AuditLogService auditLog) {
        this.documents = documents;
        this.storage = storage;
        this.objectMapper = objectMapper;
        this.auditLog = auditLog;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(boolean includeTrash) {
        return documents.findAllByOrderByUpdatedAtDesc().stream()
                .filter(document -> includeTrash || !document.isTrashed())
                .map(document -> publicDocument(document, false))
                .toList();
    }

    @Transactional
    public List<Map<String, Object>> upload(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw badRequest("Select at least one PDF to upload.");
        }
        if (files.size() > MAX_UPLOADS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Upload no more than 20 PDFs at once.");
        }
        List<String> names = files.stream()
                .map(file -> safeOriginalName(file.getOriginalFilename()))
                .peek(this::validatePdfExtension)
                .toList();
        List<Map<String, Object>> created = new ArrayList<>();
        List<String> savedPaths = new ArrayList<>();
        List<DocumentEntity> entities = new ArrayList<>();
        try {
            for (int index = 0; index < files.size(); index++) {
                MultipartFile file = files.get(index);
                String originalName = names.get(index);
                if (file.isEmpty()) {
                    throw badRequest("Select at least one PDF to upload.");
                }
                String id = UUID.randomUUID().toString();
                String path = id + ".pdf";
                try (InputStream input = file.getInputStream()) {
                    storage.save(input, path);
                }
                savedPaths.add(path);
                int pageCount = readPageCount(storage.resolve(path));
                Instant now = Instant.now();
                DocumentEntity document = new DocumentEntity(
                        id, baseName(originalName), originalName, file.getSize(), pageCount,
                        storage.resolve(path).toString(), now);
                entities.add(document);
            }
            documents.saveAll(entities);
            entities.forEach(document -> {
                auditLog.record(document.getId(), "DOCUMENT_UPLOADED", document.getOriginalName());
                created.add(publicDocument(document, false));
            });
            return created;
        } catch (IOException exception) {
            savedPaths.forEach(this::deleteQuietly);
            throw badRequest("One or more selected files are not valid PDFs.");
        } catch (RuntimeException exception) {
            savedPaths.forEach(this::deleteQuietly);
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(String id) {
        return publicDocument(requireDocument(id), true);
    }

    @Transactional(readOnly = true)
    public Path file(String id) {
        DocumentEntity document = requireDocument(id);
        Path path = storage.resolve(document.getStoragePath());
        if (!Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "PDF file not found.");
        }
        return path;
    }

    @Transactional
    public Map<String, Object> update(String id, JsonNode changes) {
        DocumentEntity document = requireDocument(id);
        if (changes != null && changes.has("name")) {
            JsonNode name = changes.get("name");
            if (!name.isTextual() || name.asText().isBlank()) {
                throw badRequest("Document name cannot be empty.");
            }
            document.setName(name.asText().trim().substring(0, Math.min(200, name.asText().trim().length())));
        }
        if (changes != null && changes.has("favorite")) {
            if (!changes.get("favorite").isBoolean()) {
                throw badRequest("Favorite must be a boolean.");
            }
            document.setFavorite(changes.get("favorite").booleanValue());
        }
        if (changes != null && changes.has("trashed")) {
            if (!changes.get("trashed").isBoolean()) {
                throw badRequest("Trashed must be a boolean.");
            }
            document.setTrashed(changes.get("trashed").booleanValue());
        }
        if (changes != null && changes.has("pages")) {
            JsonNode pages = changes.get("pages");
            if (!pages.canConvertToInt() || pages.intValue() < 1) {
                throw badRequest("Pages must be a positive integer.");
            }
            document.setPages(pages.intValue());
        }
        document.setUpdatedAt(Instant.now());
        auditLog.record(id, "DOCUMENT_UPDATED", changes == null ? "" : changes.fieldNames().toString());
        return publicDocument(document, false);
    }

    @Transactional
    public void delete(String id) {
        DocumentEntity document = requireDocument(id);
        List<String> paths = new ArrayList<>();
        paths.add(document.getStoragePath());
        document.getVersions().forEach(version -> paths.add(version.getStoragePath()));
        auditLog.record(id, "DOCUMENT_DELETED", document.getOriginalName());
        documents.delete(document);
        paths.forEach(this::deleteOrFail);
    }

    @Transactional
    public List<JsonNode> annotations(String id) {
        return requireDocument(id).getAnnotations().stream()
                .map(annotation -> readAnnotation(annotation.getData()))
                .toList();
    }

    @Transactional
    public List<JsonNode> replaceAnnotations(String id, JsonNode request) {
        if (request == null || !request.path("annotations").isArray()
                || request.path("annotations").size() > MAX_ANNOTATIONS) {
            throw badRequest("Annotations must be an array containing at most 500 items.");
        }
        DocumentEntity document = requireDocument(id);
        List<JsonNode> annotations = new ArrayList<>();
        Map<String, AnnotationEntity> existingById = new HashMap<>();
        document.getAnnotations().forEach(item -> existingById.put(item.getId(), item));
        Set<String> retainedIds = new HashSet<>();
        for (JsonNode annotation : request.path("annotations")) {
            JsonNode normalized = normalizeAnnotation(annotation, null, document);
            String annotationId = normalized.path("id").asText();
            if (!retainedIds.add(annotationId)) {
                throw badRequest("Annotation IDs must be unique within a document.");
            }
            annotations.add(normalized);
            AnnotationEntity existing = existingById.get(annotationId);
            if (existing == null) {
                document.getAnnotations().add(toEntity(normalized, document));
            } else {
                updateAnnotationEntity(existing, normalized);
            }
        }
        document.getAnnotations().removeIf(annotation -> !retainedIds.contains(annotation.getId()));
        document.setUpdatedAt(Instant.now());
        auditLog.record(id, "ANNOTATIONS_REPLACED", Integer.toString(annotations.size()));
        return annotations;
    }

    @Transactional
    public JsonNode addAnnotation(String id, JsonNode annotation) {
        DocumentEntity document = requireDocument(id);
        if (document.getAnnotations().size() >= MAX_ANNOTATIONS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A document can contain at most 500 annotations.");
        }
        JsonNode normalized = normalizeAnnotation(annotation, null, document);
        if (document.getAnnotations().stream().anyMatch(item -> item.getId().equals(normalized.path("id").asText()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Annotation ID already exists.");
        }
        document.getAnnotations().add(toEntity(normalized, document));
        document.setUpdatedAt(Instant.now());
        auditLog.record(id, "ANNOTATION_CREATED", normalized.path("id").asText());
        return normalized;
    }

    @Transactional
    public JsonNode updateAnnotation(String id, String annotationId, JsonNode annotation) {
        DocumentEntity document = requireDocument(id);
        AnnotationEntity existing = document.getAnnotations().stream()
                .filter(item -> item.getId().equals(annotationId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Annotation not found."));
        JsonNode normalized = normalizeAnnotation(annotation, annotationId, document);
        updateAnnotationEntity(existing, normalized);
        document.setUpdatedAt(Instant.now());
        auditLog.record(id, "ANNOTATION_UPDATED", annotationId);
        return normalized;
    }

    @Transactional
    public void deleteAnnotation(String id, String annotationId) {
        DocumentEntity document = requireDocument(id);
        boolean removed = document.getAnnotations().removeIf(item -> item.getId().equals(annotationId));
        if (!removed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Annotation not found.");
        }
        document.setUpdatedAt(Instant.now());
        auditLog.record(id, "ANNOTATION_DELETED", annotationId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> versions(String id) {
        return requireDocument(id).getVersions().stream().map(this::publicVersion).toList();
    }

    @Transactional
    public Map<String, Object> replaceFile(String id, MultipartFile file, boolean clearAnnotations, Integer pages) {
        DocumentEntity document = requireDocument(id);
        if (file == null || file.isEmpty()) {
            throw badRequest("A valid PDF file is required.");
        }
        String originalName = safeOriginalName(file.getOriginalFilename());
        validatePdfExtension(originalName);
        String incomingPath = UUID.randomUUID() + ".upload";
        String versionPath = id + "-" + UUID.randomUUID() + ".pdf";
        try {
            try (InputStream input = file.getInputStream()) {
                storage.save(input, incomingPath);
            }
            int incomingPages = readPageCount(storage.resolve(incomingPath));
            Path currentPath = storage.resolve(document.getStoragePath());
            try (InputStream current = Files.newInputStream(currentPath)) {
                storage.save(current, versionPath);
            }
            document.getVersions().add(0, new DocumentVersionEntity(
                    UUID.randomUUID().toString(), document, document.getSize(), document.getPages(),
                    storage.resolve(versionPath).toString(), Instant.now()));
            Files.copy(storage.resolve(incomingPath), currentPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            storage.delete(incomingPath);
            document.setSize(file.getSize());
            document.setPages(pages != null && pages > 0 ? pages : incomingPages);
            document.setOriginalName(originalName);
            if (clearAnnotations) {
                document.getAnnotations().clear();
            }
            document.setUpdatedAt(Instant.now());
            auditLog.record(id, "DOCUMENT_REPLACED", originalName);
            return publicDocument(document, false);
        } catch (IOException exception) {
            deleteQuietly(incomingPath);
            deleteQuietly(versionPath);
            throw badRequest("A valid PDF file is required.");
        } catch (RuntimeException exception) {
            deleteQuietly(incomingPath);
            deleteQuietly(versionPath);
            throw exception;
        }
    }

    @Transactional
    public Map<String, Object> restoreVersion(String id, String versionId) {
        DocumentEntity document = requireDocument(id);
        DocumentVersionEntity version = document.getVersions().stream()
                .filter(item -> item.getId().equals(versionId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document version not found."));
        try {
            Files.copy(storage.resolve(version.getStoragePath()), storage.resolve(document.getStoragePath()),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            document.setSize(version.getSize());
            document.setPages(version.getPages());
            document.setUpdatedAt(Instant.now());
            auditLog.record(id, "VERSION_RESTORED", versionId);
            return publicDocument(document, false);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not restore the document version.", exception);
        }
    }

    private DocumentEntity requireDocument(String id) {
        return documents.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found."));
    }

    private int readPageCount(Path path) throws IOException {
        try (PDDocument pdf = PDDocument.load(path.toFile(), MemoryUsageSetting.setupTempFileOnly())) {
            if (pdf.isEncrypted()) {
                throw badRequest("Encrypted PDFs are not supported.");
            }
            return pdf.getNumberOfPages();
        }
    }

    private JsonNode normalizeAnnotation(JsonNode annotation, String requiredId, DocumentEntity document) {
        if (annotation == null || !annotation.isObject()) {
            throw badRequest("Each annotation must be a JSON object.");
        }
        ObjectNode normalized = annotation.deepCopy();
        String annotationId = requiredId;
        if (annotationId == null && normalized.path("id").isTextual()) {
            annotationId = normalized.path("id").asText();
        }
        if (annotationId == null || annotationId.isBlank()) {
            annotationId = UUID.randomUUID().toString();
        }
        JsonNode page = normalized.get("page");
        JsonNode type = normalized.get("type");
        if (page == null || !page.canConvertToInt() || page.intValue() < 1 || page.intValue() > document.getPages()) {
            throw badRequest("Annotation page is outside the document.");
        }
        if (type == null || !type.isTextual() || type.asText().isBlank() || type.asText().length() > 100) {
            throw badRequest("Annotation type is required.");
        }
        normalized.put("id", annotationId);
        return normalized;
    }

    private AnnotationEntity toEntity(JsonNode annotation, DocumentEntity document) {
        try {
            return new AnnotationEntity(annotation.path("id").asText(), document,
                    annotation.path("page").intValue(), annotation.path("type").asText(),
                    objectMapper.writeValueAsString(annotation), Instant.now());
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read annotation data.", exception);
        }
    }

    private void updateAnnotationEntity(AnnotationEntity existing, JsonNode annotation) {
        try {
            existing.replaceData(annotation.path("page").intValue(), annotation.path("type").asText(),
                    objectMapper.writeValueAsString(annotation), Instant.now());
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read annotation data.", exception);
        }
    }

    private JsonNode readAnnotation(String data) {
        try {
            return objectMapper.readTree(data);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read saved annotation.", exception);
        }
    }

    private Map<String, Object> publicDocument(DocumentEntity document, boolean includeAnnotations) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", document.getId());
        result.put("name", document.getName());
        result.put("originalName", document.getOriginalName());
        result.put("size", document.getSize());
        result.put("pages", document.getPages());
        result.put("favorite", document.isFavorite());
        result.put("trashed", document.isTrashed());
        result.put("createdAt", document.getCreatedAt());
        result.put("updatedAt", document.getUpdatedAt());
        result.put("versions", document.getVersions().stream().map(this::publicVersion).toList());
        if (includeAnnotations) {
            result.put("annotations", annotationsFor(document));
        }
        return result;
    }

    private List<JsonNode> annotationsFor(DocumentEntity document) {
        return document.getAnnotations().stream().map(item -> readAnnotation(item.getData())).toList();
    }

    private Map<String, Object> publicVersion(DocumentVersionEntity version) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", version.getId());
        result.put("createdAt", version.getCreatedAt());
        result.put("size", version.getSize());
        result.put("pages", version.getPages());
        return result;
    }

    private String safeOriginalName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            throw badRequest("A file name is required.");
        }
        String name = originalName.replace('\\', '/');
        return name.substring(name.lastIndexOf('/') + 1);
    }

    private void validatePdfExtension(String name) {
        if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
            throw badRequest("Only PDF files are accepted.");
        }
    }

    private String baseName(String name) {
        return name.substring(0, name.length() - 4);
    }

    private void deleteQuietly(String path) {
        try {
            storage.delete(path);
        } catch (IOException exception) {
            logger.warn("Could not remove temporary PDF storage file {}", path, exception);
        }
    }

    private void deleteOrFail(String path) {
        try {
            storage.delete(path);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not delete a stored PDF file.", exception);
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
