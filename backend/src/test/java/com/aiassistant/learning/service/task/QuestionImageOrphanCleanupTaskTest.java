package com.aiassistant.learning.service.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.StudyResourceQuestionTemplateMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuestionImageOrphanCleanupTaskTest {

    @Test
    void cleansExpiredOrphansWhileKeepingReferencedAndFreshImages(@TempDir Path uploadDir) throws Exception {
        Path imgDir = uploadDir.resolve("question-images");
        Files.createDirectories(imgDir);

        String referencedByQuestion = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png";
        String referencedByTemplate = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png";
        String expiredOrphan = "cccccccccccccccccccccccccccccccc.png";
        String freshOrphan = "dddddddddddddddddddddddddddddddd.png";

        Instant now = Instant.parse("2026-12-26T00:00:00Z");
        Instant twoDaysAgo = now.minus(Duration.ofHours(48));
        Instant oneHourAgo = now.minus(Duration.ofHours(1));

        Path f1 = writeImage(imgDir, referencedByQuestion, twoDaysAgo);
        Path f2 = writeImage(imgDir, referencedByTemplate, twoDaysAgo);
        Path f3 = writeImage(imgDir, expiredOrphan, twoDaysAgo);
        Path f4 = writeImage(imgDir, freshOrphan, oneHourAgo);

        QuestionItemMapper itemMapper = mock(QuestionItemMapper.class);
        QuestionItem item = new QuestionItem();
        item.setStemText("如图所示 ![配图](/api/question-images/" + referencedByQuestion + ")");
        when(itemMapper.selectTextsReferencingQuestionImages()).thenReturn(List.of(item));

        StudyResourceQuestionTemplateMapper templateMapper = mock(StudyResourceQuestionTemplateMapper.class);
        when(templateMapper.selectTemplateJsonsReferencingQuestionImages())
                .thenReturn(List.of("[{\"stemText\":\"![图](/api/question-images/" + referencedByTemplate + ")\"}]"));

        FileStorageProperties props = new FileStorageProperties();
        props.setUploadDir(uploadDir.toString());

        QuestionImageOrphanCleanupTask task = new QuestionImageOrphanCleanupTask(props, itemMapper, templateMapper);
        int removed = task.cleanupOrphans(Duration.ofHours(24), now);

        assertEquals(1, removed);
        assertTrue(Files.exists(f1));
        assertTrue(Files.exists(f2));
        assertTrue(Files.notExists(f3));
        assertTrue(Files.exists(f4));
    }

    private static Path writeImage(Path dir, String name, Instant mtime) throws Exception {
        Path file = dir.resolve(name);
        Files.write(file, new byte[] {1, 2, 3});
        Files.setLastModifiedTime(file, FileTime.from(mtime));
        return file;
    }
}
