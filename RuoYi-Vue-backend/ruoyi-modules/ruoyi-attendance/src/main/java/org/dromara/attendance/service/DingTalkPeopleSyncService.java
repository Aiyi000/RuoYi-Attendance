package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.dromara.attendance.domain.AttendanceGroupEntity;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.mapper.AttendanceGroupMapper;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.IamProvisioningMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 钉钉人员同步（阶段 2d 平移原 DingTalkService.syncEmployees/syncMockEmployees）。
 *
 * <p>真实模式调考勤组员详情接口逐条入库；mock 模式内置 8 名演示员工。
 * 写入 att_employee 口径：姓名/部门以钉钉为准覆盖；<b>已有考勤组归属不覆盖</b>
 * （只给新员工/未分组员工设默认组，保护本地自定义分组，原口径）；
 * 入职日期/行顺序只在为空时补。部门映射 IAM 部门树：按名称匹配，同名取首个；
 * 匹配不到自动建部门（挂根节点，见 IamProvisioningMapper），管理员事后可在
 * IAM 页面调整层级。考勤组：钉钉 group_id 是字符串，本地组是雪花主键，
 * 按组名「钉钉考勤组 {groupId}」找/建本地组承接新员工。</p>
 */
@Service
public class DingTalkPeopleSyncService {

    private final DingTalkClient client;
    private final EmployeeMapper employeeMapper;
    private final AttendanceGroupMapper groupMapper;
    private final IamProvisioningMapper provisioning;

    public DingTalkPeopleSyncService(DingTalkClient client, EmployeeMapper employeeMapper,
                                     AttendanceGroupMapper groupMapper, IamProvisioningMapper provisioning) {
        this.client = client;
        this.employeeMapper = employeeMapper;
        this.groupMapper = groupMapper;
        this.provisioning = provisioning;
    }

    /** 同步结果汇总（接口返回体）。 */
    public record SyncResult(String source, String groupId, int total, int created, int updated,
                             List<String> departmentsCreated, List<Long> employeeIds) {
    }

    @Transactional
    public SyncResult syncEmployees(String gid) {
        String targetGroup = (gid == null || gid.isBlank()) ? client.properties().getGroupId() : gid;
        if (client.isMockMode()) {
            return syncMockEmployees(targetGroup);
        }
        JsonNode result = client.listGroupMembers(client.legacyToken(), targetGroup);
        if (result == null || result.path("errcode").asInt(-1) != 0) {
            throw new AttendanceBusinessException("同步钉钉人员失败（errcode="
                    + (result == null ? -1 : result.path("errcode").asInt(-1)) + "）："
                    + (result == null ? "无响应" : result.path("errmsg").asString("")));
        }
        Long localGroupId = ensureLocalGroup(targetGroup);
        List<String> deptCreated = new ArrayList<>();
        int created = 0;
        int updated = 0;
        List<Long> ids = new ArrayList<>();
        JsonNode members = result.path("result");
        if (members.isArray()) {
            for (JsonNode m : members) {
                String userid = m.path("userid").asString("");
                if (userid.isBlank()) {
                    continue;
                }
                boolean isNew = employeeMapper.findByUserid(userid).isEmpty();
                EmployeeEntity e = upsert(userid, m.path("name").asString(userid),
                        m.path("dept_name").asString(""), localGroupId, null, deptCreated);
                if (isNew) {
                    created++;
                } else {
                    updated++;
                }
                ids.add(e.getId());
            }
        }
        return new SyncResult("DINGTALK", targetGroup, ids.size(), created, updated, deptCreated, ids);
    }

