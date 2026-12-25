package org.dromara.attendance.service;

import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;
import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.api.model.LoginUser;
import java.util.HashSet;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamProvisioningMapper;
import org.dromara.attendance.mapper.UserMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 钉钉免登（小程序/H5 微应用内，阶段 2d 平移原 DingTalkAuthService）。
 *
 * <p>链路：前端 dd.getAuthCode 拿 code → 后端应用 token 调
 * POST /topapi/v2/user/getuserinfo 换 userid+unionid → 按 att_employee.dingtalk_userid
 * 匹配员工档案 → 关联 IAM 账号（无账号首次登录自动建普通员工 STAFF_MEMBER 并关联）→
 * Sa-Token 会话（平台 token 机制，Authorization: Bearer）。unionid 首次登录回填档案，
 * 作为免登与扫码两条链路的交汇锚点。被停用账号/停用员工档案一律拒绝，
 * 不借自动建号绕过停用。</p>
 *
 * <p>与平台 social-sso 的边界见 AttendanceDingTalkProperties 类注释：
 * 平台 SSO 无小程序免登、不自动建号，故考勤自带；绑定只落 att_employee，
 * 不写平台 bf_social_binding。mock 模式 code="mock:&lt;userid&gt;" 或 mockUserid 参数。</p>
 */
@Service
public class DingTalkAuthService {

    private final DingTalkClient client;
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final IamProvisioningMapper provisioning;
    private final IamDirectoryMapper iam;

    /** 考勤移动端客户端 id（sys_client 种子行，小程序请求头 clientid 须与此一致）。 */
    public static final String CLIENT_ID = "attendance-app-client";

    public DingTalkAuthService(DingTalkClient client, EmployeeMapper employeeMapper,
                               UserMapper userMapper, IamProvisioningMapper provisioning,
                               IamDirectoryMapper iam) {
        this.client = client;
        this.employeeMapper = employeeMapper;
        this.userMapper = userMapper;
        this.provisioning = provisioning;
        this.iam = iam;
    }

    /** 免登身份（getuserinfo 返回字段）。 */
    public record DingTalkIdentity(String userid, String unionid, String name) {
    }

    /** 免登 code 换身份：POST /topapi/v2/user/getuserinfo。 */
    public DingTalkIdentity getIdentityByCode(String code) {
        JsonNode node = client.postJson("/topapi/v2/user/getuserinfo",
                client.appAccessToken(), Map.of("code", code));
        if (node == null || node.path("errcode").asInt(-1) != 0) {
            throw unauthorized("钉钉免登校验失败（"
                    + (node == null ? "无响应" : node.path("errmsg").asString("授权码无效或已过期"))
                    + "），请重新打开小程序");
        }
        JsonNode result = node.path("result");
        String userid = result.path("userid").asString("");
        if (userid.isBlank()) {
            throw unauthorized("钉钉免登校验失败：未取到用户标识");
        }
        return new DingTalkIdentity(userid, result.path("unionid").asString(null),
                result.path("name").asString(null));
    }

    /**
     * 按钉钉 userid 查 unionid：POST /topapi/v2/user/get（需 qyapi_get_member）。
     * 审批钩子建待办时档案无 unionid 就现查现补；mock 直接返回 mock-union-{userid}。
     */
    public String getUnionidByUserid(String userid) {
        if (userid == null || userid.isBlank()) {
            return null;
        }
        if (client.isMockMode()) {
            return "mock-union-" + userid;
        }
        JsonNode node = client.postJson("/topapi/v2/user/get",
                client.appAccessToken(), Map.of("userid", userid));
        if (node == null || node.path("errcode").asInt(-1) != 0) {
            return null;
        }
        String unionid = node.path("result").path("unionid").asString("");
        return unionid.isBlank() ? null : unionid;
    }

    /** 免登登录：code → 员工 → 账号 → 会话，返回 {token, user}。 */
    @Transactional
    public Map<String, Object> loginByCode(String code, String mockUserid) {
        String userid;
        String unionid;
        if (client.isMockMode()) {
            userid = resolveMockUserid(code, mockUserid);
            unionid = "mock-union-" + userid;
        } else {
            if (code == null || code.isBlank()) {
                throw unauthorized("缺少钉钉授权码");
            }
            DingTalkIdentity identity = getIdentityByCode(code);
            userid = identity.userid();
            unionid = identity.unionid();
        }
        EmployeeEntity employee = employeeMapper.findByUserid(userid)
                .orElseThrow(() -> unauthorized("该钉钉账号尚未绑定员工档案，请联系管理员"));
        return loginByEmployee(employee, unionid);
    }

    /** 钉钉身份 → 本系统登录（免登与 OAuth2 扫码共用）。 */
    @Transactional
    public Map<String, Object> loginByUserid(String userid, String unionid) {
        EmployeeEntity employee = employeeMapper.findByUserid(userid)
                .orElseThrow(() -> unauthorized("该钉钉账号尚未绑定员工档案，请联系管理员"));
        return loginByEmployee(employee, unionid);
    }

