package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.config.PdfOcrHealthIndicator;
import com.aiassistant.learning.config.PdfOcrProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

class LocalPdfOcrServiceTest {

    @TempDir
    Path tempDir;

    private Path createBlankPdf(String filename) throws IOException {
        Path file = tempDir.resolve(filename);
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.save(file.toFile());
        }
        return file;
    }

    private void writeSearchablePdf(Path target, String text) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText(text);
                cs.endText();
            }
            doc.save(target.toFile());
        }
    }

    @Test
    void ocrPdfInPlaceReplacesScannedPdfWithSearchablePdfAndExtractsText() throws Exception {
        Path scannedPdf = createBlankPdf("os-scanned.pdf");
        MaterialFileParser.PdfTextProbe before = MaterialFileParser.probePdfTextLayer(scannedPdf);
        assertEquals(1, before.totalPages());
        assertFalse(before.hasTextLayer());

        PdfOcrProperties props = new PdfOcrProperties();
        props.setEnabled(true);
        props.setLanguages("chi_sim+eng");
        props.setJobs(2);

        AtomicReference<List<String>> capturedOcrCommand = new AtomicReference<>();
        LocalPdfOcrService.ProcessRunner runner = (command, timeout) -> {
            if (command.contains("--version")) {
                return new LocalPdfOcrService.ProcessOutcome(0, "16.5.0", false);
            }
            capturedOcrCommand.set(command);
            Path outputPath = Path.of(command.get(command.size() - 1));
            writeSearchablePdf(outputPath, "Operating System Concepts Process Scheduling Virtual Memory");
            return new LocalPdfOcrService.ProcessOutcome(0, "OCR done", false);
        };

        LocalPdfOcrService service = new LocalPdfOcrService(props, runner, null);
        assertTrue(service.isAvailable());

        LocalPdfOcrService.OcrExecutionResult result = service.ocrPdfInPlace(scannedPdf, 1);

        assertTrue(result.success());
        assertNotNull(result.parsedFile());
        assertEquals(1, result.parsedFile().totalPages());
        assertTrue(result.parsedFile().text().contains("Operating System Concepts"));
        assertTrue(capturedOcrCommand.get().contains("--skip-text"));
        assertTrue(capturedOcrCommand.get().contains("chi_sim+eng"));

        // 原位替换后，原 PDF 文件本身已具备文字层（双层可搜索 PDF）
        MaterialFileParser.PdfTextProbe after = MaterialFileParser.probePdfTextLayer(scannedPdf);
        assertTrue(after.hasTextLayer());
    }

    @Test
    void rejectsOverMaxPagesAndHandlesTimeoutGracefully() throws Exception {
        Path scannedPdf = createBlankPdf("huge.pdf");
        PdfOcrProperties props = new PdfOcrProperties();
        props.setEnabled(true);
        props.setMaxPages(100);

        LocalPdfOcrService.ProcessRunner timeoutRunner = (command, timeout) -> {
            if (command.contains("--version")) {
                return new LocalPdfOcrService.ProcessOutcome(0, "16.5.0", false);
            }
            return new LocalPdfOcrService.ProcessOutcome(-1, "", true);
        };
        LocalPdfOcrService service = new LocalPdfOcrService(props, timeoutRunner, null);

        LocalPdfOcrService.OcrExecutionResult tooManyPages = service.ocrPdfInPlace(scannedPdf, 500);
        assertFalse(tooManyPages.success());
        assertTrue(tooManyPages.message().contains("超过单次本地 OCR 上限"));

        LocalPdfOcrService.OcrExecutionResult timedOut = service.ocrPdfInPlace(scannedPdf, 10);
        assertFalse(timedOut.success());
        assertTrue(timedOut.message().contains("超时"));
        assertTrue(Files.exists(scannedPdf));
    }

    @Test
    void healthIndicatorReportsUpWithAvailabilityDetails() {
        PdfOcrProperties props = new PdfOcrProperties();
        props.setEnabled(true);
        LocalPdfOcrService unavailable = new LocalPdfOcrService(
                props,
                (command, timeout) -> {
                    throw new IOException("Cannot run program ocrmypdf");
                },
                null
        );
        PdfOcrHealthIndicator indicator = new PdfOcrHealthIndicator(unavailable);
        Health health = indicator.health();
        assertEquals(Status.UP, health.getStatus());
        assertEquals(false, health.getDetails().get("available"));
        assertEquals("ocrmypdf", health.getDetails().get("engine"));
    }
}
