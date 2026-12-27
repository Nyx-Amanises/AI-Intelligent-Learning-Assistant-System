package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.OptionalAuth;
import com.aiassistant.learning.common.security.RequireAdmin;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUpdateRequest;
import com.aiassistant.learning.dto.resource.AdminResourceUploadRequest;
import com.aiassistant.learning.dto.resource.ResourceAdminPageQuery;
import com.aiassistant.learning.dto.resource.ResourceBookmarkRequest;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.dto.resource.ResourceStatusRequest;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.AdminResourceAutofillVO;
import com.aiassistant.learning.vo.resource.ResourceImportVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Validated
@RestController
@RequestMapping("/api/resources")
public class StudyResourceController {
    private static final String SLUG_PATTERN = "^[a-z0-9-]+$";
    private static final String FILENAME_PATTERN = "^(book\\.pdf|full\\.txt|cover\\.(?:jpg|jpeg|png|webp))$";

    private final StudyResourceService resourceService;
    private final FileStorageProperties fileStorageProperties;

    public StudyResourceController(StudyResourceService resourceService) {
        this(resourceService, defaultStorageProperties());
    }

    @Autowired
    public StudyResourceController(StudyResourceService resourceService, FileStorageProperties fileStorageProperties) {
        this.resourceService = resourceService;
        this.fileStorageProperties = fileStorageProperties == null ? defaultStorageProperties() : fileStorageProperties;
    }

    private static FileStorageProperties defaultStorageProperties() {
        FileStorageProperties props = new FileStorageProperties();
        props.setUploadDir("./uploads");
        return props;
    }

    @OptionalAuth
    @GetMapping("/page")
    public ApiResponse<PageVO<ResourceVO>> page(@Valid ResourcePageQuery query) {
        return ApiResponse.success(resourceService.page(UserContext.getCurrentUserId(), query));
    }

    @OptionalAuth
    @GetMapping("/{id}")
    public ApiResponse<ResourceVO> detail(@PathVariable @Min(1) Long id) {
        return ApiResponse.success(resourceService.detail(UserContext.getCurrentUserId(), id));
    }

    @OptionalAuth
    @GetMapping("/{id}/metadata")
    public ApiResponse<ResourceVO> metadata(
            @PathVariable @Min(1) Long id,
            @RequestParam(defaultValue = "true") boolean recordView) {
        if (recordView) {
            return ApiResponse.success(resourceService.detail(UserContext.getCurrentUserId(), id, false));
        }
        return ApiResponse.success(resourceService.detail(UserContext.getCurrentUserId(), id, false, false));
    }

    @PutMapping("/{id}/bookmark")
    public ApiResponse<ResourceImportVO> bookmark(@PathVariable @Min(1) Long id, @Valid @RequestBody ResourceBookmarkRequest request) {
        return ApiResponse.success(new ResourceImportVO(
                resourceService.bookmark(UserContext.getCurrentUserId(), id, request.getBookmarked())));
    }

    @PostMapping("/{id}/import")
    public ApiResponse<ResourceImportVO> importMaterial(@PathVariable @Min(1) Long id) {
        return ApiResponse.success(new ResourceImportVO(resourceService.importMaterial(UserContext.getCurrentUserId(), id)));
    }

    @OptionalAuth
    @GetMapping("/recommendations")
    public ApiResponse<List<ResourceVO>> recommendations(
            @RequestParam(required = false) @Size(max = 100) String knowledgePoint,
            @RequestParam(defaultValue = "3") @Min(1) @Max(12) int limit) {
        return ApiResponse.success(resourceService.recommendations(UserContext.getCurrentUserId(), knowledgePoint, limit));
    }

    @RequireAdmin
    @GetMapping("/admin/page")
    public ApiResponse<PageVO<ResourceVO>> adminPage(@Valid ResourceAdminPageQuery query) {
        return ApiResponse.success(resourceService.adminPage(UserContext.getCurrentUserId(), query));
    }

    @RequireAdmin
    @GetMapping("/admin/{id}")
    public ApiResponse<ResourceVO> adminDetail(@PathVariable @Min(1) Long id) {
        return ApiResponse.success(resourceService.adminDetail(UserContext.getCurrentUserId(), id));
    }

    @RequireAdmin
    @PutMapping("/admin/{id}/status")
    public ApiResponse<Void> updateStatus(@PathVariable @Min(1) Long id, @Valid @RequestBody ResourceStatusRequest request) {
        resourceService.updateStatus(UserContext.getCurrentUserId(), id, request);
        return ApiResponse.success(null);
    }

    @RequireAdmin
    @PostMapping("/admin/{id}/ocr")
    public ApiResponse<ResourceVO> triggerAdminOcr(@PathVariable @Min(1) Long id) {
        return ApiResponse.success("已提交后台 OCR 任务，完成后将自动更新为双层可搜索 PDF",
                resourceService.triggerAdminOcr(UserContext.getCurrentUserId(), id));
    }

