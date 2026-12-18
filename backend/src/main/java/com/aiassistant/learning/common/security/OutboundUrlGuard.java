package com.aiassistant.learning.common.security;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.AiProperties;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 用户可配置的 AI 服务地址的出站校验，防止服务端请求伪造（SSRF）。
 *
 * <p>AI 配置里的 Base URL 和接口路径由用户填写，后端会带着 API Key 向它发起 POST 请求。
 * 不加限制的话，任何注册用户都能让服务器去访问内网服务或云厂商的元数据地址。这里统一要求：</p>
 * <ul>
 *   <li>只允许 http / https，地址里不能带用户名密码；</li>
 *   <li>主机解析出的任何一个 IP 落在本机、内网、链路本地（含 169.254.169.254 元数据地址）、
 *       运营商级 NAT（100.64.0.0/10）、组播等范围内都拒绝。</li>
 * </ul>
 * <p>保存配置时校验一次（域名暂时解析不了不拦截），每次真正发请求前再按最终 URL 校验一次，
 * 覆盖历史数据和域名解析变化。需要连接本机部署的模型服务（如 Ollama）时，
 * 可设置 APP_AI_ALLOW_PRIVATE_NETWORK=true 放开内网限制。</p>
 */
@Component
public class OutboundUrlGuard {

    private final AiProperties aiProperties;
    private final HostResolver hostResolver;

    @org.springframework.beans.factory.annotation.Autowired
    public OutboundUrlGuard(AiProperties aiProperties) {
        this(aiProperties, InetAddress::getAllByName);
    }

    OutboundUrlGuard(AiProperties aiProperties, HostResolver hostResolver) {
        this.aiProperties = aiProperties;
        this.hostResolver = hostResolver;
    }

    @FunctionalInterface
    interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    /**
     * 保存配置时校验地址。域名暂时无法解析时放行，发请求前会再次校验。
     *
     * @param url 待校验的完整地址
     * @param label 出错时提示用的字段名，例如“聊天服务地址”
     */
    public void validateConfiguredUrl(String url, String label) {
        check(parse(url, label), label, false);
    }

    /**
     * 发请求前校验最终要访问的 URI，域名无法解析时直接拒绝。
     *
     * @param uri 最终请求地址
     * @param label 出错时提示用的字段名
     */
    public void checkRequestTarget(URI uri, String label) {
        check(uri, label, true);
    }

    /**
     * 拼接 Base URL 与接口路径，保证两者之间恰好一个斜杠，并自动规避常见的重复版本前缀/端点拼接。
     *
     * <p>例如服务商文档通常给出 {@code https://xxx/v1}、{@code https://dashscope.aliyuncs.com/compatible-mode/v1}、
     * {@code https://ark.cn-beijing.volces.com/api/v3} 或完整端点 {@code https://xxx/v1/chat/completions}，
     * 而默认接口路径为 {@code /v1/chat/completions}。直接拼接会产出 {@code /v1/v1/chat/completions}
     * 或 {@code /api/v3/v1/chat/completions} 导致 HTTP 404。这里按路径段对齐去重，
     * 同时保证路径始终接在 Base URL 的主机之后，写成 "@evil.com/x" 这类内容也改变不了请求主机。</p>
     */
    public static URI joinUrl(String baseUrl, String path, String label) {
        if (!StringUtils.hasText(baseUrl)) {
            throw new BusinessException(label + "未配置");
        }
        String normalizedBase = baseUrl.trim();
        String normalizedPath = StringUtils.hasText(path) ? path.trim() : "";
        if (normalizedPath.contains("://")) {
            throw new BusinessException(label + "的接口路径只能填写路径部分，例如 /v1/chat/completions");
        }
        if (!normalizedPath.isEmpty() && !normalizedPath.startsWith("/")) {
            normalizedPath = "/" + normalizedPath;
        }
        URI baseUri = parse(normalizedBase, label);
        String rawBasePath = trimTrailingSlashes(baseUri.getRawPath());
        if (normalizedPath.isEmpty()) {
            return parse(stripTrailingSlashesFromBaseUrl(normalizedBase, baseUri), label);
        }
        if (isBaseAlreadyCompleteEndpoint(rawBasePath, normalizedPath)) {
            return parse(stripTrailingSlashesFromBaseUrl(normalizedBase, baseUri), label);
        }

        String effectivePath = deduplicatePath(rawBasePath, normalizedPath);
        if (effectivePath.isEmpty()) {
            return parse(stripTrailingSlashesFromBaseUrl(normalizedBase, baseUri), label);
        }
        String baseWithoutTrailingSlash = stripTrailingSlashesFromBaseUrl(normalizedBase, baseUri);
        int queryIndex = baseWithoutTrailingSlash.indexOf('?');
        if (queryIndex >= 0) {
            return parse(
                    baseWithoutTrailingSlash.substring(0, queryIndex)
                            + effectivePath
                            + baseWithoutTrailingSlash.substring(queryIndex),
                    label
            );
        }
        return parse(baseWithoutTrailingSlash + effectivePath, label);
    }

    private static String stripTrailingSlashesFromBaseUrl(String normalizedBase, URI baseUri) {
        int queryIndex = normalizedBase.indexOf('?');
        String beforeQuery = queryIndex >= 0 ? normalizedBase.substring(0, queryIndex) : normalizedBase;
        String querySuffix = queryIndex >= 0 ? normalizedBase.substring(queryIndex) : "";
        while (beforeQuery.endsWith("/") && beforeQuery.length() > (baseUri.getScheme() == null ? 0 : baseUri.getScheme().length() + 3)) {
            beforeQuery = beforeQuery.substring(0, beforeQuery.length() - 1);
        }
        return beforeQuery + querySuffix;
    }

