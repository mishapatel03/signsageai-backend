package com.signsage.backend.service;

import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class PdfTextExtractor {

    public record PageText(int pageNumber, String text) {
    }

    public List<PageText> extractPages(byte[] pdfBytes) {
        PagePdfDocumentReader reader = new PagePdfDocumentReader(new ByteArrayResource(pdfBytes));
        List<org.springframework.ai.document.Document> pageDocs = reader.get();

        List<PageText> pages = new ArrayList<>();
        for (org.springframework.ai.document.Document pageDoc : pageDocs) {
            Map<String, Object> metadata = pageDoc.getMetadata();
            Object pageNumberObj = metadata.get("page_number");
            int pageNumber = (pageNumberObj instanceof Number number) ? number.intValue() : 0;
            pages.add(new PageText(pageNumber, pageDoc.getText()));
        }
        return pages;
    }
}
