package com.signsage.backend.service;

import com.signsage.backend.dto.IndexDocumentResponse;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class DocumentIndexingService {

    private static final Logger log = LoggerFactory.getLogger(DocumentIndexingService.class);

    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private static final String EXPIRATION_PROMPT = """
            You are reading a contract and extracting the contract's end date, expiration date, or term-end date.
            Look for phrases like "expires on", "expiration date", "end date", "term ends", "valid until", "effective until", or similar.
            Return ONLY the date in ISO format (YYYY-MM-DD).
            If the contract does not state an end or expiration date, return the exact text "null" and nothing else.
            """;

    private final DocumentService documentService;
    private final S3Service s3Service;
    private final VectorStore vectorStore;
    private final PdfTextExtractor pdfTextExtractor;
    private final AnthropicClient anthropicClient;

    public DocumentIndexingService(DocumentService documentService,
                                   S3Service s3Service,
                                   VectorStore vectorStore,
                                   PdfTextExtractor pdfTextExtractor,
                                   AnthropicClient anthropicClient) {
        this.documentService = documentService;
        this.s3Service = s3Service;
        this.vectorStore = vectorStore;
        this.pdfTextExtractor = pdfTextExtractor;
        this.anthropicClient = anthropicClient;
    }

    @Transactional
    public IndexDocumentResponse indexDocument(Long documentId, User requester) {
        Document document = documentService.findOwnedDocument(requester, documentId);

        if (document.isIndexed()) {
            log.info("Document {} is already indexed; skipping re-index.", documentId);
            return new IndexDocumentResponse(true, 0, 0);
        }

        log.info("Starting indexing for document {}: {}", documentId, document.getTitle());

        byte[] pdfBytes = s3Service.downloadObject(document.getS3Key());

        List<PdfTextExtractor.PageText> pages = pdfTextExtractor.extractPages(pdfBytes);

        TokenTextSplitter splitter = TokenTextSplitter.builder().build();
        List<org.springframework.ai.document.Document> chunks = new ArrayList<>();

        for (PdfTextExtractor.PageText page : pages) {
            org.springframework.ai.document.Document pageDoc = new org.springframework.ai.document.Document(
                    page.text(),
                    Map.of("page_number", page.pageNumber())
            );

            List<org.springframework.ai.document.Document> pageChunks = splitter.apply(List.of(pageDoc));

            for (org.springframework.ai.document.Document chunk : pageChunks) {
                chunk.getMetadata().put("documentId", document.getId());
                if (!chunk.getMetadata().containsKey("page_number")) {
                    chunk.getMetadata().put("page_number", page.pageNumber());
                }
            }

            chunks.addAll(pageChunks);
        }

        log.info("Document {}: {} pages, {} chunks generated; adding to vector store.",
                documentId, pages.size(), chunks.size());

        if (!chunks.isEmpty()) {
            vectorStore.add(chunks);
        }

        try {
            String documentText = buildPageLabeledText(pages);
            LocalDate expirationDate = extractExpirationDate(documentText);
            if (expirationDate != null) {
                document.setExpirationDate(expirationDate);
                log.info("Extracted expiration date {} for document {}", expirationDate, documentId);
            }
        } catch (Exception e) {
            log.warn("Expiration date extraction failed for document {}. Continuing indexing.", documentId, e);
        }

        document.setIndexed(true);
        document.setIndexedAt(LocalDateTime.now());

        log.info("Completed indexing for document {}. Pages: {}, chunks: {}",
                documentId, pages.size(), chunks.size());

        return new IndexDocumentResponse(true, pages.size(), chunks.size());
    }

    private String buildPageLabeledText(List<PdfTextExtractor.PageText> pages) {
        StringBuilder sb = new StringBuilder();
        for (PdfTextExtractor.PageText page : pages) {
            sb.append("[Page ").append(page.pageNumber()).append("]\n");
            sb.append(page.text()).append("\n\n");
        }
        return sb.toString();
    }

    private LocalDate extractExpirationDate(String documentText) {
        String userMessage = "CONTRACT TEXT:\n" + documentText;
        String response = anthropicClient.send(EXPIRATION_PROMPT, userMessage, 1024);
        if (response == null || response.isBlank()) {
            return null;
        }

        String cleaned = response.strip().toLowerCase();
        if (cleaned.equals("null") || cleaned.equals("none")) {
            return null;
        }

        cleaned = response.strip();
        if (cleaned.startsWith("\"") && cleaned.endsWith("\"")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }

        Matcher matcher = ISO_DATE_PATTERN.matcher(cleaned);
        if (matcher.find()) {
            try {
                return LocalDate.parse(matcher.group(), DateTimeFormatter.ISO_LOCAL_DATE);
            } catch (Exception e) {
                log.warn("Could not parse extracted expiration date: {}", response);
            }
        }
        return null;
    }
}
