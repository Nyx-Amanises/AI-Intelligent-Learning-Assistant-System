package com.aiassistant.learning.service;

import com.aiassistant.learning.vo.ai.AiUsageLogVO;
import com.aiassistant.learning.vo.ai.AiUsageOverviewVO;
import com.aiassistant.learning.vo.ai.AiUserUsageVO;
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

    default PageVO<AiUsageLogVO> pageLogs(
            long current,
            long size,
            Integer days,
            String startDate,
            String endDate,
            String modelName,
            String bizScene,
            String callType,
            String status,
            String keyword,
            Long userId
    ) {
        return pageLogs(current, size, days, startDate, endDate, modelName, bizScene, callType, status, keyword);
    }

    /**
     * 按用户维度聚合指定时间窗内的 AI 调用次数、Token 消耗与预估费用（仅管理员可用）。
     */
    PageVO<AiUserUsageVO> pageUserUsage(
            long current,
            long size,
            Integer days,
            String startDate,
            String endDate,
            String modelName,
            String bizScene,
            String callType,
            String status,
            String keyword,
            String sortBy
    );
}
