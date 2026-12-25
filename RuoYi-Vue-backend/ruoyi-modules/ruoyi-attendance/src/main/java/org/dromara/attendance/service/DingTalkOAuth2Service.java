package org.dromara.attendance.service;

import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.config.AttendanceDingTalkProperties;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Web OAuth2 扫码登录（PC 端，阶段 2d 平移原 DingTalkOAuth2Service）。
 *
 * <p>链路：authorize-url（含 state）→ login.dingtalk.com 扫码 → 回调 code+state →
 * userAccessToken → /v1.0/contact/users/me 拿 unionId → getbyunionid 换企业 userid →
 * 与免登共用 loginByUserid。token 不进 URL：回调只发一次性登录码（5 分钟、用一次即删），
 * 前端 POST /token 换 {token, user}。state 后端生成校验防 CSRF（10 分钟）。
 * mock 模式 authorize-url 直指回调（code=mock:zhangsan），全链路可联调。</p>
 */
@Service
public class DingTalkOAuth2Service {

    private static final String AUTHORIZE_URL = "https://login.dingtalk.com/oauth2/auth";
    private static final long STATE_TTL_MILLIS = 10 * 60 * 1000L;
    private static final long LOGIN_CODE_TTL_MILLIS = 5 * 60 * 1000L;

    private final DingTalkClient client;
    private final DingTalkAuthService authService;
    private final AttendanceDingTalkProperties props;
    private final ObjectMapper mapper = new ObjectMapper();
    private final RestClient restClient = RestClient.create();
    private final ConcurrentHashMap<String, Long> states = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, IssuedLogin> loginCodes = new ConcurrentHashMap<>();

    private record IssuedLogin(String token, Object user, long expiresAt) {
    }

    public DingTalkOAuth2Service(DingTalkClient client, DingTalkAuthService authService) {
        this.client = client;
        this.authService = authService;
        this.props = client.properties();
    }

    /** 扫码授权地址 + state（前端存 sessionStorage 待回调比对）。 */
    public Map<String, String> authorizeUrl() {
        purgeExpired();
        String state = UUID.randomUUID().toString().replace("-", "");
        states.put(state, System.currentTimeMillis());
        String redirectUri = props.getOauth2().getRedirectUri();
        String url = client.isMockMode()
                ? redirectUri + "?code=" + urlEncode("mock:zhangsan") + "&state=" + urlEncode(state)
                : AUTHORIZE_URL + "?redirect_uri=" + urlEncode(redirectUri)
                        + "&response_type=code&client_id=" + urlEncode(props.getAppKey())
                        + "&scope=openid&state=" + urlEncode(state) + "&prompt=consent";
        return Map.of("url", url, "state", state);
    }

    /** 钉钉回调：校验 state、换 userid、完成登录，返回前端重定向地址。 */
    public String handleCallback(String code, String state) {
        String frontend = props.getOauth2().getFrontendBaseUrl();
        try {
            validateState(state);
            if (code == null || code.isBlank()) {
                throw DingTalkAuthService.unauthorized("缺少钉钉授权码");
            }
            Map<String, Object> login;
            if (client.isMockMode()) {
                String userid = code.startsWith("mock:") ? code.substring("mock:".length()) : code;
                login = authService.loginByUserid(userid, "mock-union-" + userid);
            } else {
                String unionid = getUnionidByUserToken(exchangeUserAccessToken(code));
                String userid = getUseridByUnionid(unionid);
                login = authService.loginByUserid(userid, unionid);
            }
            String loginCode = UUID.randomUUID().toString().replace("-", "");
            loginCodes.put(loginCode, new IssuedLogin(String.valueOf(login.get("token")),
                    login.get("user"), System.currentTimeMillis() + LOGIN_CODE_TTL_MILLIS));
            return frontend + "/login?oauth_code=" + loginCode + "&state=" + urlEncode(state);
        } catch (AttendanceException e) {
            return frontend + "/login?oauth_error=" + urlEncode(e.getMessage())
                    + "&state=" + urlEncode(state == null ? "" : state);
        }
    }

