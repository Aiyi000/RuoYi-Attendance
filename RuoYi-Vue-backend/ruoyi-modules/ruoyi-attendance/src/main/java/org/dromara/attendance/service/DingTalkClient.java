package org.dromara.attendance.service;

import org.dromara.attendance.config.AttendanceDingTalkProperties;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 钉钉 API 客户端（阶段 2d 平移原 DingTalkService + DingTalkAttendanceClient 的调用层）。
 *
 * <p>两套 token：旧版 topapi 用 GET /gettoken（考勤组员/打卡/假期/工作通知）；
 * 新版 v1.0 用 POST /v1.0/oauth2/accessToken（免登换身份、待办），均后端缓存约 7000 秒。
 * 演示模式（mock 开或 AppKey 占位）下调用方不应走到这里——各业务服务先判 isMockMode。</p>
 *
 * <p>异常文案不带请求 URL/请求体：里面含 appsecret/access_token，绝不外泄到日志与前端。</p>
 */
@Service
public class DingTalkClient {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AttendanceDingTalkProperties props;
    private final ObjectMapper mapper = new ObjectMapper();
    private final RestClient restClient = RestClient.create();

    private volatile String cachedLegacyToken;
    private volatile long cachedLegacyExpireAt;
    private volatile String cachedAppToken;
    private volatile long cachedAppExpireAt;

    public DingTalkClient(AttendanceDingTalkProperties props) {
        this.props = props;
    }

    public boolean isMockMode() {
        return props.isMockMode();
    }

    public AttendanceDingTalkProperties properties() {
        return props;
    }

    // ------------------------------------------------------------ token

    /** 旧版 token：GET /gettoken，有效期 2 小时（topapi 接口用）。 */
    public synchronized String legacyToken() {
        long now = System.currentTimeMillis();
        if (cachedLegacyToken != null && now < cachedLegacyExpireAt) {
            return cachedLegacyToken;
        }
        JsonNode node;
        try {
            String resp = restClient.get()
                    .uri(props.getBaseUrl() + "/gettoken?appkey={k}&appsecret={s}",
                            props.getAppKey(), props.getAppSecret())
                    .retrieve().body(String.class);
            node = parse(resp);
        } catch (Exception e) {
            throw new IllegalStateException("获取钉钉 access_token 失败：无法访问钉钉接口，请检查接口地址与网络是否正常");
        }
        if (node == null || node.path("errcode").asInt(-1) != 0) {
            throw new IllegalStateException("获取钉钉 access_token 失败（errcode="
                    + (node == null ? -1 : node.path("errcode").asInt(-1)) + "）："
                    + (node == null ? "无响应" : node.path("errmsg").asString("")));
        }
        cachedLegacyToken = node.path("access_token").asString();
        cachedLegacyExpireAt = now + 7000_000L;
        return cachedLegacyToken;
    }

