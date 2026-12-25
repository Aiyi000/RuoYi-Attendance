package org.dromara.attendance.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 考勤插件钉钉集成配置（{@code attendance.dingtalk.*}，阶段 2d 平移）。
 *
 * <p>全部配置项均可经环境变量覆盖（见 application.yml 的 {@code BF_ATT_DINGTALK_*} 占位），
 * 默认值只放占位符且 mock 开启：未填真实 AppKey/AppSecret 时不调用真实钉钉接口。
 * 真实密钥只进环境变量，绝不写入仓库。</p>
 *
 * <p>与平台 social-sso 插件的边界：平台 SSO 只做 Web OAuth2 扫码（openId/unionId 绑定到
 * 已有平台账号，不自动建号、无小程序免登）；考勤的免登/扫码需「钉钉 userid → 员工档案 →
 * 首次登录自动建普通员工账号」语义，故在考勤模块自带实现，绑定关系落在
 * att_employee（dingtalk_userid/unionid + user_id），不写平台 bf_social_binding，
 * 避免两套绑定表互相打架。两边 AppKey 可共用同一企业内部应用，配置各自独立。</p>
 */
@ConfigurationProperties(prefix = "attendance.dingtalk")
public class AttendanceDingTalkProperties {

    /** 企业内部应用 AppKey（占位值时强制演示模式）。 */
    private String appKey = "YOUR_APP_KEY";
    /** 企业内部应用 AppSecret（只经环境变量注入）。 */
    private String appSecret = "";
    /** 考勤组 ID（人员同步默认组）。 */
    private String groupId = "YOUR_GROUP_ID";
    /** 旧版 topapi 域名。 */
    private String baseUrl = "https://oapi.dingtalk.com";
    /** 新版 v1.0 接口域名（免登换 token、待办）。 */
    private String apiBaseUrl = "https://api.dingtalk.com";
    /** 企业内部应用 AgentId（工作通知用）。 */
    private String agentId = "";
    /** 小程序 MiniAppId（待办跳转用，预留）。 */
    private String miniappId = "";
    /** 审批待办/工作通知总开关。 */
    private boolean notifyEnabled = true;
    /** 演示模式：true 或 AppKey 仍是占位值时不调用真实钉钉接口。 */
    private boolean mockMode = true;
    /** 操作人钉钉 userid（假期额度推送 op_userid，空则取首个员工）。 */
    private String opUserid = "";
    /** 机器人 webhook（预留，未接发送逻辑，与原系统一致）。 */
    private String webhookUrl = "";

    private final Todo todo = new Todo();
    private final Oauth2 oauth2 = new Oauth2();
    private final Vacation vacation = new Vacation();
    private final Sync sync = new Sync();

    /** 待办相关。 */
    public static class Todo {
        /** 节点未配超时时待办默认截止时长（小时）。 */
        private long dueHours = 72;

        public long getDueHours() {
            return dueHours;
        }

        public void setDueHours(long dueHours) {
            this.dueHours = dueHours;
        }
    }

    /** Web OAuth2 扫码相关。 */
    public static class Oauth2 {
        /** 钉钉回调地址（须与开放平台配置一致，公网 HTTPS）。 */
        private String redirectUri = "http://localhost:8080/api/v1/public/attendance/dingtalk/oauth2/callback";
        /** 前端基址（回调后 302 到 {frontendBaseUrl}/login）。 */
        private String frontendBaseUrl = "http://localhost:5173";

        public String getRedirectUri() {
            return redirectUri;
        }

        public void setRedirectUri(String redirectUri) {
            this.redirectUri = redirectUri;
        }

        public String getFrontendBaseUrl() {
            return frontendBaseUrl;
        }

        public void setFrontendBaseUrl(String frontendBaseUrl) {
            this.frontendBaseUrl = frontendBaseUrl;
        }
    }

    /** 假期额度相关。 */
    public static class Vacation {
        /** 年假 leave_code（API 创建假期规则时得到）。 */
        private String annualLeaveCode = "YOUR_LEAVE_CODE";

        public String getAnnualLeaveCode() {
            return annualLeaveCode;
        }

        public void setAnnualLeaveCode(String annualLeaveCode) {
            this.annualLeaveCode = annualLeaveCode;
        }
    }

    /** 打卡每日同步相关。 */
    public static class Sync {
        /** 定时同步开关。 */
        private boolean enabled = true;
        /** 定时触发 cron（默认每天 02:00）。 */
        private String cron = "0 0 2 * * *";
        /** 回溯天数（同步前 N 天）。 */
        private int lookbackDays = 3;
        /** 批次间停顿毫秒（防限流）。 */
        private long pauseMs = 200;
        /** 测试钩子：写库中途主动失败验证整单回滚（默认关）。 */
        private boolean testFailWrite = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getCron() {
            return cron;
        }

        public void setCron(String cron) {
            this.cron = cron;
        }

        public int getLookbackDays() {
            return lookbackDays;
        }

        public void setLookbackDays(int lookbackDays) {
            this.lookbackDays = lookbackDays;
        }

        public long getPauseMs() {
            return pauseMs;
        }

        public void setPauseMs(long pauseMs) {
            this.pauseMs = pauseMs;
        }

        public boolean isTestFailWrite() {
            return testFailWrite;
        }

        public void setTestFailWrite(boolean testFailWrite) {
            this.testFailWrite = testFailWrite;
        }
    }

    /** 是否演示模式：mock 开关开或 AppKey 仍是占位值时，不调用真实钉钉接口。 */
    public boolean isMockMode() {
        return mockMode || appKey == null || appKey.isBlank() || "YOUR_APP_KEY".equals(appKey);
    }

    public String getAppKey() {
        return appKey;
    }

    public void setAppKey(String appKey) {
        this.appKey = appKey;
    }

    public String getAppSecret() {
        return appSecret;
    }

    public void setAppSecret(String appSecret) {
        this.appSecret = appSecret;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public String getAgentId() {
        return agentId;
    }

    public void setAgentId(String agentId) {
        this.agentId = agentId;
    }

    public String getMiniappId() {
        return miniappId;
    }

    public void setMiniappId(String miniappId) {
        this.miniappId = miniappId;
    }

    public boolean isNotifyEnabled() {
        return notifyEnabled;
    }

    public void setNotifyEnabled(boolean notifyEnabled) {
        this.notifyEnabled = notifyEnabled;
    }

    public void setMockMode(boolean mockMode) {
        this.mockMode = mockMode;
    }

    public String getOpUserid() {
        return opUserid;
    }

    public void setOpUserid(String opUserid) {
        this.opUserid = opUserid;
    }

    public String getWebhookUrl() {
        return webhookUrl;
    }

    public void setWebhookUrl(String webhookUrl) {
        this.webhookUrl = webhookUrl;
    }

    public Todo getTodo() {
        return todo;
    }

    public Oauth2 getOauth2() {
        return oauth2;
    }

    public Vacation getVacation() {
        return vacation;
    }

    public Sync getSync() {
        return sync;
    }
}
