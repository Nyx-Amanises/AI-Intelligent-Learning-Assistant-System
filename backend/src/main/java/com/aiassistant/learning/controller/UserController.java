package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.ClientIpResolver;
import com.aiassistant.learning.common.security.RateLimit;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.user.SendBindEmailCodeRequest;
import com.aiassistant.learning.dto.user.UpdateProfileRequest;
import com.aiassistant.learning.dto.user.VerifyBindEmailRequest;
import com.aiassistant.learning.service.SysUserService;
import com.aiassistant.learning.vo.auth.EmailCodeSendVO;
import com.aiassistant.learning.vo.user.UserProfileVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * 当前用户相关接口。
 *
 * <p>这里的接口通常需要登录后才能访问。登录校验通过后，
 * {@link com.aiassistant.learning.interceptor.AuthInterceptor} 会把用户 ID 放入 {@link UserContext}。</p>
 */
@RestController
@RequestMapping("/api/user")
public class UserController {

    private final SysUserService sysUserService;
    private final FileStorageProperties fileStorageProperties;

    /**
     * 构造方法注入用户服务。
     *
     * @param sysUserService 用户查询与资料组装服务
     */
    public UserController(SysUserService sysUserService, FileStorageProperties fileStorageProperties) {
        this.sysUserService = sysUserService;
        this.fileStorageProperties = fileStorageProperties;
    }

    /**
     * 获取当前登录用户资料。
     *
     * @return 当前用户的个人资料
     */
    @GetMapping("/profile")
    public ApiResponse<UserProfileVO> profile() {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success(sysUserService.getCurrentUserProfile(userId));
    }

    @PutMapping("/profile")
    public ApiResponse<UserProfileVO> updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("个人信息已更新", sysUserService.updateCurrentUserProfile(userId, request));
    }

    @RateLimit(key = "user:bind-email-code", maxRequests = 10, windowSeconds = 600, scope = RateLimit.Scope.USER, message = "发送邮箱验证码过于频繁")
    @PostMapping("/email/send-code")
    public ApiResponse<EmailCodeSendVO> sendBindEmailCode(
            @Valid @RequestBody SendBindEmailCodeRequest request,
            HttpServletRequest httpRequest
    ) {
        Long userId = UserContext.getCurrentUserId();
        String clientIp = ClientIpResolver.resolve(httpRequest);
        return ApiResponse.success("验证码已发送至邮箱，请注意查收", sysUserService.sendBindEmailCode(userId, request, clientIp));
    }

    @RateLimit(key = "user:bind-email-verify", maxRequests = 15, windowSeconds = 600, scope = RateLimit.Scope.USER, message = "邮箱验证尝试过于频繁")
    @PostMapping("/email/verify")
    public ApiResponse<UserProfileVO> verifyBindEmail(@Valid @RequestBody VerifyBindEmailRequest request) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("邮箱验证并绑定成功", sysUserService.verifyAndBindEmail(userId, request));
    }

    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<UserProfileVO> uploadAvatar(@RequestParam("file") MultipartFile file) {
        Long userId = UserContext.getCurrentUserId();
        return ApiResponse.success("\u5934\u50cf\u5df2\u66f4\u65b0", sysUserService.uploadAvatar(userId, file));
    }

    private static final java.util.regex.Pattern AVATAR_FILENAME_PATTERN =
            java.util.regex.Pattern.compile("^[a-fA-F0-9-]{8,64}\\.(?:jpg|jpeg|png|webp|gif)$");

    @GetMapping("/avatar/files/{filename:.+}")
    public ResponseEntity<Resource> avatarFile(@PathVariable String filename) {
        if (filename == null || !AVATAR_FILENAME_PATTERN.matcher(filename).matches()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        try {
            Path avatarDir = Path.of(fileStorageProperties.getUploadDir(), "avatars")
                    .toAbsolutePath()
                    .normalize();
            Path filePath = avatarDir.resolve(filename).normalize();
            if (!filePath.startsWith(avatarDir) || !Files.exists(filePath) || !Files.isRegularFile(filePath)) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .cacheControl(CacheControl.noStore())
                        .build();
            }

            Resource resource = new UrlResource(filePath.toUri());
            MediaType mediaType = resolveAvatarMediaType(filename);
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
                    .header("X-Content-Type-Options", "nosniff")
                    .header("Content-Security-Policy", "default-src 'none'; sandbox")
                    .body(resource);
        } catch (MalformedURLException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .cacheControl(CacheControl.noStore())
                    .build();
        } catch (Exception exception) {
            if (exception instanceof ResponseStatusException responseStatusException) {
                throw responseStatusException;
            }
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
    }

    private static MediaType resolveAvatarMediaType(String filename) {
        String lower = filename.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (lower.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        if (lower.endsWith(".gif")) return MediaType.IMAGE_GIF;
        return MediaType.IMAGE_JPEG;
    }
}
