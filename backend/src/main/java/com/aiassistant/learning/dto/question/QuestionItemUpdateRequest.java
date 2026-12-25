package com.aiassistant.learning.dto.question;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 题集单题人工微调（纠错题干、选项、答案、解析、知识点）请求。
 */
@Data
public class QuestionItemUpdateRequest {

    @NotBlank(message = "题干不能为空")
    @Size(max = 5000, message = "题干长度不能超过5000个字符")
    private String stemText;

    @Size(max = 1000, message = "选项A长度不能超过1000个字符")
    private String optionA;

    @Size(max = 1000, message = "选项B长度不能超过1000个字符")
    private String optionB;

    @Size(max = 1000, message = "选项C长度不能超过1000个字符")
    private String optionC;

    @Size(max = 1000, message = "选项D长度不能超过1000个字符")
    private String optionD;

    @NotBlank(message = "参考答案不能为空")
    @Size(max = 2000, message = "参考答案长度不能超过2000个字符")
    private String correctAnswer;

    @Size(max = 4000, message = "答案解析长度不能超过4000个字符")
    private String answerAnalysis;

    @Size(max = 120, message = "知识点长度不能超过120个字符")
    private String knowledgePoint;

    @Min(value = 1, message = "分值最少为1")
    @Max(value = 100, message = "分值最多为100")
    private Integer score;
}
