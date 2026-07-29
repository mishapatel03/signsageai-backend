package com.signsage.backend.service;

import com.signsage.backend.entity.Signer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;

@Service
public class PdfSigningService {

    private static final Logger log = LoggerFactory.getLogger(PdfSigningService.class);

    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("MMMM d, yyyy 'at' h:mm a");

    public byte[] createFinalPdf(byte[] originalPdf, List<Signer> signedSigners) {
        try (PDDocument document = Loader.loadPDF(originalPdf);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDPageContentStream contentStream = new PDPageContentStream(document, page);

            contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 18);
            contentStream.beginText();
            contentStream.newLineAtOffset(50, 770);
            contentStream.showText("Document Signatures");
            contentStream.endText();

            float y = 730;
            contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);

            for (Signer signer : signedSigners) {
                if (y < 200) {
                    contentStream.close();
                    page = new PDPage(PDRectangle.A4);
                    document.addPage(page);
                    contentStream = new PDPageContentStream(document, page);
                    contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    y = 770;

                    contentStream.beginText();
                    contentStream.newLineAtOffset(50, y);
                    contentStream.showText("Document Signatures (continued)");
                    contentStream.endText();
                    y -= 40;
                }

                contentStream.beginText();
                contentStream.newLineAtOffset(50, y);
                contentStream.showText("Name: " + signer.getName());
                contentStream.newLineAtOffset(0, -15);
                contentStream.showText("Email: " + signer.getEmail());
                contentStream.newLineAtOffset(0, -15);
                contentStream.showText("Signed at: " + formatTimestamp(signer.getSignedAt()));
                contentStream.endText();

                y -= 50;

                if (signer.getSignatureImage() != null && !signer.getSignatureImage().isBlank()) {
                    byte[] imageBytes = decodeBase64Image(signer.getSignatureImage());
                    BufferedImage bufferedImage = ImageIO.read(new ByteArrayInputStream(imageBytes));
                    if (bufferedImage != null) {
                        PDImageXObject image = LosslessFactory.createFromImage(document, bufferedImage);
                        float imageWidth = 120;
                        float imageHeight = imageWidth * bufferedImage.getHeight() / bufferedImage.getWidth();

                        contentStream.drawImage(image, 50, y - imageHeight, imageWidth, imageHeight);
                        y -= (imageHeight + 20);
                    }
                }

                y -= 50;
            }

            contentStream.close();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            log.error("Failed to generate final PDF: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to generate final PDF: " + e.getMessage(), e);
        }
    }

    private byte[] decodeBase64Image(String base64) {
        String cleaned = base64;
        if (cleaned.contains(",")) {
            cleaned = cleaned.substring(cleaned.indexOf(",") + 1);
        }
        return Base64.getDecoder().decode(cleaned);
    }

    private String formatTimestamp(LocalDateTime timestamp) {
        return timestamp == null ? "N/A" : timestamp.format(TIMESTAMP_FORMATTER);
    }
}
