package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.entity.StudyMaterial;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuestionImageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void extractsEmbeddedPdfDiagramsAndServesThemByFilename() throws Exception {
        FileStorageProperties props = new FileStorageProperties();
        props.setUploadDir(tempDir.toString());
        QuestionImageService service = new QuestionImageService(props, null, null, null, new ObjectMapper());

        Path pdfPath = tempDir.resolve("sample-exercise.pdf");
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            BufferedImage diagram = new BufferedImage(260, 180, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = diagram.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 260, 180);
            g.setColor(Color.BLUE);
            g.drawRect(30, 30, 180, 120);
            g.dispose();
            PDImageXObject pdImage = LosslessFactory.createFromImage(doc, diagram);
            try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                stream.drawImage(pdImage, 100, 400, 260, 180);
            }
            doc.save(pdfPath.toFile());
        }

        StudyMaterial material = new StudyMaterial();
        material.setId(42L);
        material.setMaterialType("PDF");
        material.setFileUrl(pdfPath.toString());

        Map<Integer, List<QuestionImageService.QuestionImageAsset>> extracted =
                service.extractEmbeddedImages(7L, material, Set.of(1));

        assertTrue(extracted.containsKey(1));
        assertEquals(1, extracted.get(1).size());
        QuestionImageService.QuestionImageAsset asset = extracted.get(1).get(0);
        assertTrue(asset.url().startsWith("/api/question-images/"));
        String filename = asset.url().substring("/api/question-images/".length());
        byte[] bytes = service.readImage(filename);
        assertTrue(bytes.length > 100);
        assertThrows(BusinessException.class, () -> service.readImage("../secret.png"));
    }

    @Test
    void fallbackDiagramRendersPdfPageAndCachesPerPageWhenVisionUnavailable() throws Exception {
        FileStorageProperties props = new FileStorageProperties();
        props.setUploadDir(tempDir.toString());
        QuestionImageService service = new QuestionImageService(props, null, null, null, new ObjectMapper());

        Path pdfPath = tempDir.resolve("vector-diagram.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.save(pdfPath.toFile());
        }

        StudyMaterial material = new StudyMaterial();
        material.setId(43L);
        material.setMaterialType("PDF");
        material.setFileUrl(pdfPath.toString());

        Map<Integer, QuestionImageService.QuestionImageAsset> cache = new HashMap<>();
        QuestionImageService.QuestionImageAsset first = service.resolveFallbackDiagramForQuestion(
                7L, material, 1, "如图所示，求电路中的电流 I。", null, cache);
        QuestionImageService.QuestionImageAsset second = service.resolveFallbackDiagramForQuestion(
                7L, material, 1, "如图，求电压 U。", null, cache);

        assertNotNull(first);
        assertEquals(first.url(), second.url());
        assertEquals("原卷第1页参考附图", first.label());
    }

    @Test
    void cropsNormalizedBoundingBoxWithPaddingAndRejectsInvalidCoordinates() {
        FileStorageProperties props = new FileStorageProperties();
        props.setUploadDir(tempDir.toString());
        QuestionImageService service = new QuestionImageService(props, null, null, null, new ObjectMapper());

        BufferedImage page = new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB);
        BufferedImage cropped = service.cropByNormalizedBbox(page, "{\"found\": true, \"bbox\": [200, 100, 500, 600]}");
        assertNotNull(cropped);
        assertTrue(cropped.getWidth() >= 500);
        assertTrue(cropped.getHeight() >= 300);

        assertNull(service.cropByNormalizedBbox(page, "{\"found\": false}"));
        assertNull(service.cropByNormalizedBbox(page, "{\"found\": true, \"bbox\": [0, 0, 990, 990]}"));
    }
}
