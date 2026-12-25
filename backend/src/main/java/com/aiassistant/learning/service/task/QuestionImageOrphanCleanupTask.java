package com.aiassistant.learning.service.task;

import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.entity.QuestionItem;
import com.aiassistant.learning.mapper.QuestionItemMapper;
import com.aiassistant.learning.mapper.StudyResourceQuestionTemplateMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 题目配图孤儿文件定时清理器。
 *
 * <p>当用户删除题集、删除资料或重新提取题集后，{@code uploads/question-images/} 下可能残留未被任何题目或
 * 公共模板引用的图片文件。该任务定期扫描并清理超过宽限期（默认 24 小时）的孤儿文件，避免磁盘无限增长。</p>
 */
@Component
public class QuestionImageOrphanCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(QuestionImageOrphanCleanupTask.class);
    private static final String IMAGE_DIR_NAME = "question-images";
    private static final Pattern IMAGE_FILENAME_IN_TEXT =
            Pattern.compile("/api/question-images/([a-f0-9]{32}\\.png)");
    private static final Pattern VALID_FILE_NAME = Pattern.compile("^[a-f0-9]{32}\\.png$");
    static final Duration DEFAULT_GRACE_PERIOD = Duration.ofHours(24);

    private final FileStorageProperties fileStorageProperties;
    private final QuestionItemMapper questionItemMapper;
    private final StudyResourceQuestionTemplateMapper templateMapper;

    @Autowired
    public QuestionImageOrphanCleanupTask(
            FileStorageProperties fileStorageProperties,
            QuestionItemMapper questionItemMapper,
            @Autowired(required = false) StudyResourceQuestionTemplateMapper templateMapper
    ) {
        this.fileStorageProperties = fileStorageProperties;
        this.questionItemMapper = questionItemMapper;
        this.templateMapper = templateMapper;
    }

    /** 每天凌晨 03:30 自动执行一次孤儿题目配图回收。 */
    @Scheduled(cron = "${app.cleanup.question-images-cron:0 30 3 * * ?}")
    public void scheduledCleanup() {
        int removed = cleanupOrphans(DEFAULT_GRACE_PERIOD, Instant.now());
        if (removed > 0) {
            log.info("孤儿题目配图清理完成，本次共回收 {} 个未引用图片文件", removed);
        }
    }

    /**
     * 执行孤儿文件扫描与回收。
     *
     * @param gracePeriod 宽限期：最后修改时间在宽限期内的文件跳过清理，避免误删正在生成中的题集配图
     * @param now 当前参考时间
     * @return 本次删除的文件数量
     */
    public int cleanupOrphans(Duration gracePeriod, Instant now) {
        Path imageDir = resolveImageDir();
        if (imageDir == null || !Files.isDirectory(imageDir)) {
            return 0;
        }
        Set<String> referenced = collectReferencedFilenames();
        Instant cutoff = now.minus(gracePeriod == null ? DEFAULT_GRACE_PERIOD : gracePeriod);
        int deletedCount = 0;

        try (Stream<Path> files = Files.list(imageDir)) {
            List<Path> candidates = files.toList();
            for (Path file : candidates) {
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                String fileName = file.getFileName().toString();
                if (!VALID_FILE_NAME.matcher(fileName).matches()) {
                    continue;
                }
                if (referenced.contains(fileName)) {
                    continue;
                }
                try {
                    FileTime mtime = Files.getLastModifiedTime(file);
                    if (mtime != null && mtime.toInstant().isAfter(cutoff)) {
                        continue;
                    }
                    if (Files.deleteIfExists(file)) {
                        deletedCount++;
                    }
                } catch (IOException ex) {
                    log.debug("清理孤儿题目配图失败 file={}: {}", fileName, ex.getMessage());
                }
            }
        } catch (IOException ex) {
            log.warn("扫描题目配图目录失败 dir={}: {}", imageDir, ex.getMessage());
        }
        return deletedCount;
    }

    private Set<String> collectReferencedFilenames() {
        Set<String> names = new HashSet<>();
        if (questionItemMapper != null) {
            List<QuestionItem> items = questionItemMapper.selectTextsReferencingQuestionImages();
            if (items != null) {
                for (QuestionItem item : items) {
                    extractFromText(item.getStemText(), names);
                    extractFromText(item.getAnswerAnalysis(), names);
                }
            }
        }
        if (templateMapper != null) {
            List<String> templates = templateMapper.selectTemplateJsonsReferencingQuestionImages();
            if (templates != null) {
                for (String json : templates) {
                    extractFromText(json, names);
                }
            }
        }
        return names;
    }

    private static void extractFromText(String text, Set<String> out) {
        if (!StringUtils.hasText(text)) {
            return;
        }
        Matcher matcher = IMAGE_FILENAME_IN_TEXT.matcher(text);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
    }

    private Path resolveImageDir() {
        if (fileStorageProperties == null || !StringUtils.hasText(fileStorageProperties.getUploadDir())) {
            return null;
        }
        Path base = Path.of(fileStorageProperties.getUploadDir()).toAbsolutePath().normalize();
        Path dir = base.resolve(IMAGE_DIR_NAME).normalize();
        if (!dir.startsWith(base)) {
            return null;
        }
        return dir;
    }
}
