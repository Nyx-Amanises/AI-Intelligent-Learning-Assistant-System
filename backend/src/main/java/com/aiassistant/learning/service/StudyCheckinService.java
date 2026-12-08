package com.aiassistant.learning.service;

import com.aiassistant.learning.dto.checkin.DailyCheckinRequest;
import com.aiassistant.learning.vo.checkin.DailyCheckinOverviewVO;

/**
 * 每日学习打卡服务。
 */
public interface StudyCheckinService {

    DailyCheckinOverviewVO getOverview(Long userId);

    DailyCheckinOverviewVO checkInToday(Long userId, DailyCheckinRequest request);
}