    @RequireAdmin
    @PutMapping("/admin/{id}")
    public ApiResponse<ResourceVO> updateAdminResource(
            @PathVariable @Min(1) Long id,
            @Valid @RequestBody AdminResourceUpdateRequest request) {
        return ApiResponse.success("资料信息已更新",
                resourceService.updateAdminResource(UserContext.getCurrentUserId(), id, request));
    }

    @RequireAdmin
    @DeleteMapping("/admin/{id}")
    public ApiResponse<Void> deleteAdminResource(@PathVariable @Min(1) Long id) {
        resourceService.deleteAdminResource(UserContext.getCurrentUserId(), id);
        return ApiResponse.success("资源已删除", null);
    }

    @RequireAdmin
    @DeleteMapping("/admin/{id}/question-templates")
    public ApiResponse<java.util.Map<String, Integer>> clearQuestionTemplateCache(@PathVariable @Min(1) Long id) {
        int cleared = resourceService.clearQuestionTemplateCache(UserContext.getCurrentUserId(), id);
        String msg = cleared > 0 ? "已清除 " + cleared + " 条共享原题缓存，下次提取将重新生成" : "该资源当前没有共享原题缓存";
        return ApiResponse.success(msg, java.util.Map.of("cleared", cleared));
    }

    @RequireAdmin
    @PostMapping("/admin/ai-autofill")
    public ApiResponse<AdminResourceAutofillVO> adminAutofill(
            @Valid @RequestBody AdminResourceAutofillRequest request) {
        return ApiResponse.success("AI 已完成资料信息提取",
                resourceService.adminAutofill(UserContext.getCurrentUserId(), request));
    }

    @RequireAdmin
    @PostMapping("/admin/{id}/ai-autofill")
    public ApiResponse<AdminResourceAutofillVO> adminAutofillById(
            @PathVariable @Min(1) Long id,
            @Valid @RequestBody(required = false) AdminResourceAutofillRequest request) {
        return ApiResponse.success("AI 已完成资料信息提取",
                resourceService.adminAutofillById(UserContext.getCurrentUserId(), id, request));
    }

    @RequireAdmin
    @PostMapping(value = "/admin/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ResourceVO> adminUpload(
            @ModelAttribute AdminResourceUploadRequest request,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "coverFile", required = false) MultipartFile coverFile) {
        return ApiResponse.success("书籍已上传至学习资料库",
                resourceService.adminUpload(UserContext.getCurrentUserId(), request, file, coverFile));
    }

    @OptionalAuth
    @GetMapping("/files/{slug}/{filename:.+}")
    public ResponseEntity<Resource> hostedFile(@PathVariable String slug, @PathVariable String filename) {
        if (slug == null || !slug.matches(SLUG_PATTERN) || filename == null || !filename.matches(FILENAME_PATTERN)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        boolean publicPublished = resourceService.verifyHostedFileAccess(UserContext.getCurrentUserId(), slug);
        try {
            Path rootDir = Path.of(fileStorageProperties.getUploadDir(), "resources")
                    .toAbsolutePath()
                    .normalize();
            Path target = rootDir.resolve(slug).resolve(filename).normalize();
            if (!target.startsWith(rootDir) || !Files.exists(target) || !Files.isRegularFile(target)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            Resource resource = new UrlResource(target.toUri());
            MediaType mediaType = resolveHostedMediaType(filename);
            boolean isDocumentFile = filename.endsWith(".pdf") || filename.endsWith(".txt");
            CacheControl cacheControl = !publicPublished
                    ? CacheControl.noStore()
                    : (isDocumentFile
                            // PDF/TXT 可能在后台 OCR 完成后原位升级为双层可搜索文档，使用 no-cache + Last-Modified 实现秒级协商更新
                            ? CacheControl.noCache().cachePublic()
                            : CacheControl.maxAge(Duration.ofDays(30)).cachePublic());
            ResponseEntity.BodyBuilder responseBuilder = ResponseEntity.ok()
                    .contentType(mediaType)
                    .cacheControl(cacheControl);
            if (publicPublished) {
                responseBuilder.lastModified(Files.getLastModifiedTime(target).toMillis());
            }
            return responseBuilder.body(resource);
        } catch (MalformedURLException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource file not found", ex);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource file not found", ex);
        }
    }

    private static MediaType resolveHostedMediaType(String filename) {
        if (filename.endsWith(".pdf")) return MediaType.APPLICATION_PDF;
        if (filename.endsWith(".txt")) return new MediaType("text", "plain", StandardCharsets.UTF_8);
        if (filename.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (filename.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        return MediaType.IMAGE_JPEG;
    }
}
