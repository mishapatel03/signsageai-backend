package com.signsage.backend.service;

import com.signsage.backend.dto.AskResponse;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
public class ContractQaService {

    private static final Logger log = LoggerFactory.getLogger(ContractQaService.class);

    private static final String SYSTEM_PROMPT = """
            You are a contract assistant. Answer the user's question using ONLY the document excerpts provided below.
            If the excerpts don't contain the answer, say the document doesn't specify this rather than guessing.
            Be concise.
            """;

    private final DocumentService documentService;
    private final VectorStore vectorStore;
    private final ChatClient chatClient;

    public ContractQaService(DocumentService documentService,
                             VectorStore vectorStore,
                             ChatModel chatModel) {
        this.documentService = documentService;
        this.vectorStore = vectorStore;
        this.chatClient = ChatClient.create(chatModel);
    }

    public AskResponse ask(Long documentId, String question, User requester) {
        Document document = documentService.findOwnedDocument(requester, documentId);

        if (!document.isIndexed()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Document must be indexed before asking questions. Call POST /api/documents/" + documentId + "/index first.");
        }

        Filter.Expression filter = new FilterExpressionBuilder()
                .eq("documentId", documentId)
                .build();

        SearchRequest searchRequest = SearchRequest.builder()
                .query(question)
                .topK(5)
                .filterExpression(filter)
                .build();

        List<org.springframework.ai.document.Document> chunks = vectorStore.similaritySearch(searchRequest);
        log.info("Retrieved {} chunks for document {} question: {}", chunks.size(), documentId, question);

        if (chunks.isEmpty()) {
            return new AskResponse(
                    "No relevant content was found in this document to answer the question.",
                    List.of(),
                    0
            );
        }

        StringBuilder context = new StringBuilder();
        List<Integer> citedPages = new ArrayList<>();

        for (org.springframework.ai.document.Document chunk : chunks) {
            int pageNumber = extractPageNumber(chunk.getMetadata());
            citedPages.add(pageNumber);
            context.append("[Page ").append(pageNumber).append("] ")
                    .append(chunk.getText())
                    .append("\n\n");
        }

        String answer = chatClient.prompt()
                .system(SYSTEM_PROMPT + "\n\nDocument excerpts:\n" + context)
                .user(question)
                .call()
                .content();

        List<Integer> distinctPages = citedPages.stream()
                .distinct()
                .sorted()
                .toList();

        return new AskResponse(answer, distinctPages, chunks.size());
    }

    private int extractPageNumber(Map<String, Object> metadata) {
        Object value = metadata.get("page_number");
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String string) {
            try {
                return Integer.parseInt(string);
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }
}
