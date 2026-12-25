package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.util.JpegExifOrientation;
import com.aiassistant.learning.config.FileStorageProperties;
import com.aiassistant.learning.dto.user.SendBindEmailCodeRequest;
import com.aiassistant.learning.dto.user.UpdateProfileRequest;
import com.aiassistant.learning.dto.user.VerifyBindEmailRequest;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.SysUserService;
import com.aiassistant.learning.service.security.EmailDeliveryService;
import com.aiassistant.learning.service.security.EmailVerificationCodeService;
import com.aiassistant.learning.service.security.SecurityAuditService;
import com.aiassistant.learning.vo.auth.EmailCodeSendVO;
import com.aiassistant.learning.vo.user.UserProfileVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 系统用户业务实现类。
 *
 * <p>继承 {@link ServiceImpl} 后，可以直接使用 getById、save、updateById 等基础方法。
 * 当前类只补充项目里常用的用户查询和资料组装逻辑。</p>
 */
@Service
public class SysUserServiceImpl extends ServiceImpl<SysUserMapper, SysUser> implements SysUserService {

    private static final int MAX_AVATAR_FILE_SIZE = 5 * 1024 * 1024;
    private static final int MAX_AVATAR_EDGE = 1024;
    private static final Pattern STORED_AVATAR_NAME =
            Pattern.compile("^[a-fA-F0-9-]{8,64}\\.(?:jpg|jpeg|png|webp|gif)$");

    private static final String AVATAR_PUBLIC_PATH = "/api/user/avatar/files/";

