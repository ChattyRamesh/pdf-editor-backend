package com.pdfutility.backend.pdf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/pdf")
public class PdfController {
    private final PdfOperationsService pdfOperations;

    public PdfController(PdfOperationsService pdfOperations) {
        this.pdfOperations = pdfOperations;
    }

    @PostMapping(value = "/merge", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resource> merge(@RequestParam("files") List<MultipartFile> files) {
        return output(pdfOperations.merge(files), "merged-document.pdf");
    }

    @PostMapping(value = "/split", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resource> split(@RequestParam("file") MultipartFile file,
                                          @RequestParam("pages") String pages) {
        return output(pdfOperations.split(file, pages), "split-document.pdf");
    }

    @PostMapping(value = "/rotate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resource> rotate(@RequestParam("file") MultipartFile file,
                                           @RequestParam(defaultValue = "90") int degrees,
                                           @RequestParam(required = false) String pages) {
        return output(pdfOperations.rotate(file, pages, degrees), "rotated-document.pdf");
    }

    @PostMapping(value = "/export", consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resource> export(@RequestParam("file") MultipartFile file,
                                           @RequestParam(required = false) String annotations) {
        return output(pdfOperations.export(file, annotations), "edited-document.pdf");
    }

    private ResponseEntity<Resource> output(Path file, String filename) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentLength(Files.size(file));
            headers.setContentDisposition(ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build());
            return ResponseEntity.ok().headers(headers).body(new DeleteAfterResponseResource(file));
        } catch (IOException exception) {
            delete(file);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not prepare the PDF download.", exception);
        }
    }

    private void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }

    private static final class DeleteAfterResponseResource extends FileSystemResource {
        private final Path file;

        private DeleteAfterResponseResource(Path file) {
            super(file);
            this.file = file;
        }

        @Override
        public java.io.InputStream getInputStream() throws IOException {
            return new java.io.FilterInputStream(super.getInputStream()) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        Files.deleteIfExists(file);
                    }
                }
            };
        }
    }
}