    /** 演示数据：8 名示例员工，分属技术部/人事部/财务部（原 mock 口径）。 */
    @Transactional
    public SyncResult syncMockEmployees(String gid) {
        String[][] demo = {
                {"zhangsan", "张三", "技术部", "2019-03-01"},
                {"lisi", "李四", "技术部", "2021-06-15"},
                {"wangwu", "王五", "技术部", "2023-01-10"},
                {"zhaoliu", "赵六", "人事部", "2015-08-20"},
                {"sunqi", "孙七", "人事部", "2022-04-01"},
                {"zhouba", "周八", "财务部", "2012-11-05"},
                {"wujiu", "吴九", "财务部", "2020-09-01"},
                {"zhengshi", "郑十", "技术部", "2024-07-01"},
        };
        Long localGroupId = ensureLocalGroup(gid);
        List<String> deptCreated = new ArrayList<>();
        int created = 0;
        int updated = 0;
        List<Long> ids = new ArrayList<>();
        for (String[] d : demo) {
            boolean isNew = employeeMapper.findByUserid(d[0]).isEmpty();
            EmployeeEntity e = upsert(d[0], d[1], d[2], localGroupId, LocalDate.parse(d[3]), deptCreated);
            if (isNew) {
                created++;
            } else {
                updated++;
            }
            ids.add(e.getId());
        }
        return new SyncResult("MOCK", gid, ids.size(), created, updated, deptCreated, ids);
    }

    private EmployeeEntity upsert(String userid, String name, String deptName, Long localGroupId,
                                  LocalDate hireDate, List<String> deptCreated) {
        EmployeeEntity e = employeeMapper.findByUserid(userid).orElseGet(EmployeeEntity::new);
        e.setDingtalkUserid(userid);
        e.setName(name);
        Long deptId = resolveDept(deptName, deptCreated);
        if (deptId != null) {
            e.setDeptId(deptId);
        }
        // 只给新员工/未分组员工设考勤组，不覆盖本地自定义分组（原口径）
        if (e.getGroupId() == null) {
            e.setGroupId(localGroupId);
        }
        if (e.getHireDate() == null) {
            e.setHireDate(hireDate != null ? hireDate : LocalDate.now().minusYears(2));
        } else if (hireDate != null) {
            e.setHireDate(hireDate);
        }
        if (e.getStatus() == null || e.getStatus().isBlank()) {
            e.setStatus("ACTIVE");
        }
        if (e.getSortOrder() == null) {
            e.setSortOrder(maxSortOrder(e.getDeptId()) + 1);
        }
        Db.save(employeeMapper, e);
        return e;
    }

    /** 部门名 → IAM 部门 id：按名匹配，匹配不到自动建（挂根节点）并记录。 */
    private Long resolveDept(String deptName, List<String> deptCreated) {
        if (deptName == null || deptName.isBlank()) {
            return null;
        }
        Long existing = provisioning.findDeptIdByName(deptName.trim());
        if (existing != null) {
            return existing;
        }
        long id = IdWorker.getId();
        String code = "DT-" + Integer.toHexString(deptName.trim().hashCode() & 0x7fffffff).toUpperCase();
        provisioning.insertDepartment(id, code, deptName.trim());
        deptCreated.add(deptName.trim());
        return id;
    }

    /** 钉钉考勤组字符串 id → 本地考勤组（按组名找/建，承接新员工默认归属）。 */
    private Long ensureLocalGroup(String dingtalkGroupId) {
        String name = "钉钉考勤组 " + dingtalkGroupId;
        AttendanceGroupEntity group = groupMapper.selectOne(new LambdaQueryWrapper<AttendanceGroupEntity>()
                .eq(AttendanceGroupEntity::getName, name).last("LIMIT 1"));
        if (group != null) {
            return group.getId();
        }
        group = new AttendanceGroupEntity();
        group.setName(name);
        groupMapper.insert(group);
        return group.getId();
    }

    private int maxSortOrder(Long deptId) {
        if (deptId == null) {
            return 0;
        }
        return employeeMapper.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                        .eq(EmployeeEntity::getDeptId, deptId)
                        .isNotNull(EmployeeEntity::getSortOrder))
                .stream().mapToInt(EmployeeEntity::getSortOrder).max().orElse(0);
    }

    /** 同步结果转接口 Map（兼容前端展示字段）。 */
    public static Map<String, Object> toMap(SyncResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", r.source());
        m.put("groupId", r.groupId());
        m.put("total", r.total());
        m.put("created", r.created());
        m.put("updated", r.updated());
        m.put("departmentsCreated", r.departmentsCreated());
        m.put("employeeIds", r.employeeIds());
        return m;
    }
}