    private static final Set<String> ALLOWED_AVATAR_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/gif"
    );

    private final FileStorageProperties fileStorageProperties;
    private final EmailVerificationCodeService emailVerificationCodeService;
    private final SecurityAuditService securityAuditService;

    public SysUserServiceImpl(FileStorageProperties fileStorageProperties) {
        this(fileStorageProperties, null, null);
    }

    @Autowired
    public SysUserServiceImpl(
            FileStorageProperties fileStorageProperties,
            EmailVerificationCodeService emailVerificationCodeService,
            SecurityAuditService securityAuditService
    ) {
        this.fileStorageProperties = fileStorageProperties;
        this.emailVerificationCodeService = emailVerificationCodeService;
        this.securityAuditService = securityAuditService;
    }

    /**
     * 根据用户名查询单个用户。
     *
     * <p>{@link LambdaQueryWrapper} 使用方法引用指定字段，
     * 比直接写字符串字段名更安全，重构字段名时也更容易发现问题。</p>
     *
     * @param username 用户名
     * @return 查询到的用户；不存在时返回 null
     */
    @Override
    public SysUser getByUsername(String username) {
        return this.getOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username)
                .last("limit 1"));
    }

    @Override
    public SysUser getByEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return null;
        }
        return this.getOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, email.trim())
                .last("limit 1"));
    }

    /**
     * 根据用户 ID 查询用户，查不到就抛出异常。
     *
     * @param userId 用户 ID
     * @return 用户实体
     */
    @Override
    public SysUser getRequiredById(Long userId) {
        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        return user;
    }

    /**
     * 获取当前登录用户资料。
     *
     * <p>这里把数据库实体 SysUser 转换为 UserProfileVO，只返回前端需要展示的字段，
     * 不返回 passwordHash 这类敏感信息。</p>
     *
     * @param userId 当前登录用户 ID
     * @return 前端展示用的用户资料
     */
    @Override
    public UserProfileVO getCurrentUserProfile(Long userId) {
        SysUser user = this.getRequiredById(userId);
        return UserProfileVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .phone(user.getPhone())
                .avatarUrl(user.getAvatarUrl())
                .roleCode(user.getRoleCode())
                .hasPassword(!Boolean.FALSE.equals(user.getPasswordInitialized()))
                .lastLoginTime(user.getLastLoginTime())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserProfileVO updateCurrentUserProfile(Long userId, UpdateProfileRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "请先登录");
        }
        SysUser existing = this.getRequiredById(userId);
        String targetEmail = StringUtils.hasText(request.getEmail()) ? request.getEmail().trim() : null;
        String currentEmail = StringUtils.hasText(existing.getEmail()) ? existing.getEmail().trim() : null;
        if (emailVerificationCodeService != null
                && targetEmail != null
                && !targetEmail.equalsIgnoreCase(currentEmail == null ? "" : currentEmail)) {
            throw new BusinessException("请通过邮箱验证码完成邮箱绑定或更换");
        }

        // 显式设置可编辑列，保证空邮箱会写入 NULL，也不会覆盖头像、权限等字段。
        this.update(new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .set(SysUser::getNickname, request.getNickname())
                .set(SysUser::getEmail, targetEmail));
        return this.getCurrentUserProfile(userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserProfileVO uploadAvatar(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("头像文件不能为空");
        }
        if (file.getSize() > MAX_AVATAR_FILE_SIZE) {
            throw new BusinessException("头像文件不能超过 5MB");
        }

        String contentType = normalizeContentType(file.getContentType());
        if (StringUtils.hasText(contentType) && !ALLOWED_AVATAR_CONTENT_TYPES.contains(contentType)) {
            throw new BusinessException("仅支持 JPG、PNG、WebP 或 GIF 图片");
        }

        NormalizedAvatar normalized = normalizeAvatarImage(file);
        SysUser existing = this.getRequiredById(userId);
        String previousAvatarUrl = existing.getAvatarUrl();

        Path avatarDir = initAvatarDir();
        String storedFilename = UUID.randomUUID() + "." + normalized.extension();
        Path targetPath = avatarDir.resolve(storedFilename).normalize();
        if (!targetPath.startsWith(avatarDir)) {
            throw new BusinessException(500, "头像保存路径异常");
        }

        boolean written = false;
        try (var out = Files.newOutputStream(targetPath, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            written = true;
            out.write(normalized.bytes());
        } catch (IOException exception) {
            deleteQuietly(targetPath);
            throw new BusinessException(500, "头像保存失败");
        }

        try {
            this.update(new LambdaUpdateWrapper<SysUser>()
                    .eq(SysUser::getId, userId)
                    .set(SysUser::getAvatarUrl, AVATAR_PUBLIC_PATH + storedFilename));
        } catch (RuntimeException ex) {
            if (written) {
                deleteQuietly(targetPath);
            }
            throw ex;
        }

        scheduleDeletePreviousAvatar(avatarDir, previousAvatarUrl, storedFilename);
        return this.getCurrentUserProfile(userId);
    }

    @Override
    public EmailCodeSendVO sendBindEmailCode(Long userId, SendBindEmailCodeRequest request, String clientIp) {
        if (userId == null) {
            throw new BusinessException(401, "请先登录");
        }
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        SysUser user = this.getRequiredById(userId);
        String targetEmail = request.getEmail().trim();
        SysUser owner = this.getByEmail(targetEmail);
        if (owner != null && !userId.equals(owner.getId())) {
            throw new BusinessException("该邮箱已被其他账号绑定");
        }

        EmailVerificationCodeService.SendResult result = emailVerificationCodeService.sendCode(
                EmailVerificationCodeService.Purpose.BIND_EMAIL,
                targetEmail,
                clientIp
        );
        if (securityAuditService != null) {
            securityAuditService.record(
                    SecurityAuditService.EVENT_EMAIL_CODE_SENT,
                    user.getId(),
                    user.getUsername(),
                    SecurityAuditService.RESULT_SUCCESS,
                    "已发送绑定邮箱验证码至 " + result.maskedEmail()
            );
        }
        return EmailCodeSendVO.builder()
                .maskedEmail(result.maskedEmail())
                .expireSeconds(result.expireSeconds())
                .cooldownSeconds(result.cooldownSeconds())
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserProfileVO verifyAndBindEmail(Long userId, VerifyBindEmailRequest request) {
        if (userId == null) {
            throw new BusinessException(401, "请先登录");
        }
        if (emailVerificationCodeService == null) {
            throw new BusinessException(503, "邮箱验证码服务暂不可用");
        }
        SysUser user = this.getRequiredById(userId);
        String targetEmail = request.getEmail().trim();
        SysUser owner = this.getByEmail(targetEmail);
        if (owner != null && !userId.equals(owner.getId())) {
            throw new BusinessException("该邮箱已被其他账号绑定");
        }

        emailVerificationCodeService.verifyAndConsume(
                EmailVerificationCodeService.Purpose.BIND_EMAIL,
                targetEmail,
                request.getCode()
        );

        this.update(new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .set(SysUser::getEmail, targetEmail));
        if (securityAuditService != null) {
            securityAuditService.record(
                    SecurityAuditService.EVENT_EMAIL_VERIFIED,
                    user.getId(),
                    user.getUsername(),
                    SecurityAuditService.RESULT_SUCCESS,
                    "通过验证码绑定邮箱 " + EmailDeliveryService.maskEmail(targetEmail)
            );
        }
        return this.getCurrentUserProfile(userId);
    }

    private record NormalizedAvatar(byte[] bytes, String extension) {}

    /**
     * 解码并重编码头像像素数据，拒绝伪造后缀/MIME 的非图片载荷，并剥离 EXIF、注释及尾部附加字节。
     */
    private NormalizedAvatar normalizeAvatarImage(MultipartFile file) {
        try (InputStream source = file.getInputStream()) {
            byte[] bytes = source.readNBytes(MAX_AVATAR_FILE_SIZE + 1);
            if (bytes.length == 0) {
                throw new BusinessException("头像文件不能为空");
            }
            if (bytes.length > MAX_AVATAR_FILE_SIZE) {
                throw new BusinessException("头像文件不能超过 5MB");
            }
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) {
                    throw new BusinessException("请上传有效的 JPG、PNG、WebP 或 GIF 图片");
                }
                var reader = readers.next();
                try {
                    String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                    boolean supported = "png".equals(format) || "jpeg".equals(format)
                            || "jpg".equals(format) || "gif".equals(format) || "webp".equals(format);
                    if (!supported) {
                        throw new BusinessException("仅支持 JPG、PNG、WebP 或 GIF 图片");
                    }
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width < 1 || height < 1 || width > 8192 || height > 8192 || (long) width * height > 16_000_000L) {
                        throw new BusinessException("头像图片分辨率过高，请使用 8192px 以内的图片");
                    }
                    BufferedImage decoded = reader.read(0);
                    if (decoded == null) {
                        throw new BusinessException("无法解析该图片文件，请更换图片后重试");
                    }
                    boolean isJpeg = "jpeg".equals(format) || "jpg".equals(format);
                    int orientation = isJpeg ? JpegExifOrientation.read(bytes) : 1;
                    int orientedWidth = orientation >= 5 ? height : width;
                    int orientedHeight = orientation >= 5 ? width : height;
                    double scale = Math.min(1.0, (double) MAX_AVATAR_EDGE / Math.max(orientedWidth, orientedHeight));
                    boolean outputPng = !isJpeg && decoded.getColorModel().hasAlpha();
                    int outW = Math.max(1, (int) Math.round(orientedWidth * scale));
                    int outH = Math.max(1, (int) Math.round(orientedHeight * scale));
                    BufferedImage output = new BufferedImage(
                            outW,
                            outH,
                            outputPng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB
                    );
                    try {
                        var graphics = output.createGraphics();
                        try {
                            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                            AffineTransform transform = AffineTransform.getScaleInstance(
                                    (double) outW / orientedWidth, (double) outH / orientedHeight);
                            transform.concatenate(JpegExifOrientation.transform(orientation, width, height));
                            graphics.drawImage(decoded, transform, null);
                        } finally {
                            graphics.dispose();
                            decoded.flush();
                        }
                        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                        String writerFormat = outputPng ? "png" : "jpeg";
                        var writer = ImageIO.getImageWritersByFormatName(writerFormat).next();
                        try (var destination = new MemoryCacheImageOutputStream(encoded)) {
                            writer.setOutput(destination);
                            ImageWriteParam params = writer.getDefaultWriteParam();
                            if (!outputPng) {
                                params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                                params.setCompressionQuality(0.90f);
                            }
                            writer.write(null, new IIOImage(output, null, null), params);
                        } finally {
                            writer.dispose();
                        }
                        if (encoded.size() > MAX_AVATAR_FILE_SIZE) {
                            throw new BusinessException("头像文件不能超过 5MB");
                        }
                        return new NormalizedAvatar(encoded.toByteArray(), outputPng ? "png" : "jpg");
                    } finally {
                        output.flush();
                    }
                } finally {
                    reader.dispose();
                }
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException | IllegalArgumentException ex) {
            throw new BusinessException("请上传有效的 JPG、PNG、WebP 或 GIF 图片");
        }
    }

    private void scheduleDeletePreviousAvatar(Path avatarDir, String previousAvatarUrl, String currentStoredFilename) {
        if (!StringUtils.hasText(previousAvatarUrl) || !previousAvatarUrl.startsWith(AVATAR_PUBLIC_PATH)) {
            return;
        }
        String oldName = previousAvatarUrl.substring(AVATAR_PUBLIC_PATH.length()).trim();
        if (!STORED_AVATAR_NAME.matcher(oldName).matches() || oldName.equals(currentStoredFilename)) {
            return;
        }
        Path oldPath = avatarDir.resolve(oldName).normalize();
        if (!oldPath.startsWith(avatarDir)) {
            return;
        }
        Runnable cleanup = () -> deleteQuietly(oldPath);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cleanup.run();
                }
            });
        } else {
            cleanup.run();
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 忽略旧头像删除异常
        }
    }

    private Path initAvatarDir() {
        try {
            Path avatarDir = Path.of(fileStorageProperties.getUploadDir(), "avatars")
                    .toAbsolutePath()
                    .normalize();
            Files.createDirectories(avatarDir);
            return avatarDir;
        } catch (IOException exception) {
            throw new BusinessException(500, "头像目录创建失败");
        }
    }

    private String normalizeContentType(String contentType) {
        return StringUtils.hasText(contentType) ? contentType.toLowerCase(Locale.ROOT) : "";
    }
}
