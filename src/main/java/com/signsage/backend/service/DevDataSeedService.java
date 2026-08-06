package com.signsage.backend.service;

import com.signsage.backend.dto.DevSeedResponse;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.Signer;
import com.signsage.backend.entity.SignerStatus;
import com.signsage.backend.entity.User;
import com.signsage.backend.repository.DocumentRepository;
import com.signsage.backend.repository.SignerRepository;
import com.signsage.backend.service.SamplePdfGenerator.SampleFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@ConditionalOnProperty(name = "dev.seeding.enabled", havingValue = "true")
public class DevDataSeedService {

    private static final Logger log = LoggerFactory.getLogger(DevDataSeedService.class);

    private static final int TARGET_DOCUMENTS = 30;

    private final DocumentRepository documentRepository;
    private final SignerRepository signerRepository;
    private final S3Service s3Service;
    private final SamplePdfGenerator samplePdfGenerator;
    private final DocumentIndexingService documentIndexingService;
    private final DocumentReviewService documentReviewService;
    private final DocumentComparisonService documentComparisonService;
    private final DocumentService documentService;
    private final JdbcTemplate jdbcTemplate;
    private final String bucket;

    public DevDataSeedService(DocumentRepository documentRepository,
                              SignerRepository signerRepository,
                              S3Service s3Service,
                              SamplePdfGenerator samplePdfGenerator,
                              DocumentIndexingService documentIndexingService,
                              DocumentReviewService documentReviewService,
                              DocumentComparisonService documentComparisonService,
                              DocumentService documentService,
                              JdbcTemplate jdbcTemplate,
                              @Value("${aws.bucket}") String bucket) {
        this.documentRepository = documentRepository;
        this.signerRepository = signerRepository;
        this.s3Service = s3Service;
        this.samplePdfGenerator = samplePdfGenerator;
        this.documentIndexingService = documentIndexingService;
        this.documentReviewService = documentReviewService;
        this.documentComparisonService = documentComparisonService;
        this.documentService = documentService;
        this.jdbcTemplate = jdbcTemplate;
        this.bucket = bucket;

        log.warn("☠️  DEV DATA SEEDING IS ENABLED. NEVER enable this in a real environment.");
    }

    @Transactional
    public DevSeedResponse seed(User owner) {
        log.warn("⚠️  DEV SEED: starting synthetic data seed for user {}", owner.getEmail());

        Map<String, String> titleToS3Key = uploadSampleFiles(owner);

        List<SeedPlan> plans = buildSeedPlans(owner, titleToS3Key);

        // Create the vendor original first so the revised version can reference it.
        SeedPlan originalVendor = plans.stream().filter(p -> p.isOriginal).findFirst().orElse(null);
        SeedPlan revisedVendor = plans.stream().filter(p -> p.isRevised).findFirst().orElse(null);
        List<SeedPlan> others = plans.stream().filter(p -> !p.isOriginal && !p.isRevised).toList();

        if (originalVendor != null) {
            createDocumentAndSigners(originalVendor);
        }
        if (revisedVendor != null) {
            if (originalVendor != null) {
                revisedVendor.originalDocumentId = originalVendor.document.getId();
            }
            createDocumentAndSigners(revisedVendor);
        }
        for (SeedPlan plan : others) {
            createDocumentAndSigners(plan);
        }

        finalizeCompletedDocuments(plans);

        backdateDocumentTimestamps(plans);

        runAiPipelines(plans, owner);

        log.warn("⚠️  DEV SEED: created {} synthetic documents for user {}", plans.size(), owner.getEmail());
        return new DevSeedResponse(plans.size());
    }

    @Transactional
    public void clear(User owner) {
        log.warn("⚠️  DEV SEED: clearing all seeded data for user {}", owner.getEmail());

        List<Document> seededDocs = documentRepository.findByOwnerAndSeeded(owner, true);
        if (seededDocs.isEmpty()) {
            return;
        }

        deleteVectorStoreAndAuditLogs(seededDocs);

        Set<String> s3KeysToDelete = new HashSet<>();
        for (Document doc : seededDocs) {
            s3KeysToDelete.add(doc.getS3Key());
            if (doc.getFinalS3Key() != null) {
                s3KeysToDelete.add(doc.getFinalS3Key());
            }
        }

        for (String key : s3KeysToDelete) {
            try {
                s3Service.deleteObject(key);
            } catch (Exception e) {
                log.warn("DEV SEED: failed to delete S3 object {}: {}", key, e.getMessage());
            }
        }

        documentRepository.deleteAll(seededDocs);
        documentRepository.flush();

        log.warn("⚠️  DEV SEED: cleared {} seeded documents for user {}", seededDocs.size(), owner.getEmail());
    }