    private static String trimTrailingSlashes(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        String result = value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static boolean isBaseAlreadyCompleteEndpoint(String rawBasePath, String normalizedPath) {
        if (!StringUtils.hasText(rawBasePath)) {
            return false;
        }
        String baseLower = rawBasePath.toLowerCase(Locale.ROOT);
        String pathLower = trimTrailingSlashes(normalizedPath).toLowerCase(Locale.ROOT);
        if (pathLower.isEmpty()) {
            return true;
        }
        if (baseLower.equals(pathLower) || baseLower.endsWith(pathLower)) {
            return true;
        }
        boolean targetIsChat = pathLower.endsWith("/chat/completions") || pathLower.endsWith("/responses");
        if (targetIsChat && (baseLower.endsWith("/chat/completions") || baseLower.endsWith("/responses"))) {
            return true;
        }
        boolean targetIsEmbedding = pathLower.endsWith("/embeddings") || pathLower.endsWith("/embeddings/multimodal");
        return targetIsEmbedding && (baseLower.endsWith("/embeddings") || baseLower.endsWith("/embeddings/multimodal"));
    }

    private static String deduplicatePath(String rawBasePath, String normalizedPath) {
        if (!StringUtils.hasText(rawBasePath)) {
            return normalizedPath;
        }
        String cleanPath = trimTrailingSlashes(normalizedPath);
        if (cleanPath.isEmpty()) {
            return "";
        }
        String[] baseSegments = splitSegments(rawBasePath);
        String[] pathSegments = splitSegments(cleanPath);
        if (baseSegments.length == 0 || pathSegments.length == 0) {
            return normalizedPath;
        }

        // 1. 路径段首尾重叠去重：如 /compatible-mode/v1 + /v1/chat/completions -> /chat/completions
        int maxOverlap = Math.min(baseSegments.length, pathSegments.length);
        for (int overlap = maxOverlap; overlap >= 1; overlap--) {
            boolean matches = true;
            for (int i = 0; i < overlap; i++) {
                if (!baseSegments[baseSegments.length - overlap + i].equalsIgnoreCase(pathSegments[i])) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return joinSegments(pathSegments, overlap);
            }
        }

        // 2. Base URL 已带版本/OpenAI 兼容根路径（如 /api/v3、/api/paas/v4、/v1beta/openai），
        // 且接口路径以默认 /v1/ 开头时，去掉冗余的 /v1 前缀。
        String lastBaseSeg = baseSegments[baseSegments.length - 1].toLowerCase(Locale.ROOT);
        if (pathSegments.length >= 2
                && "v1".equalsIgnoreCase(pathSegments[0])
                && isVersionedApiRootSegment(lastBaseSeg)) {
            return joinSegments(pathSegments, 1);
        }
        return normalizedPath;
    }

    private static boolean isVersionedApiRootSegment(String segment) {
        return segment.matches("v\\d+(?:beta\\d*|alpha\\d*)?")
                || "openai".equals(segment)
                || "compatible-mode".equals(segment);
    }

    private static String[] splitSegments(String path) {
        String trimmed = path;
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            return new String[0];
        }
        return trimmed.split("/");
    }

    private static String joinSegments(String[] segments, int startIndex) {
        if (startIndex >= segments.length) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = startIndex; i < segments.length; i++) {
            builder.append('/').append(segments[i]);
        }
        return builder.toString();
    }

    private static URI parse(String url, String label) {
        if (!StringUtils.hasText(url)) {
            throw new BusinessException(label + "未配置");
        }
        try {
            return new URI(url.trim());
        } catch (URISyntaxException exception) {
            throw new BusinessException(label + "格式不正确：" + url.trim());
        }
    }

    private void check(URI uri, String label, boolean requireResolvable) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new BusinessException(label + "只支持 http:// 或 https:// 开头的地址");
        }
        if (uri.getRawUserInfo() != null) {
            throw new BusinessException(label + "不能包含用户名或密码");
        }
        String host = uri.getHost();
        if (!StringUtils.hasText(host)) {
            throw new BusinessException(label + "缺少主机名");
        }
        if (Boolean.TRUE.equals(aiProperties.getAllowPrivateNetwork())) {
            return;
        }

        InetAddress[] addresses;
        try {
            addresses = hostResolver.resolve(host);
        } catch (UnknownHostException exception) {
            if (requireResolvable) {
                throw new BusinessException(label + "的域名无法解析：" + host);
            }
            return;
        }
        for (InetAddress address : addresses) {
            if (isInternalAddress(address)) {
                throw new BusinessException(label + "指向本机或内网地址（" + host + "），已拒绝访问。"
                        + "如需连接本地部署的模型服务，请由管理员设置 APP_AI_ALLOW_PRIVATE_NETWORK=true");
            }
        }
    }

    /**
     * 判断地址是否属于本机、内网或其他不应由用户配置访问的范围。
     */
    static boolean isInternalAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            return isInternalIpv4(bytes);
        }
        if (address instanceof Inet6Address) {
            // fc00::/7 唯一本地地址
            if ((bytes[0] & 0xfe) == 0xfc) {
                return true;
            }
            // ::ffff:a.b.c.d 形式的 IPv4 映射地址，按内嵌的 IPv4 判断
            boolean ipv4Mapped = true;
            for (int index = 0; index < 10; index++) {
                ipv4Mapped &= bytes[index] == 0;
            }
            if (ipv4Mapped && bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff) {
                try {
                    return isInternalAddress(InetAddress.getByAddress(new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]}));
                } catch (UnknownHostException exception) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isInternalIpv4(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        // 0.0.0.0/8 本网络；100.64.0.0/10 运营商级 NAT，部分云厂商的元数据服务也在这个范围
        return first == 0 || (first == 100 && second >= 64 && second <= 127);
    }
}
