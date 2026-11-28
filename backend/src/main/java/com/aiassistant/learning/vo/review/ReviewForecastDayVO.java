package com.aiassistant.learning.vo.review;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 未来每日复习预测点。
 */
@Data
@AllArgsConstructor
public class ReviewForecastDayVO {
    private String date;
    private Long count;
}
