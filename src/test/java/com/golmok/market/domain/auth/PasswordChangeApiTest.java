package com.golmok.market.domain.auth;

import com.golmok.market.domain.push.PushSubscription;
import com.golmok.market.domain.push.PushSubscriptionRepository;
import com.golmok.market.domain.user.User;
import com.golmok.market.domain.user.UserRepository;
import com.golmok.market.domain.user.UserStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 비밀번호 변경(PATCH /api/users/me/password).
 *
 * 실패 횟수 제한(LoginAttemptGuard)은 빈 하나를 모든 테스트가 나눠 쓴다. 이 클래스는 일부러 실패를 쌓으므로
 * 앞뒤로 비운다(같은 IP 127.0.0.1 의 기록이 다른 테스트 클래스의 로그인을 막지 않게). reset() 이 패키지 전용이라 auth 패키지에 둔다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PasswordChangeApiTest {

    private static final String EMAIL = "pw@test.com";
    private static final String PASSWORD = "Golmok123!";
    private static final String NEW_PASSWORD = "Changed456@";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired LoginAttemptGuard loginAttemptGuard;
    @Autowired ObjectMapper objectMapper;
    @Autowired EntityManager em;
    @Autowired PushSubscriptionRepository pushSubscriptions;

    User member;

    @BeforeEach
    void 준비() {
        loginAttemptGuard.reset();
        member = users.save(User.builder().email(EMAIL).password(passwordEncoder.encode(PASSWORD)).nickname("비번주인").build());
    }

    @AfterEach
    void 정리() {
        loginAttemptGuard.reset();
    }

    /** 로그인해 { accessToken, refreshToken } 을 받는다. */
    private JsonNode login(String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json("email", EMAIL, "password", password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private ResultActions change(String accessToken, String current, String next) throws Exception {
        return mvc.perform(patch("/api/users/me/password").header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON).content(json("currentPassword", current, "newPassword", next)));
    }

    private ResultActions me(String accessToken) throws Exception {
        return mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + accessToken));
    }

    private String json(String... pairs) throws Exception {
        var node = objectMapper.createObjectNode();
        for (int i = 0; i < pairs.length; i += 2) {
            node.put(pairs[i], pairs[i + 1]);
        }
        return objectMapper.writeValueAsString(node);
    }

    @Test
    void 바꾸면_이미_받은_토큰이_모두_막히고_새_비밀번호로만_로그인된다() throws Exception {
        JsonNode phone = login(PASSWORD);   // 다른 기기
        JsonNode here = login(PASSWORD);    // 지금 바꾸는 기기
        // 먼저 한 번 요청해 인증 캐시에 "정상"을 담아 둔다. 캐시를 비우지 못하면 이 값 때문에 아래 검사가 통과해 버린다.
        me(phone.get("accessToken").asText()).andExpect(status().isOk());
        // 다른 기기의 푸시 구독. 로그아웃시킨 기기로 채팅 알림이 계속 가면 안 된다.
        pushSubscriptions.save(PushSubscription.of(member, "https://fcm.googleapis.com/fcm/send/phone", "p256dh", "auth"));

        change(here.get("accessToken").asText(), PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
        assertThat(pushSubscriptions.count()).isZero();

        // access token: 이 기기·다른 기기 모두 401 INVALID_TOKEN(프론트는 세션을 지우고 다시 로그인시킨다).
        me(phone.get("accessToken").asText())
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        me(here.get("accessToken").asText())
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        // refresh token: 모두 지워져 재발급도 안 된다.
        mvc.perform(post("/api/auth/reissue").contentType(MediaType.APPLICATION_JSON)
                        .content(json("refreshToken", phone.get("refreshToken").asText())))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        // 옛 비밀번호는 안 되고, 새 비밀번호로 받은 토큰은 바로 쓸 수 있다.
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json("email", EMAIL, "password", PASSWORD)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
        me(login(NEW_PASSWORD).get("accessToken").asText()).andExpect(status().isOk());
    }

    @Test
    void 현재_비밀번호가_틀리면_바꾸지_않는다() throws Exception {
        String token = login(PASSWORD).get("accessToken").asText();

        change(token, "Wrong123!", NEW_PASSWORD)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));

        me(token).andExpect(status().isOk());
        em.flush();
        em.clear();
        assertThat(passwordEncoder.matches(PASSWORD, users.findById(member.getId()).orElseThrow().getPassword())).isTrue();
    }

    @Test
    void 지금과_같은_비밀번호로는_바꿀_수_없다() throws Exception {
        String token = login(PASSWORD).get("accessToken").asText();

        change(token, PASSWORD, PASSWORD)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAME_PASSWORD"));
        me(token).andExpect(status().isOk());
    }

    @Test
    void 새_비밀번호는_가입과_같은_규칙을_따른다() throws Exception {
        String token = login(PASSWORD).get("accessToken").asText();

        // 특수문자 없음 · 8자 미만 · 한글
        for (String weak : new String[] {"Password123", "Ab1!", "비밀번호123!abc"}) {
            change(token, PASSWORD, weak)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.errors[0].field").value("newPassword"));
        }
        change(token, "", NEW_PASSWORD)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("currentPassword"));
    }

    @Test
    void 현재_비밀번호를_연속으로_틀리면_맞는_비밀번호도_막고_로그인도_함께_잠긴다() throws Exception {
        String token = login(PASSWORD).get("accessToken").asText();

        for (int i = 0; i < LoginAttemptGuard.EMAIL_LIMIT; i++) {
            change(token, "Wrong123!", NEW_PASSWORD).andExpect(status().isBadRequest());
        }

        // 잠긴 동안에는 맞는 비밀번호도 막는다(맞히는 순간 통과시키면 잠금이 대입을 늦추지 못한다).
        change(token, PASSWORD, NEW_PASSWORD)
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("TOO_MANY_LOGIN_ATTEMPTS"));
        // 로그인과 같은 기록이라 로그인도 잠긴다(변경 5번 + 로그인 5번으로 횟수를 두 배로 쓰지 못하게).
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json("email", EMAIL, "password", PASSWORD)))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void 정지된_회원은_바꿀_수_없다() throws Exception {
        String token = login(PASSWORD).get("accessToken").asText();
        em.createQuery("update User u set u.status = :status where u.id = :id")
                .setParameter("status", UserStatus.SUSPENDED).setParameter("id", member.getId()).executeUpdate();
        em.clear();

        change(token, PASSWORD, NEW_PASSWORD)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("USER_NOT_ACTIVE"));
    }

    @Test
    void 로그인하지_않으면_401() throws Exception {
        mvc.perform(patch("/api/users/me/password").contentType(MediaType.APPLICATION_JSON)
                        .content(json("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD)))
                .andExpect(status().isUnauthorized());
    }
}
