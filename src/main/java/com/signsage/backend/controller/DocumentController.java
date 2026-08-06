package com.signsage.backend.controller;

import com.signsage.backend.dto.AskRequest;
import com.signsage.backend.dto.AskResponse;
import com.signsage.backend.dto.AuditLogResponse;
import com.signsage.backend.dto.ComparisonResponse;
import com.signsage.backend.dto.ContractReviewResult;
import com.signsage.backend.dto.DashboardStatsResponse;
import com.signsage.backend.dto.DocumentListResponse;
import com.signsage.backend.dto.DocumentResponse;
import com.signsage.backend.dto.DocumentVersionResponse;
import com.signsage.backend.dto.IndexDocumentResponse;
import com.signsage.backend.dto.PresignedUrlResponse;
import com.signsage.backend.entity.Document;
import com.signsage.backend.security.UserPrincipal;
import com.signsage.backend.service.ContractQaService;
import com.signsage.backend.service.DocumentComparisonService;
import com.signsage.backend.service.DocumentIndexingService;
import com.signsage.backend.service.DocumentReviewService;
import com.signsage.backend.service.DocumentRevisionService;
import com.signsage.backend.service.DocumentService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final DocumentService documentService;
    private final DocumentIndexingService documentIndexingService;
    private final ContractQaService contractQaService;
    private final DocumentRevisionService documentRevisionService;
    private final DocumentComparisonService documentComparisonService;
    private final DocumentReviewService documentReviewService;

    public DocumentController(DocumentService documentService,
                              DocumentIndexingService documentIndexingService,
                              ContractQaService contractQaService,
                              DocumentRevisionService documentRevisionService,
                              DocumentComparisonService documentComparisonService,
                              DocumentReviewService documentReviewService) {
        this.documentService = documentService;
        this.documentIndexingService = documentIndexingService;
        this.contractQaService = contractQaService;
        this.documentRevisionService = documentRevisionService;
        this.documentComparisonService = documentComparisonService;
        this.documentReviewService = documentReviewService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> upload(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(documentService.uploadDocument(principal.getUser(), file, title));
    }

    @GetMapping
    public ResponseEntity<?> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        if (page == null || size == null) {
            return ResponseEntity.ok(documentService.listDocuments(principal.getUser()));
        }
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        return ResponseEntity.ok(documentService.listDocuments(principal.getUser(), pageable));
    }

    @GetMapping("/stats")
    public ResponseEntity<DashboardStatsResponse> getStats(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(documentService.getDashboardStats(principal.getUser()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocumentResponse> get(@AuthenticationPrincipal UserPrincipal principal,
                                                @PathVariable Long id) {
        return ResponseEntity.ok(documentService.getDocument(principal.getUser(), id));
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<PresignedUrlResponse> getPresignedUrl(@AuthenticationPrincipal UserPrincipal principal,
                                                                @PathVariable Long id) {
        return ResponseEntity.ok(documentService.generatePresignedUrl(principal.getUser(), id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal UserPrincipal principal,
                                       @PathVariable Long id) {
        documentService.deleteDocument(principal.getUser(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<DocumentResponse> cancel(@AuthenticationPrincipal UserPrincipal principal,
                                                   @PathVariable Long id) {
        return ResponseEntity.ok(documentService.cancelDocument(principal.getUser(), id));
    }

    @GetMapping("/{id}/audit")
    public ResponseEntity<List<AuditLogResponse>> getAuditLogs(@AuthenticationPrincipal UserPrincipal principal,
                                                               @PathVariable Long id) {
        return ResponseEntity.ok(documentService.getAuditLogs(principal.getUser(), id));
    }

    @PostMapping("/{id}/index")
    public ResponseEntity<IndexDocumentResponse> index(@AuthenticationPrincipal UserPrincipal principal,
                                                       @PathVariable Long id) {
        return ResponseEntity.ok(documentIndexingService.indexDocument(id, principal.getUser()));
    }

    @PostMapping("/{id}/ask")
    public ResponseEntity<AskResponse> ask(@AuthenticationPrincipal UserPrincipal principal,
                                             @PathVariable Long id,
                                             @Valid @RequestBody AskRequest request) {
        return ResponseEntity.ok(contractQaService.ask(id, request.question(), principal.getUser()));
    }

    @PostMapping(value = "/{id}/revise", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentVersionResponse> revise(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(documentRevisionService.reviseDocument(principal.getUser(), id, file, title));
    }

    @GetMapping("/{id}/versions")
    public ResponseEntity<List<DocumentVersionResponse>> versions(@AuthenticationPrincipal UserPrincipal principal,
                                                                  @PathVariable Long id) {
        return ResponseEntity.ok(documentRevisionService.listVersions(principal.getUser(), id));
    }

    @GetMapping("/{id}/comparison")
    public ResponseEntity<ComparisonResponse> getComparison(@AuthenticationPrincipal UserPrincipal principal,
                                                          @PathVariable Long id) {
        Document document = documentService.findOwnedDocument(principal.getUser(), id);
        return ResponseEntity.ok(documentComparisonService.compareWithPrevious(document));
    }

    @GetMapping("/{id}/review")
    public ResponseEntity<ContractReviewResult> getReview(@AuthenticationPrincipal UserPrincipal principal,
                                                          @PathVariable Long id) {
        return ResponseEntity.ok(documentReviewService.reviewDocument(id, principal.getUser()));
    }
}
