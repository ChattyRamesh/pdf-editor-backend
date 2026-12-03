package com.pdfutility.backend.document;

import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentRepository extends JpaRepository<DocumentEntity, String> {
    @EntityGraph(attributePaths = "versions")
    List<DocumentEntity> findAllByOrderByUpdatedAtDesc();
}
