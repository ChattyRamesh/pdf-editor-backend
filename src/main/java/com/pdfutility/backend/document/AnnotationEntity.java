package com.pdfutility.backend.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "annotations")
public class AnnotationEntity {
    @Id
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private DocumentEntity document;

    @Column(name = "page_number", nullable = false)
    private int pageNumber;

    @Column(nullable = false, length = 100)
    private String type;

    @Lob
    @Column(nullable = false)
    private String data;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected AnnotationEntity() {
    }

    public AnnotationEntity(String id, DocumentEntity document, int pageNumber, String type, String data, Instant now) {
        this.id = id;
        this.document = document;
        this.pageNumber = pageNumber;
        this.type = type;
        this.data = data;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public int getPageNumber() { return pageNumber; }
    public String getType() { return type; }
    public String getData() { return data; }

    public void replaceData(int pageNumber, String type, String data, Instant updatedAt) {
        this.pageNumber = pageNumber;
        this.type = type;
        this.data = data;
        this.updatedAt = updatedAt;
    }
}
