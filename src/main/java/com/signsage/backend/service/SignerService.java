package com.signsage.backend.service;

import com.signsage.backend.dto.AddSignersRequest;
import com.signsage.backend.dto.SignerRequest;
import com.signsage.backend.dto.SignerResponse;
import com.signsage.backend.entity.AuditAction;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.Signer;
import com.signsage.backend.entity.SignerStatus;
import com.signsage.backend.entity.User;
import com.signsage.backend.repository.SignerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class SignerService {

    private final DocumentService documentService;
    private final SignerRepository signerRepository;
    private final EmailService emailService;
    private final AuditLogService auditLogService;

    public SignerService(DocumentService documentService,
                         SignerRepository signerRepository,
                         EmailService emailService,
                         AuditLogService auditLogService) {
        this.documentService = documentService;
        this.signerRepository = signerRepository;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
    }

    public List<SignerResponse> addSigners(User owner, Long documentId, AddSignersRequest request) {
        Document document = documentService.findOwnedDocument(owner, documentId);
        ensureDraft(document);

        List<Signer> signers = request.signers().stream()
                .map(req -> Signer.builder()
                        .document(document)
                        .name(req.name().trim())
                        .email(req.email().toLowerCase().trim())
                        .status(SignerStatus.PENDING)
                        .build())
                .toList();

        signerRepository.saveAll(signers);
        return signers.stream().map(this::toResponse).toList();
    }

    public List<SignerResponse> getSigners(User owner, Long documentId) {
        Document document = documentService.findOwnedDocument(owner, documentId);
        return signerRepository.findByDocumentOrderByCreatedAtAsc(document).stream()
                .map(this::toResponse)
                .toList();
    }

    public void removeSigner(User owner, Long documentId, Long signerId) {
        Document document = documentService.findOwnedDocument(owner, documentId);
        ensureDraft(document);

        Signer signer = signerRepository.findByDocumentAndId(document, signerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Signer not found"));

        signerRepository.delete(signer);
    }

    @Transactional
    public List<SignerResponse> sendDocument(User owner, Long documentId) {
        Document document = documentService.findOwnedDocument(owner, documentId);
        ensureDraft(document);

        List<Signer> signers = signerRepository.findByDocumentOrderByCreatedAtAsc(document);
        if (signers.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Add at least one signer before sending the document");
        }

        for (Signer signer : signers) {
            String token = UUID.randomUUID().toString();
            signer.setSigningToken(token);
            signer.setStatus(SignerStatus.PENDING);
            emailService.sendSigningInvitation(
                    signer.getEmail(),
                    signer.getName(),
                    document.getTitle(),
                    token
            );
        }

        signerRepository.saveAll(signers);
        document.setStatus(DocumentStatus.SENT);
        document.setSentAt(LocalDateTime.now());
        auditLogService.log(document, AuditAction.SENT, owner.getEmail(), null);

        return signers.stream().map(this::toResponse).toList();
    }

    public SignerResponse resendInvite(User owner, Long documentId, Long signerId) {
        Document document = documentService.findOwnedDocument(owner, documentId);

        if (document.getStatus() != DocumentStatus.SENT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invites can only be resent while the document is in SENT status");
        }

        Signer signer = signerRepository.findByDocumentAndId(document, signerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Signer not found"));

        if (signer.getStatus() != SignerStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only PENDING signers can be resent an invite");
        }

        if (signer.getSigningToken() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Signer does not have a valid invite token");
        }

        emailService.sendSigningInvitation(
                signer.getEmail(),
                signer.getName(),
                document.getTitle(),
                signer.getSigningToken()
        );

        auditLogService.log(document, AuditAction.RESENT, owner.getEmail(), signer.getId().toString());

        return toResponse(signer);
    }

    private void ensureDraft(Document document) {
        if (document.getStatus() != DocumentStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Operation only allowed while document is in DRAFT status");
        }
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
}
