package com.signsage.backend.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

@Component
public class SamplePdfGenerator {

    public record SampleFile(
            String title,
            String originalFilename,
            byte[] bytes
    ) {
    }

    public List<SampleFile> generateSampleFiles() {
        return List.of(
                new SampleFile("Commercial Lease Agreement", "lease_agreement.pdf", buildPdf("Commercial Lease Agreement", LEASE_TEXT)),
                new SampleFile("Consulting Agreement", "consulting_agreement.pdf", buildPdf("Consulting Agreement", CONSULTING_TEXT)),
                new SampleFile("Vendor Contract - Draft", "vendor_contract_draft.pdf", buildPdf("Vendor Contract - Draft", VENDOR_DRAFT_TEXT)),
                new SampleFile("Vendor Contract - Final", "vendor_contract_final.pdf", buildPdf("Vendor Contract - Final", VENDOR_FINAL_TEXT)),
                new SampleFile("Non-Disclosure Agreement", "standard_nda.pdf", buildPdf("Non-Disclosure Agreement", NDA_TEXT))
        );
    }

    private byte[] buildPdf(String title, List<String> paragraphs) {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

            float margin = 50;
            float lineHeight = 14;
            float pageTop = 750;
            float pageBottom = 70;
            float textWidth = PDRectangle.A4.getWidth() - 2 * margin;

            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDPageContentStream stream = new PDPageContentStream(document, page);
            float y = pageTop;

            // Title
            stream.beginText();
            stream.setFont(bold, 16);
            stream.newLineAtOffset(margin, y);
            stream.showText(title);
            stream.endText();
            y -= lineHeight * 2;

            stream.setFont(font, 10);

            for (String paragraph : paragraphs) {
                List<String> wrapped = wrapLines(stream, font, 10, paragraph, textWidth);
                for (String line : wrapped) {
                    if (y < pageBottom) {
                        stream.close();
                        page = new PDPage(PDRectangle.A4);
                        document.addPage(page);
                        stream = new PDPageContentStream(document, page);
                        y = pageTop;
                        stream.setFont(font, 10);
                    }

                    stream.beginText();
                    stream.newLineAtOffset(margin, y);
                    stream.showText(line);
                    stream.endText();
                    y -= lineHeight;
                }
                y -= lineHeight / 2;
            }

            stream.close();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("Failed to generate sample PDF: " + title, e);
        }
    }

    private List<String> wrapLines(PDPageContentStream stream, PDType1Font font, int fontSize, String text, float maxWidth) {
        String[] words = text.split(" ");
        List<String> lines = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String word : words) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            float width;
            try {
                width = font.getStringWidth(candidate) / 1000 * fontSize;
            } catch (IOException e) {
                width = 0;
            }

            if (width <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
            } else {
                if (!current.isEmpty()) {
                    lines.add(current.toString());
                }
                current.setLength(0);
                current.append(word);
            }
        }

        if (!current.isEmpty()) {
            lines.add(current.toString());
        }

        return lines;
    }

    private static final List<String> LEASE_TEXT = List.of(
            "This Commercial Lease Agreement is entered into as of January 1, 2025, by and between the Landlord and Tenant.",
            "PREMISES. Landlord leases to Tenant the commercial property located at 123 Main Street, Suite 100.",
            "TERM. The term begins on January 1, 2025 and continues for a period of one year. This lease automatically renews for successive one-year terms unless either party provides written notice.",
            "RENT. Tenant shall pay rent in the amount of two thousand dollars per month, due on demand by Landlord. No grace period is provided and late fees may be imposed at the Landlord's sole discretion.",
            "LIABILITY. Tenant agrees to assume unlimited liability for any and all damages, losses, or injuries occurring on the premises, regardless of cause. Landlord is not liable for any loss or damage to Tenant or Tenant's property.",
            "INDEMNIFICATION. Tenant shall indemnify and hold Landlord harmless from any and all claims, damages, or expenses arising from Tenant's use of the premises.",
            "NO TERMINATION CLAUSE. This lease does not contain a termination for convenience clause and can only be ended upon expiration or material breach.",
            "ALTERATIONS. Tenant may not make any alterations to the premises without prior written consent from Landlord.",
            "DEFAULT. In the event of default, Landlord may pursue all available remedies without limitation."
    );

    private static final List<String> CONSULTING_TEXT = List.of(
            "This Consulting Agreement is made between Client and Consultant as of February 1, 2025.",
            "SERVICES. Consultant will provide consulting services as directed by Client from time to time.",
            "COMPENSATION. Client shall pay Consultant fees that will be determined on a case-by-case basis. Payment terms are vague and payment is due on demand by Client.",
            "LIABILITY. Consultant is fully liable for all losses and damages arising from the services, without limitation. Client's liability is limited to the amount paid to Consultant in the immediately preceding month.",
            "INTELLECTUAL PROPERTY. All work product and deliverables become Client's property immediately upon creation without separate written assignment.",
            "AUTO-RENEWAL. This Agreement renews automatically each month unless either party provides thirty days advance written notice.",
            "TERMINATION. Either party may terminate this Agreement with immediate effect for any reason, upon written notice.",
            "CONFIDENTIALITY. Consultant agrees to keep all Client information confidential for a period of three years.",
            "DISPUTES. Any disputes will be resolved through informal negotiation, with no binding arbitration or venue specified."
    );

    private static final List<String> VENDOR_DRAFT_TEXT = List.of(
            "This Vendor Contract is entered into as of March 1, 2025.",
            "TERM. The term of this contract is one year beginning on March 1, 2025.",
            "PAYMENT. Client shall pay invoices within thirty days of receipt.",
            "DELIVERY. Products will be delivered as agreed between the parties.",
            "WARRANTY. No warranty is provided for products or services delivered under this contract.",
            "LIMITATION OF LIABILITY. Vendor's liability is unlimited and includes consequential damages."
    );

    private static final List<String> VENDOR_FINAL_TEXT = List.of(
            "This Vendor Contract is entered into as of March 1, 2025.",
            "TERM. The term of this contract is two years beginning on March 1, 2025.",
            "PAYMENT. Client shall pay invoices within fifteen days of receipt.",
            "DELIVERY. Products will be delivered within five business days of order placement.",
            "WARRANTY. Vendor provides a ninety-day limited warranty for all products.",
            "LIMITATION OF LIABILITY. Vendor's liability is limited to the total purchase price paid by Client.",
            "GOVERNING LAW. This contract is governed by the laws of the State of Delaware.",
            "DISPUTE RESOLUTION. Any disputes will be resolved through binding arbitration in Wilmington, Delaware."
    );

    private static final List<String> NDA_TEXT = List.of(
            "This Non-Disclosure Agreement (NDA) is entered into between the parties as of the Effective Date.",
            "DEFINITION. Confidential Information means any and all non-public information disclosed by either party.",
            "OBLIGATIONS. Receiving Party agrees to hold all Confidential Information in strict confidence and not disclose it to third parties.",
            "TERM. This Agreement remains in effect for a period of three years from the Effective Date.",
            "RETURN. Upon request, Receiving Party shall promptly return or destroy all Confidential Information.",
            "REMEDIES. Each party acknowledges that breach may cause irreparable harm and agrees to injunctive relief."
    );
}
