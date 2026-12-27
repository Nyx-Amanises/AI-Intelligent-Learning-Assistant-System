package com.aiassistant.learning.service;

import com.aiassistant.learning.common.util.MaterialFileParser.ParsedFile;
import com.aiassistant.learning.dto.material.MaterialCreateRequest;
import com.aiassistant.learning.dto.material.MaterialPageQuery;
import com.aiassistant.learning.dto.material.MaterialParseRequest;
import com.aiassistant.learning.dto.material.MaterialUpdateRequest;
import com.aiassistant.learning.dto.material.MaterialUrlImportRequest;
import com.aiassistant.learning.entity.StudyMaterial;
import com.aiassistant.learning.vo.material.MaterialPageVO;
import com.aiassistant.learning.vo.material.MaterialDetailVO;
import com.aiassistant.learning.vo.page.PageVO;
import com.baomidou.mybatisplus.extension.service.IService;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

/**
 * 学习资料业务接口。
 *
 * <p>学习资料是系统中很多功能的基础：资料上传后可以解析成片段，
 * 再用于摘要生成、题目生成、RAG 检索和学习分析。</p>
 */
public interface StudyMaterialService extends IService<StudyMaterial> {

    /**
     * 手动创建文本资料。
     *
     * @param userId 当前登录用户 ID
     * @param request 文本资料请求参数
     * @return 新资料 ID
     */
    Long createTextMaterial(Long userId, MaterialCreateRequest request);

    /** 仅更新仍绑定原资源、未被重新分块的历史副本，保持资料 ID 和用户元数据。 */
    void refreshImportedPdf(Long userId, Long materialId, Long resourceId, String expectedHash, ParsedFile pdf);

    /**
     * 上传文件资料。
     *
     * @param userId 当前登录用户 ID
     * @param file 前端上传的文件
     * @return 新资料 ID
     */
    Long uploadMaterial(Long userId, MultipartFile file);

    record ParseStatus(String parseStatus, String parseErrorMessage) {}

    ParseStatus getParseStatus(Long userId, Long materialId);

    /**
     * 通过公开网页 URL 抓取正文并导入为学习资料。
     */
    Long importUrlMaterial(Long userId, MaterialUrlImportRequest request);

    /**
     * 分页查询资料列表。
     *
     * @param userId 当前登录用户 ID
     * @param query 分页和筛选条件
     * @return 分页资料列表
     */
    PageVO<MaterialPageVO> pageMaterials(Long userId, MaterialPageQuery query);

    /**
     * 给 AI 助手使用的资料搜索。
     *
     * @param userId 当前登录用户 ID
     * @param keyword 搜索关键词
     * @param limit 最多返回条数
     * @return 匹配的资料列表
     */
    List<MaterialPageVO> searchAssistantMaterials(Long userId, String keyword, int limit);

    /**
     * 给 AI 助手使用的资料浏览。
     *
     * @param userId 当前登录用户 ID
     * @param keyword 可选关键词
     * @param limit 最多返回条数
     * @return 简化的分页资料结果
     */
    PageVO<MaterialPageVO> browseAssistantMaterials(Long userId, String keyword, int limit);

    /**
     * 给 AI 助手使用的资料浏览，可选择只返回已经向量化的资料。
     *
     * @param userId 当前登录用户 ID
     * @param keyword 可选关键词
     * @param limit 最多返回条数
     * @param embeddingReadyOnly 是否只返回已有向量片段的资料
     * @return 简化的分页资料结果
     */
    PageVO<MaterialPageVO> browseAssistantMaterials(Long userId, String keyword, int limit, boolean embeddingReadyOnly);

    /**
     * 查询资料详情。
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     * @return 资料详情
     */
    MaterialDetailVO getMaterialDetail(Long userId, Long materialId);

    MaterialDetailVO getMaterialDetail(Long userId, Long materialId, boolean readingView);

    /**
     * 修改资料标题。
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     * @param title 新标题
     */
    void renameMaterial(Long userId, Long materialId, String title);

    /**
     * 编辑资料信息：标题、标签、难度和资料说明。
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     * @param request 新的资料信息
     */
    void updateMaterialInfo(Long userId, Long materialId, MaterialUpdateRequest request);

    /**
     * 解析资料文件并生成文本分段。
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     */
    void parseMaterial(Long userId, Long materialId);

    /** 使用明确的分块参数重新解析原始资料。 */
    void parseMaterial(Long userId, Long materialId, MaterialParseRequest request);

    /**
     * 删除资料及其分段、向量数据；事务提交后再删除上传的原始文件。
     *
     * @param userId 当前登录用户 ID
     * @param materialId 资料 ID
     */
    void deleteMaterial(Long userId, Long materialId);

    /**
     * 应用启动时回收上次进程遗留的 PROCESSING 解析/OCR 任务，避免资料永久卡在解析中。
     */
    default int recoverInterruptedParseTasks() {
        return 0;
    }
}
