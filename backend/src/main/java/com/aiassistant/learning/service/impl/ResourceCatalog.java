package com.aiassistant.learning.service.impl;

import static com.aiassistant.learning.service.impl.ResourcePublication.accessMode;
import static com.aiassistant.learning.service.impl.ResourcePublication.optionalText;
import static com.aiassistant.learning.service.impl.ResourcePublication.requireAccessMode;
import static com.aiassistant.learning.service.impl.ResourcePublication.requireResourceKind;
import static com.aiassistant.learning.service.impl.ResourcePublication.splitPoints;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.mastery.KnowledgeMasteryQuery;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.entity.StudyResource;
import com.aiassistant.learning.entity.StudyResourceUser;
import com.aiassistant.learning.mapper.StudyResourceMapper;
import com.aiassistant.learning.mapper.StudyResourceUserMapper;
import com.aiassistant.learning.service.KnowledgeMasteryService;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryItemVO;
import com.aiassistant.learning.vo.mastery.KnowledgeMasteryOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.ResourceBookmarkCount;
import com.aiassistant.learning.vo.resource.ResourceVO;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 目录检索和推荐只读取可见关联，整页批量加载收藏状态与计数。 */
final class ResourceCatalog {
    private static final Pattern SEARCH_FILLER_SUFFIX = Pattern.compile(
            "(?:相关|有关|方面|考研复习资料|考研复习|考研资料|复习资料|备考资料|学习资料|参考资料|参考书|电子书|课程资源|学习资源|课程包|教材|章节|资料|书籍|书目|真题|习题集|题库|讲义|笔记|课件|教程|精讲|指南|大纲|总结|整理|推荐|考研|复习|备考|期末|期中|的|\\s)+$"
    );
    private static final Pattern SEARCH_FILLER_PREFIX = Pattern.compile(
            "^(?:一份|一本|一些|几本|关于|有关|考研|期末|期中|的|\\s)+"
    );
    private static final Pattern SEARCH_TOKEN_SPLIT = Pattern.compile("[\\s/、,，;；+＋·与和及的]+");

    private final StudyResourceMapper resourceMapper;
    private final StudyResourceUserMapper userResourceMapper;
    private final KnowledgeMasteryService masteryService;

    ResourceCatalog(StudyResourceMapper resourceMapper, StudyResourceUserMapper userResourceMapper,
                    KnowledgeMasteryService masteryService) {
        this.resourceMapper = resourceMapper;
        this.userResourceMapper = userResourceMapper;
        this.masteryService = masteryService;
    }

    ResourceVO detail(Long userId, StudyResource resource, boolean includeContent) {
        List<StudyResource> single = List.of(resource);
        Long resourceId = resource.getId();
        Map<Long, Long> counts = bookmarkCounts(single);
        return toVO(resource, visibleLinks(userId, single).get(resourceId),
                counts.getOrDefault(resourceId, 0L), includeContent, null);
    }

    ResourceVO uploaded(StudyResource resource) {
        return toVO(resource, null, 0L, false, null);
    }

    List<ResourceVO> recommendations(Long userId, String knowledgePoint, int limit) {
        String explicitPoint = optionalText(knowledgePoint, 100, "知识点");
        if (limit < 1 || limit > 12) throw new BusinessException("推荐数量应为1至12");
        boolean personalized = explicitPoint == null && userId != null && userId > 0;
        List<String> terms;
        if (explicitPoint != null) {
            terms = List.of(explicitPoint);
        } else if (personalized) {
            KnowledgeMasteryOverviewVO overview = masteryService.overview(userId, new KnowledgeMasteryQuery());
            List<KnowledgeMasteryItemVO> points = overview == null || overview.getWeakestPoints() == null
                    ? List.of() : overview.getWeakestPoints();
            terms = points.stream().filter(Objects::nonNull)
                    .filter(point -> Boolean.TRUE.equals(point.getAssessmentEligible()))
                    .filter(point -> point.getMasteryPercent() != null && point.getMasteryPercent() < 70)
                    .map(KnowledgeMasteryItemVO::getKnowledgePoint).filter(Objects::nonNull).map(String::strip)
                    .filter(point -> !point.isEmpty() && point.length() <= 100).distinct().limit(5).toList();
        } else {
            terms = List.of();
        }
        List<StudyResource> resources = resourceMapper.findRecommendations(terms, limit);
        if (resources.isEmpty() && !terms.isEmpty() && personalized) {
            resources = resourceMapper.findRecommendations(List.of(), limit);
            terms = List.of();
        }
        Map<Long, StudyResourceUser> links = visibleLinks(userId, resources);
        Map<Long, Long> counts = bookmarkCounts(resources);
        List<String> matchingTerms = terms;
        return resources.stream().map(resource -> {
            String matched = matchingTerms.stream().filter(term -> matches(resource, term)).findFirst().orElse(null);
            String reason = matched == null ? "精选资源" : (personalized ? "薄弱知识点：" : "知识点：") + matched;
            return toVO(resource, links.get(resource.getId()), counts.getOrDefault(resource.getId(), 0L), false, reason);
        }).toList();
    }