    /** 新版应用 token：POST /v1.0/oauth2/accessToken（免登/待办用）。 */
    public synchronized String appAccessToken() {
        long now = System.currentTimeMillis();
        if (cachedAppToken != null && now < cachedAppExpireAt) {
            return cachedAppToken;
        }
        JsonNode node;
        try {
            String resp = restClient.post()
                    .uri(props.getApiBaseUrl() + "/v1.0/oauth2/accessToken")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("appKey", props.getAppKey(), "appSecret", props.getAppSecret()))
                    .retrieve().body(String.class);
            node = parse(resp);
        } catch (Exception e) {
            throw new IllegalStateException("获取钉钉 access_token 失败：无法访问钉钉接口，请检查接口地址与网络是否正常");
        }
        if (node == null || node.path("accessToken").asString("").isBlank()) {
            throw new IllegalStateException("获取钉钉 access_token 失败："
                    + (node == null ? "无响应" : node.path("message").asString("未知错误")));
        }
        cachedAppToken = node.path("accessToken").asString();
        long expireIn = node.path("expireIn").asLong(7200);
        cachedAppExpireAt = now + Math.max(60, expireIn - 200) * 1000;
        return cachedAppToken;
    }

    /** token 失效时清缓存（同步重试刷新用）。 */
    public synchronized void evictTokens() {
        cachedLegacyToken = null;
        cachedAppToken = null;
        cachedLegacyExpireAt = 0;
        cachedAppExpireAt = 0;
    }

    // ------------------------------------------------------------ 通用调用

    /** JSON POST 到 baseUrl + path，旧版 token 放 query。errcode!=0 也原样返回，调用方判断。 */
    public JsonNode postJson(String path, String token, Map<String, Object> body) {
        try {
            String resp = restClient.post()
                    .uri(props.getBaseUrl() + path + "?access_token={t}", token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body == null ? Map.of() : body)
                    .retrieve().body(String.class);
            return parse(resp);
        } catch (Exception e) {
            throw new IllegalStateException("调用钉钉接口失败：无法访问钉钉接口，请检查网络是否正常");
        }
    }

    /** 表单 POST（listrecord / getupdatedata 文档示例为 form-urlencoded）。 */
    public JsonNode postForm(String path, String token, Map<String, String> fields) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        fields.forEach(form::add);
        try {
            String resp = restClient.post()
                    .uri(props.getBaseUrl() + path + "?access_token={t}", token)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve().body(String.class);
            return parse(resp);
        } catch (Exception e) {
            throw new IllegalStateException("调用钉钉接口失败：无法访问钉钉接口，请检查网络是否正常");
        }
    }

    /** 新版 v1.0 接口：token 放请求头 x-acs-dingtalk-access-token。 */
    public JsonNode v1(String method, String path, Map<String, Object> body) {
        try {
            RestClient.RequestBodySpec spec = "PUT".equals(method)
                    ? restClient.put().uri(props.getApiBaseUrl() + path)
                    : restClient.post().uri(props.getApiBaseUrl() + path);
            String resp = spec.contentType(MediaType.APPLICATION_JSON)
                    .header("x-acs-dingtalk-access-token", appAccessToken())
                    .body(body == null ? Map.of() : body)
                    .retrieve().body(String.class);
            return parse(resp);
        } catch (Exception e) {
            throw new IllegalStateException("调用钉钉接口失败：无法访问钉钉接口，请检查网络是否正常");
        }
    }

    private JsonNode parse(String resp) {
        if (resp == null || resp.isBlank()) {
            return null;
        }
        try {
            return mapper.readTree(resp);
        } catch (Exception e) {
            throw new IllegalStateException("钉钉接口返回无法解析");
        }
    }

    // ------------------------------------------------------------ 考勤组员（人员同步）

    /** 获取参与考勤人员详情 POST /topapi/attendance/group/member/list。 */
    public JsonNode listGroupMembers(String token, String groupId) {
        return postJson("/topapi/attendance/group/member/list", token, Map.of("group_id", groupId));
    }

    /** 获取参与考勤人员的 userid POST /topapi/attendance/group/memberusers/list。 */
    public JsonNode listGroupMemberUserIds(String token, String groupId) {
        return postJson("/topapi/attendance/group/memberusers/list", token, Map.of("group_id", groupId));
    }

    // ------------------------------------------------------------ 打卡

    /** 获取打卡结果（批量，每日同步主接口）POST /attendance/list。 */
    public JsonNode listPunchResults(String token, String from, String to,
                                     List<String> userIdList, int offset, int limit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("workDateFrom", from);
        body.put("workDateTo", to);
        body.put("userIdList", userIdList);
        body.put("offset", offset);
        body.put("limit", limit);
        return postJson("/attendance/list", token, body);
    }

    /** 获取打卡详情（批量，补明细）POST /attendance/listrecord（表单）。 */
    public JsonNode listPunchDetails(String token, List<String> userIds, String from, String to) {
        Map<String, String> fields = new LinkedHashMap<>();
        try {
            fields.put("userIds", mapper.writeValueAsString(userIds));
        } catch (Exception e) {
            fields.put("userIds", userIds.toString());
        }
        fields.put("checkDateFrom", from);
        fields.put("checkDateTo", to);
        fields.put("isI18n", "false");
        return postForm("/attendance/listrecord", token, fields);
    }

    /** 单人单日考勤数据 POST /topapi/attendance/getupdatedata（单人补查保留）。 */
    public JsonNode getUpdateData(String token, String userid, LocalDate workDate) {
        return postForm("/topapi/attendance/getupdatedata", token,
                Map.of("userid", userid, "work_date", workDate.format(DATE_TIME)));
    }

    // ------------------------------------------------------------ 请假/假期

    /** 请假状态 POST /topapi/attendance/getleavestatus。 */
    public JsonNode getLeaveStatus(String token, List<String> useridList,
                                   long startMs, long endMs, int offset, int size) {
        return postJson("/topapi/attendance/getleavestatus", token, Map.of(
                "userid_list", String.join(",", useridList),
                "start_time", startMs, "end_time", endMs, "offset", offset, "size", size));
    }

    /** 初始化假期额度 POST /topapi/attendance/vacation/quota/init（透传）。 */
    public JsonNode initVacationQuota(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/vacation/quota/init", token, body);
    }

    /** 更新假期额度 POST /topapi/attendance/vacation/quota/update。 */
    public JsonNode updateVacationQuota(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/vacation/quota/update", token, body);
    }

    // ------------------------------------------------------------ 透传（排班/班次/统计，仅超管接口调用）

    public JsonNode listScheduleByDay(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/schedule/listbyday", token, body);
    }

    public JsonNode listScheduleByUsers(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/schedule/listbyusers", token, body);
    }

    public JsonNode listScheduleResultByIds(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/schedule/result/listbyids", token, body);
    }

    public JsonNode listSchedule(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/listschedule", token, body);
    }

    public JsonNode listScheduleSummaries(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/schedule/shift/listbydays", token, body);
    }

    public JsonNode scheduleGroupAsync(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/group/schedule/async", token, body);
    }

    public JsonNode getShiftDetail(String token, String opUserId, long shiftId) {
        return postJson("/topapi/attendance/shift/query", token,
                Map.of("op_user_id", opUserId, "shift_id", shiftId));
    }

    public JsonNode listShifts(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/shift/list", token, body);
    }

    public JsonNode searchShift(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/shift/search", token, body);
    }

    public JsonNode getSimpleGroups(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/getsimplegroups", token, body);
    }

    public JsonNode getPunchResult(String token, Map<String, Object> body) {
        return postJson("/attendance/list", token, body);
    }

    public JsonNode getPunchDetails(String token, Map<String, Object> body) {
        return postJson("/attendance/listrecord", token, body);
    }

    public JsonNode isOpenSmartReport(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/isopensmartreport", token, body);
    }

    public JsonNode getAttColumns(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/getattcolumns", token, body);
    }

    public JsonNode getColumnVal(String token, Map<String, Object> body) {
        return postJson("/topapi/attendance/getcolumnval", token, body);
    }
}
