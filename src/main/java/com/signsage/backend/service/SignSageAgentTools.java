package com.signsage.backend.service;

import com.signsage.backend.dto.AgentDocument;
import com.signsage.backend.dto.AgentDocumentStatus;
import com.signsage.backend.dto.AgentSignerStatus;
import com.signsage.backend.dto.AskResponse;
import com.signsage.backend.dto.DocumentResponse;
import com.signsage.backend.dto.SignerResponse;
import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.Signer;
import com.signsage.backend.entity.User;
import com.signsage.backend.repository.DocumentRepository;
import com.signsage.backend.repository.SignerRepository;
import com.signsage.backend.security.UserPrincipal;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Component
public class SignSageAgentTools {

    private final DocumentService documentService;
    private final DocumentRepository documentRepository;
    private final SignerRepository signerRepository;
    private final SignerService signerService;
    private final ContractQaService contractQaService;
    private final AgentToolContext agentToolContext;

    public SignSageAgentTools(DocumentService documentService,
                              DocumentRepository documentRepository,
                              SignerRepository signerRepository,
                              SignerService signerService,
                              @Lazy ContractQaService contractQaService,
                              AgentToolContext agentToolContext) {
        this.documentService = documentService;
        this.documentRepository = documentRepository;
        this.signerRepository = signerRepository;
        this.signerService = signerService;
        this.contractQaService = contractQaService;
        this.agentToolContext = agentToolContext;
    }

    @Tool(name = "list_documents",
            description = "List the current user's documents. Optionally filter by status. " +
                    "Returns id, title, status, and expiration date for each document.")
    public List<AgentDocument> listDocuments(
            @ToolParam(required = false,
                    description = "Optional status filter such as DRAFT, SENT, COMPLETED, CANCELLED, SUPERSEDED, DECLINED, PARTIALLY_SIGNED, or CHANGES_REQUESTED.")
            String statusFilter) {
        agentToolContext.addTool("list_documents");

        User user = getCurrentUser();
        List<Document> documents = documentRepository.findByOwnerOrderByCreatedAtDesc(user);

        if (statusFilter != null && !statusFilter.isBlank()) {
            DocumentStatus status;
            try {
                status = DocumentStatus.valueOf(statusFilter.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Invalid status filter: " + statusFilter);
            }
            documents = documents.stream()
                    .filter(d -> d.getStatus() == status)
                    .toList();
        }

        return documents.stream()
                .map(this::toAgentDocument)
                .toList();
    }

    @Tool(name = "get_document_status",
            description = "Get the status of a document and the signing status of each signer. " +
                    "The document must belong to the current user.")
    public AgentDocumentStatus getDocumentStatus(
            @ToolParam(description = "The document id.")
            Long documentId) {
        agentToolContext.addTool("get_document_status");

        User user = getCurrentUser();
        Document document = documentService.findOwnedDocument(user, documentId);
        List<Signer> signers = signerRepository.findByDocumentOrderByCreatedAtAsc(document);

        return new AgentDocumentStatus(
                document.getId(),
                document.getTitle(),
                document.getStatus(),
                signers.stream()
                        .map(s -> new AgentSignerStatus(
                                s.getId(),
                                s.getName(),
                                s.getEmail(),
                                s.getStatus()
                        ))
                        .toList()
        );
    }

    @Tool(name = "get_expiring_contracts",
            description = "Find the current user's contracts whose expiration date falls within a given number of days from today, inclusive.")
    public List<AgentDocument> getExpiringContracts(
            @ToolParam(description = "Number of days from today to look ahead.")
            int withinDays) {
        agentToolContext.addTool("get_expiring_contracts");

        User user = getCurrentUser();
        if (withinDays < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "withinDays must be non-negative");
        }

        LocalDate today = LocalDate.now();
        LocalDate end = today.plusDays(withinDays);

        List<Document> documents = documentRepository.findByOwnerOrderByCreatedAtDesc(user).stream()
                .filter(d -> d.getExpirationDate() != null)
                .filter(d -> !d.getExpirationDate().isBefore(today) && !d.getExpirationDate().isAfter(end))
                .toList();

        return documents.stream()
                .map(this::toAgentDocument)
                .toList();
    }

    @Tool(name = "ask_document",
            description = "Ask a question about a specific document. The document must be indexed first. " +
                    "Returns the answer, cited page numbers, and number of chunks used.")
    public AskResponse askDocument(
            @ToolParam(description = "The document id to ask about.")
            Long documentId,
            @ToolParam(description = "The question to ask.")
            String question) {
        agentToolContext.addTool("ask_document");

        User user = getCurrentUser();
        return contractQaService.ask(documentId, question, user);
    }

    @Tool(name = "resend_invite",
            description = "Resend a signing invitation email to a pending signer on a document. " +
                    "The document must be in SENT status and the signer must be in PENDING status.")
    public SignerResponse resendInvite(
            @ToolParam(description = "The document id.")
            Long documentId,
            @ToolParam(description = "The signer id.")
            Long signerId) {
        agentToolContext.addTool("resend_invite");

        User user = getCurrentUser();
        return signerService.resendInvite(user, documentId, signerId);
    }

    @Tool(name = "cancel_document",
            description = "Cancel a document that is in SENT status. Prevents further signing.")
    public DocumentResponse cancelDocument(
            @ToolParam(description = "The document id to cancel.")
            Long documentId) {
        agentToolContext.addTool("cancel_document");

        User user = getCurrentUser();
        return documentService.cancelDocument(user, documentId);
    }

    private AgentDocument toAgentDocument(Document document) {
        return new AgentDocument(
                document.getId(),
                document.getTitle(),
                document.getStatus(),
                document.getExpirationDate()
        );
    }

    private User getCurrentUser() {
        Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (principal instanceof UserPrincipal userPrincipal) {
            return userPrincipal.getUser();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not authenticated");
    }
}
