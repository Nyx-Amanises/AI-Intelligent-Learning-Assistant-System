package com.aiassistant.learning.vo.auth;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OAuthProviderVO {
    private String provider;
    private String label;
    private boolean configured;
}
