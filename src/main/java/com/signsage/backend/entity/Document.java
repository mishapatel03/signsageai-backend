package com.signsage.backend.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "documents")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, name = "s3_key")
    private String s3Key;

    @Column(nullable = false, name = "s3_bucket")
    private String s3Bucket;

    @Column(nullable = false, name = "original_filename")
    private String originalFilename;

    @Column(nullable = false, name = "content_type")
    private String contentType;

    @Column(nullable = false, name = "file_size")
    private Long fileSize;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DocumentStatus status = DocumentStatus.DRAFT;

    @Column(name = "final_s3_key")
    private String finalS3Key;

    @Column(name = "finalized_at")
    private LocalDateTime finalizedAt;

    @Column(nullable = false, name = "indexed")
    @Builder.Default
    private boolean indexed = false;

    @Column(name = "indexed_at")
    private LocalDateTime indexedAt;

    @Column(name = "original_document_id")
    private Long originalDocumentId;

    @Column(nullable = false, name = "version_number", columnDefinition = "int default 1")
    @Builder.Default
    private int versionNumber = 1;

    @Column(name = "comparison_summary", columnDefinition = "TEXT")
    private String comparisonSummary;

    @Column(name = "comparison_generated_at")
    private LocalDateTime comparisonGeneratedAt;

    @Column(name = "risk_score")
    private Integer riskScore;

    @Column(name = "review_summary", columnDefinition = "TEXT")
    private String reviewSummary;

    @Column(name = "review_generated_at")
    private LocalDateTime reviewGeneratedAt;

    @Column(name = "expiration_date")
    private LocalDate expirationDate;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @Column(nullable = false, name = "seeded", columnDefinition = "boolean default false")
    @Builder.Default
    private boolean seeded = false;

    @OneToMany(mappedBy = "document", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Signer> signers = new ArrayList<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false, name = "created_at")
    private LocalDateTime createdAt;
}