    PageVO<ResourceVO> queryPage(Long userId, ResourcePageQuery query, String status,
            String subject, boolean bookmarkedOnly, boolean admin) {
        long size = query.getSize();
        String effectiveKeyword = query.getKeyword();
        long total = resourceMapper.countPage(userId, status, effectiveKeyword, subject, bookmarkedOnly,
                query.getResourceKind(), query.getAccessMode());
        // 当用户搜索含「考研复习资料」等修饰词的长短语未命中时，自动尝试剥离修饰词后的核心主题词
        if (!admin && total == 0 && effectiveKeyword != null) {
            for (String candidate : extractFallbackSearchKeywords(effectiveKeyword)) {
                long candidateTotal = resourceMapper.countPage(userId, status, candidate, subject, bookmarkedOnly,
                        query.getResourceKind(), query.getAccessMode());
                if (candidateTotal > 0) {
                    effectiveKeyword = candidate;
                    total = candidateTotal;
                    break;
                }
            }
        }
        String sortBy = query.getSortBy();
        boolean useCustomSort = !admin && sortBy != null && !sortBy.isBlank() && !"DEFAULT".equalsIgnoreCase(sortBy);
        List<StudyResource> resources = useCustomSort
                ? resourceMapper.findPageSorted(userId, status, effectiveKeyword, subject,
                        bookmarkedOnly, (query.getCurrent() - 1) * size, size, false, query.getResourceKind(),
                        query.getAccessMode(), sortBy.toUpperCase(java.util.Locale.ROOT))
                : resourceMapper.findPage(userId, status, effectiveKeyword, subject,
                        bookmarkedOnly, (query.getCurrent() - 1) * size, size, admin, query.getResourceKind(), query.getAccessMode());
        Map<Long, StudyResourceUser> links = visibleLinks(userId, resources);
        Map<Long, Long> counts = bookmarkCounts(resources);
        return PageVO.<ResourceVO>builder().current(query.getCurrent()).size(size).total(total)
                .pages(total / size + (total % size == 0 ? 0 : 1))
                .records(resources.stream().map(resource -> toVO(resource, links.get(resource.getId()),
                        counts.getOrDefault(resource.getId(), 0L), false, null)).toList())
                .build();
    }

    private static List<String> extractFallbackSearchKeywords(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>();
        String stripped = stripSearchFillers(keyword);
        if (!stripped.isEmpty() && stripped.length() >= 2 && !stripped.equals(keyword)) {
            candidates.add(stripped);
        }
        for (String part : SEARCH_TOKEN_SPLIT.split(keyword)) {
            String cleaned = stripSearchFillers(part);
            if (!cleaned.isEmpty() && cleaned.length() >= 2 && !cleaned.equals(keyword)) {
                candidates.add(cleaned);
            }
        }
        return List.copyOf(candidates);
    }

    private static String stripSearchFillers(String raw) {
        if (raw == null) return "";
        String current = raw.strip();
        for (int i = 0; i < 4; i++) {
            String next = SEARCH_FILLER_PREFIX.matcher(current).replaceAll("").strip();
            next = SEARCH_FILLER_SUFFIX.matcher(next).replaceAll("").strip();
            if (next.equals(current)) break;
            current = next;
        }
        return current;
    }

    private Map<Long, StudyResourceUser> visibleLinks(Long userId, List<StudyResource> resources) {
        if (userId == null || userId < 1 || resources.isEmpty()) return Map.of();
        return userResourceMapper.findVisibleLinks(userId, resources.stream().map(StudyResource::getId).toList())
                .stream().filter(link -> userId.equals(link.getUserId()))
                .collect(Collectors.toMap(StudyResourceUser::getResourceId, Function.identity()));
    }

