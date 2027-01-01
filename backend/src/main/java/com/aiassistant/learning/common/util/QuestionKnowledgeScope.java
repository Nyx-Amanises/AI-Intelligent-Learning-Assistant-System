package com.aiassistant.learning.common.util;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.entity.MaterialSegment;
import com.aiassistant.learning.vo.question.QuestionScopeMetadataVO;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/** 知识点、章节与页码范围的校验、候选整理和资料依据选择，不依赖外部模型或向量服务。 */
public final class QuestionKnowledgeScope {
    public static final int MAX_POINTS = 5;
    public static final int MAX_POINT_LENGTH = 80;
    public static final int MAX_CHAPTERS = 5;
    public static final int MAX_CHAPTER_LENGTH = 120;
    public static final int MAX_CANDIDATES = 100;
    private static final int MAX_EXCERPT_LENGTH = 2200;
    private static final Pattern LOCATION = Pattern.compile("^(?:第\\s*\\d+\\s*[页段]\\s*[·|｜:：-]?\\s*)+");
    private static final Pattern HEADING = Pattern.compile("^(?:#{1,6}\\s+|\\d+(?:\\.\\d+)*[.、．\\s]+|[一二三四五六七八九十]+[、．.])(.+)$");
    private static final Pattern MAJOR_CHAPTER = Pattern.compile(
            "^(?:第[一二三四五六七八九十百千0-9]+[章节部分篇]|(?i)(?:chapter|part|unit|section)\\s+\\d+|\\d+(?:\\.\\d+)?[、.．\\s]+|[一二三四五六七八九十]+[、．.]|#{1,3}\\s+).+$");
    private static final Pattern TOC_DOTS = Pattern.compile("(\\.{3,}|…{2,}|·{4,})\\s*\\d+\\s*$");

    private QuestionKnowledgeScope() { }

    /** 空数组表示整份资料；拒绝无效标签，避免悄悄退回全范围。 */
    public static List<String> normalize(List<String> requested, int questionCount) {
        if (requested == null || requested.isEmpty()) return List.of();
        if (requested.size() > MAX_POINTS) throw new BusinessException("每次最多选择5个知识点");
        Map<String, String> unique = new LinkedHashMap<>();
        for (String value : requested) {
            String point = clean(value);
            if (!StringUtils.hasText(point)) throw new BusinessException("知识点不能为空");
            if (point.length() > MAX_POINT_LENGTH) throw new BusinessException("单个知识点不能超过80个字符");
            if (!point.codePoints().anyMatch(Character::isLetterOrDigit)) {
                throw new BusinessException("请输入有效的知识点名称");
            }
            unique.putIfAbsent(key(point), point);
        }
        if (unique.size() > questionCount) throw new BusinessException("题目数量不能少于所选知识点数量");
        return List.copyOf(unique.values());
    }

    /** 校验并归一化章节范围。 */
    public static List<String> normalizeChapters(List<String> requested) {
        if (requested == null || requested.isEmpty()) return List.of();
        if (requested.size() > MAX_CHAPTERS) throw new BusinessException("每次最多选择5个章节");
        Map<String, String> unique = new LinkedHashMap<>();
        for (String value : requested) {
            String chapter = clean(value);
            if (!StringUtils.hasText(chapter)) throw new BusinessException("章节名称不能为空");
            if (chapter.length() > MAX_CHAPTER_LENGTH) throw new BusinessException("单个章节名称不能超过120个字符");
            unique.putIfAbsent(key(chapter), chapter);
        }
        return List.copyOf(unique.values());
    }

    /** 校验页码区间。 */
    public static void validatePageRange(Integer startPage, Integer endPage) {
        if (startPage != null && startPage < 1) {
            throw new BusinessException("起始页码不能小于1");
        }
        if (endPage != null && endPage < 1) {
            throw new BusinessException("结束页码不能小于1");
        }
        if (startPage != null && endPage != null && startPage > endPage) {
            throw new BusinessException("起始页码不能大于结束页码");
        }
    }

    /** 元数据和出题筛选共用同一个可读页判定。 */
    public static boolean hasReadablePage(MaterialSegment segment) {
        return segment != null && segment.getPageNo() != null && segment.getPageNo() > 0
                && StringUtils.hasText(segment.getContentText());
    }