    private Map<String, String> uploadSampleFiles(User owner) {
        String prefix = "dev-seed/" + owner.getId() + "/";
        List<SampleFile> sampleFiles = samplePdfGenerator.generateSampleFiles();
        Map<String, String> titleToS3Key = new HashMap<>();

        for (SampleFile sample : sampleFiles) {
            String key = prefix + sample.originalFilename();
            s3Service.uploadObject(key, sample.bytes(), "application/pdf");
            titleToS3Key.put(sample.title(), key);
            log.info("DEV SEED: uploaded sample file '{}' to S3 key '{}'", sample.originalFilename(), key);
        }

        return titleToS3Key;
    }

    private List<SeedPlan> buildSeedPlans(User owner, Map<String, String> titleToS3Key) {
        List<SeedPlan> plans = new ArrayList<>();

        // Special featured docs — first 5 are tied to the sample files
        Document originalVendor = null;

        // 1. Vendor draft (original for comparison)
        plans.add(new SeedPlan(
                owner,
                "Vendor Contract - Draft",
                DocumentStatus.CHANGES_REQUESTED,
                titleToS3Key.get("Vendor Contract - Draft"),
                false,
                false,
                true,
                null,
                1
        ));

        // 2. Vendor final (revised, will get real AI comparison + index + review)
        // originalDocumentId is filled in after the original is saved
        SeedPlan vendorFinal = new SeedPlan(
                owner,
                "Vendor Contract - Final",
                DocumentStatus.SENT,
                titleToS3Key.get("Vendor Contract - Final"),
                true,
                true,
                false,
                null,
                2
        );
        plans.add(vendorFinal);

        // 3. Lease — AI review / index
        plans.add(new SeedPlan(
                owner,
                "Commercial Lease Agreement",
                DocumentStatus.COMPLETED,
                titleToS3Key.get("Commercial Lease Agreement"),
                true,
                false,
                false,
                null,
                1
        ));

        // 4. Consulting — AI review / index
        plans.add(new SeedPlan(
                owner,
                "Consulting Agreement",
                DocumentStatus.SENT,
                titleToS3Key.get("Consulting Agreement"),
                true,
                false,
                false,
                null,
                1
        ));

        // 5. Standard NDA — non-AI, reused
        plans.add(new SeedPlan(
                owner,
                "Non-Disclosure Agreement",
                DocumentStatus.COMPLETED,
                titleToS3Key.get("Non-Disclosure Agreement"),
                false,
                false,
                false,
                null,
                1
        ));

        // Remaining 25 — mixed statuses and titles
        Map<DocumentStatus, Integer> remainingCounts = remainingStatusCounts();
        List<String> extraTitles = new ArrayList<>(List.of(
                "Master Service Agreement",
                "Employment Offer Letter",
                "Freelance Contract",
                "Sales Agreement",
                "Purchase Order - Supplies",
                "Service Level Agreement",
                "Maintenance Agreement",
                "Marketing Services Contract",
                "Software License Agreement",
                "Independent Contractor Agreement",
                "Rental Agreement",
                "Subcontractor Agreement",
                "Loan Agreement",
                "Partnership Agreement",
                "Mutual NDA"
        ));

        List<String> sampleTitles = new ArrayList<>(titleToS3Key.keySet());

        for (int i = 0; i < TARGET_DOCUMENTS - 5; i++) {
            DocumentStatus status = nextRemainingStatus(remainingCounts);
            String title;
            if (i % 3 == 0 && !sampleTitles.isEmpty()) {
                title = sampleTitles.get(i % sampleTitles.size());
            } else {
                title = extraTitles.get(i % extraTitles.size());
            }
            String s3Key = titleToS3Key.getOrDefault(title, pickRandom(titleToS3Key.values()));
            plans.add(new SeedPlan(owner, title, status, s3Key, false, false, false, null, 1));
        }

        // Shuffle so the dashboard doesn't look artificially ordered
        Collections.shuffle(plans);

        // Generate realistic timestamps spread across the last 60 days.
        // DRAFTs only have createdAt; other statuses have createdAt < sentAt < now,
        // and COMPLETED docs have an additional finalizedAt between sentAt and now.
        LocalDateTime now = LocalDateTime.now();
        for (SeedPlan plan : plans) {
            plan.createdAt = now.minusDays(random(1, 60)).minusHours(random(0, 23));

            if (plan.status != DocumentStatus.DRAFT) {
                plan.sentAt = now.minusDays(random(0, 30)).minusHours(random(0, 23));
                if (!plan.sentAt.isAfter(plan.createdAt)) {
                    plan.sentAt = plan.createdAt.plusHours(1);
                }
            }

            if (plan.status == DocumentStatus.COMPLETED) {
                plan.finalizedAt = now.minusDays(random(0, 25)).minusHours(random(0, 23));
                if (!plan.finalizedAt.isAfter(plan.sentAt)) {
                    plan.finalizedAt = plan.sentAt.plusHours(1);
                }
            }
        }

        return plans;
    }

