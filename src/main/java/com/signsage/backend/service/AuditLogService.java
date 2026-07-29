package com.signsage.backend.service;

import com.signsage.backend.entity.AuditAction;
import com.signsage.backend.entity.AuditLog;
import com.signsage.backend.entity.Document;
import com.signsage.backend.repository.AuditLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    public AuditLogService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void log(Document document, AuditAction action, String actor, String metadata) {
        if (action == AuditAction.VIEWED
                && auditLogRepository.existsByDocumentAndActionAndMetadata(document, action, metadata)) {
            return;
        }

        AuditLog entry = AuditLog.builder()
                .document(document)
                .action(action)
                .actor(actor)
                .metadata(metadata)
                .build();

        auditLogRepository.save(entry);
    }
}
