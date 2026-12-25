package com.aiassistant.learning.controller;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.result.ApiResponse;
import com.aiassistant.learning.service.impl.QuestionImageService;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 题目配图读取接口（128-bit 随机不可预测文件名 + 严格沙箱响应头，供题干/解析 img 标签直连渲染）。
 */
@RestController
@RequestMapping("/api/question-images")
public class QuestionImageController {

    private final QuestionImageService questionImageService;

    public QuestionImageController(QuestionImageService questionImageService) {
        this.questionImageService = questionImageService;
    }

    @GetMapping("/{filename}")
    public ResponseEntity<byte[]> read(@PathVariable String filename) {
        byte[] bytes = questionImageService.readImage(filename);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .contentLength(bytes.length)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .body(bytes);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> failure(BusinessException exception) {
        return ResponseEntity.status(exception.getCode())
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.fail(exception.getCode(), exception.getMessage()));
    }
}
