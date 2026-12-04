package com.pdfutility.backend.document;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api")
@Tag(name = "Documents", description = "Upload, organize, version, and annotate PDF documents.")
@SecurityRequirement(name = "bearerAuth")
public class DocumentController {
    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    @GetMapping("/health")
    @Operation(summary = "Check API health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "mode", "local");
    }

    @GetMapping("/documents")
    @Operation(summary = "List documents", description = "Set includeTrash=true to include trashed documents.")
    public List<Map<String, Object>> list(@RequestParam(defaultValue = "false") boolean includeTrash) {
        return documents.list(includeTrash);
    }

    @PostMapping(value = "/documents/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload PDF documents", description = "Upload up to 20 PDF files, each up to 100 MB.")
    public ResponseEntity<List<Map<String, Object>>> upload(@RequestParam("files") List<MultipartFile> files) {
        return ResponseEntity.status(HttpStatus.CREATED).body(documents.upload(files));
    }

    @GetMapping("/documents/{id}")
    public Map<String, Object> get(@PathVariable String id) {
        return documents.get(id);
    }

    @GetMapping(value = "/documents/{id}/file", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resource> file(@PathVariable String id) {
        return pdfResponse(documents.file(id), null, false);
    }

    @GetMapping(value = "/documents/{id}/download", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resource> download(@PathVariable String id) {
        Map<String, Object> document = documents.get(id);
        return pdfResponse(documents.file(id), (String) document.get("originalName"), true);
    }

    @PatchMapping("/documents/{id}")
    public Map<String, Object> update(@PathVariable String id, @RequestBody JsonNode changes) {
        return documents.update(id, changes);
    }

    @DeleteMapping("/documents/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        documents.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/documents/{id}/annotations")
    public Map<String, Object> annotations(@PathVariable String id) {
        return Map.of("annotations", documents.annotations(id));
    }

    @PutMapping("/documents/{id}/annotations")
    @Operation(summary = "Replace document annotations", description = "Replaces the complete annotation list; accepts up to 500 items.")
    public Map<String, Object> replaceAnnotations(@PathVariable String id, @RequestBody JsonNode request) {
        return Map.of("annotations", documents.replaceAnnotations(id, request));
    }

    @PostMapping("/documents/{id}/annotations")
    public ResponseEntity<JsonNode> addAnnotation(@PathVariable String id, @RequestBody JsonNode annotation) {
        return ResponseEntity.status(HttpStatus.CREATED).body(documents.addAnnotation(id, annotation));
    }

    @PutMapping("/documents/{id}/annotations/{annotationId}")
    public JsonNode updateAnnotation(@PathVariable String id, @PathVariable String annotationId,
                                     @RequestBody JsonNode annotation) {
        return documents.updateAnnotation(id, annotationId, annotation);
    }

    @DeleteMapping("/documents/{id}/annotations/{annotationId}")
    public ResponseEntity<Void> deleteAnnotation(@PathVariable String id, @PathVariable String annotationId) {
        documents.deleteAnnotation(id, annotationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/documents/{id}/versions")
    public List<Map<String, Object>> versions(@PathVariable String id) {
        return documents.versions(id);
    }

    @PostMapping("/documents/{id}/versions/{versionId}/restore")
    public Map<String, Object> restore(@PathVariable String id, @PathVariable String versionId) {
        return documents.restoreVersion(id, versionId);
    }

    @PutMapping(value = "/documents/{id}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> replaceFile(@PathVariable String id, @RequestParam("file") MultipartFile file,
                                           @RequestParam(defaultValue = "false") boolean clearAnnotations,
                                           @RequestParam(required = false) Integer pages) {
        return documents.replaceFile(id, file, clearAnnotations, pages);
    }

    private ResponseEntity<Resource> pdfResponse(Path path, String filename, boolean attachment) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentLength(Files.size(path));
            if (attachment) {
                headers.setContentDisposition(ContentDisposition.attachment()
                        .filename(filename, StandardCharsets.UTF_8).build());
            }
            return ResponseEntity.ok().headers(headers).body(new FileSystemResource(path));
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the PDF file.", exception);
        }
    }
}
