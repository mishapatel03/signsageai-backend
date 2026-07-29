package com.signsage.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signsage.backend.dto.ContractIssue;
import com.signsage.backend.dto.ContractReviewResult;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.User;
import com.signsage.backend.repository.DocumentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class DocumentReviewService {

    private static final Logger log = LoggerFactory.getLogger(DocumentReviewService.class);

    private static final String SYSTEM_PROMPT = """
            You are a contract risk analyst. Review this contract (organized by page) and identify risks a business person should know before signing — missing standard clauses (termination, payment terms, liability limits), one-sided or unusual terms (auto-renewal, unlimited liability, broad indemnification), and ambiguous language.
            For each issue, give a severity (HIGH, MEDIUM, or LOW), a short title, a plain-English description, and the relevant page reference (e.g., "Page 3" or "General" if something is missing rather than present).
            Also give an overall risk score from 0 (no concerns) to 100 (severe concerns), and concrete recommendations.
            Return ONLY a valid JSON object matching this schema and nothing else:
            {
              "riskScore": 0-100 integer,
              "issues": [
                { "severity": "HIGH|MEDIUM|LOW", "title": "...", "description": "...", "pageReference": "..." }
              ],
              "recommendations": ["..."]
            }
            Use empty arrays when there are no issues or recommendations. Do not wrap the JSON in markdown.
            """;

    private final DocumentService documentService;
    private final DocumentRepository documentRepository;
    private final S3Service s3Service;
    private final PdfTextExtractor pdfTextExtractor;
    private final ObjectMapper objectMapper;
    private final AnthropicClient anthropicClient;

    public DocumentReviewService(DocumentService documentService,
                                 DocumentRepository documentRepository,
                                 S3Service s3Service,
                                 PdfTextExtractor pdfTextExtractor,
                                 ObjectMapper objectMapper,
                                 AnthropicClient anthropicClient) {
        this.documentService = documentService;
        this.documentRepository = documentRepository;
        this.s3Service = s3Service;
        this.pdfTextExtractor = pdfTextExtractor;
        this.objectMapper = objectMapper;
        this.anthropicClient = anthropicClient;
    }

    @Transactional
    public ContractReviewResult reviewDocument(Long documentId, User requester) {
        Document document = documentService.findOwnedDocument(requester, documentId);

        if (!document.isIndexed()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Document must be indexed before review. Call POST /api/documents/" + documentId + "/index first.");
        }

        if (document.getReviewSummary() != null) {
            return readCached(document.getReviewSummary());
        }

        byte[] pdfBytes = s3Service.downloadObject(document.getS3Key());
        String documentText = buildPageLabeledText(pdfBytes);

        ContractReviewResult result = callReviewAi(documentText);

        cacheReview(document, result);
        return result;
    }

    private String buildPageLabeledText(byte[] pdfBytes) {
        List<PdfTextExtractor.PageText> pages = pdfTextExtractor.extractPages(pdfBytes);
        StringBuilder sb = new StringBuilder();
        for (PdfTextExtractor.PageText page : pages) {
            sb.append("[Page ").append(page.pageNumber()).append("]\n");
            sb.append(page.text()).append("\n\n");
        }
        return sb.toString();
    }

    private ContractReviewResult callReviewAi(String documentText) {
        String userMessage = buildPrompt(documentText);

        try {
            String content = anthropicClient.send(SYSTEM_PROMPT, userMessage, 8192);
            return parseReviewResult(content);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.error("AI contract review failed", e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to generate contract review: " + e.getMessage(), e);
        }
    }

    private String buildPrompt(String documentText) {
        return """
                CONTRACT TEXT:
                %s

                Return ONLY a JSON object matching the schema described in the system prompt. Do not include any other text.
                """.formatted(documentText);
    }

    private ContractReviewResult parseReviewResult(String content) {
        if (content == null || content.isBlank()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "AI returned an empty review");
        }

        String json = extractJson(content);
        try {
            ContractReviewResult result = objectMapper.readValue(json, ContractReviewResult.class);
            return new ContractReviewResult(
                    result.riskScore(),
                    ensureNonNull(result.issues()),
                    ensureNonNullStrings(result.recommendations())
            );
        } catch (IOException e) {
            log.error("Failed to parse AI contract review JSON: {}", content, e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to parse AI contract review response", e);
        }
    }

    private String extractJson(String content) {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start >= 0 && end >= start) {
            return content.substring(start, end + 1);
        }
        return content;
    }

    private List<ContractIssue> ensureNonNull(List<ContractIssue> items) {
        return items != null ? new ArrayList<>(items) : new ArrayList<>();
    }

    private List<String> ensureNonNullStrings(List<String> items) {
        return items != null ? new ArrayList<>(items) : new ArrayList<>();
    }

    private void cacheReview(Document document, ContractReviewResult result) {
        try {
            String json = objectMapper.writeValueAsString(result);
            document.setRiskScore(result.riskScore());
            document.setReviewSummary(json);
            document.setReviewGeneratedAt(LocalDateTime.now());
            documentRepository.save(document);
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to cache contract review", e);
        }
    }

    private ContractReviewResult readCached(String json) {
        try {
            return objectMapper.readValue(json, ContractReviewResult.class);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to read cached contract review", e);
        }
    }
}
