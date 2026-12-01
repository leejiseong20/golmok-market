package com.golmok.market.domain.auth;

import com.golmok.market.domain.region.Region;
import com.golmok.market.domain.region.RegionRepository;
import com.golmok.market.domain.user.User;
import com.golmok.market.domain.user.UserRegion;
import com.golmok.market.domain.user.UserRegionRepository;
import com.golmok.market.domain.user.UserRepository;
import com.golmok.market.global.security.JwtTokenProvider;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * auth 패키지에 두는 이유: 로그인 실패 기록을 비우는 LoginAttemptGuard.reset() 이 패키지 전용이다
 * (PasswordChangeApiTest 와 같다).
 *
 * README 에 비밀번호가 공개된 데모 계정은 계정 자체를 바꾸는 동작을 할 수 없다(DemoAccountPolicy).
 * 다음 방문자가 로그인하지 못하거나 이상한 화면을 보게 되는 것을 막는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DemoAccountApiTest {

    private static final String PASSWORD = "Golmok123!";
    private static final String DEMO_EMAIL = "demo4@golmok.test";
    private static final String YEOKSAM = "{\"lat\": 37.5006, \"lng\": 127.0366}";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired UserRegionRepository userRegionRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtTokenProvider tokenProvider;
    @Autowired LoginAttemptGuard loginAttemptGuard;
    @Autowired EntityManager em;

    private User demo;
    private String demoToken;
    private Region yeoksam;
    private Region seogyo;

    @BeforeEach
    void 준비() {
        loginAttemptGuard.reset();
        yeoksam = regionRepository.save(Region.create("서울특별시", "강남구", "역삼동", 37.5006, 127.0366));
        seogyo = regionRepository.save(Region.create("서울특별시", "마포구", "서교동", 37.5520, 126.9180));
        demo = userRepository.save(User.builder().email(DEMO_EMAIL)
                .password(passwordEncoder.encode(PASSWORD)).nickname("골목이웃").build());
        userRegionRepository.save(UserRegion.verify(demo, yeoksam, true));
        userRegionRepository.save(UserRegion.verify(demo, seogyo, false));
        demoToken = tokenProvider.createAccessToken(demo.getId(), demo.getRole());
        em.flush();
        em.clear();
    }

    @AfterEach
    void 정리() {
        loginAttemptGuard.reset();
    }

    private MockHttpServletRequestBuilder asDemo(MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + demoToken).contentType(MediaType.APPLICATION_JSON);
    }

    private static void expectLocked(ResultActions result) throws Exception {
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEMO_ACCOUNT_LOCKED"));
    }

    private User reloadDemo() {
        em.flush();
        em.clear();
        return userRepository.findById(demo.getId()).orElseThrow();
    }

    private List<Long> demoRegionIds() {
        em.flush();
        em.clear();
        return userRegionRepository.findAllWithRegion(demo.getId()).stream()
                .map(userRegion -> userRegion.getRegion().getId())
                .toList();
    }

    // ---------- 화면용 표시 ----------

    @Test
    void 데모_계정의_내_정보에는_demo_가_true_이고_일반_계정은_false_다() throws Exception {
        mockMvc.perform(asDemo(get("/api/users/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(true));

        User member = userRepository.save(User.builder().email("me@example.com").password("hash").nickname("이웃").build());
        mockMvc.perform(get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenProvider.createAccessToken(member.getId(), member.getRole())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(false));
    }

    // ---------- 막는 것 ----------

    @Test
    void 맞는_현재_비밀번호로도_데모_계정의_비밀번호는_바꿀_수_없다() throws Exception {
        expectLocked(mockMvc.perform(asDemo(patch("/api/users/me/password"))
                .content("{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"Changed456@\"}")));

        assertThat(passwordEncoder.matches(PASSWORD, reloadDemo().getPassword())).isTrue();
        // 공개된 비밀번호로 다음 사람이 그대로 로그인할 수 있다.
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DEMO_EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void 데모_계정으로_틀린_현재_비밀번호를_거듭_보내도_데모_로그인이_잠기지_않는다() throws Exception {
        // 실패 기록보다 먼저 막으므로, 비밀번호 변경 API 로 데모 계정의 로그인을 10분 잠글 수 없다.
        for (int i = 0; i < 6; i++) {
            expectLocked(mockMvc.perform(asDemo(patch("/api/users/me/password"))
                    .content("{\"currentPassword\":\"Wrong999!\",\"newPassword\":\"Changed456@\"}")));
        }
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DEMO_EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    private ResultActions login(String email, String password, String ip) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .header("X-Forwarded-For", ip)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    @Test
    void 틀린_비밀번호로_거듭_로그인해도_데모_계정은_이메일_기준으로_잠기지_않는다() throws Exception {
        // 비밀번호가 공개된 계정이라 이메일 잠금이 지킬 것이 없다. 세면 누구든 5번 틀려 모든 방문자의 데모 로그인을 막는다.
        for (int i = 0; i < LoginAttemptGuard.EMAIL_LIMIT + 1; i++) {
            login(DEMO_EMAIL, "Wrong999!", "203.0.113.10").andExpect(status().isUnauthorized());
        }
        // 다른 곳(면접관)에서도, 틀렸던 곳에서도 맞는 비밀번호로 들어갈 수 있다.
        login(DEMO_EMAIL, PASSWORD, "198.51.100.20").andExpect(status().isOk());
        login(DEMO_EMAIL, PASSWORD, "203.0.113.10").andExpect(status().isOk());
    }

    @Test
    void 데모_계정이어도_같은_IP_의_반복_실패는_막는다() throws Exception {
        // 이메일 기준만 뺐다. 한 곳에서 계속 두드리는 것은 IP 기준이 그대로 막는다.
        for (int i = 0; i < LoginAttemptGuard.IP_LIMIT; i++) {
            login(DEMO_EMAIL, "Wrong999!", "203.0.113.30").andExpect(status().isUnauthorized());
        }
        login(DEMO_EMAIL, PASSWORD, "203.0.113.30").andExpect(status().isTooManyRequests());
        // 그 IP 만 막혔다. 다른 방문자는 그대로 들어온다.
        login(DEMO_EMAIL, PASSWORD, "198.51.100.40").andExpect(status().isOk());
    }

    @Test
    void 데모_목록에_없는_계정은_여전히_이메일_기준으로_잠긴다() throws Exception {
        userRepository.save(User.builder().email("pwcheck-lock@golmok.test")
                .password(passwordEncoder.encode(PASSWORD)).nickname("확인용").build());
        for (int i = 0; i < LoginAttemptGuard.EMAIL_LIMIT; i++) {
            login("pwcheck-lock@golmok.test", "Wrong999!", "203.0.113.50").andExpect(status().isUnauthorized());
        }
        // 다른 IP 에서 맞는 비밀번호를 보내도 그 이메일은 잠겨 있다.
        login("pwcheck-lock@golmok.test", PASSWORD, "198.51.100.60").andExpect(status().isTooManyRequests());
    }

    @Test
    void 데모_계정은_탈퇴할_수_없다() throws Exception {
        expectLocked(mockMvc.perform(asDemo(delete("/api/users/me")).content("{\"password\":\"" + PASSWORD + "\"}")));

        User reloaded = reloadDemo();
        assertThat(reloaded.isWithdrawn()).isFalse();
        assertThat(reloaded.getEmail()).isEqualTo(DEMO_EMAIL);
    }

    @Test
    void 데모_계정은_닉네임과_사진을_바꿀_수_없다() throws Exception {
        expectLocked(mockMvc.perform(asDemo(patch("/api/users/me"))
                .content("{\"nickname\":\"바뀐이름\",\"profileImageUrl\":null}")));

        assertThat(reloadDemo().getNickname()).isEqualTo("골목이웃");
    }

    @Test
    void 데모_계정은_동네를_지우거나_대표를_바꿀_수_없다() throws Exception {
        List<Long> before = demoRegionIds();

        expectLocked(mockMvc.perform(asDemo(delete("/api/users/me/regions/" + yeoksam.getId()))));
        expectLocked(mockMvc.perform(asDemo(patch("/api/users/me/regions/" + seogyo.getId() + "/primary"))));

        assertThat(demoRegionIds()).isEqualTo(before);
        assertThat(userRegionRepository.findAllWithRegion(demo.getId()).getFirst().getRegion().getId())
                .as("대표 동네가 그대로 역삼동이다").isEqualTo(yeoksam.getId());
    }

    @Test
    void 동네가_없는_데모_계정도_동네를_인증해_상품을_올릴_수_있다() throws Exception {
        // 처음에 인증까지 막았더니, 동네가 없는 데모 계정으로는 상품 등록 창에서 막혔다.
        User fresh = userRepository.save(User.builder().email("demo1@golmok.test")
                .password(passwordEncoder.encode(PASSWORD)).nickname("데모하나").build());
        String token = tokenProvider.createAccessToken(fresh.getId(), fresh.getRole());

        mockMvc.perform(post("/api/users/me/regions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(YEOKSAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(yeoksam.getId()))
                .andExpect(jsonPath("$[0].isPrimary").value(true));
    }

    @Test
    void 이미_동네가_있는_데모_계정이_다시_인증해도_대표는_그대로다() throws Exception {
        mockMvc.perform(asDemo(post("/api/users/me/regions")).content("{\"lat\": 37.5520, \"lng\": 126.9180}"))
                .andExpect(status().isOk());

        assertThat(userRegionRepository.findAllWithRegion(demo.getId()).getFirst().getRegion().getId())
                .as("서교동을 다시 인증해도 대표는 역삼동").isEqualTo(yeoksam.getId());
    }

    // ---------- 막지 않는 것 ----------

    @Test
    void 같은_도메인이어도_데모_목록에_없는_계정은_막지_않는다() throws Exception {
        // 실제 서버 확인용 임시 계정(pwcheck-·withdraw- 등)은 비밀번호 변경·탈퇴를 확인하는 게 목적이다.
        User checker = userRepository.save(User.builder().email("pwcheck-1@golmok.test").password("hash").nickname("확인용").build());
        mockMvc.perform(patch("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenProvider.createAccessToken(checker.getId(), checker.getRole()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"확인용2\",\"profileImageUrl\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("확인용2"))
                .andExpect(jsonPath("$.demo").value(false));
    }
}
