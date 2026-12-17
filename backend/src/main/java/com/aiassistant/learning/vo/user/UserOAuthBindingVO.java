package com.aiassistant.learning.vo.user;

import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class UserOAuthBindingVO {
    private String provider;
    private String label;
    private boolean configured;
    private boolean bound;
    private String providerUsername;
    private String providerEmail;
    private String providerAvatar;
    private LocalDateTime boundAt;
}