    private Map<DocumentStatus, Integer> remainingStatusCounts() {
        Map<DocumentStatus, Integer> counts = new HashMap<>();
        counts.put(DocumentStatus.COMPLETED, 10); // total target 12, minus 2 already seeded
        counts.put(DocumentStatus.SENT, 6);       // total target 8, minus 2 already seeded
        counts.put(DocumentStatus.DECLINED, 3);
        counts.put(DocumentStatus.CANCELLED, 2);
        counts.put(DocumentStatus.CHANGES_REQUESTED, 1); // total target 2, minus 1 already seeded
        counts.put(DocumentStatus.PARTIALLY_SIGNED, 2);
        counts.put(DocumentStatus.DRAFT, 1);
        return counts;
    }

    private DocumentStatus nextRemainingStatus(Map<DocumentStatus, Integer> counts) {
        List<DocumentStatus> available = counts.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .map(Map.Entry::getKey)
                .toList();
        DocumentStatus status = available.get(random(0, available.size() - 1));
        counts.put(status, counts.get(status) - 1);
        return status;
    }

    private void createDocumentAndSigners(SeedPlan plan) {
        Document document = Document.builder()
                .owner(plan.owner)
                .title(plan.title)
                .s3Key(plan.s3Key)
                .s3Bucket(bucket)
                .originalFilename(plan.title.replace(" ", "_").toLowerCase() + ".pdf")
                .contentType("application/pdf")
                .fileSize((long) (50_000 + random(5_000, 50_000)))
                .status(plan.status)
                .versionNumber(plan.versionNumber)
                .originalDocumentId(plan.originalDocumentId)
                .seeded(true)
                .build();

        document = documentRepository.save(document);
        plan.document = document;

        createSigners(plan);
    }

    private void createSigners(SeedPlan plan) {
        int count = switch (plan.status) {
            case DRAFT -> random(0, 1);
            default -> random(1, 3);
        };

        if (count == 0) {
            return;
        }

        List<Signer> signers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Signer signer = Signer.builder()
                    .document(plan.document)
                    .name(SIGNER_NAMES[i % SIGNER_NAMES.length])
                    .email(SIGNER_EMAILS[i % SIGNER_EMAILS.length])
                    .status(SignerStatus.PENDING)
                    .build();

            switch (plan.status) {
                case COMPLETED -> {
                    signer.setStatus(SignerStatus.SIGNED);
                    signer.setSignedAt(afterSentBeforeFinal(plan));
                }
                case PARTIALLY_SIGNED -> {
                    if (i == 0) {
                        signer.setStatus(SignerStatus.SIGNED);
                        signer.setSignedAt(afterSentBeforeFinal(plan));
                    }
                }
                case DECLINED -> {
                    if (i == 0) {
                        signer.setStatus(SignerStatus.DECLINED);
                        signer.setDeclinedAt(afterSent(plan));
                        signer.setDeclineReason("Need more time to review");
                    }
                }
                case CHANGES_REQUESTED -> {
                    if (i == 0) {
                        signer.setStatus(SignerStatus.CHANGES_REQUESTED);
                        signer.setChangeRequestedAt(afterSent(plan));
                        signer.setChangeComment("Please update payment terms");
                    }
                }
                case SENT, CANCELLED -> {
                    signer.setSigningToken(UUID.randomUUID().toString());
                }
                case DRAFT -> {
                    // no token, stays PENDING
                }
                default -> {
                    // nothing
                }
            }

            signers.add(signer);
        }

