package com.aiassistant.learning.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiassistant.learning.dto.checkin.DailyCheckinRequest;
import com.aiassistant.learning.entity.StudyCheckin;
import com.aiassistant.learning.mapper.StudyCheckinMapper;
import com.aiassistant.learning.vo.checkin.DailyCheckinOverviewVO;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class StudyCheckinServiceImplTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-08T09:00:00Z"), ZONE);

    private final StudyCheckinMapper mapper = mock(StudyCheckinMapper.class);
    private final StudyCheckinServiceImpl service = new StudyCheckinServiceImpl(mapper, FIXED_CLOCK);
    private final List<StudyCheckin> stored = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stored.clear();
        when(mapper.selectList(any())).thenAnswer(inv -> List.copyOf(stored));
        when(mapper.selectOne(any())).thenAnswer(inv ->
                stored.stream().filter(r -> LocalDate.of(2026, 12, 8).equals(r.getCheckinDate())).findFirst().orElse(null));
        when(mapper.insert(any(StudyCheckin.class))).thenAnswer(inv -> {
            StudyCheckin record = inv.getArgument(0);
            record.setId((long) (stored.size() + 1));
            stored.add(record);
            return 1;
        });
        when(mapper.updateById(any(StudyCheckin.class))).thenReturn(1);
    }

    @Test
    void computesStreakAndUpdatesTodayIdempotently() {
        stored.add(record(LocalDate.of(2026, 12, 5), "复习"));
        stored.add(record(LocalDate.of(2026, 12, 6), "专注"));
        stored.add(record(LocalDate.of(2026, 12, 7), "刷题"));

        DailyCheckinOverviewVO before = service.getOverview(7L);
        assertFalse(before.isCheckedInToday());
        assertEquals(3, before.getCurrentStreak());
        assertEquals(3, before.getLongestStreak());
        assertEquals(3, before.getTotalDays());
        assertEquals(14, before.getRecentDays().size());
        assertEquals(3, before.getCheckinDays().size());
        assertEquals(LocalDate.of(2026, 12, 5), before.getCheckinDays().get(0).getDate());

        DailyCheckinRequest req = new DailyCheckinRequest();
        req.setMoodTag("专注");
        req.setStudyNote("完成 Python 第 3 章并整理笔记");
        DailyCheckinOverviewVO after = service.checkInToday(7L, req);

        assertTrue(after.isCheckedInToday());
        assertEquals(4, after.getCurrentStreak());
        assertEquals(4, after.getLongestStreak());
        assertEquals(4, after.getTotalDays());
        assertEquals("完成 Python 第 3 章并整理笔记", after.getTodayStudyNote());

        DailyCheckinRequest update = new DailyCheckinRequest();
        update.setMoodTag("复盘");
        update.setStudyNote("追加 10 道练习题");
        DailyCheckinOverviewVO updated = service.checkInToday(7L, update);

        assertEquals(4, updated.getTotalDays());
        assertEquals("复盘", updated.getTodayMoodTag());
        assertEquals("追加 10 道练习题", updated.getTodayStudyNote());
        verify(mapper, times(1)).insert(any(StudyCheckin.class));
        verify(mapper, times(1)).updateById(any(StudyCheckin.class));
    }

    private StudyCheckin record(LocalDate date, String mood) {
        StudyCheckin item = new StudyCheckin();
        item.setUserId(7L);
        item.setCheckinDate(date);
        item.setMoodTag(mood);
        return item;
    }
}
