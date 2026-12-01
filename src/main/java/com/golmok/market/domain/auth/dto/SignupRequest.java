package com.golmok.market.domain.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

/**
 * 비밀번호 규칙은 PasswordPolicy 에 있다(비밀번호 변경과 같은 규칙을 쓴다).
 */
public record SignupRequest(

        @NotBlank(message = "이메일은 필수입니다.")
        @Email(message = "이메일 형식이 아닙니다.")
        @Size(max = 100, message = "이메일은 100자 이하여야 합니다.")
        String email,

        @NotBlank(message = "비밀번호는 필수입니다.")
        @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH, message = PasswordPolicy.LENGTH_MESSAGE)
        @Pattern(regexp = PasswordPolicy.PATTERN, message = PasswordPolicy.PATTERN_MESSAGE)
        String password,

        @NotBlank(message = "닉네임은 필수입니다.")
        @Size(min = 2, max = 30, message = "닉네임은 2~30자여야 합니다.")
        String nickname,

        @Pattern(regexp = "^01\\d{8,9}$", message = "휴대폰 번호는 숫자만 10~11자리로 입력해 주세요.")
        String phone
) {

    /**
     * 이메일은 소문자로 저장한다. 운영 DB(utf8mb4_unicode_ci)는 대소문자를 구분하지 않아
     * A@x.com 과 a@x.com 이 같은 값으로 취급되지만, H2 는 구분한다. 저장 전에 맞춰 두면 둘의 동작이 같아진다.
     */
    public String normalizedEmail() {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