    /** 按页码范围和章节标题过滤资料分段池。 */
    public static List<MaterialSegment> filterSegmentsByScope(
            List<MaterialSegment> segments,
            Integer startPage,
            Integer endPage,
            List<String> chapters
    ) {
        validatePageRange(startPage, endPage);
        if (segments == null || segments.isEmpty()) {
            if (startPage != null || endPage != null) {
                throw new BusinessException("当前资料不包含页码信息，无法按页码范围出题");
            }
            return List.of();
        }
        List<MaterialSegment> filtered = segments;
        if (startPage != null || endPage != null) {
            boolean hasAnyPageNo = segments.stream().anyMatch(QuestionKnowledgeScope::hasReadablePage);
            if (!hasAnyPageNo) {
                throw new BusinessException("当前资料不包含页码信息，无法按页码范围出题");
            }
            int minPage = startPage == null ? 1 : startPage;
            int maxPage = endPage == null ? Integer.MAX_VALUE : endPage;
            filtered = filtered.stream()
                    .filter(seg -> hasReadablePage(seg)
                            && seg.getPageNo() >= minPage && seg.getPageNo() <= maxPage)
                    .toList();
            if (filtered.isEmpty()) {
                throw new BusinessException("所选页码范围内没有可用的资料内容，请调整起止页码");
            }
        }
        if (chapters != null && !chapters.isEmpty()) {
            List<String> chapterKeys = chapters.stream().map(QuestionKnowledgeScope::key).toList();
            filtered = filtered.stream()
                    .filter(seg -> seg != null && matchesAnyChapter(seg, chapterKeys))
                    .toList();
            if (filtered.isEmpty()) {
                throw new BusinessException("所选章节范围内没有可用的资料内容，请重新选择章节");
            }
        }
        return filtered;
    }

    private static boolean matchesAnyChapter(MaterialSegment segment, List<String> chapterKeys) {
        String strippedTitle = key(stripLocationPrefix(segment.getSectionTitle()));
        String rawTitle = key(segment.getSectionTitle());
        for (String chapterKey : chapterKeys) {
            if (!StringUtils.hasText(chapterKey)) continue;
            if (strippedTitle.equals(chapterKey) || rawTitle.contains(chapterKey) || strippedTitle.contains(chapterKey)) {
                return true;
            }
        }
        return false;
    }

    /** 从资料分段中聚类提取章节目录及页码起止范围，供长资料按章出题。 */
    public static List<QuestionScopeMetadataVO.ChapterScopeVO> extractChapters(List<MaterialSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        Map<String, ChapterAccumulator> majorChapters = new LinkedHashMap<>();
        Map<String, ChapterAccumulator> fallbackChapters = new LinkedHashMap<>();
        for (MaterialSegment segment : segments) {
            if (segment == null || !StringUtils.hasText(segment.getContentText())) continue;
            String title = clean(stripLocationPrefix(segment.getSectionTitle()));
            if (title.length() < 2 || title.length() > MAX_CHAPTER_LENGTH || looksLikeLowValueTitle(title)) {
                continue;
            }
            String normalizedKey = key(title);
            if (MAJOR_CHAPTER.matcher(title).matches()) {
                majorChapters.computeIfAbsent(normalizedKey, k -> new ChapterAccumulator(title)).add(segment.getPageNo());
            }
            fallbackChapters.computeIfAbsent(normalizedKey, k -> new ChapterAccumulator(title)).add(segment.getPageNo());
        }
        Map<String, ChapterAccumulator> chosen = majorChapters.size() >= 2 ? majorChapters : fallbackChapters;
        List<QuestionScopeMetadataVO.ChapterScopeVO> all = chosen.values().stream()
                .map(ChapterAccumulator::toVo)
                .toList();
        if (all.size() <= 80) {
            return all;
        }
        // 超长资料目录项过多时按全书顺序均匀保留 80 个章节，避免后半本书被截断。
        return sampleUniformly(all, 80);
    }

