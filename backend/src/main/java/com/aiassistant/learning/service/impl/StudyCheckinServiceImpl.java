package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.dto.checkin.DailyCheckinRequest;
import com.aiassistant.learning.entity.StudyCheckin;
import com.aiassistant.learning.mapper.StudyCheckinMapper;
import com.aiassistant.learning.service.StudyCheckinService;
import com.aiassistant.learning.vo.checkin.DailyCheckinDayVO;
import com.aiassistant.learning.vo.checkin.DailyCheckinOverviewVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 每日学习打卡服务实现。
 */
@Service
public class StudyCheckinServiceImpl implements StudyCheckinService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int RECENT_DAYS_COUNT = 14;
    private static final String DEFAULT_MOOD = "专注";

    private final StudyCheckinMapper checkinMapper;
    private final Clock clock;

    @Autowired
    public StudyCheckinServiceImpl(StudyCheckinMapper checkinMapper) {
        this(checkinMapper, Clock.system(DEFAULT_ZONE));
    }

    StudyCheckinServiceImpl(StudyCheckinMapper checkinMapper, Clock clock) {
        this.checkinMapper = checkinMapper;
        this.clock = clock;
    }

    @Override
    public DailyCheckinOverviewVO getOverview(Long userId) {
        requireUser(userId);
        return buildOverview(userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DailyCheckinOverviewVO checkInToday(Long userId, DailyCheckinRequest request) {
        requireUser(userId);
        LocalDate today = LocalDate.now(clock);
        String moodTag = normalizeMoodTag(request == null ? null : request.getMoodTag());
        String studyNote = normalizeNote(request == null ? null : request.getStudyNote());

        StudyCheckin existing = findByUserAndDate(userId, today);
        if (existing != null) {
            existing.setMoodTag(moodTag);
            existing.setStudyNote(studyNote);
            existing.setUpdatedAt(LocalDateTime.now(clock));
            checkinMapper.updateById(existing);
            return buildOverview(userId);
        }

        StudyCheckin record = new StudyCheckin();
        record.setUserId(userId);
        record.setCheckinDate(today);
        record.setMoodTag(moodTag);
        record.setStudyNote(studyNote);
        LocalDateTime now = LocalDateTime.now(clock);
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        try {
            checkinMapper.insert(record);
        } catch (DuplicateKeyException duplicate) {
            StudyCheckin concurrent = findByUserAndDate(userId, today);
            if (concurrent != null) {
                concurrent.setMoodTag(moodTag);
                concurrent.setStudyNote(studyNote);
                concurrent.setUpdatedAt(LocalDateTime.now(clock));
                checkinMapper.updateById(concurrent);
            }
        }
        return buildOverview(userId);
    }

    private DailyCheckinOverviewVO buildOverview(Long userId) {
        LocalDate today = LocalDate.now(clock);
        List<StudyCheckin> records = checkinMapper.selectList(new LambdaQueryWrapper<StudyCheckin>()
                .eq(StudyCheckin::getUserId, userId)
                .orderByAsc(StudyCheckin::getCheckinDate));

        Map<LocalDate, StudyCheckin> byDate = new HashMap<>();
        Set<LocalDate> dateSet = new HashSet<>();
        for (StudyCheckin item : records) {
            if (item != null && item.getCheckinDate() != null) {
                byDate.put(item.getCheckinDate(), item);
                dateSet.add(item.getCheckinDate());
            }
        }

        StudyCheckin todayRecord = byDate.get(today);
        boolean checkedInToday = todayRecord != null;
        int currentStreak = computeCurrentStreak(dateSet, today);
        int longestStreak = computeLongestStreak(records);

        List<DailyCheckinDayVO> recentDays = new ArrayList<>(RECENT_DAYS_COUNT);
        LocalDate start = today.minusDays(RECENT_DAYS_COUNT - 1L);
        for (int i = 0; i < RECENT_DAYS_COUNT; i++) {
            LocalDate day = start.plusDays(i);
            StudyCheckin hit = byDate.get(day);
            recentDays.add(DailyCheckinDayVO.builder()
                    .date(day)
                    .checkedIn(hit != null)
                    .today(day.equals(today))
                    .moodTag(hit == null ? null : hit.getMoodTag())
                    .studyNote(hit == null ? null : hit.getStudyNote())
                    .build());
        }

        List<DailyCheckinDayVO> checkinDays = new ArrayList<>(byDate.size());
        Set<LocalDate> seen = new HashSet<>();
        for (StudyCheckin item : records) {
            if (item == null || item.getCheckinDate() == null || !seen.add(item.getCheckinDate())) {
                continue;
            }
            checkinDays.add(DailyCheckinDayVO.builder()
                    .date(item.getCheckinDate())
                    .checkedIn(true)
                    .today(item.getCheckinDate().equals(today))
                    .moodTag(item.getMoodTag())
                    .studyNote(item.getStudyNote())
                    .build());
        }

        return DailyCheckinOverviewVO.builder()
                .today(today)
                .checkedInToday(checkedInToday)
                .todayCheckinTime(todayRecord == null ? null : todayRecord.getCreatedAt())
                .todayMoodTag(todayRecord == null ? null : todayRecord.getMoodTag())
                .todayStudyNote(todayRecord == null ? null : todayRecord.getStudyNote())
                .currentStreak(currentStreak)
                .longestStreak(longestStreak)
                .totalDays(dateSet.size())
                .milestoneLabel(resolveMilestone(currentStreak, dateSet.size()))
                .recentDays(recentDays)
                .checkinDays(checkinDays)
                .build();
    }

    static int computeCurrentStreak(Set<LocalDate> dates, LocalDate today) {
        if (dates == null || dates.isEmpty()) {
            return 0;
        }
        LocalDate cursor = dates.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (dates.contains(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    static int computeLongestStreak(List<StudyCheckin> sortedRecords) {
        if (sortedRecords == null || sortedRecords.isEmpty()) {
            return 0;
        }
        int best = 0;
        int current = 0;
        LocalDate prev = null;
        for (StudyCheckin item : sortedRecords) {
            LocalDate date = item == null ? null : item.getCheckinDate();
            if (date == null || date.equals(prev)) {
                continue;
            }
            if (prev != null && prev.plusDays(1).equals(date)) {
                current++;
            } else {
                current = 1;
            }
            if (current > best) {
                best = current;
            }
            prev = date;
        }
        return best;
    }

    private static String resolveMilestone(int currentStreak, int totalDays) {
        if (currentStreak >= 30) return "百炼成钢 · 连续 30 天+";
        if (currentStreak >= 14) return "学习达人 · 连续 14 天+";
        if (currentStreak >= 7) return "持之以恒 · 连续 7 天+";
        if (currentStreak >= 3) return "渐入佳境 · 连续 3 天+";
        if (totalDays >= 1) return "初启新程";
        return "开启你的第一次打卡";
    }

    private StudyCheckin findByUserAndDate(Long userId, LocalDate date) {
        return checkinMapper.selectOne(new LambdaQueryWrapper<StudyCheckin>()
                .eq(StudyCheckin::getUserId, userId)
                .eq(StudyCheckin::getCheckinDate, date)
                .last("limit 1"));
    }

    private static void requireUser(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "请先登录");
        }
    }

    private static String normalizeMoodTag(String raw) {
        if (!StringUtils.hasText(raw)) {
            return DEFAULT_MOOD;
        }
        String trimmed = raw.trim();
        return trimmed.length() <= 32 ? trimmed : trimmed.substring(0, 32);
    }

    private static String normalizeNote(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.length() <= 200 ? trimmed : trimmed.substring(0, 200);
    }
}
