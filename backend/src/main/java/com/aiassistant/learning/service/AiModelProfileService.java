package com.aiassistant.learning.service;

import com.aiassistant.learning.dto.ai.AiModelProfileRequest;
import com.aiassistant.learning.vo.ai.AiModelProfileVO;
import java.util.List;
import java.util.Map;

/**
 * 管理员多套 AI 模型与 API Key 档案管理服务。
 */
public interface AiModelProfileService {

    List<AiModelProfileVO> listProfiles(Long adminUserId, String profileType);

    AiModelProfileVO createProfile(Long adminUserId, AiModelProfileRequest request);

    AiModelProfileVO updateProfile(Long adminUserId, Long profileId, AiModelProfileRequest request);

    AiModelProfileVO toggleProfile(Long adminUserId, Long profileId, boolean enabled);

    AiModelProfileVO activateProfile(Long adminUserId, Long profileId);

    void deleteProfile(Long adminUserId, Long profileId);

    Map<String, Object> testProfileConnection(Long adminUserId, Long profileId);
}
