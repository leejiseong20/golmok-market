package com.golmok.market.domain.user;

import com.golmok.market.global.error.BusinessException;
import com.golmok.market.global.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * README 에 비밀번호가 공개된 데모 계정을 지킨다.
 *
 * 데모 계정은 면접관·방문자가 함께 쓰는 계정이다. 한 사람이 비밀번호를 바꾸거나 탈퇴시키면
 * 그 뒤로 오는 모든 사람이 로그인하지 못하고, 서버에 들어가 다시 넣기 전까지 되돌릴 수 없다.
 * 그래서 "계정 자체"를 바꾸는 동작만 막는다:
 *
 * <pre>
 * 막는 것    비밀번호 변경 · 회원 탈퇴 · 프로필(닉네임·사진) 수정 · 동네 삭제·대표 변경
 * 두는 것    동네 인증(추가), 상품 등록·수정·삭제, 찜, 채팅, 직거래, 후기, 신고·차단 — 서비스를 써 보는 데 필요하고,
 *           망가져도 다른 사람의 로그인을 막지 않으며 데모 데이터를 다시 넣으면 돌아온다.
 * </pre>
 *
 * 프로필을 막는 이유: 닉네임은 그 계정의 상품·채팅 상대로 모두에게 보인다. 누군가 불쾌한 닉네임으로 바꾸면
 * 다음 방문자가 그대로 본다. 동네 삭제·대표 변경을 막는 이유: 대표 동네를 옮기거나 지우면 데모 계정으로
 * 로그인한 홈이 상품 없는 동네가 된다. **동네 인증(추가)은 막지 않는다** — 상품 등록에는 인증한 동네가 필요한데,
 * 처음에 인증까지 막았더니 동네가 없는 데모 계정으로는 상품을 올릴 수 없었다(면접관이 실제로 막혔다).
 * 추가는 대표를 바꾸지 않고(첫 동네만 대표가 된다) 최대 2개라 다음 방문자를 방해하지 않는다.
 *
 * 로그인 실패 잠금도 데모 계정은 이메일 기준으로 세지 않는다(AuthService.login). 공개된 비밀번호라 지킬 것이 없고,
 * 세면 틀린 비밀번호 5번으로 모든 방문자의 데모 로그인을 10분 막을 수 있다. IP 기준 잠금은 그대로 둔다.
 *
 * 도메인(@golmok.test) 전체가 아니라 **이메일 목록**으로 판단한다. 같은 도메인을 실제 서버 확인용 임시 계정
 * (pwcheck-·withdraw-·thumb- 등)도 쓰는데, 그 계정들은 탈퇴·비밀번호 변경을 확인하는 게 목적이다.
 */
@Component
public class DemoAccountPolicy {

    private final Set<String> demoEmails;

    public DemoAccountPolicy(
            @Value("${app.demo.emails:demo1@golmok.test,demo2@golmok.test,demo3@golmok.test,demo4@golmok.test}")
            List<String> demoEmails) {
        this.demoEmails = demoEmails.stream()
                .map(String::trim)
                .filter(email -> !email.isEmpty())
                .map(email -> email.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isDemo(User user) {
        return isDemoEmail(user.getEmail());
    }

    /** 로그인처럼 회원을 찾기 전에 판단해야 할 때 쓴다. 대소문자·앞뒤 공백은 무시한다. */
    public boolean isDemoEmail(String email) {
        return email != null && demoEmails.contains(email.trim().toLowerCase(Locale.ROOT));
    }

    /** 데모 계정이면 403 DEMO_ACCOUNT_LOCKED. */
    public void requireNotDemo(User user) {
        if (isDemo(user)) {
            throw new BusinessException(ErrorCode.DEMO_ACCOUNT_LOCKED);
        }
    }
}
