package com.signsage.backend.service;

import com.signsage.backend.dto.AuditLogResponse;
import com.signsage.backend.dto.DailyCount;
import com.signsage.backend.dto.DashboardStatsResponse;
import com.signsage.backend.dto.DocumentListResponse;
import com.signsage.backend.dto.DocumentResponse;
import com.signsage.backend.dto.PresignedUrlResponse;
import com.signsage.backend.dto.SignerStats;
import com.signsage.backend.entity.AuditAction;
import com.signsage.backend.entity.AuditLog;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.Signer;
import com.signsage.backend.entity.SignerStatus;
import com.signsage.backend.entity.User;
import com.signsage.backend.repository.AuditLogRepository;
import com.signsage.backend.repository.DocumentRepository;
import com.signsage.backend.repository.SignerRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DocumentService {

    private static final long MAX_FILE_SIZE = 20L * 1024 * 1024;
    private static final String PDF_CONTENT_TYPE = "application/pdf";

    private final DocumentRepository documentRepository;
    private final SignerRepository signerRepository;
    private final AuditLogRepository auditLogRepository;
    private final S3Service s3Service;
    private final PdfSigningService pdfSigningService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;
    private final JdbcTemplate jdbcTemplate;
    private final String bucket;

    public DocumentService(DocumentRepository documentRepository,
                           SignerRepository signerRepository,
                           AuditLogRepository auditLogRepository,
                           S3Service s3Service,
                           PdfSigningService pdfSigningService,
                           EmailService emailService,
                           AuditLogService auditLogService,
                           JdbcTemplate jdbcTemplate,
                           @Value("${aws.bucket}") String bucket) {
        this.documentRepository = documentRepository;
        this.signerRepository = signerRepository;
        this.auditLogRepository = auditLogRepository;
        this.s3Service = s3Service;
        this.pdfSigningService = pdfSigningService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.jdbcTemplate = jdbcTemplate;
        this.bucket = bucket;
    }

    public DocumentResponse uploadDocument(User owner, MultipartFile file, String title) {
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

        String originalFilename = file.getOriginalFilename();
        String documentTitle = (title != null && !title.isBlank()) ? title.trim() : originalFilename;
        String key = owner.getId() + "/" + UUID.randomUUID() + "-" + originalFilename;

        try {
            s3Service.uploadObject(key, file.getInputStream(), file.getSize(), file.getContentType());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to read file", e);
        }

        Document document = Document.builder()
                .owner(owner)
                .title(documentTitle)
                .s3Key(key)
                .s3Bucket(bucket)
                .originalFilename(originalFilename)
                .contentType(file.getContentType())
                .fileSize(file.getSize())
                .status(DocumentStatus.DRAFT)
                .build();

        documentRepository.save(document);
        auditLogService.log(document, AuditAction.UPLOADED, owner.getEmail(), null);
        return toResponse(document);
    }

    public List<DocumentResponse> listDocuments(User owner) {
        return documentRepository.findByOwnerOrderByCreatedAtDesc(owner).stream()
                .map(this::toResponse)
                .toList();
    }

    public DocumentListResponse listDocuments(User owner, Pageable pageable) {
        Page<Document> page = documentRepository.findByOwner(owner, pageable);
        List<DocumentResponse> documents = page.getContent().stream()
                .map(this::toResponse)
                .toList();
        return new DocumentListResponse(
                documents,
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.hasNext()
        );
    }

    public DocumentResponse getDocument(User owner, Long id) {
        Document document = findOwnedDocument(owner, id);
        return toResponse(document);
    }

    public PresignedUrlResponse generatePresignedUrl(User owner, Long id) {
        Document document = findOwnedDocument(owner, id);
        String url = s3Service.generatePresignedUrl(document.getS3Key(), Duration.ofMinutes(15));
        return new PresignedUrlResponse(url);
    }

    @Transactional
    public void deleteDocument(User owner, Long id) {
        Document document = findOwnedDocument(owner, id);

        if (document.getStatus() != DocumentStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only documents in DRAFT status can be deleted");
        }

        s3Service.deleteObject(document.getS3Key());
        if (document.getFinalS3Key() != null) {
            s3Service.deleteObject(document.getFinalS3Key());
        }

        jdbcTemplate.update("DELETE FROM vector_store WHERE (metadata->>'documentId')::int = ?", document.getId());
        auditLogRepository.deleteByDocument(document);
        documentRepository.delete(document);
    }

    public Document findOwnedDocument(User owner, Long id) {
        return documentRepository.findByOwnerAndId(owner, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
    }

    @Transactional
    public DocumentResponse finalizeDocument(Document document, String actor) {
        byte[] originalPdf = s3Service.downloadObject(document.getS3Key());
        List<Signer> signedSigners = signerRepository.findByDocumentAndStatus(document, SignerStatus.SIGNED);

        byte[] finalPdf = pdfSigningService.createFinalPdf(originalPdf, signedSigners);
        String finalKey = document.getId() + "/final-" + UUID.randomUUID() + ".pdf";

        s3Service.uploadObject(finalKey, finalPdf, "application/pdf");

        document.setFinalS3Key(finalKey);
        document.setStatus(DocumentStatus.COMPLETED);
        document.setFinalizedAt(LocalDateTime.now());
        documentRepository.save(document);

        auditLogService.log(document, AuditAction.COMPLETED, actor, null);

        String finalUrl = s3Service.generatePresignedUrl(finalKey, Duration.ofMinutes(15));
        emailService.sendDocumentCompleted(document.getOwner().getEmail(), document.getTitle(), finalUrl);
        for (Signer signer : signedSigners) {
            emailService.sendDocumentCompleted(signer.getEmail(), document.getTitle(), finalUrl);
        }

        return toResponse(document);
    }

    @Transactional
    public DocumentResponse cancelDocument(User owner, Long id) {
        Document document = findOwnedDocument(owner, id);

        if (document.getStatus() != DocumentStatus.SENT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only documents in SENT status can be cancelled");
        }

        document.setStatus(DocumentStatus.CANCELLED);
        documentRepository.save(document);

        List<Signer> pendingSigners = signerRepository.findByDocumentAndStatus(document, SignerStatus.PENDING);
        for (Signer signer : pendingSigners) {
            emailService.sendDocumentCancelled(signer.getEmail(), signer.getName(), document.getTitle());
        }

        auditLogService.log(document, AuditAction.CANCELLED, owner.getEmail(), null);

        return toResponse(document);
    }

    public List<AuditLogResponse> getAuditLogs(User owner, Long id) {
        Document document = findOwnedDocument(owner, id);
        List<AuditLog> logs = auditLogRepository.findByDocumentOrderByTimestampAsc(document);
        return logs.stream().map(this::toAuditResponse).toList();
    }

    public DashboardStatsResponse getDashboardStats(User owner) {
        int totalDocuments = (int) documentRepository.countByOwner(owner);

        Map<String, Integer> byStatus = new LinkedHashMap<>();
        for (DocumentStatus status : DocumentStatus.values()) {
            byStatus.put(status.name(), (int) documentRepository.countByOwnerAndStatus(owner, status));
        }

        LocalDate today = LocalDate.now();
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE;
        List<DailyCount> completedOverTime = new java.util.ArrayList<>();

        List<Document> allCompleted = documentRepository.findByOwnerAndStatus(owner, DocumentStatus.COMPLETED);
        if (!allCompleted.isEmpty()) {
            LocalDateTime latestCompletedAt = allCompleted.stream()
                    .map(d -> d.getFinalizedAt() != null ? d.getFinalizedAt() : d.getCreatedAt())
                    .max(Comparator.naturalOrder())
                    .orElseThrow();

            LocalDate latestDate = latestCompletedAt.toLocalDate();
            LocalDate endDate = !latestDate.isBefore(today.minusDays(29)) ? today : latestDate;
            LocalDate startDate = endDate.minusDays(29);

            LocalDateTime startOfRange = startDate.atStartOfDay();
            LocalDateTime endOfRange = endDate.plusDays(1).atStartOfDay();

            List<Document> completedDocs = documentRepository
                    .findCompletedByOwnerAndDateRange(owner, DocumentStatus.COMPLETED, startOfRange, endOfRange);

            Map<LocalDate, Long> completedByDate = completedDocs.stream()
                    .collect(java.util.stream.Collectors.groupingBy(
                            d -> (d.getFinalizedAt() != null ? d.getFinalizedAt() : d.getCreatedAt()).toLocalDate(),
                            java.util.stream.Collectors.counting()));

            for (int i = 0; i < 30; i++) {
                LocalDate date = startDate.plusDays(i);
                int count = completedByDate.getOrDefault(date, 0L).intValue();
                completedOverTime.add(new DailyCount(date.format(formatter), count));
            }
        }

        List<Signer> signers = signerRepository.findByDocumentOwnerAndDocumentStatusNot(owner, DocumentStatus.SUPERSEDED);
        int totalInvited = signers.size();
        int signed = 0;
        int pending = 0;
        int declined = 0;
        int changesRequested = 0;
        for (Signer signer : signers) {
            switch (signer.getStatus()) {
                case SIGNED -> signed++;
                case PENDING -> pending++;
                case DECLINED -> declined++;
                case CHANGES_REQUESTED -> changesRequested++;
            }
        }

        SignerStats signerStats = new SignerStats(totalInvited, signed, pending, declined, changesRequested);

        return new DashboardStatsResponse(totalDocuments, byStatus, completedOverTime, signerStats);
    }

    private DocumentResponse toResponse(Document document) {
        return new DocumentResponse(
                document.getId(),
                document.getTitle(),
                document.getOriginalFilename(),
                document.getContentType(),
                document.getFileSize(),
                document.getStatus(),
                document.getCreatedAt()
        );
    }

    private AuditLogResponse toAuditResponse(AuditLog log) {
        return new AuditLogResponse(
                log.getId(),
                log.getAction(),
                log.getActor(),
                log.getMetadata(),
                log.getTimestamp()
        );
    }
}
