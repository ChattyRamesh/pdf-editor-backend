package com.pdfutility.backend.document;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "document_versions")
public class DocumentVersionEntity {
    @Id
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private DocumentEntity document;

    @Column(nullable = false)
    private long size;

    @Column(nullable = false)
    private int pages;

    @Column(nullable = false, length = 1000)
    private String storagePath;

    @Column(nullable = false)
    private Instant createdAt;

    protected DocumentVersionEntity() {
    }

    public DocumentVersionEntity(String id, DocumentEntity document, long size, int pages, String storagePath, Instant createdAt) {
        this.id = id;
        this.document = document;
        this.size = size;
        this.pages = pages;
        this.storagePath = storagePath;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public DocumentEntity getDocument() { return document; }
    public long getSize() { return size; }
    public int getPages() { return pages; }
    public String getStoragePath() { return storagePath; }
    public Instant getCreatedAt() { return createdAt; }
}
