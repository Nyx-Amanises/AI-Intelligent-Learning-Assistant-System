package com.aiassistant.learning.vo.note;

import java.time.LocalDateTime;
import lombok.Data;

/** 目录只返回导航、排序与置顶操作所需字段，正文由详情接口按需读取。 */
@Data
public class NoteCatalogItemVO {
    private Long id;
    private Long notebookId;
    private String notebookName;
    private String title;
    private String sourceTitle;
    private Boolean favorite;
    private Integer version;
    private LocalDateTime updatedAt;
}
