package com.signsage.backend.service;

import com.signsage.backend.dto.SigningSessionResponse;
import com.signsage.backend.dto.SignerResponse;
import com.signsage.backend.entity.AuditAction;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.Signer;
import com.signsage.backend.entity.SignerStatus;
import com.signsage.backend.repository.SignerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class SigningService {

    private final SignerRepository signerRepository;
    private final S3Service s3Service;
    private final DocumentService documentService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;

    public SigningService(SignerRepository signerRepository,
                          S3Service s3Service,
                          DocumentService documentService,
                          EmailService emailService,
                          AuditLogService auditLogService) {
        this.signerRepository = signerRepository;
        this.s3Service = s3Service;
        this.documentService = documentService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public SigningSessionResponse getSigningSession(String token) {
        Signer signer = findPendingSigner(token);
        Document document = signer.getDocument();

        if (document.getStatus() != DocumentStatus.SENT) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "This document is no longer available for signing");
        }

        auditLogService.log(document, AuditAction.VIEWED, actorFor(signer), signer.getId().toString());

        String presignedUrl = s3Service.generatePresignedUrl(document.getS3Key(), Duration.ofMinutes(15));
        return new SigningSessionResponse(document.getTitle(), presignedUrl, signer.getName());
    }

    @Transactional
    public SignerResponse sign(String token, String signatureImage) {
        Signer signer = findPendingSigner(token);
        Document document = signer.getDocument();

        if (document.getStatus() != DocumentStatus.SENT) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "This document is no longer available for signing");
        }

        signer.setSignatureImage(signatureImage);
        signer.setSignedAt(LocalDateTime.now());
        signer.setStatus(SignerStatus.SIGNED);
        signerRepository.save(signer);

        auditLogService.log(document, AuditAction.SIGNED, actorFor(signer), signer.getId().toString());

        if (allSignersSigned(document)) {
            documentService.finalizeDocument(document, actorFor(signer));
        }

        return toResponse(signer);
    }

    @Transactional
    public SignerResponse decline(String token, String reason) {
        Signer signer = findPendingSigner(token);
        Document document = signer.getDocument();

        if (document.getStatus() != DocumentStatus.SENT) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "This document is no longer available for signing");
        }

        signer.setStatus(SignerStatus.DECLINED);
        signer.setDeclinedAt(LocalDateTime.now());
        signer.setDeclineReason(reason != null ? reason.trim() : null);
        signerRepository.save(signer);

        auditLogService.log(document, AuditAction.DECLINED, actorFor(signer), signer.getId().toString());

        document.setStatus(DocumentStatus.DECLINED);

        emailService.sendDocumentDeclined(
                document.getOwner().getEmail(),
                document.getTitle(),
                signer.getName(),
                signer.getDeclineReason()
        );

        return toResponse(signer);
    }

    @Transactional
    public SignerResponse requestChanges(String token, String comment) {
        Signer signer = findPendingSigner(token);
        Document document = signer.getDocument();

        if (document.getStatus() != DocumentStatus.SENT) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "This document is no longer available for signing");
        }

        String cleanedComment = comment.trim();

        signer.setStatus(SignerStatus.CHANGES_REQUESTED);
        signer.setChangeComment(cleanedComment);
        signer.setChangeRequestedAt(LocalDateTime.now());
        signerRepository.save(signer);

        auditLogService.log(document, AuditAction.CHANGES_REQUESTED, actorFor(signer), signer.getId().toString());

        document.setStatus(DocumentStatus.CHANGES_REQUESTED);

        emailService.sendChangesRequested(
                document.getOwner().getEmail(),
                document.getTitle(),
                signer.getName(),
                cleanedComment
        );

        return toResponse(signer);
    }

    @Transactional(readOnly = true)
    public Document findDocumentForSigning(String token) {
        Signer signer = findPendingSigner(token);
        Document document = signer.getDocument();

        if (document.getStatus() != DocumentStatus.SENT) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "This document is no longer available for signing");
        }

        return document;
    }

    private Signer findPendingSigner(String token) {
        Signer signer = signerRepository.findBySigningToken(token)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invalid signing token"));

        if (signer.getStatus() != SignerStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "This signing link has already been used");
        }

        return signer;
    }

    private boolean allSignersSigned(Document document) {
        List<Signer> signers = signerRepository.findByDocumentOrderByCreatedAtAsc(document);
        return signers.stream().allMatch(s -> s.getStatus() == SignerStatus.SIGNED);
    }

    private SignerResponse toResponse(Signer signer) {
        return new SignerResponse(
                signer.getId(),
                signer.getName(),
                signer.getEmail(),
                signer.getStatus(),
                signer.getSigningToken(),
                signer.getCreatedAt(),
                signer.getChangeComment(),
                signer.getChangeRequestedAt()
        );
    }

    private String actorFor(Signer signer) {
        return signer.getName() + " (" + signer.getEmail() + ")";
    }
}
