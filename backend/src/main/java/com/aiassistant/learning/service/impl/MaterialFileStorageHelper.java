package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.MaterialCoverFiles;
import com.aiassistant.learning.config.FileStorageProperties;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 资料文件存储与格式校验协作者：负责上传目录初始化、文件头魔数校验、落盘、事务回滚/提交后安全清理与类型识别。
 */
final class MaterialFileStorageHelper {

    private static final Logger log = LoggerFactory.getLogger(MaterialFileStorageHelper.class);

    private final FileStorageProperties fileStorageProperties;

    MaterialFileStorageHelper(FileStorageProperties fileStorageProperties) {
        this.fileStorageProperties = fileStorageProperties;
    }

    StoredMaterialFile storeUploadedFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("上传文件不能为空");
        }
        String originalFilename = file.getOriginalFilename();
        String materialType = resolveMaterialType(originalFilename);
        verifyFileSignature(file, materialType);
        Path uploadDir = initUploadDir();
        String storedFilename = UUID.randomUUID() + getExtension(originalFilename);
        Path targetPath = uploadDir.resolve(storedFilename);

        try (InputStream inputStream = file.getInputStream()) {
            Files.copy(inputStream, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new BusinessException(500, "文件保存失败");
        }
        deleteStoredFileOnRollback(targetPath.toString());
        return new StoredMaterialFile(originalFilename, extractBaseName(originalFilename), materialType, targetPath);
    }

    Path initUploadDir() {
        try {
            Path uploadDir = Path.of(fileStorageProperties.getUploadDir());
            Files.createDirectories(uploadDir);
            return uploadDir;
        } catch (IOException exception) {
            throw new BusinessException(500, "初始化上传目录失败");
        }
    }

    void verifyFileSignature(MultipartFile file, String materialType) {
        byte[] head;
        try (InputStream inputStream = file.getInputStream()) {
            head = inputStream.readNBytes(1024);
        } catch (IOException exception) {
            throw new BusinessException("无法读取上传文件，请重新选择");
        }
        switch (materialType) {
            case "PDF" -> {
                if (indexOf(head, "%PDF-".getBytes(StandardCharsets.US_ASCII)) < 0) {
                    throw new BusinessException("文件内容不是有效的 PDF，请确认文件没有损坏或被改过扩展名");
                }
            }
            case "DOCX" -> {
                if (head.length < 4 || head[0] != 'P' || head[1] != 'K' || head[2] != 3 || head[3] != 4) {
                    throw new BusinessException("文件内容不是有效的 Word（.docx）文档；旧版 .doc 请先另存为 .docx");
                }
            }
            case "PPTX" -> {
                if (head.length < 4 || head[0] != 'P' || head[1] != 'K' || head[2] != 3 || head[3] != 4) {
                    throw new BusinessException("文件内容不是有效的 PowerPoint（.pptx）课件；旧版 .ppt 请先另存为 .pptx");
                }
            }
            case "TXT", "MARKDOWN" -> {
                for (byte value : head) {
                    if (value == 0) {
                        throw new BusinessException(materialType + " 资料需为 UTF-8、GBK 或 GB18030 编码的纯文本文件；UTF-16/UTF-32 请先另存为 UTF-8");
                    }
                }
            }
            case "IMAGE" -> {
                boolean isPng = head.length >= 4 && (head[0] & 0xff) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G';
                boolean isJpg = head.length >= 3 && (head[0] & 0xff) == 0xff && (head[1] & 0xff) == 0xd8 && (head[2] & 0xff) == 0xff;
                boolean isWebp = head.length >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                        && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P';
                if (!isPng && !isJpg && !isWebp) {
                    throw new BusinessException("图片文件格式不受支持或已损坏，请上传 PNG、JPG 或 WebP 图片");
                }
            }
            default -> throw new BusinessException("仅支持上传 pdf、docx、pptx、md、txt 或 png/jpg/webp 图片文件");
        }
    }

    void deleteStoredFileOnRollback(String fileUrl) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    deleteStoredFile(fileUrl);
                }
            }
        });
    }

    void deleteStoredFileAfterCommit(String fileUrl) {
        if (!StringUtils.hasText(fileUrl)) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteStoredFile(fileUrl);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteStoredFile(fileUrl);
            }
        });
    }

    void deleteStoredFile(String fileUrl) {
        try {
            Path uploadDir = Path.of(fileStorageProperties.getUploadDir()).toAbsolutePath().normalize();
            Path filePath = Path.of(fileUrl).toAbsolutePath().normalize();
            if (!filePath.startsWith(uploadDir)) {
                log.warn("资料文件不在上传目录内，跳过删除: {}", filePath.getFileName());
                return;
            }
            Files.deleteIfExists(filePath);
            Files.deleteIfExists(MaterialCoverFiles.pdfThumbnail(filePath));
        } catch (Exception exception) {
            log.warn("删除资料原始文件失败: {}", exception.getMessage());
        }
    }

    String resolveMaterialType(String fileName) {
        String extension = getExtension(fileName).toLowerCase(Locale.ROOT);
        return switch (extension) {
            case ".pdf" -> "PDF";
            case ".docx" -> "DOCX";
            case ".pptx" -> "PPTX";
            case ".md", ".markdown" -> "MARKDOWN";
            case ".txt" -> "TXT";
            case ".png", ".jpg", ".jpeg", ".webp" -> "IMAGE";
            default -> throw new BusinessException("仅支持上传 pdf、docx、pptx、md、txt 或 png/jpg/webp 图片文件");
        };
    }

    String getExtension(String fileName) {
        if (!StringUtils.hasText(fileName) || !fileName.contains(".")) {
            throw new BusinessException("文件名不合法");
        }
        return fileName.substring(fileName.lastIndexOf("."));
    }

    String extractBaseName(String fileName) {
        int index = fileName.lastIndexOf(".");
        return index > 0 ? fileName.substring(0, index) : fileName;
    }

    private int indexOf(byte[] source, byte[] target) {
        outer:
        for (int start = 0; start <= source.length - target.length; start++) {
            for (int offset = 0; offset < target.length; offset++) {
                if (source[start + offset] != target[offset]) {
                    continue outer;
                }
            }
            return start;
        }
        return -1;
    }

    record StoredMaterialFile(
            String originalFilename,
            String baseName,
            String materialType,
            Path targetPath
    ) {
    }
}
