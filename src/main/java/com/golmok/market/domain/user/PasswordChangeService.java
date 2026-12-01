package com.golmok.market.domain.user;

import com.golmok.market.domain.auth.LoginAttemptGuard;
import com.golmok.market.domain.push.PushSubscriptionRepository;
import com.golmok.market.global.error.BusinessException;
import com.golmok.market.global.error.ErrorCode;
import com.golmok.market.global.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * 비밀번호 변경. 성공하면 **이 기기를 포함한 모든 기기에서 로그아웃**된다.
 *
 * <pre>
 * 막는 경우   탈퇴 회원(404) · 정지 회원(인증 필터가 403) · 현재 비밀번호 틀림(400) · 지금과 같은 비밀번호(400)
 *            · 현재 비밀번호를 연속으로 틀림(429)
 * 바꾸는 것   비밀번호 · 변경 시각(password_changed_at — 이보다 먼저 발급된 access token 은 인증 필터가 막는다)
 * 지우는 것   그 회원의 refresh token 전부 · 웹 푸시 구독 전부
 * </pre>
 *
 * 푸시 구독도 지우는 이유: 다른 기기를 로그아웃시켜도 구독이 남으면 그 기기로 채팅 알림(본문 미리보기 포함)이 계속 간다.
 * 내보내려던 사람이 그 기기의 주인이면 내보낸 의미가 없다. 이 기기는 다시 로그인하면 알림이 되살아난다(프론트 restorePush).
 *
 * 현재 비밀번호 확인은 로그인과 같은 실패 횟수 제한(LoginAttemptGuard)을 **같은 기록으로** 센다. 따로 세면
 * 토큰을 훔친 사람이 로그인 5번 + 변경 5번처럼 시도 횟수를 두 배로 쓸 수 있다. 잠긴 동안에는 맞는 비밀번호도 막는다.
 * 대가로, 토큰을 훔친 사람이 일부러 틀려 주인의 로그인을 10분 잠글 수 있다(로그인 대입 공격 때와 같은 대가다).
 *
 * 전 기기 로그아웃의 이유: 비밀번호를 바꾸는 가장 흔한 이유가 "누가 알았을지 모른다"이다. 다른 기기의 세션을 남기면
 * 이미 들어와 있는 사람을 내보내지 못한다. 이 기기만 살려 두려면 토큰을 새로 발급해 돌려줘야 하는데,
 * 프론트가 이미 재로그인 흐름을 갖고 있어 다시 로그인시키는 쪽이 단순하다.
 */
@Service
@RequiredArgsConstructor
public class PasswordChangeService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptGuard loginAttemptGuard;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final DemoAccountPolicy demoAccountPolicy;

    @Transactional
    public void change(AuthUser viewer, String currentPassword, String newPassword, String clientIp) {
        User user = userRepository.findByIdForUpdate(viewer.id())
                // 이미 탈퇴했으면(남은 access token 으로 요청) 없는 사용자로 본다. 탈퇴 API 와 같은 규칙이다.
                .filter(found -> !found.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        // 정지 회원은 인증 필터가 먼저 막는다. 필터를 거치지 않는 호출이 생겨도 바꾸지 못하게 한 번 더 본다.
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.USER_NOT_ACTIVE);
        }
        // 공개 데모 계정의 비밀번호가 바뀌면 다음 방문자가 모두 로그인하지 못한다(DemoAccountPolicy).
        // 실패 기록보다 먼저 막아, 데모 계정으로 틀린 비밀번호를 보내 로그인을 잠그는 것도 할 수 없게 한다.
        demoAccountPolicy.requireNotDemo(user);

        loginAttemptGuard.check(user.getEmail(), clientIp);
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            loginAttemptGuard.recordFailure(user.getEmail(), clientIp);
            throw new BusinessException(ErrorCode.PASSWORD_MISMATCH);
        }
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new BusinessException(ErrorCode.SAME_PASSWORD);
        }

        user.changePassword(passwordEncoder.encode(newPassword), LocalDateTime.now(clock));
        refreshTokenRepository.deleteAllByUserId(user.getId());
        pushSubscriptionRepository.deleteAllByUserId(user.getId());
        loginAttemptGuard.recordSuccess(user.getEmail());
        // 인증 캐시를 비워 이미 발급된 access token 이 다음 요청부터 막히게 한다(UserAccessCache).
        eventPublisher.publishEvent(new UserAccessChangedEvent(user.getId()));
    }
}
