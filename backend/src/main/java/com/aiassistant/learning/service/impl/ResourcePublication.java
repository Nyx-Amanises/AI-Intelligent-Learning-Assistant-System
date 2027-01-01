package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.StudyResource;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 公共资料的编目、发布和导入约束。外链、目录和托管正文各有不同的授权要求。 */
final class ResourcePublication {
    static final String OCR_NOT_NEEDED = "NOT_NEEDED";
    static final String OCR_PENDING = "PENDING";
    static final String OCR_PROCESSING = "PROCESSING";
    static final String OCR_COMPLETED = "COMPLETED";
    static final String OCR_FAILED = "FAILED";
    static final String PUBLISHED = "PUBLISHED";
    private static final Set<String> STATUSES = Set.of(PUBLISHED, "WITHDRAWN", "DRAFT");
    private static final Set<String> RESOURCE_KINDS = Set.of("TEXTBOOK", "COURSE_PACK", "REVIEW_PACK", "EXERCISE_SET", "KNOWLEDGE_CARD");
    static final String OPEN_RESOURCE = "OPEN_RESOURCE";
    private static final String CATALOG_ONLY = "CATALOG_ONLY";
    private static final Set<String> ACCESS_MODES = Set.of(OPEN_RESOURCE, CATALOG_ONLY);
    // INTERNAL describes hosting; the licence separately records the actual rights in the work.
    private static final Set<String> HOSTED_LICENSES = Set.of("INTERNAL", "CC-BY-4.0", "CC-BY-SA-4.0",
            "CC-BY-NC-SA-4.0", "CC-BY-NC-3.0", "CC-BY-SA-3.0-US", "GFDL-1.2-or-later", "GFDL-1.3-or-later");

    private ResourcePublication() {}

    static void requireStatus(String status) {
        if (status == null || !STATUSES.contains(status)) throw new BusinessException("资源状态不正确");
    }

    static void requireResourceKind(String kind) {
        if (kind == null || !RESOURCE_KINDS.contains(kind)) throw new BusinessException("资源类别不正确");
    }

    static void requireAccessMode(String mode) {
        if (!ACCESS_MODES.contains(mode)) throw new BusinessException("资源访问方式不正确");
    }

    static String accessMode(StudyResource resource) {
        return resource.getAccessMode() == null ? OPEN_RESOURCE : resource.getAccessMode();
    }

