package com.aiassistant.learning.service;

import com.aiassistant.learning.vo.ai.AiUsageLogVO;
import com.aiassistant.learning.vo.ai.AiUsageOverviewVO;
import com.aiassistant.learning.vo.page.PageVO;

/**
 * 全站 AI 调用用量统计与日志查询服务（仅管理员可用）。
 */
public interface AiUsageAnalyticsService {

    AiUsageOverviewVO getOverview(
            Integer days,
            String startDate,
            String endDate,
            String modelName,
            String bizScene,
            String callType,
            String status
    );

    PageVO<AiUsageLogVO> pageLogs(
            long current,
            long size,
            Integer days,
            String startDate,
            String endDate,
            String modelName,
            String bizScene,
            String callType,
            String status,
            String keyword
    );
}