    private Map<Long, Long> bookmarkCounts(List<StudyResource> resources) {
        if (resources == null || resources.isEmpty()) return Map.of();
        List<Long> ids = resources.stream().map(StudyResource::getId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        List<ResourceBookmarkCount> rows = userResourceMapper.countBookmarkedByResourceIds(ids);
        if (rows == null || rows.isEmpty()) return Map.of();
        return rows.stream()
                .filter(row -> row != null && row.getResourceId() != null)
                .collect(Collectors.toMap(
                        ResourceBookmarkCount::getResourceId,
                        row -> row.getBookmarkCount() == null ? 0L : Math.max(0L, row.getBookmarkCount()),
                        Long::sum));
    }

    private ResourceVO toVO(StudyResource resource, StudyResourceUser link, long bookmarkCount, boolean detail, String reason) {
        long views = resource.getViewCount() == null ? 0L : Math.max(0L, resource.getViewCount());
        return ResourceVO.builder().id(resource.getId()).title(resource.getTitle()).summary(resource.getSummary())
                .subject(resource.getSubject()).knowledgePoints(splitPoints(resource.getKnowledgePoints()))
                .difficultyLevel(resource.getDifficultyLevel()).estimatedMinutes(resource.getEstimatedMinutes())
                .resourceType(resource.getResourceType()).sourceName(resource.getSourceName()).sourceUrl(resource.getSourceUrl())
                .resourceKind(resource.getResourceKind()).languageCode(resource.getLanguageCode())
                .accessMode(accessMode(resource)).isbn(resource.getIsbn()).publisher(resource.getPublisher())
                .educationLevel(resource.getEducationLevel()).publicationYear(resource.getPublicationYear())
                .coverageNote(resource.getCoverageNote()).downloadUrl(resource.getDownloadUrl()).coverUrl(resource.getCoverUrl())
                .documentUrl(resource.getDocumentUrl()).pageCount(resource.getPageCount())
                .contentLength(resolveContentLength(resource))
                .ocrStatus(resource.getOcrStatus() == null ? ResourcePublication.OCR_NOT_NEEDED : resource.getOcrStatus())
                .ocrMessage(resource.getOcrMessage())
                .author(resource.getAuthor()).licenseCode(resource.getLicenseCode()).licenseUrl(resource.getLicenseUrl())
                .licenseNote(resource.getLicenseNote()).status(resource.getStatus())
                .contentText(detail && "INTERNAL".equals(resource.getResourceType()) ? resource.getContentText() : null)
                .bookmarked(link != null && Boolean.TRUE.equals(link.getBookmarked()))
                .viewCount(views)
                .bookmarkCount(Math.max(0L, bookmarkCount))
                .materialId(link == null ? null : link.getMaterialId()).recommendationReason(reason).build();
    }

    private static boolean matches(StudyResource resource, String term) {
        String search = term.toLowerCase(Locale.ROOT);
        return (resource.getTitle() != null && resource.getTitle().toLowerCase(Locale.ROOT).contains(search))
                || (resource.getKnowledgePoints() != null && resource.getKnowledgePoints().toLowerCase(Locale.ROOT).contains(search));
    }

    static void validatePage(ResourcePageQuery query) {
        if (query == null || query.getCurrent() == null || query.getCurrent() < 1 || query.getCurrent() > 1000000
                || query.getSize() == null || query.getSize() < 1 || query.getSize() > 50 || query.getBookmarkedOnly() == null) {
            throw new BusinessException("分页参数不正确");
        }
        query.setKeyword(normalizeIsbnKeyword(optionalText(query.getKeyword(), 100, "关键词")));
        query.setSubject(optionalText(query.getSubject(), 100, "学科"));
        if (query.getResourceKind() != null) requireResourceKind(query.getResourceKind());
        if (query.getAccessMode() != null) requireAccessMode(query.getAccessMode());
    }

    private static String normalizeIsbnKeyword(String keyword) {
        if (keyword == null || !keyword.matches("[0-9\\s-]+")) return keyword;
        String compact = keyword.replaceAll("[\\s-]", "");
        return compact.matches("97[89][0-9]{10}") ? compact : keyword;
    }

    private static Integer resolveContentLength(StudyResource resource) {
        if (resource == null) return null;
        if (resource.getFullCharCount() != null && resource.getFullCharCount() > 0) {
            return resource.getFullCharCount();
        }
        if (resource.getContentLength() != null && resource.getContentLength() > 0) {
            return resource.getContentLength();
        }
        if (resource.getContentText() != null && !resource.getContentText().isEmpty()) {
            return resource.getContentText().length();
        }
        return null;
    }
}