    static String optionalText(String text, int maxLength, String label) {
        if (text == null) return null;
        if (text.length() > maxLength) throw new BusinessException(label + "长度不能超过" + maxLength + "个字符");
        String stripped = text.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private static void requiredText(String text, int maxLength, String label) {
        if (optionalText(text, maxLength, label) == null) throw new BusinessException("发布前请补全" + label);
    }

    static void validatePublication(StudyResource resource) {
        requireResourceKind(resource.getResourceKind());
        requireAccessMode(accessMode(resource));
        validateCatalogMetadata(resource);
        if (!"KNOWLEDGE_CARD".equals(resource.getResourceKind())) {
            requiredText(resource.getLanguageCode(), 35, "资料语言");
            requiredText(resource.getCoverageNote(), 1000, "课程覆盖范围");
        }
        String language = optionalText(resource.getLanguageCode(), 35, "资料语言");
        if (language != null && !language.matches("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*")) {
            throw new BusinessException("资料语言请使用 zh-CN、en 等语言代码");
        }
        optionalText(resource.getCoverageNote(), 1000, "课程覆盖范围");
        requiredText(resource.getTitle(), 200, "标题");
        requiredText(resource.getSummary(), 500, "简介");
        requiredText(resource.getSubject(), 100, "学科");
        if (CATALOG_ONLY.equals(accessMode(resource))) {
            // Publisher catalogue categories do not establish the book's internal knowledge points.
            optionalText(resource.getKnowledgePoints(), 500, "知识点");
        } else {
            requiredText(resource.getKnowledgePoints(), 500, "知识点");
            if (splitPoints(resource.getKnowledgePoints()).isEmpty()) throw new BusinessException("发布前请补全知识点");
        }
        requiredText(resource.getSourceName(), 200, "来源");
        requiredText(resource.getAuthor(), 200, "作者");
        requiredText(resource.getLicenseNote(), 1000, "使用说明");
        int minimumMinutes = "KNOWLEDGE_CARD".equals(resource.getResourceKind()) ? 1 : 0;
        if (resource.getDifficultyLevel() == null || resource.getDifficultyLevel() < 1 || resource.getDifficultyLevel() > 5
                || resource.getEstimatedMinutes() == null || resource.getEstimatedMinutes() < minimumMinutes
                || resource.getEstimatedMinutes() > 10080) {
            throw new BusinessException("发布前请填写有效的难度和预计学习时长");
        }
        if (isImportable(resource)) {
            // Complete hosted textbooks may exceed a million characters. Keep
            // the existing limit for other resources and validate the PDF path below.
            requiredText(resource.getContentText(), resource.getDocumentUrl() == null ? 1000000 : 5000000, "资料正文");
            if (!"INTERNAL".equals(resource.getLicenseCode())) {
                requiredText(resource.getSourceUrl(), 1000, "原作来源链接");
                requiredText(resource.getLicenseUrl(), 1000, "开放许可依据链接");
            }
        } else if ("EXTERNAL".equals(resource.getResourceType()) && "LINK_ONLY".equals(resource.getLicenseCode())) {
            requiredText(resource.getSourceUrl(), 1000, "原站链接");
            if (resource.getContentText() != null && !resource.getContentText().isBlank()) {
                throw new BusinessException("仅链接资源不能收录原站正文");
            }
        } else {
            throw new BusinessException("资源类型与授权不匹配，请使用自编资料、已核验开放许可的本站资料或原站链接");
        }
        validateHostedDocument(resource);
        if (resource.getSourceUrl() != null && !resource.getSourceUrl().isBlank()) validateHttpsUrl(resource.getSourceUrl());
        if (resource.getLicenseUrl() != null && !resource.getLicenseUrl().isBlank()) validateHttpsUrl(resource.getLicenseUrl());
        if (resource.getDownloadUrl() != null && !resource.getDownloadUrl().isBlank()) validateHttpsUrl(resource.getDownloadUrl());
    }

    private static void validateCatalogMetadata(StudyResource resource) {
        optionalText(resource.getPublisher(), 200, "出版社");
        optionalText(resource.getEducationLevel(), 40, "教育层次");
        if (resource.getPublicationYear() != null
                && (resource.getPublicationYear() < 1 || resource.getPublicationYear() > 9999)) {
            throw new BusinessException("出版年不正确，未知时请留空");
        }
        String isbn = resource.getIsbn();
        if (isbn != null && !isbn.isBlank()) {
            if (!isbn.matches("97[89][0-9]{10}")) throw new BusinessException("ISBN 必须是有效的13位 ISBN");
            int checksum = 0;
            for (int index = 0; index < isbn.length(); index++) {
                checksum += (isbn.charAt(index) - '0') * (index % 2 == 0 ? 1 : 3);
            }
            if (checksum % 10 != 0) throw new BusinessException("ISBN 校验位不正确");
        }
        if (!CATALOG_ONLY.equals(accessMode(resource))) return;
        if (!"EXTERNAL".equals(resource.getResourceType()) || !"LINK_ONLY".equals(resource.getLicenseCode())
                || !"TEXTBOOK".equals(resource.getResourceKind())) {
            throw new BusinessException("教材书目仅支持外部教材的官方页面链接");
        }
        if (resource.getDownloadUrl() != null && !resource.getDownloadUrl().isBlank()
                || resource.getContentText() != null && !resource.getContentText().isBlank()) {
            throw new BusinessException("教材书目不能收录正文或下载链接");
        }
    }

    static boolean isImportable(StudyResource resource) {
        return "INTERNAL".equals(resource.getResourceType()) && resource.getLicenseCode() != null
                && HOSTED_LICENSES.contains(resource.getLicenseCode());
    }

    private static void validateHostedDocument(StudyResource resource) {
        if (resource.getPageCount() != null && resource.getPageCount() < 1) {
            throw new BusinessException("教材页数必须为正数，未知时请留空");
        }
        String documentUrl = optionalText(resource.getDocumentUrl(), 255, "本站教材路径");
        if (documentUrl == null) return;
        boolean validStaticPath = documentUrl.matches("^/open-books/[a-z0-9-]+/(?:book\\.pdf|full\\.txt)$");
        boolean validUploadedPath = documentUrl.matches("^/api/resources/files/[a-z0-9-]+/(?:book\\.pdf|full\\.txt)$");
        if (!isImportable(resource) || !OPEN_RESOURCE.equals(accessMode(resource))
                || !documentUrl.equals(resource.getDocumentUrl())
                || (!validStaticPath && !validUploadedPath)) {
            throw new BusinessException("本站教材仅支持已核验许可的完整 PDF 或全文文件路径");
        }
    }

    /** Validate links without resolving DNS or fetching third-party content. Literal/private/local hosts are disallowed. */
    private static void validateHttpsUrl(String value) {
        if (value.length() > 1000) throw new BusinessException("资源链接过长");
        try {
            URI uri = new URI(value);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean publicDomain = host.matches("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")
                    && !host.matches(".*\\.(localhost|local|internal|lan|home|test|invalid|example)$");
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null || !publicDomain
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                throw new BusinessException("资源链接必须是公开网站的 HTTPS 地址");
            }
        } catch (URISyntaxException exception) {
            throw new BusinessException("资源链接格式不正确");
        }
    }

    static List<String> splitPoints(String points) {
        return points == null ? List.of() : Arrays.stream(points.split(",")).map(String::strip)
                .filter(point -> !point.isEmpty()).distinct().toList();
    }

    static String normalizeOptionalIsbn(String isbn) {
        if (isbn == null || isbn.isBlank()) return null;
        String compact = isbn.replaceAll("[\\s-]", "");
        return compact.isEmpty() ? null : compact;
    }

    static String buildDefaultSummary(String title, String subject, String author, Integer pageCount, String text) {
        StringBuilder sb = new StringBuilder();
        sb.append("《").append(title).append("》");
        if (author != null && !author.isBlank() && !"管理员上传".equals(author)) {
            sb.append("，作者：").append(author);
        }
        sb.append("，归属学科：").append(subject);
        if (pageCount != null && pageCount > 0) {
            sb.append("，共 ").append(pageCount).append(" 页完整 PDF");
        }
        sb.append("。");
        if (text != null && !text.isBlank()) {
            String snippet = text.replaceAll("\\s+", " ").strip();
            if (!snippet.startsWith(title) && snippet.length() > 12) {
                sb.append(" ").append(truncate(snippet, 160));
            }
        }
        return truncate(sb.toString(), 500);
    }

    static String truncate(String value, int length) {
        if (value == null || value.length() <= length) return value;
        int end = Character.isHighSurrogate(value.charAt(length - 1)) ? length - 1 : length;
        return value.substring(0, end);
    }
}
