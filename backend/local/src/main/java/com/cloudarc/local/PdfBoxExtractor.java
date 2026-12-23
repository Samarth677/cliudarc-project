package com.cloudarc.local;

import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.model.Extraction;
import com.cloudarc.core.parse.InvoiceParser;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/**
 * Local replacement for Textract. It reads the text layer that is already inside a PDF; it does not do OCR, so a
 * scan with no text layer fails with an explanation instead of returning an empty result.
 */
final class PdfBoxExtractor {
    static final String ENGINE = "pdfbox+rules";
    private final int maxPages;

    PdfBoxExtractor(int maxPages) {
        this.maxPages = maxPages;
    }

    Extraction extract(byte[] pdf, DocumentType type) {
        try (PDDocument document = PDDocument.load(pdf)) {
            int pages = document.getNumberOfPages();
            if (pages > maxPages) {
                throw new ProcessingException("TOO_MANY_PAGES",
                        "The PDF has " + pages + " pages. The limit is " + maxPages + ".");
            }
            String text = new CellAwareStripper().getText(document);
            if (text.isBlank()) {
                throw new ProcessingException("NO_TEXT_LAYER", "This PDF contains no selectable text, so it is "
                        + "probably a scan. Local mode has no OCR. Process it in AWS mode, where Textract reads images.");
            }
            InvoiceParser.Result r = type.hasStructuredFields() ? InvoiceParser.parse(text)
                    : new InvoiceParser.Result(Map.of(), List.of());
            return new Extraction(ENGINE, Extraction.ConfidenceMethod.RULE_SCORE, pages, text, r.fields(),
                    r.lineItems(), type == DocumentType.FINANCIAL ? InvoiceParser.keyValues(text) : List.of());
        } catch (InvalidPasswordException e) {
            throw new ProcessingException("PDF_ENCRYPTED",
                    "The PDF is password protected. Remove the password and upload it again.", e);
        } catch (IOException e) {
            throw new ProcessingException("PDF_UNREADABLE", "The PDF is damaged and could not be read.", e);
        }
    }

    /**
     * Keeps table structure by writing a tab where the horizontal gap is much wider than a space. PDFBox alone
     * writes one space for any gap, which makes adjacent columns indistinguishable from words in a sentence.
     */
    private static final class CellAwareStripper extends PDFTextStripper {
        private static final float WIDE_GAP_IN_SPACES = 3f;
        private boolean separatorPending;
        private TextPosition previous;

        CellAwareStripper() throws IOException {
            setSortByPosition(true);
        }

        @Override
        protected void writeWordSeparator() {
            separatorPending = true;
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            separatorPending = false;
            previous = null;
            super.writeLineSeparator();
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            if (separatorPending && previous != null && !positions.isEmpty()) {
                TextPosition next = positions.get(0);
                float gap = next.getXDirAdj() - (previous.getXDirAdj() + previous.getWidthDirAdj());
                output.write(gap > WIDE_GAP_IN_SPACES * Math.max(1f, previous.getWidthOfSpace()) ? "\t" : " ");
            }
            separatorPending = false;
            output.write(text);
            if (!positions.isEmpty()) {
                previous = positions.get(positions.size() - 1);
            }
        }
    }
}