    /**
     * 全书扫描提取知识点候选，不把整段正文当知识点。
     * 超长资料若候选超过 100 个，按全书位置均匀分层抽样，避免只保留前几十页。
     */
    public static List<String> candidates(List<MaterialSegment> segments) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (MaterialSegment segment : segments) {
            if (segment == null || !StringUtils.hasText(segment.getContentText())) continue;
            addCandidate(result, stripLocationPrefix(segment.getSectionTitle()));
            if (StringUtils.hasText(segment.getKeywords())) {
                for (String keyword : segment.getKeywords().split("[,，、;；\\n]")) {
                    if (find(segment.getContentText(), keyword) != null) addCandidate(result, keyword);
                }
            }
            segment.getContentText().lines().limit(80).forEach(line -> {
                Matcher matcher = HEADING.matcher(line.strip());
                if (matcher.matches()) addCandidate(result, matcher.group(1));
            });
        }
        List<String> all = new ArrayList<>(result.values());
        if (all.size() <= MAX_CANDIDATES) {
            return List.copyOf(all);
        }
        return sampleUniformly(all, MAX_CANDIDATES);
    }

    /** 按原始顺序均匀抽样，保留首尾及全书各区段代表项。 */
    public static <T> List<T> sampleUniformly(List<T> items, int limit) {
        if (items == null || items.size() <= limit || limit <= 0) {
            return items == null ? List.of() : List.copyOf(items);
        }
        List<T> sampled = new ArrayList<>(limit);
        double step = (double) (items.size() - 1) / Math.max(1, limit - 1);
        int lastIndex = -1;
        for (int i = 0; i < limit; i++) {
            int idx = (int) Math.round(i * step);
            if (idx <= lastIndex) {
                idx = Math.min(items.size() - 1, lastIndex + 1);
            }
            sampled.add(items.get(idx));
            lastIndex = idx;
            if (lastIndex >= items.size() - 1) {
                break;
            }
        }
        return List.copyOf(sampled);
    }

    private static void addCandidate(Map<String, String> result, String candidate) {
        String point = clean(candidate);
        if (point.length() < 2 || point.length() > MAX_POINT_LENGTH || point.matches(".*[{};；=].*")) return;
        if (!point.codePoints().anyMatch(Character::isLetterOrDigit)) return;
        if (looksLikeLowValueTitle(point)) return;
        result.putIfAbsent(key(point), point);
    }

    /** 每个知识点保留一个独立证据摘录，长资料截取命中位置，避免后面的考点被截掉。 */
    public static List<MaterialSegment> selectSegments(List<MaterialSegment> segments, List<String> points) {
        return selectSegments(segments, points, 1);
    }

    /**
     * 为每个知识点选择最多 {@code maxPerPoint} 个高价值非相邻证据摘录，
     * 优先选择正文详述段并降权目录/短提及段。
     */
    public static List<MaterialSegment> selectSegments(List<MaterialSegment> segments, List<String> points, int maxPerPoint) {
        if (points == null || points.isEmpty()) return List.of();
        int limitPerPoint = Math.max(1, Math.min(3, maxPerPoint));
        List<SearchableSegment> searchable = segments.stream()
                .filter(segment -> segment != null && StringUtils.hasText(segment.getContentText()))
                .map(segment -> new SearchableSegment(
                        segment,
                        key(segment.getSectionTitle()),
                        searchText(segment.getContentText()),
                        looksLikeTocSegment(segment)))
                .toList();
        List<MaterialSegment> selected = new ArrayList<>();
        for (String point : points) {
            String expected = key(point);
            List<ScoredMatch> matches = new ArrayList<>();
            for (int index = 0; index < searchable.size(); index++) {
                SearchableSegment candidate = searchable.get(index);
                boolean titleMatch = candidate.title().contains(expected);
                Match match = candidate.content().find(expected);
                boolean textMatch = match != null;
                if (!titleMatch && !textMatch) continue;

                double score = (titleMatch ? 2.0 : 0.0) + (textMatch ? 1.0 : 0.0);
                // 多次出现或正文充实加分，目录页降权，避免几百页教材只命中目录行。
                if (textMatch) {
                    int occurrences = candidate.content().countOccurrences(expected, 5);
                    score += Math.min(0.6, Math.max(0, occurrences - 1) * 0.2);
                    int length = candidate.segment().getContentText().length();
                    if (length >= 120) {
                        score += 0.25;
                    }
                }
                if (candidate.tocLike()) {
                    score -= 1.8;
                }
                matches.add(new ScoredMatch(candidate.segment(), match, score, index));
            }
            if (matches.isEmpty()) {
                throw new BusinessException("资料中未找到知识点“" + point + "”的依据，请使用资料中的名称或更换资料");
            }
            matches.sort(Comparator.comparingDouble(ScoredMatch::score).reversed()
                    .thenComparingInt(ScoredMatch::originalIndex));

            List<MaterialSegment> chosenForPoint = new ArrayList<>();
            for (ScoredMatch scored : matches) {
                if (chosenForPoint.size() >= limitPerPoint) break;
                if (!chosenForPoint.isEmpty() && isNearAny(scored.segment(), chosenForPoint)) {
                    continue;
                }
                chosenForPoint.add(scored.segment());
                selected.add(buildExcerpt(scored.segment(), point, scored.match()));
            }
        }
        return List.copyOf(selected);
    }

    private static boolean isNearAny(MaterialSegment candidate, List<MaterialSegment> existingList) {
        for (MaterialSegment existing : existingList) {
            if (existing.getId() != null && existing.getId().equals(candidate.getId())) {
                return true;
            }
            if (existing.getSegmentNo() != null && candidate.getSegmentNo() != null
                    && Math.abs(existing.getSegmentNo() - candidate.getSegmentNo()) <= 1) {
                return true;
            }
        }
        return false;
    }

    private static MaterialSegment buildExcerpt(MaterialSegment best, String point, Match match) {
        MaterialSegment excerpt = new MaterialSegment();
        excerpt.setId(best.getId());
        excerpt.setMaterialId(best.getMaterialId());
        excerpt.setSegmentNo(best.getSegmentNo());
        excerpt.setPageNo(best.getPageNo());
        excerpt.setSectionTitle(best.getSectionTitle());
        excerpt.setKeywords(point);
        String content = best.getContentText();
        int start = match == null ? 0 : Math.max(0, match.start() - 500);
        int end = Math.min(content.length(), start + MAX_EXCERPT_LENGTH);
        if (match != null && match.end() > end) {
            start = Math.max(0, match.end() - MAX_EXCERPT_LENGTH);
            end = Math.min(content.length(), start + MAX_EXCERPT_LENGTH);
        }
        excerpt.setContentText((start > 0 ? "…" : "") + content.substring(start, end) + (end < content.length() ? "…" : ""));
        return excerpt;
    }

    public static String stripLocationPrefix(String sectionTitle) {
        return LOCATION.matcher(clean(sectionTitle)).replaceFirst("").trim();
    }

    private static boolean looksLikeLowValueTitle(String title) {
        String lower = title.toLowerCase(Locale.ROOT);
        return lower.equals("目录") || lower.equals("contents") || lower.equals("table of contents")
                || lower.equals("索引") || lower.equals("index") || lower.equals("版权声明")
                || lower.equals("参考文献") || lower.equals("references") || lower.startsWith("http://")
                || lower.startsWith("https://");
    }

    private static boolean looksLikeTocSegment(MaterialSegment segment) {
        String title = stripLocationPrefix(segment.getSectionTitle()).toLowerCase(Locale.ROOT);
        if (title.contains("目录") || title.contains("contents") || title.equals("索引")) {
            return true;
        }
        String content = segment.getContentText();
        if (!StringUtils.hasText(content)) return false;
        long tocLines = content.lines().limit(30)
                .filter(line -> TOC_DOTS.matcher(line.strip()).find())
                .count();
        return tocLines >= 3;
    }

    /** 标签匹配忽略空白及大小写，但保留 C++、C# 等名称中的标点。 */
    private static Match find(String source, String point) {
        if (!StringUtils.hasText(source) || !StringUtils.hasText(point)) return null;
        return searchText(source).find(key(point));
    }

    private static SearchText searchText(String source) {
        StringBuilder compact = new StringBuilder();
        List<Integer> positions = new ArrayList<>();
        for (int index = 0; index < source.length(); index++) {
            char character = source.charAt(index);
            if (Character.isWhitespace(character) || Character.isSpaceChar(character)) continue;
            String part = Normalizer.normalize(String.valueOf(character), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
            for (int count = 0; count < part.length(); count++) {
                if (!Character.isWhitespace(part.charAt(count)) && !Character.isSpaceChar(part.charAt(count))) {
                    compact.append(part.charAt(count));
                    positions.add(index);
                }
            }
        }
        return new SearchText(compact.toString(), positions);
    }

    private static String clean(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFKC).strip().replaceAll("\\s+", " ");
    }

    private static String key(String value) {
        return clean(value).replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private static final class ChapterAccumulator {
        private final String title;
        private Integer startPage;
        private Integer endPage;
        private int segmentCount;

        private ChapterAccumulator(String title) {
            this.title = title;
        }

        private void add(Integer pageNo) {
            segmentCount++;
            if (pageNo != null) {
                if (startPage == null || pageNo < startPage) startPage = pageNo;
                if (endPage == null || pageNo > endPage) endPage = pageNo;
            }
        }

        private QuestionScopeMetadataVO.ChapterScopeVO toVo() {
            return QuestionScopeMetadataVO.ChapterScopeVO.builder()
                    .title(title)
                    .startPage(startPage)
                    .endPage(endPage)
                    .segmentCount(segmentCount)
                    .build();
        }
    }

    private record Match(int start, int end) { }

    private record SearchableSegment(MaterialSegment segment, String title, SearchText content, boolean tocLike) { }

    private record ScoredMatch(MaterialSegment segment, Match match, double score, int originalIndex) { }

    private record SearchText(String compact, List<Integer> positions) {
        private Match find(String expected) {
            int found = compact.indexOf(expected);
            if (found < 0 || expected.isEmpty()) return null;
            return new Match(positions.get(found), positions.get(found + expected.length() - 1) + 1);
        }

        private int countOccurrences(String expected, int maxCount) {
            if (expected.isEmpty()) return 0;
            int count = 0;
            int from = 0;
            while (count < maxCount && (from = compact.indexOf(expected, from)) >= 0) {
                count++;
                from += expected.length();
            }
            return count;
        }
    }
}