    private Map<String, Object> loginByEmployee(EmployeeEntity employee, String unionid) {
        if ("DISABLED".equals(employee.getStatus())) {
            throw unauthorized("该员工档案已被停用，请联系管理员");
        }
        if (unionid != null && (employee.getDingtalkUnionid() == null
                || employee.getDingtalkUnionid().isBlank())) {
            employee.setDingtalkUnionid(unionid);
            Db.save(employeeMapper, employee);
        }
        User user = userMapper.findByEmployeeId(employee.getId())
                .orElseGet(() -> createEmployeeAccount(employee));
        if (!user.isEnabled()) {
            throw unauthorized("该账号已被停用");
        }
        // 若依会话口径：组装 LoginUser（角色键/菜单权限查 sys_*）后 LoginHelper.login，
        // 必须带 clientid extra，否则 SecurityConfig 校验后续请求会被拦。
        LoginUser loginUser = buildLoginUser(user);
        SaLoginParameter model = new SaLoginParameter();
        model.setDeviceType("app");
        model.setExtra(LoginHelper.CLIENT_KEY, CLIENT_ID);
        model.setExtra(LoginHelper.CLIENT_ACCESS_PATH_KEY, "/attendance/**");
        LoginHelper.login(loginUser, model);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", StpUtil.getTokenValue());
        result.put("user", publicUser(user, employee));
        return result;
    }

    /**
     * 首次登录自动建号：员工档案存在但未关联账号时，建普通员工（STAFF_MEMBER）账号并关联。
     * 用户名优先钉钉 userid（占用时 emp-{员工id}，再撞加随机后缀）；密码随机哈希，
     * 不支持账号密码登录（需要时管理员在 IAM 重置）。停用账号能被 findByEmployeeId
     * 找到并在上层拒绝，不会走到这里绕过停用。
     */
    private User createEmployeeAccount(EmployeeEntity employee) {
        String username = employee.getDingtalkUserid();
        if (username == null || username.isBlank() || provisioning.countUsername(username) > 0) {
            username = "emp-" + employee.getId();
        }
        if (provisioning.countUsername(username) > 0) {
            username = username + "-" + UUID.randomUUID().toString().substring(0, 8);
        }
        long userId = IdWorker.getId();
        String passwordHash = BCrypt.hashpw(UUID.randomUUID().toString());
        provisioning.insertUser(userId, username, passwordHash, employee.getName(), employee.getDeptId());
        Long roleId = provisioning.findRoleIdByCode("employee");
        if (roleId != null) {
            provisioning.insertUserRole(IdWorker.getId(), userId, roleId);
        }
        provisioning.linkEmployeeAccount(employee.getId(), userId);
        employee.setUserId(userId);
        return userMapper.selectById(userId);
    }

    /** mock 解析 userid：mockUserid 参数优先，其次 code="mock:<userid>"，再其次 code 本身是员工 userid。 */
    private String resolveMockUserid(String code, String mockUserid) {
        if (mockUserid != null && !mockUserid.isBlank()) {
            return mockUserid;
        }
        if (code != null && code.startsWith("mock:")) {
            return code.substring("mock:".length());
        }
        if (code != null && !code.isBlank() && employeeMapper.findByUserid(code).isPresent()) {
            return code;
        }
        throw unauthorized("演示模式：请用 mock:<钉钉userid> 作为 code，或传 mockUserid 参数");
    }

    /** 组装若依 LoginUser：角色键与菜单权限直查 sys_user_role/sys_role_menu/sys_menu。 */
    private LoginUser buildLoginUser(User user) {
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(user.getId());
        loginUser.setDeptId(user.getDepartmentId());
        loginUser.setDeptName(user.getDepartment());
        loginUser.setUsername(user.getUsername());
        loginUser.setNickname(user.getDisplayName());
        loginUser.setUserType("sys_user");
        loginUser.setClientKey("attendance");
        loginUser.setDeviceType("app");
        loginUser.setRolePermission(new HashSet<>(iam.roleKeysByUserId(user.getId())));
        loginUser.setMenuPermission(new HashSet<>(iam.menuPermsByUserId(user.getId())));
        return loginUser;
    }

    private Map<String, Object> publicUser(User user, EmployeeEntity employee) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", user.getId());
        m.put("username", user.getUsername());
        m.put("displayName", user.getDisplayName());
        m.put("role", user.getRole() == null ? null : user.getRole().name());
        m.put("department", user.getDepartment());
        m.put("departmentId", user.getDepartmentId());
        m.put("employeeId", employee.getId());
        return m;
    }

    static AttendanceException unauthorized(String message) {
        return new AttendanceException(401, message);
    }
}
