package com.golmok.market.domain.auth.dto;

/**
 * 비밀번호 규칙. 가입(SignupRequest)과 비밀번호 변경(PasswordChangeRequest)이 같은 값을 쓴다.
 *
 * 규칙: 8~64자, 영문·숫자·특수문자 각 1자 이상, 공백·한글 불가(ASCII 출력 가능 문자만).
 *
 * 왜 ASCII 로 제한하는가: BCrypt 는 72바이트까지만 처리한다.
 * 글자 수만 64자로 막으면 한글(UTF-8 3바이트)이 섞일 때 72바이트를 넘어 가입이 500 으로 실패한다.
 * ASCII 로 제한하면 64자 = 64바이트라 항상 안전하다.
 *
 * 애너테이션 값으로 써야 해서 상수(컴파일 시점 값)로 둔다.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    public static final String LENGTH_MESSAGE = "비밀번호는 8~64자여야 합니다.";

    /** 영문 1+, 숫자 1+, 특수문자 1+, 전체가 ASCII 출력 가능 문자(! ~ ~) */
    public static final String PATTERN = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!-/:-@\\[-`{-~])[!-~]+$";
    public static final String PATTERN_MESSAGE =
            "비밀번호는 영문, 숫자, 특수문자를 각각 1자 이상 포함해야 하며 공백과 한글은 사용할 수 없습니다.";

    private PasswordPolicy() {
    }
}
