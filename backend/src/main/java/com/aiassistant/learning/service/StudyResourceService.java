package com.aiassistant.learning.service;

import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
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
     * 校验托管静态文件（book.pdf / full.txt / cover.*）的访问权限。
     *
     * <p>已发布资源允许匿名及普通用户访问；草稿或已下架资源仅允许管理员预览；
     * 无对应资源或无权访问时抛出 404，避免暴露未发布资源的存在。</p>
     *
     * @return true 表示该资源处于 PUBLISHED 公开状态（可启用公共缓存），false 表示管理员预览非公开资源（禁止公共缓存）
     */
    boolean verifyHostedFileAccess(Long userId, String slug);
}
