package com.aiassistant.learning.service;

import com.aiassistant.learning.vo.auth.OAuthProviderVO;
import com.aiassistant.learning.vo.user.UserOAuthBindingVO;
import java.util.List;

public interface OAuthService {

    List<OAuthProviderVO> listProviders();

    String buildAuthorizeUrl(
            String provider,
            String mode,
            Long currentUserId,
            String redirect,
            String requestOrigin
    );

    String handleCallback(
            String provider,
            String code,
            String state,
            String error,
            String requestOrigin
    );

    List<UserOAuthBindingVO> listUserBindings(Long userId);

    void unbind(Long userId, String provider);
}
