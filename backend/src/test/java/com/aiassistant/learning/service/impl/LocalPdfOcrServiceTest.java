package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aiassistant.learning.common.util.MaterialFileParser;
import com.aiassistant.learning.config.PdfOcrHealthIndicator;
import com.aiassistant.learning.config.PdfOcrProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.Loader;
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

    private Path createBlankPdf(String filename, int pages) throws IOException {
        Path file = tempDir.resolve(filename);
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                doc.addPage(new PDPage());
            }
            doc.save(file.toFile());
        }
        return file;
    }

    private void writeSearchablePdf(Path target, List<String> pageTexts) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            for (String text : pageTexts) {
                PDPage page = new PDPage();
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(50, 700);
                    cs.showText(text);
                    cs.endText();
                }
            }
            doc.save(target.toFile());
        }
    }

    @Test
    void ocrPdfInPlaceReplacesScannedPdfWithSearchablePdf() throws Exception {
        Path scannedPdf = createBlankPdf("os-scanned.pdf", 1);
        MaterialFileParser.PdfTextProbe before = MaterialFileParser.probePdfTextLayer(scannedPdf);
        assertEquals(1, before.totalPages());
        assertFalse(before.hasTextLayer());

        PdfOcrProperties props = new PdfOcrProperties();
        props.setEnabled(true);
        props.setLanguages("chi_sim+eng");
        props.setJobs(1);

        AtomicReference<List<String>> capturedOcrCommand = new AtomicReference<>();
        AtomicInteger linearizeCalls = new AtomicInteger(0);
        LocalPdfOcrService.ProcessRunner runner = (command, timeout) -> {
            String bin = command.get(0);
            if (bin.endsWith("qpdf")) {
                if (command.contains("--version")) {
                    return new LocalPdfOcrService.ProcessOutcome(0, "qpdf version 11.9.0", false);
                }
                if (command.contains("--check-linearization")) {
                    return new LocalPdfOcrService.ProcessOutcome(2, "not linearized", false);
                }
                if (command.contains("--linearize")) {
                    linearizeCalls.incrementAndGet();
                    Path out = Path.of(command.get(command.size() - 1));
                    Files.copy(Path.of(command.get(command.size() - 2)), out);
                    return new LocalPdfOcrService.ProcessOutcome(0, "", false);
                }
            }
            if (command.contains("--version")) {
                return new LocalPdfOcrService.ProcessOutcome(0, "16.5.0", false);
            }
            capturedOcrCommand.set(command);
            Path outputPath = Path.of(command.get(command.size() - 1));
            writeSearchablePdf(outputPath, List.of("Operating System Concepts Process Scheduling Virtual Memory"));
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
        assertTrue(capturedOcrCommand.get().contains("--fast-web-view"));
        assertTrue(capturedOcrCommand.get().contains("chi_sim+eng"));

        // 原位替换后，原 PDF 文件本身已具备文字层（双层可搜索 PDF），并自动触发一次 qpdf 线性化
        assertEquals(1, linearizeCalls.get());
        MaterialFileParser.PdfTextProbe after = MaterialFileParser.probePdfTextLayer(scannedPdf);
        assertTrue(after.hasTextLayer());
        try (var list = Files.list(tempDir)) {
            assertTrue(list.noneMatch(p -> p.getFileName().toString().startsWith(".ocr-work-")));
        }
    }

    @Test
    void ocrLargePdfRunsInBatchesReportsLiveProgressAndMergesAllPages() throws Exception {
        Path scannedPdf = createBlankPdf("os-large-12pages.pdf", 12);
        PdfOcrProperties props = new PdfOcrProperties();
        props.setEnabled(true);
        props.setBatchPages(5); // 12 页拆成 3 批：5 + 5 + 2

        AtomicInteger batchCount = new AtomicInteger(0);
        LocalPdfOcrService.ProcessRunner runner = (command, timeout) -> {
            if (command.get(0).endsWith("qpdf")) {
                if (command.contains("--version")) {
                    return new LocalPdfOcrService.ProcessOutcome(0, "qpdf version 11.9.0", false);
                }
                if (command.contains("--check-linearization")) {
                    return new LocalPdfOcrService.ProcessOutcome(2, "not linearized", false);
                }
                if (command.contains("--linearize")) {
                    Files.copy(Path.of(command.get(command.size() - 2)), Path.of(command.get(command.size() - 1)));
                    return new LocalPdfOcrService.ProcessOutcome(0, "", false);
                }
            }
            if (command.contains("--version")) {
                return new LocalPdfOcrService.ProcessOutcome(0, "16.5.0", false);
            }
            int idx = batchCount.incrementAndGet();
            Path inputPath = Path.of(command.get(command.size() - 2));
            Path outputPath = Path.of(command.get(command.size() - 1));
            int pagesInBatch;
            try (PDDocument inDoc = Loader.loadPDF(inputPath.toFile())) {
                pagesInBatch = inDoc.getNumberOfPages();
            }
            List<String> texts = new ArrayList<>();
            for (int i = 1; i <= pagesInBatch; i++) {
                texts.add("Batch " + idx + " Page " + i + " Operating System Kernel");
            }
            writeSearchablePdf(outputPath, texts);
            return new LocalPdfOcrService.ProcessOutcome(0, "ok", false);
        };

        List<String> progressEvents = new ArrayList<>();
        LocalPdfOcrService service = new LocalPdfOcrService(props, runner, null);
        LocalPdfOcrService.OcrExecutionResult result = service.ocrPdfInPlace(
                scannedPdf, 12, (done, total) -> progressEvents.add(done + "/" + total));

        assertTrue(result.success());
        assertEquals(3, batchCount.get());
        assertEquals(List.of("5/12", "10/12", "12/12"), progressEvents);
        assertEquals(12, result.parsedFile().totalPages());
        assertTrue(result.parsedFile().text().contains("Batch 1 Page 1"));
        assertTrue(result.parsedFile().text().contains("Batch 3 Page 2"));
        assertTrue(MaterialFileParser.probePdfTextLayer(scannedPdf).hasTextLayer());
        try (var list = Files.list(tempDir)) {
            assertTrue(list.noneMatch(p -> p.getFileName().toString().startsWith(".ocr-work-")));
        }
    }

    @Test
    void rejectsOverMaxPagesAndHandlesTimeoutGracefully() throws Exception {
        Path scannedPdf = createBlankPdf("huge.pdf", 1);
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

        LocalPdfOcrService.OcrExecutionResult timedOut = service.ocrPdfInPlace(scannedPdf, 1);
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

    @Test
    void linearizePdfInPlaceHandlesSuccessWarningAlreadyLinearizedAndFailuresSafely() throws Exception {
        Path pdf = createBlankPdf("sample.pdf", 1);
        byte[] originalBytes = Files.readAllBytes(pdf);
        byte[] rewrittenBytes = Files.readAllBytes(createBlankPdf("rewritten.pdf", 2));

        // 1. 已线性化：跳过改写
        AtomicInteger linearizeCalls = new AtomicInteger(0);
        LocalPdfOcrService alreadyLinearized = new LocalPdfOcrService(new PdfOcrProperties(), (cmd, timeout) -> {
            if (cmd.contains("--version")) return new LocalPdfOcrService.ProcessOutcome(0, "qpdf 11.9.0", false);
            if (cmd.contains("--check-linearization")) return new LocalPdfOcrService.ProcessOutcome(0, "", false);
            linearizeCalls.incrementAndGet();
            return new LocalPdfOcrService.ProcessOutcome(0, "", false);
        }, null);
        assertFalse(alreadyLinearized.linearizePdfInPlace(pdf));
        assertEquals(0, linearizeCalls.get());
        assertArrayEquals(originalBytes, Files.readAllBytes(pdf));

        // 2. qpdf 退出码 3（带 warning 但输出有效 PDF）：仍正常原位替换
        LocalPdfOcrService warnSuccess = new LocalPdfOcrService(new PdfOcrProperties(), (cmd, timeout) -> {
            if (cmd.contains("--version")) return new LocalPdfOcrService.ProcessOutcome(0, "qpdf 11.9.0", false);
            if (cmd.contains("--check-linearization")) return new LocalPdfOcrService.ProcessOutcome(2, "not linearized", false);
            Files.write(Path.of(cmd.get(cmd.size() - 1)), rewrittenBytes);
            return new LocalPdfOcrService.ProcessOutcome(3, "operation succeeded with warnings", false);
        }, null);
        assertTrue(warnSuccess.linearizePdfInPlace(pdf));
        assertArrayEquals(rewrittenBytes, Files.readAllBytes(pdf));

        // 3. qpdf 缺失或失败或输出非 PDF：安全保留原文件，不残留临时文件
        LocalPdfOcrService missing = new LocalPdfOcrService(new PdfOcrProperties(), (cmd, timeout) -> {
            throw new IOException("Cannot run program qpdf");
        }, null);
        assertFalse(missing.linearizePdfInPlace(pdf));
        assertArrayEquals(rewrittenBytes, Files.readAllBytes(pdf));

        LocalPdfOcrService badOutput = new LocalPdfOcrService(new PdfOcrProperties(), (cmd, timeout) -> {
            if (cmd.contains("--version")) return new LocalPdfOcrService.ProcessOutcome(0, "qpdf 11.9.0", false);
            if (cmd.contains("--check-linearization")) return new LocalPdfOcrService.ProcessOutcome(2, "not linearized", false);
            Files.writeString(Path.of(cmd.get(cmd.size() - 1)), "not a pdf");
            return new LocalPdfOcrService.ProcessOutcome(0, "", false);
        }, null);
        assertFalse(badOutput.linearizePdfInPlace(pdf));
        assertArrayEquals(rewrittenBytes, Files.readAllBytes(pdf));
        try (var list = Files.list(tempDir)) {
            assertTrue(list.noneMatch(p -> p.getFileName().toString().startsWith(".linearize-")));
        }
    }
}
