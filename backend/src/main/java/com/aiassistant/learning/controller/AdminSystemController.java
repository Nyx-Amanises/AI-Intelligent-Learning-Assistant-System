package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.common.security.RequireAdmin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.CompositeHealth;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理员系统运行健康与 JVM 指标接口。
 *
 * <p>生产环境默认隐藏公开 {@code /actuator/health} 的组件明细；本接口受 {@link RequireAdmin} 保护，
 * 供管理员安全查看 MySQL、Redis、Qdrant、磁盘与 JVM 运行状态。</p>
 */
@Tag(name = "系统健康监控（管理员）", description = "聚合 Actuator 健康探针与 JVM 运行时指标")
@RequireAdmin
@RestController
@RequestMapping("/api/admin/system")
public class AdminSystemController {

    private final HealthEndpoint healthEndpoint;

    @Autowired
    public AdminSystemController(@Autowired(required = false) HealthEndpoint healthEndpoint) {
        this.healthEndpoint = healthEndpoint;
    }

    @Operation(summary = "查询系统依赖健康探针与 JVM 运行指标")
    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> systemHealth() {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (healthEndpoint != null) {
            HealthComponent root = healthEndpoint.health();
            payload.put("status", root.getStatus().getCode());
            payload.put("components", serializeComponent(root));
        } else {
            payload.put("status", "UP");
            payload.put("components", Map.of());
        }

        Runtime runtime = Runtime.getRuntime();
        RuntimeMXBean mxBean = ManagementFactory.getRuntimeMXBean();
        long maxMemoryMb = runtime.maxMemory() / (1024 * 1024);
        long totalMemoryMb = runtime.totalMemory() / (1024 * 1024);
        long freeMemoryMb = runtime.freeMemory() / (1024 * 1024);
        long usedMemoryMb = totalMemoryMb - freeMemoryMb;

        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("uptimeSeconds", mxBean.getUptime() / 1000L);
        jvm.put("usedMemoryMb", usedMemoryMb);
        jvm.put("totalMemoryMb", totalMemoryMb);
        jvm.put("maxMemoryMb", maxMemoryMb);
        jvm.put("availableProcessors", runtime.availableProcessors());
        payload.put("jvm", jvm);

        return ApiResponse.success(payload);
    }

    private Map<String, Object> serializeComponent(HealthComponent component) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (component instanceof CompositeHealth composite && composite.getComponents() != null) {
            composite.getComponents().forEach((name, child) -> {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("status", child.getStatus().getCode());
                if (child instanceof Health health && !health.getDetails().isEmpty()) {
                    entry.put("details", health.getDetails());
                } else if (child instanceof CompositeHealth nested) {
                    entry.put("components", serializeComponent(nested));
                }
                result.put(name, entry);
            });
        }
        return result;
    }
}
