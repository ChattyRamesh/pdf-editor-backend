package com.pdfutility.backend;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class DocumentApiIntegrationTest {
    private static final String TEST_STORAGE =
            Path.of(System.getProperty("java.io.tmpdir"), "pdf-editor-test-" + UUID.randomUUID()).toString();

    @DynamicPropertySource
    static void configureTestProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:pdf-test;DB_CLOSE_DELAY=-1");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("pdf.storage.directory", () -> TEST_STORAGE);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void uploadsDocumentAndPersistsAnnotations() throws Exception {
        MockMultipartFile file = new MockMultipartFile("files", "sample.pdf", MediaType.APPLICATION_PDF_VALUE, pdf(2));
        MvcResult upload = mockMvc.perform(multipart("/api/documents/upload").file(file))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode document = objectMapper.readTree(upload.getResponse().getContentAsString()).get(0);
        String id = document.path("id").asText();

        JsonNode annotation = objectMapper.readTree("""
                {"id":"annotation-1","page":1,"type":"text","x":0.1,"y":0.2,"width":0.3,"height":0.1,"text":"Hello"}
                """);
        mockMvc.perform(put("/api/documents/{id}/annotations", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(objectMapper.createObjectNode().set("annotations",
                                objectMapper.createArrayNode().add(annotation)))))
                .andExpect(status().isOk());
        annotation = objectMapper.readTree("""
                {"id":"annotation-1","page":1,"type":"text","x":0.1,"y":0.2,"width":0.3,"height":0.1,"text":"Updated"}
                """);
        mockMvc.perform(put("/api/documents/{id}/annotations", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(objectMapper.createObjectNode().set("annotations",
                                objectMapper.createArrayNode().add(annotation)))))
                .andExpect(status().isOk());

        MvcResult details = mockMvc.perform(get("/api/documents/{id}", id))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode saved = objectMapper.readTree(details.getResponse().getContentAsString());
        org.junit.jupiter.api.Assertions.assertEquals("sample", saved.path("name").asText());
        org.junit.jupiter.api.Assertions.assertEquals(2, saved.path("pages").asInt());
        org.junit.jupiter.api.Assertions.assertEquals("annotation-1",
                saved.path("annotations").get(0).path("id").asText());
        org.junit.jupiter.api.Assertions.assertEquals("Updated",
                saved.path("annotations").get(0).path("text").asText());
    }

    @Test
    void registrationIssuesRotatingRefreshTokens() throws Exception {
        String username = "user-" + UUID.randomUUID();
        MvcResult registration = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","email":"%s@example.com","password":"correct-horse"}
                                """.formatted(username, username)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode issued = objectMapper.readTree(registration.getResponse().getContentAsString());
        org.junit.jupiter.api.Assertions.assertTrue(issued.path("accessToken").asText().length() > 20);
        String firstRefreshToken = issued.path("refreshToken").asText();

        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                objectMapper.createObjectNode().put("refreshToken", firstRefreshToken))))
                .andExpect(status().isOk())
                .andReturn();
        String nextRefreshToken = objectMapper.readTree(refreshed.getResponse().getContentAsString())
                .path("refreshToken").asText();
        org.junit.jupiter.api.Assertions.assertNotEquals(firstRefreshToken, nextRefreshToken);

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                objectMapper.createObjectNode().put("refreshToken", firstRefreshToken))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void replacesAndRestoresDocumentVersions() throws Exception {
        MockMultipartFile originalFile = new MockMultipartFile("files", "original.pdf",
                MediaType.APPLICATION_PDF_VALUE, pdf(1));
        MvcResult upload = mockMvc.perform(multipart("/api/documents/upload").file(originalFile))
                .andExpect(status().isCreated())
                .andReturn();
        String id = objectMapper.readTree(upload.getResponse().getContentAsString()).get(0).path("id").asText();

        MockMultipartFile replacement = new MockMultipartFile("file", "replacement.pdf",
                MediaType.APPLICATION_PDF_VALUE, pdf(2));
        mockMvc.perform(multipart("/api/documents/{id}/file", id)
                        .file(replacement)
                        .param("pages", "2")
                        .with(request -> {
                            request.setMethod("PUT");
                            return request;
                        }))
                .andExpect(status().isOk());

        JsonNode versions = objectMapper.readTree(mockMvc.perform(get("/api/documents/{id}/versions", id))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        org.junit.jupiter.api.Assertions.assertEquals(1, versions.size());
        mockMvc.perform(post("/api/documents/{id}/versions/{versionId}/restore", id,
                        versions.get(0).path("id").asText()))
                .andExpect(status().isOk());
        MvcResult restored = mockMvc.perform(get("/api/documents/{id}/file", id))
                .andExpect(status().isOk())
                .andReturn();
        try (PDDocument pdf = PDDocument.load(new ByteArrayInputStream(restored.getResponse().getContentAsByteArray()))) {
            org.junit.jupiter.api.Assertions.assertEquals(1, pdf.getNumberOfPages());
        }
    }

    @Test
    void splitReturnsOnlyRequestedPdfPages() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "source.pdf",
                MediaType.APPLICATION_PDF_VALUE, pdf(3));
        MvcResult split = mockMvc.perform(multipart("/api/pdf/split")
                        .file(file)
                        .param("pages", "2"))
                .andExpect(status().isOk())
                .andReturn();
        try (PDDocument output = PDDocument.load(new ByteArrayInputStream(split.getResponse().getContentAsByteArray()))) {
            org.junit.jupiter.api.Assertions.assertEquals(1, output.getNumberOfPages());
        }
    }

    @Test
    void publishesOpenApiSpecificationForDocumentAndPdfRoutes() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode specification = objectMapper.readTree(result.getResponse().getContentAsString());
        org.junit.jupiter.api.Assertions.assertEquals("PDF Editor API",
                specification.path("info").path("title").asText());
        org.junit.jupiter.api.Assertions.assertTrue(specification.path("paths").has("/api/documents/upload"));
        org.junit.jupiter.api.Assertions.assertTrue(specification.path("paths").has("/api/pdf/merge"));
    }

    private byte[] pdf(int pages) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (int index = 0; index < pages; index++) {
                document.addPage(new PDPage());
            }
            document.save(output);
            return output.toByteArray();
        }
    }
}