    /** 一次性登录码换 {token, user}（用一次即删）。 */
    public Map<String, Object> exchangeLoginCode(String code) {
        purgeExpired();
        if (code == null || code.isBlank()) {
            throw DingTalkAuthService.unauthorized("缺少登录码，请重新扫码");
        }
        IssuedLogin issued = loginCodes.remove(code);
        if (issued == null) {
            throw DingTalkAuthService.unauthorized("登录码无效或已使用，请重新扫码");
        }
        if (System.currentTimeMillis() > issued.expiresAt()) {
            throw DingTalkAuthService.unauthorized("登录已过期，请重新扫码");
        }
        return Map.of("token", issued.token(), "user", issued.user());
    }

    private void validateState(String state) {
        if (state == null || state.isBlank()) {
            throw DingTalkAuthService.unauthorized("缺少 state 参数，请重新扫码");
        }
        Long createdAt = states.remove(state);
        if (createdAt == null) {
            throw DingTalkAuthService.unauthorized("state 已过期或无效，请重新扫码");
        }
        if (System.currentTimeMillis() - createdAt > STATE_TTL_MILLIS) {
            throw DingTalkAuthService.unauthorized("扫码已超时，请重新扫码");
        }
    }

    private void purgeExpired() {
        long now = System.currentTimeMillis();
        states.entrySet().removeIf(e -> now - e.getValue() > STATE_TTL_MILLIS);
        loginCodes.entrySet().removeIf(e -> now > e.getValue().expiresAt());
    }

    /** authCode → userAccessToken（一次性，5 分钟）。 */
    private String exchangeUserAccessToken(String code) {
        JsonNode node;
        try {
            String resp = restClient.post()
                    .uri(props.getApiBaseUrl() + "/v1.0/oauth2/userAccessToken")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("clientId", props.getAppKey(), "clientSecret", props.getAppSecret(),
                            "code", code, "grantType", "authorization_code"))
                    .retrieve().body(String.class);
            node = resp == null ? null : mapper.readTree(resp);
        } catch (Exception e) {
            throw DingTalkAuthService.unauthorized("钉钉扫码登录失败：无法访问钉钉接口，请检查网络是否正常");
        }
        String token = node == null ? "" : node.path("accessToken").asString("");
        if (token.isBlank()) {
            throw DingTalkAuthService.unauthorized("钉钉扫码登录失败（授权码无效或已过期），请重新扫码");
        }
        return token;
    }

    /** userAccessToken → unionId（需 Contact.User.Read 权限）。 */
    private String getUnionidByUserToken(String userAccessToken) {
        JsonNode node;
        try {
            String resp = restClient.get()
                    .uri(props.getApiBaseUrl() + "/v1.0/contact/users/me")
                    .header("x-acs-dingtalk-access-token", userAccessToken)
                    .retrieve().body(String.class);
            node = resp == null ? null : mapper.readTree(resp);
        } catch (Exception e) {
            throw DingTalkAuthService.unauthorized("钉钉扫码登录失败：无法访问钉钉接口，请检查网络是否正常");
        }
        String unionid = node == null ? "" : node.path("unionId").asString("");
        if (unionid.isBlank()) {
            throw DingTalkAuthService.unauthorized(
                    "钉钉扫码登录失败：未取到用户标识，请确认应用已申请 Contact.User.Read 权限并获管理员授权");
        }
        return unionid;
    }

    /** unionId → 企业 userid（非本企业报 60121，登录终止）。 */
    private String getUseridByUnionid(String unionid) {
        JsonNode node = client.postJson("/topapi/user/getbyunionid",
                client.appAccessToken(), Map.of("unionid", unionid));
        if (node == null || node.path("errcode").asInt(-1) != 0) {
            throw DingTalkAuthService.unauthorized("该钉钉账号不属于本企业或尚未绑定员工档案，请联系管理员");
        }
        String userid = node.path("result").path("userid").asString("");
        if (userid.isBlank()) {
            throw DingTalkAuthService.unauthorized("该钉钉账号不属于本企业或尚未绑定员工档案，请联系管理员");
        }
        return userid;
    }

    private String urlEncode(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
