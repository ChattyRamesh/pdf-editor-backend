package com.pdfutility.backend.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PdfOperationsService {
    private static final Logger logger = LoggerFactory.getLogger(PdfOperationsService.class);
    private final ObjectMapper objectMapper;

    public PdfOperationsService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Path merge(List<MultipartFile> files) {
        if (files == null || files.size() < 2 || files.size() > 20) {
            throw badRequest("Select between 2 and 20 PDFs to merge.");
        }
        Path output = newOutput();
        List<Path> sources = new ArrayList<>();
        try {
            PDFMergerUtility merger = new PDFMergerUtility();
            for (MultipartFile file : files) {
                Path source = copyUpload(file);
                sources.add(source);
                validatePdf(source);
                merger.addSource(source.toFile());
            }
            merger.setDestinationFileName(output.toString());
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly());
            return output;
        } catch (IOException exception) {
            delete(output);
            throw badRequest("One or more selected files are not valid PDFs.");
        } catch (RuntimeException exception) {
            delete(output);
            throw exception;
        } finally {
            sources.forEach(this::delete);
        }
    }

    public Path split(MultipartFile file, String pageRanges) {
        Path source = copyUpload(file);
        Path output = newOutput();
        try (PDDocument input = load(source)) {
            List<Integer> pages = parsePages(pageRanges, input.getNumberOfPages());
            try (PDDocument result = new PDDocument()) {
                for (int page : pages) {
                    result.importPage(input.getPage(page));
                }
                result.save(output.toFile());
            }
            return output;
        } catch (IOException exception) {
            delete(output);
            throw badRequest("Could not split this PDF.");
        } catch (RuntimeException exception) {
            delete(output);
            throw exception;
        } finally {
            delete(source);
        }
    }

    public Path rotate(MultipartFile file, String pageRanges, int degrees) {
        if (degrees % 90 != 0) {
            throw badRequest("Rotation must be a multiple of 90 degrees.");
        }
        Path source = copyUpload(file);
        Path output = newOutput();
        try (PDDocument document = load(source)) {
            List<Integer> pages = pageRanges == null || pageRanges.isBlank()
                    ? allPages(document.getNumberOfPages())
                    : parsePages(pageRanges, document.getNumberOfPages());
            int rotation = Math.floorMod(degrees, 360);
            for (int index : pages) {
                PDPage page = document.getPage(index);
                page.setRotation(Math.floorMod(page.getRotation() + rotation, 360));
            }
            document.save(output.toFile());
            return output;
        } catch (IOException exception) {
            delete(output);
            throw badRequest("Could not rotate this PDF.");
        } catch (RuntimeException exception) {
            delete(output);
            throw exception;
        } finally {
            delete(source);
        }
    }

    public Path export(MultipartFile file, String annotationsJson) {
        Path source = copyUpload(file);
        Path output = newOutput();
        try (PDDocument document = load(source)) {
            JsonNode annotations = objectMapper.readTree(annotationsJson == null ? "[]" : annotationsJson);
            if (!annotations.isArray() || annotations.size() > 500) {
                throw badRequest("Annotations must be an array containing at most 500 items.");
            }
            for (JsonNode annotation : annotations) {
                applyAnnotation(document, annotation);
            }
            document.save(output.toFile());
            return output;
        } catch (IOException exception) {
            delete(output);
            throw badRequest("Could not export the annotated PDF.");
        } catch (RuntimeException exception) {
            delete(output);
            throw exception;
        } finally {
            delete(source);
        }
    }

    private void applyAnnotation(PDDocument document, JsonNode annotation) throws IOException {
        if (!annotation.isObject()) {
            throw badRequest("Each annotation must be a JSON object.");
        }
        int pageNumber = annotation.path("page").asInt(0);
        if (pageNumber < 1 || pageNumber > document.getNumberOfPages()) {
            throw badRequest("Annotation page is outside the document.");
        }
        PDPage page = document.getPage(pageNumber - 1);
        PDRectangle bounds = page.getMediaBox();
        float x = coordinate(annotation, "x");
        float y = coordinate(annotation, "y");
        float width = Math.max(0, Math.min(1, annotation.path("width").floatValue()));
        float height = Math.max(0, Math.min(1, annotation.path("height").floatValue()));
        float left = x * bounds.getWidth();
        float bottom = (1 - y - height) * bounds.getHeight();
        Color color = parseColor(annotation.path("color").asText(""));

        try (PDPageContentStream stream = new PDPageContentStream(document, page,
                PDPageContentStream.AppendMode.APPEND, true, true)) {
            switch (annotation.path("type").asText()) {
                case "highlight" -> {
                    stream.setNonStrokingColor(color);
                    stream.addRect(left, bottom, width * bounds.getWidth(), height * bounds.getHeight());
                    stream.fill();
                }
                case "rectangle" -> {
                    stream.setStrokingColor(color);
                    stream.setLineWidth(2);
                    stream.addRect(left, bottom, width * bounds.getWidth(), height * bounds.getHeight());
                    stream.stroke();
                }
                case "circle" -> {
                    stream.setStrokingColor(color);
                    stream.setLineWidth(2);
                    addEllipse(stream, left, bottom, width * bounds.getWidth(), height * bounds.getHeight());
                    stream.stroke();
                }
                case "draw" -> drawPoints(stream, annotation.path("points"), bounds, color);
                case "text" -> drawText(stream, annotation.path("text").asText(""), left, bottom, color);
                case "signature", "image" -> drawImage(document, stream, annotation.path("data").asText(""),
                        left, bottom, width * bounds.getWidth(), height * bounds.getHeight());
                default -> throw badRequest("Unsupported annotation type.");
            }
        }
    }

    private void drawPoints(PDPageContentStream stream, JsonNode points, PDRectangle bounds, Color color) throws IOException {
        if (!points.isArray() || points.size() < 2) {
            return;
        }
        stream.setStrokingColor(color);
        stream.setLineWidth(2);
        JsonNode first = points.get(0);
        stream.moveTo(coordinate(first, "x") * bounds.getWidth(),
                (1 - coordinate(first, "y")) * bounds.getHeight());
        for (int index = 1; index < points.size(); index++) {
            JsonNode point = points.get(index);
            stream.lineTo(coordinate(point, "x") * bounds.getWidth(),
                    (1 - coordinate(point, "y")) * bounds.getHeight());
        }
        stream.stroke();
    }

    private void drawText(PDPageContentStream stream, String text, float x, float y, Color color) throws IOException {
        stream.setNonStrokingColor(color);
        stream.beginText();
        stream.setFont(PDType1Font.HELVETICA, 12);
        stream.newLineAtOffset(x, y);
        stream.showText(text);
        stream.endText();
    }

    private void drawImage(PDDocument document, PDPageContentStream stream, String data,
                           float x, float y, float width, float height) throws IOException {
        int comma = data.indexOf(',');
        String encoded = data.startsWith("data:") && comma >= 0 ? data.substring(comma + 1) : data;
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException exception) {
            throw badRequest("Annotation image data is invalid.");
        }
        if (bytes.length > 10 * 1024 * 1024) {
            throw badRequest("Annotation images must be 10 MB or smaller.");
        }
        var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes));
        if (image == null) {
            throw badRequest("Annotation image must be PNG or JPEG.");
        }
        PDImageXObject pdfImage = LosslessFactory.createFromImage(document, image);
        stream.drawImage(pdfImage, x, y, width, height);
    }

    private void addEllipse(PDPageContentStream stream, float x, float y, float width, float height) throws IOException {
        float k = 0.55228475f;
        float rx = width / 2;
        float ry = height / 2;
        float cx = x + rx;
        float cy = y + ry;
        stream.moveTo(cx + rx, cy);
        stream.curveTo(cx + rx, cy + k * ry, cx + k * rx, cy + ry, cx, cy + ry);
        stream.curveTo(cx - k * rx, cy + ry, cx - rx, cy + k * ry, cx - rx, cy);
        stream.curveTo(cx - rx, cy - k * ry, cx - k * rx, cy - ry, cx, cy - ry);
        stream.curveTo(cx + k * rx, cy - ry, cx + rx, cy - k * ry, cx + rx, cy);
        stream.closePath();
    }

    private float coordinate(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw badRequest("Annotation coordinates must be numbers.");
        }
        return Math.max(0, Math.min(1, value.floatValue()));
    }

    private Color parseColor(String value) {
        try {
            String hex = value.startsWith("#") ? value.substring(1) : value;
            if (hex.length() == 6) {
                return new Color(Integer.parseInt(hex, 16));
            }
        } catch (NumberFormatException ignored) {
        }
        return new Color(255, 230, 80);
    }

    private List<Integer> parsePages(String ranges, int pageCount) {
        if (ranges == null || ranges.isBlank()) {
            throw badRequest("Provide at least one page or page range.");
        }
        List<Integer> result = new ArrayList<>();
        for (String part : ranges.split(",")) {
            String range = part.trim();
            try {
                int separator = range.indexOf('-');
                int start = Integer.parseInt(separator < 0 ? range : range.substring(0, separator).trim());
                int end = separator < 0 ? start : Integer.parseInt(range.substring(separator + 1).trim());
                if (start < 1 || end < start || end > pageCount) {
                    throw badRequest("Page range is outside the PDF.");
                }
                for (int page = start; page <= end; page++) {
                    result.add(page - 1);
                }
            } catch (NumberFormatException exception) {
                throw badRequest("Page ranges must use values such as 1,3-5.");
            }
        }
        if (result.isEmpty()) {
            throw badRequest("Provide at least one page or page range.");
        }
        return result;
    }

    private List<Integer> allPages(int count) {
        List<Integer> pages = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            pages.add(index);
        }
        return pages;
    }

    private Path copyUpload(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > 100L * 1024 * 1024) {
            throw badRequest("A PDF file no larger than 100 MB is required.");
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw badRequest("Only PDF files are accepted.");
        }
        try {
            Path path = Files.createTempFile("pdf-editor-input-", ".pdf");
            file.transferTo(path);
            return path;
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the uploaded PDF.", exception);
        }
    }

    private void validatePdf(Path path) throws IOException {
        try (PDDocument ignored = load(path)) {
        }
    }

    private PDDocument load(Path path) throws IOException {
        if (!Files.isRegularFile(path) || Files.size(path) < 5) {
            throw badRequest("The uploaded file is not a valid PDF.");
        }
        try (var input = Files.newInputStream(path)) {
            byte[] header = input.readNBytes(5);
            if (!"%PDF-".equals(new String(header, java.nio.charset.StandardCharsets.US_ASCII))) {
                throw badRequest("The uploaded file is not a valid PDF.");
            }
        }
        return PDDocument.load(path.toFile(), MemoryUsageSetting.setupTempFileOnly());
    }

    private Path newOutput() {
        try {
            return Files.createTempFile("pdf-editor-output-", ".pdf");
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not create a PDF output file.", exception);
        }
    }

    private void delete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            logger.warn("Could not remove temporary PDF file {}", path, exception);
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
