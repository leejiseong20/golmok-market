package com.golmok.market.domain.user.dto;

import com.golmok.market.domain.auth.dto.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 비밀번호 변경. 새 비밀번호 규칙은 가입과 같다(PasswordPolicy).
 * 현재 비밀번호는 규칙을 검사하지 않는다 — 규칙이 생기기 전에 만든 비밀번호도 바꿀 수 있어야 한다.
 */
public record PasswordChangeRequest(

        @NotBlank(message = "현재 비밀번호를 입력해 주세요.")
        String currentPassword,

        @NotBlank(message = "새 비밀번호를 입력해 주세요.")
        @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH, message = PasswordPolicy.LENGTH_MESSAGE)
        @Pattern(regexp = PasswordPolicy.PATTERN, message = PasswordPolicy.PATTERN_MESSAGE)
        String newPassword
) {
}
