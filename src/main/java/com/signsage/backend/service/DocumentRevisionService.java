package com.signsage.backend.service;

import com.signsage.backend.dto.DocumentVersionResponse;
import com.signsage.backend.entity.AuditAction;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.Signer;
import com.signsage.backend.entity.SignerStatus;
import com.signsage.backend.entity.User;
import com.signsage.backend.repository.DocumentRepository;
import com.signsage.backend.repository.SignerRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@Service
public class DocumentRevisionService {

    private static final long MAX_FILE_SIZE = 20L * 1024 * 1024;
    private static final String PDF_CONTENT_TYPE = "application/pdf";

    private final DocumentRepository documentRepository;
    private final SignerRepository signerRepository;
    private final S3Service s3Service;
    private final AuditLogService auditLogService;
    private final String bucket;

    public DocumentRevisionService(DocumentRepository documentRepository,
                                   SignerRepository signerRepository,
                                   S3Service s3Service,
                                   AuditLogService auditLogService,
                                   @Value("${aws.bucket}") String bucket) {
        this.documentRepository = documentRepository;
        this.signerRepository = signerRepository;
        this.s3Service = s3Service;
        this.auditLogService = auditLogService;
        this.bucket = bucket;
    }

    @Transactional
    public DocumentVersionResponse reviseDocument(User owner, Long documentId, MultipartFile file, String title) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File is required");
        }

        if (!PDF_CONTENT_TYPE.equals(file.getContentType())
                || file.getOriginalFilename() == null
                || !file.getOriginalFilename().toLowerCase().endsWith(".pdf")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF files are allowed");
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File size exceeds 20MB limit");
        }

        Document current = findOwnedDocument(owner, documentId);

        if (current.getStatus() != DocumentStatus.CHANGES_REQUESTED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only documents in CHANGES_REQUESTED status can be revised");
        }

        String originalFilename = file.getOriginalFilename();
        String documentTitle = (title != null && !title.isBlank()) ? title.trim() : current.getTitle();
        String key = owner.getId() + "/" + UUID.randomUUID() + "-" + originalFilename;

        try {
            s3Service.uploadObject(key, file.getInputStream(), file.getSize(), file.getContentType());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to read file", e);
        }

        Long rootId = current.getOriginalDocumentId() != null ? current.getOriginalDocumentId() : current.getId();

        Document newDocument = Document.builder()
                .owner(owner)
                .title(documentTitle)
                .s3Key(key)
                .s3Bucket(bucket)
                .originalFilename(originalFilename)
                .contentType(file.getContentType())
                .fileSize(file.getSize())
                .status(DocumentStatus.DRAFT)
                .versionNumber(current.getVersionNumber() + 1)
                .originalDocumentId(rootId)
                .build();

        documentRepository.save(newDocument);

        List<Signer> currentSigners = signerRepository.findByDocumentOrderByCreatedAtAsc(current);
        for (Signer signer : currentSigners) {
            Signer newSigner = Signer.builder()
                    .document(newDocument)
                    .name(signer.getName())
                    .email(signer.getEmail())
                    .status(SignerStatus.PENDING)
                    .build();
            signerRepository.save(newSigner);
        }

        current.setStatus(DocumentStatus.SUPERSEDED);
        documentRepository.save(current);

        auditLogService.log(current, AuditAction.REVISED, owner.getEmail(), newDocument.getId().toString());
        auditLogService.log(newDocument, AuditAction.REVISED, owner.getEmail(), current.getId().toString());

        return toVersionResponse(newDocument);
    }

    public List<DocumentVersionResponse> listVersions(User owner, Long documentId) {
        Document document = findOwnedDocument(owner, documentId);
        Long rootId = document.getOriginalDocumentId() != null ? document.getOriginalDocumentId() : document.getId();
        List<Document> versions = documentRepository.findVersionsByOwnerAndRoot(owner, rootId);
        return versions.stream().map(this::toVersionResponse).toList();
    }

    private Document findOwnedDocument(User owner, Long id) {
        return documentRepository.findByOwnerAndId(owner, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
    }

    private DocumentVersionResponse toVersionResponse(Document document) {
        return new DocumentVersionResponse(
                document.getId(),
                document.getTitle(),
                document.getStatus(),
                document.getVersionNumber(),
                document.getOriginalDocumentId(),
                document.getCreatedAt()
        );
    }
}
