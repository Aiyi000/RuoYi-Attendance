package org.dromara.attendance.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 若依主数据开通写入（钉钉同步/免登专用受控例外，幂等守卫）：
 * ① 人员同步按部门名匹配不到时自动建部门（挂根节点）；
 * ② 免登/扫码首次登录自动建普通员工账号（employee 角色、随机密码 BCrypt，
 * 不支持账号密码登录）并回填员工档案 user_id。日常维护走若依系统管理页面。
 */
@Mapper
public interface IamProvisioningMapper {

    @Select("SELECT dept_id FROM sys_dept WHERE dept_name = #{deptName} AND del_flag = '0' ORDER BY dept_id LIMIT 1")
    Long findDeptIdByName(@Param("deptName") String deptName);

    /** 自动建部门（根节点下，ancestors='0'）。deptCode 参数保留签名兼容，sys_dept 无此列不落库。 */
    @Insert("INSERT INTO sys_dept (dept_id, parent_id, ancestors, dept_name, order_num, status, del_flag, create_time) "
            + "VALUES (#{id}, 0, '0', #{deptName}, 999, '0', '0', NOW())")
    int insertDepartment(@Param("id") long id, @Param("deptCode") String deptCode,
                         @Param("deptName") String deptName);

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_name = #{username}")
    long countUsername(@Param("username") String username);

    @Insert("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag, create_time) "
            + "VALUES (#{id}, #{departmentId}, #{username}, #{displayName}, 'sys_user', #{passwordHash}, '0', '0', NOW())")
    int insertUser(@Param("id") long id, @Param("username") String username,
                   @Param("passwordHash") String passwordHash, @Param("displayName") String displayName,
                   @Param("departmentId") Long departmentId);

    @Select("SELECT role_id FROM sys_role WHERE role_key = #{roleCode} AND del_flag = '0' ORDER BY role_id LIMIT 1")
    Long findRoleIdByCode(@Param("roleCode") String roleCode);

    @Insert("INSERT IGNORE INTO sys_user_role (user_id, role_id) VALUES (#{userId}, #{roleId})")
    int insertUserRole(@Param("id") long id, @Param("userId") long userId, @Param("roleId") long roleId);

    @Update("UPDATE att_employee SET user_id = #{userId} WHERE id = #{employeeId} AND del_flag = '0'")
    int linkEmployeeAccount(@Param("employeeId") long employeeId, @Param("userId") long userId);
}
