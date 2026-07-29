package com.signsage.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signsage.backend.dto.ChangeItem;
import com.signsage.backend.dto.ComparisonResponse;
import com.signsage.backend.dto.ComparisonResult;
import com.signsage.backend.entity.Document;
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
public class DocumentComparisonService {

    private static final Logger log = LoggerFactory.getLogger(DocumentComparisonService.class);

    private static final String SYSTEM_PROMPT = """
            You are comparing two versions of a document. Given the ORIGINAL text and the REVISED text below, each organized by page, identify what changed.
            Categorize each change as added (new content not in the original), removed (content that was removed), or modified (content that changed — describe what it changed from and to).
            Be specific and reference page numbers. If there are no meaningful differences, return empty lists.
            """;

    private final DocumentRepository documentRepository;
    private final S3Service s3Service;
    private final PdfTextExtractor pdfTextExtractor;
    private final ObjectMapper objectMapper;
    private final AnthropicClient anthropicClient;

    public DocumentComparisonService(DocumentRepository documentRepository,
                                       S3Service s3Service,
                                       PdfTextExtractor pdfTextExtractor,
                                       ObjectMapper objectMapper,
                                       AnthropicClient anthropicClient) {
        this.documentRepository = documentRepository;
        this.s3Service = s3Service;
        this.pdfTextExtractor = pdfTextExtractor;
        this.objectMapper = objectMapper;
        this.anthropicClient = anthropicClient;
    }

    @Transactional
    public ComparisonResponse compareWithPrevious(Document document) {
        document = documentRepository.findById(document.getId())
                .orElse(document);
        List<Document> versions = resolveVersionChain(document);
        int currentVersionNumber = document.getVersionNumber();

        Document previous = versions.stream()
                .filter(d -> d.getVersionNumber() == currentVersionNumber - 1)
                .findFirst()
                .orElse(null);

        ComparisonResponse noPreviousResponse = new ComparisonResponse(
                false,
                null,
                currentVersionNumber,
                new ArrayList<>(),
                new ArrayList<>(),
                new ArrayList<>()
        );

        if (previous == null) {
            cacheSummary(document, noPreviousResponse);
            return noPreviousResponse;
        }

        if (document.getComparisonSummary() != null) {
            return readCached(document.getComparisonSummary());
        }

        byte[] currentPdf = s3Service.downloadObject(document.getS3Key());
        byte[] previousPdf = s3Service.downloadObject(previous.getS3Key());

        String currentText = buildPageLabeledText(currentPdf);
        String previousText = buildPageLabeledText(previousPdf);

        ComparisonResult result = callComparisonAi(previousText, currentText);

        ComparisonResponse response = new ComparisonResponse(
                true,
                previous.getVersionNumber(),
                currentVersionNumber,
                ensureNonNull(result.added()),
                ensureNonNull(result.removed()),
                ensureNonNull(result.modified())
        );

        cacheSummary(document, response);
        return response;
    }

    private List<Document> resolveVersionChain(Document document) {
        Long rootId = document.getOriginalDocumentId() != null ? document.getOriginalDocumentId() : document.getId();
        return documentRepository.findVersionsByOwnerAndRoot(document.getOwner(), rootId);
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

    private ComparisonResult callComparisonAi(String previousText, String currentText) {
        String userMessage = buildPrompt(previousText, currentText);

        try {
            String content = anthropicClient.send(SYSTEM_PROMPT, userMessage, 8192);
            return parseComparisonResult(content);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.error("AI comparison failed for document", e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to generate comparison: " + e.getMessage(), e);
        }
    }

    private String buildPrompt(String previousText, String currentText) {
        return """
                ORIGINAL:
                %s

                REVISED:
                %s

                Return ONLY a JSON object matching this schema and nothing else:
                {
                  "added": [{"pageReference": "string", "description": "string"}],
                  "removed": [{"pageReference": "string", "description": "string"}],
                  "modified": [{"pageReference": "string", "description": "string"}]
                }
                Use empty arrays when there are no changes of that type. Do not wrap the JSON in markdown.
                """.formatted(previousText, currentText);
    }

    private ComparisonResult parseComparisonResult(String content) {
        if (content == null || content.isBlank()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "AI returned an empty comparison");
        }

        String json = extractJson(content);
        try {
            ComparisonResult result = objectMapper.readValue(json, ComparisonResult.class);
            return new ComparisonResult(
                    ensureNonNull(result.added()),
                    ensureNonNull(result.removed()),
                    ensureNonNull(result.modified())
            );
        } catch (IOException e) {
            log.error("Failed to parse AI comparison JSON: {}", content, e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to parse AI comparison response", e);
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

    private List<ChangeItem> ensureNonNull(List<ChangeItem> items) {
        return items != null ? new ArrayList<>(items) : new ArrayList<>();
    }

    private void cacheSummary(Document document, ComparisonResponse response) {
        try {
            String json = objectMapper.writeValueAsString(response);
            document.setComparisonSummary(json);
            document.setComparisonGeneratedAt(LocalDateTime.now());
            documentRepository.save(document);
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to cache comparison summary", e);
        }
    }

    private ComparisonResponse readCached(String json) {
        try {
            return objectMapper.readValue(json, ComparisonResponse.class);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to read cached comparison summary", e);
        }
    }
}
