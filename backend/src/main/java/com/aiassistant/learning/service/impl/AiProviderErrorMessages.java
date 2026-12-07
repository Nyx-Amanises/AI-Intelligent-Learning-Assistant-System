package com.aiassistant.learning.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import org.springframework.util.StringUtils;

/**
 * 把 AI 服务返回的错误响应整理成可以展示给用户的说明。
 *
 * <p>只提取 JSON 里常见的错误字段（error.message / error.msg / error / message / msg / detail），其余内容一律不回显：
 * 之前直接把响应体前 300 字拼进错误提示，配合可随意填写的服务地址，就能把内网服务的响应内容带回前端。
 * 原始响应只写日志，便于排查。</p>
 */
final class AiProviderErrorMessages {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_MESSAGE_LENGTH = 200;

    private AiProviderErrorMessages() {
    }

    /**
     * 生成形如“HTTP 401 Incorrect API key provided”的说明；提取不到错误字段时只保留状态码。
     */
    static String describe(int statusCode, String responseBody) {
        String message = extractMessage(responseBody);
        return "HTTP " + statusCode + (StringUtils.hasText(message) ? " " + message : "");
    }

    /**
     * 生成包含请求目标排障提示的错误说明（仅在 HTTP 404 时附带脱敏后的请求目标，不回显上游原始页面内容）。
     */
    static String describe(int statusCode, String responseBody, URI target) {
        String base = describe(statusCode, responseBody);
        if (statusCode != 404) {
            return base;
        }
        String safeEndpoint = formatSafeTarget(target);
        if (StringUtils.hasText(extractMessage(responseBody))) {
            return StringUtils.hasText(safeEndpoint) ? base + "（请求地址：" + safeEndpoint + "）" : base;
        }
        if (StringUtils.hasText(safeEndpoint)) {
            return base + "（目标接口路径不存在：" + safeEndpoint + "，请检查 AI 配置中的服务地址、接口路径与模型名称）";
        }
        return base + "（目标接口路径不存在，请检查 AI 配置中的服务地址、接口路径与模型名称）";
    }

    static String formatSafeTarget(URI target) {
        if (target == null || !StringUtils.hasText(target.getScheme()) || !StringUtils.hasText(target.getHost())) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        builder.append(target.getScheme()).append("://").append(target.getHost());
        if (target.getPort() != -1) {
            builder.append(':').append(target.getPort());
        }
        if (StringUtils.hasText(target.getRawPath())) {
            builder.append(target.getRawPath());
        }
        return builder.toString();
    }

    /**
     * 截断原始响应，只用于写日志。
     */
    static String forLog(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return "";
        }
        String normalized = responseBody.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 500 ? normalized : normalized.substring(0, 500) + "...";
    }

    private static String extractMessage(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return null;
        }
        JsonNode root;
        try {
            root = JSON.readTree(responseBody);
        } catch (Exception exception) {
            return null;
        }
        if (root == null || !root.isObject()) {
            return null;
        }
        JsonNode error = root.path("error");
        String message = firstText(
                error.path("message"),
                error.path("msg"),
                error,
                root.path("message"),
                root.path("msg"),
                root.path("detail")
        );
        if (!StringUtils.hasText(message)) {
            return null;
        }
        String normalized = message.replaceAll("\\s+", " ").trim();
        return normalized.length() <= MAX_MESSAGE_LENGTH ? normalized : normalized.substring(0, MAX_MESSAGE_LENGTH) + "...";
    }

    private static String firstText(JsonNode... nodes) {
        for (JsonNode node : nodes) {
            if (node != null && node.isTextual() && StringUtils.hasText(node.asText())) {
                return node.asText();
            }
        }
        return null;
    }
}