        signerRepository.saveAll(signers);
    }

    private LocalDateTime afterSent(SeedPlan plan) {
        if (plan.sentAt == null) {
            return plan.createdAt.plusHours(random(1, 48));
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime ts = plan.sentAt.plusDays(random(0, 10)).plusHours(random(1, 23));
        return ts.isAfter(now) ? now.minusMinutes(random(1, 59)) : ts;
    }

    private LocalDateTime afterSentBeforeFinal(SeedPlan plan) {
        if (plan.sentAt == null) {
            return plan.createdAt.plusHours(random(1, 48));
        }
        LocalDateTime upper = plan.finalizedAt != null ? plan.finalizedAt : LocalDateTime.now();
        LocalDateTime ts = plan.sentAt.plusHours(random(1, 72));
        if (ts.isAfter(upper)) {
            ts = upper.minusMinutes(random(1, 59));
        }
        return ts.isAfter(plan.sentAt) ? ts : plan.sentAt.plusMinutes(1);
    }

    private void finalizeCompletedDocuments(List<SeedPlan> plans) {
        for (SeedPlan plan : plans) {
            if (plan.status == DocumentStatus.COMPLETED) {
                documentService.finalizeDocument(plan.document, plan.owner.getEmail());
            }
        }
    }

    private void backdateDocumentTimestamps(List<SeedPlan> plans) {
        String sql = "UPDATE documents SET created_at = ?, sent_at = ?, finalized_at = ? WHERE id = ?";
        List<Object[]> batch = new ArrayList<>();

        for (SeedPlan plan : plans) {
            batch.add(new Object[]{
                    Timestamp.valueOf(plan.createdAt),
                    plan.sentAt != null ? Timestamp.valueOf(plan.sentAt) : null,
                    plan.finalizedAt != null ? Timestamp.valueOf(plan.finalizedAt) : null,
                    plan.document.getId()
            });

            // Keep the persistence-context entity in sync with the DB so subsequent
            // JPA saves (index/review/comparison/finalization) don't clobber our backdates.
            plan.document.setCreatedAt(plan.createdAt);
            plan.document.setSentAt(plan.sentAt);
            plan.document.setFinalizedAt(plan.finalizedAt);
        }

        jdbcTemplate.batchUpdate(sql, batch);
    }

    private void runAiPipelines(List<SeedPlan> plans, User owner) {
        Document vendorFinal = null;
        for (SeedPlan plan : plans) {
            if (plan.title.equals("Vendor Contract - Final") && plan.versionNumber == 2) {
                vendorFinal = plan.document;
            }
        }

        for (SeedPlan plan : plans) {
            if (!plan.runAi) {
                continue;
            }

            log.info("DEV SEED: running AI pipeline for document '{}'", plan.document.getTitle());
            documentIndexingService.indexDocument(plan.document.getId(), owner);
            documentReviewService.reviewDocument(plan.document.getId(), owner);

            if (plan.isRevised && vendorFinal != null) {
                documentComparisonService.compareWithPrevious(vendorFinal);
            }
        }
    }

    private String pickRandom(java.util.Collection<String> values) {
        List<String> list = new ArrayList<>(values);
        return list.get(random(0, list.size() - 1));
    }

    private int random(int min, int max) {
        return ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    private void deleteVectorStoreAndAuditLogs(List<Document> docs) {
        Set<Long> ids = new HashSet<>();
        for (Document doc : docs) {
            ids.add(doc.getId());
        }

        // PGVector vector_store table stores metadata as json; cast to jsonb for the containment check.
        for (Long id : ids) {
            String json = "{\"documentId\": " + id + "}";
            jdbcTemplate.update("DELETE FROM vector_store WHERE metadata::jsonb @> ?::jsonb", json);
        }

        jdbcTemplate.batchUpdate("DELETE FROM audit_log WHERE document_id = ?",
                ids.stream().map(id -> new Object[]{id}).toList());
    }

    private static final String[] SIGNER_NAMES = {
            "Alice Johnson", "Bob Smith", "Charlie Davis", "Dana Lee", "Evan Wright", "Fiona Chen"
    };

    private static final String[] SIGNER_EMAILS = {
            "alice@example.com", "bob@example.com", "charlie@example.com",
            "dana@example.com", "evan@example.com", "fiona@example.com"
    };

    private static class SeedPlan {
        final User owner;
        final String title;
        final DocumentStatus status;
        final String s3Key;
        final boolean runAi;
        final boolean isRevised;
        final boolean isOriginal;
        Long originalDocumentId;
        final int versionNumber;

        Document document;
        LocalDateTime createdAt;
        LocalDateTime sentAt;
        LocalDateTime finalizedAt;

        SeedPlan(User owner, String title, DocumentStatus status, String s3Key,
                 boolean runAi, boolean isRevised, boolean isOriginal,
                 Long originalDocumentId, int versionNumber) {
            this.owner = owner;
            this.title = title;
            this.status = status;
            this.s3Key = s3Key;
            this.runAi = runAi;
            this.isRevised = isRevised;
            this.isOriginal = isOriginal;
            this.originalDocumentId = originalDocumentId;
            this.versionNumber = versionNumber;
        }
    }
}
