package com.aiassistant.learning.service;

import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUpdateRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUploadRequest;
import com.aiassistant.learning.dto.resource.ResourceAdminPageQuery;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.dto.resource.ResourceStatusRequest;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.AdminResourceAutofillVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

public interface StudyResourceService {
    PageVO<ResourceVO> page(Long userId, ResourcePageQuery query);
    ResourceVO detail(Long userId, Long resourceId);
    ResourceVO detail(Long userId, Long resourceId, boolean includeContent);

    default ResourceVO detail(Long userId, Long resourceId, boolean includeContent, boolean recordView) {
        return detail(userId, resourceId, includeContent);
    }
    void bookmark(Long userId, Long resourceId, boolean bookmarked);
    Long importMaterial(Long userId, Long resourceId);
    List<ResourceVO> recommendations(Long userId, String knowledgePoint, int limit);
    PageVO<ResourceVO> adminPage(Long userId, ResourceAdminPageQuery query);
    ResourceVO adminDetail(Long userId, Long resourceId);
    void updateStatus(Long userId, Long resourceId, ResourceStatusRequest request);
    ResourceVO adminUpload(Long userId, AdminResourceUploadRequest request, MultipartFile file, MultipartFile coverFile);

    /**
     * 管理员上传书籍前调用已配置的 Chat AI 提取并补全编目信息（书名、学科、作者、出版社、知识点、简介等）。
     */
    AdminResourceAutofillVO adminAutofill(Long userId, AdminResourceAutofillRequest request);

    /**
     * 管理员对已上传的公共资源库书籍/资料调用已配置的 Chat AI 重新识别并补全编目信息。
     */
    AdminResourceAutofillVO adminAutofillById(Long userId, Long resourceId, AdminResourceAutofillRequest overrides);

    /**
     * 管理员对指定托管 PDF 书籍手动触发或重试后台本地 OCR（生成双层可搜索 PDF 并更新全文）。
     */
    ResourceVO triggerAdminOcr(Long userId, Long resourceId);

    /**
     * 管理员修改公共学习资料库中指定资源的基础编目信息（书名、学科、类别、作者、出版社、年份、ISBN、知识点、简介、难度等）。
     */
    ResourceVO updateAdminResource(Long userId, Long resourceId, AdminResourceUpdateRequest request);

    /**
     * 管理员永久删除公共学习资料库中的指定资源（同步清理收藏记录、共享索引元数据与站内托管文件，不删除用户已导入的个人副本）。
     */
    void deleteAdminResource(Long userId, Long resourceId);

    /**
     * 管理员清除指定公共资源的共享习题集提取缓存模板（下次用户提取原题时将重新调用模型提取）。
     *
     * @return 被清除的缓存模板数量
     */
    default int clearQuestionTemplateCache(Long userId, Long resourceId) {
        return 0;
    }

    /**
     * 应用启动时回收上次进程遗留的 PENDING / PROCESSING OCR 任务状态。
     */
    int recoverInterruptedOcrTasks();

    /**
     * 校验托管静态文件（book.pdf / full.txt / cover.*）的访问权限。
     *
     * <p>已发布资源允许匿名及普通用户访问；草稿或已下架资源仅允许管理员预览；
     * 无对应资源或无权访问时抛出 404，避免暴露未发布资源的存在。</p>
     *
     * @return true 表示该资源处于 PUBLISHED 公开状态（可启用公共缓存），false 表示管理员预览非公开资源（禁止公共缓存）
     */
    boolean verifyHostedFileAccess(Long userId, String slug);
}
