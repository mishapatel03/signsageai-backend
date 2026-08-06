package com.signsage.backend.repository;

import com.signsage.backend.entity.AuditAction;
import com.signsage.backend.entity.AuditLog;
import com.signsage.backend.entity.Document;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    List<AuditLog> findByDocumentOrderByTimestampAsc(Document document);

    boolean existsByDocumentAndActionAndMetadata(Document document, AuditAction action, String metadata);

    void deleteByDocument(Document document);
}
