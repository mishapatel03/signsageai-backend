package com.signsage.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final String frontendUrl;
    private final String mailFrom;
    private final boolean mockMode;

    public EmailService(JavaMailSender mailSender,
                        @Value("${frontend.url}") String frontendUrl,
                        @Value("${MAIL_FROM:}") String mailFrom,
                        @Value("${spring.mail.mock-mode:true}") boolean mockMode) {
        this.mailSender = mailSender;
        this.frontendUrl = frontendUrl;
        this.mailFrom = mailFrom;
        this.mockMode = mockMode;
    }

    public void sendSigningInvitation(String toEmail, String signerName, String documentTitle, String signingToken) {
        String baseUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
        String link = baseUrl + "/sign/" + signingToken;

        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(toEmail);
        message.setSubject("Please sign: " + documentTitle);
        message.setText("Hi " + signerName + ",\n\n" +
                "You have been invited to sign the document \"" + documentTitle + "\".\n\n" +
                "Click the link below to sign:\n" + link + "\n\n" +
                "If you did not expect this email, you can safely ignore it.");

        send(message);
    }

    public void sendChangesRequested(String toEmail, String documentTitle, String signerName, String comment) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(toEmail);
        message.setSubject("Changes requested: " + documentTitle);

        StringBuilder text = new StringBuilder();
        text.append("Hi,\n\n");
        text.append("\"").append(signerName).append("\" has requested changes to the document \"")
                .append(documentTitle).append("\".");
        if (comment != null && !comment.isBlank()) {
            text.append("\n\nComment:\n").append(comment);
        }
        text.append("\n\nThe document is on hold until the requested changes are made.");
        message.setText(text.toString());

        send(message);
    }

    public void sendDocumentDeclined(String toEmail, String documentTitle, String signerName, String reason) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(toEmail);
        message.setSubject("Document declined: " + documentTitle);

        StringBuilder text = new StringBuilder();
        text.append("Hi,\n\n");
        text.append("\"").append(signerName).append("\" declined the document \"").append(documentTitle).append("\".");
        if (reason != null && !reason.isBlank()) {
            text.append("\n\nReason:\n").append(reason);
        }
        text.append("\n\nThe agreement cannot be completed at this time.");
        message.setText(text.toString());

        send(message);
    }

    public void sendDocumentCompleted(String toEmail, String documentTitle, String finalUrl) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(toEmail);
        message.setSubject("Document completed: " + documentTitle);
        message.setText("Hi,\n\n" +
                "The document \"" + documentTitle + "\" has been signed by all parties and is now complete.\n\n" +
                "Download the final document here (expires in 15 minutes):\n" + finalUrl + "\n\n" +
                "If you need a permanent copy, sign in to your account.");

        send(message);
    }

    public void sendDocumentCancelled(String toEmail, String signerName, String documentTitle) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(toEmail);
        message.setSubject("Document cancelled: " + documentTitle);
        message.setText("Hi " + signerName + ",\n\n" +
                "The document \"" + documentTitle + "\" has been cancelled by the owner.\n\n" +
                "You do not need to take any further action.");

        send(message);
    }

    private void send(SimpleMailMessage message) {
        if (mailFrom != null && !mailFrom.isBlank()) {
            message.setFrom(mailFrom);
        }

        if (mockMode) {
            log.info("[MOCK EMAIL] from={} | to={} | subject={}",
                    message.getFrom(), message.getTo()[0], message.getSubject());
            log.info("[MOCK EMAIL BODY]\n{}", message.getText());
            return;
        }

        mailSender.send(message);
    }
}
