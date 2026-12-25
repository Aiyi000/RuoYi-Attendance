package org.dromara.attendance.mapper;

import org.dromara.attendance.model.DepartmentOptionView;
import org.dromara.attendance.model.DirectoryUserRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 若依系统目录只读查询（sys_dept/sys_user/sys_role 部门树/账号/角色标记）。
 * 考勤模块不横向依赖 ruoyi-system，主数据以只读 SQL 读取，维护走若依系统管理页面。
 * 角色键口径：superadmin / hr / dept_manager / employee。
 */
@Mapper
public interface IamDirectoryMapper {

    /** 全部启用部门（部门下拉/树展示用）。 */
    @Select("SELECT dept_id AS \"id\", parent_id AS \"parentId\", dept_name AS \"deptName\", order_num AS \"sortOrder\" FROM sys_dept "
            + "WHERE del_flag = '0' AND status = '0' ORDER BY order_num, dept_id")
    List<DepartmentOptionView> listDepartments();

    @Select("SELECT COUNT(*) FROM sys_dept WHERE dept_id = #{deptId} AND del_flag = '0' AND status = '0'")
    long countActiveDepartment(@Param("deptId") Long deptId);

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_id = #{userId} AND del_flag = '0'")
    long countUser(@Param("userId") Long userId);

    String USER_SELECT = "SELECT u.user_id AS \"id\", u.user_name AS \"username\", u.nick_name AS \"displayName\", "
            + "u.dept_id AS \"departmentId\", d.dept_name AS \"deptName\", u.status, "
            + "e.id AS \"employeeId\", "
            + "CASE WHEN EXISTS (SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id "
            + "WHERE ur.user_id = u.user_id AND r.role_key = 'superadmin' AND r.del_flag = '0') THEN 1 ELSE 0 END AS \"superAdmin\", "
            + "CASE WHEN EXISTS (SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id "
            + "WHERE ur.user_id = u.user_id AND r.role_key = 'hr' AND r.del_flag = '0') THEN 1 ELSE 0 END AS \"hr\", "
            + "CASE WHEN EXISTS (SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id "
            + "WHERE ur.user_id = u.user_id AND r.role_key = 'dept_manager' AND r.del_flag = '0') THEN 1 ELSE 0 END AS \"deptManager\", "
            + "CASE WHEN EXISTS (SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id "
            + "WHERE ur.user_id = u.user_id AND r.role_key = 'employee' AND r.del_flag = '0') THEN 1 ELSE 0 END AS \"staff\" "
            + "FROM sys_user u "
            + "LEFT JOIN sys_dept d ON d.dept_id = u.dept_id AND d.del_flag = '0' "
            + "LEFT JOIN att_employee e ON e.user_id = u.user_id AND e.del_flag = '0' "
            + "WHERE u.del_flag = '0' ";

    @Select(USER_SELECT + "AND u.user_id = #{userId}")
    DirectoryUserRow findUserById(@Param("userId") Long userId);

    @Select(USER_SELECT + "AND u.user_name = #{username}")
    DirectoryUserRow findUserByUsername(@Param("username") String username);

    @Select(USER_SELECT + "AND e.id = #{employeeId} ORDER BY u.user_id")
    List<DirectoryUserRow> findUsersByEmployeeId(@Param("employeeId") Long employeeId);

    @Select(USER_SELECT + "AND EXISTS (SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id "
            + "WHERE ur.user_id = u.user_id AND r.role_key = #{roleCode} AND r.del_flag = '0') ORDER BY u.user_id")
    List<DirectoryUserRow> findUsersByRoleCode(@Param("roleCode") String roleCode);

    @Select(USER_SELECT + "AND u.dept_id = #{deptId} ORDER BY u.user_id")
    List<DirectoryUserRow> findUsersByDeptId(@Param("deptId") Long deptId);

    @Select(USER_SELECT + "AND d.dept_name = #{deptName} ORDER BY u.user_id")
    List<DirectoryUserRow> findUsersByDeptName(@Param("deptName") String deptName);

    @Select(USER_SELECT + "AND u.status = '0' ORDER BY u.user_id")
    List<DirectoryUserRow> findEnabledUsers();

    @Select("SELECT dept_name FROM sys_dept WHERE dept_id = #{deptId} AND del_flag = '0'")
    String deptNameById(@Param("deptId") Long deptId);

    @Select("SELECT dept_id FROM sys_dept WHERE dept_name = #{deptName} AND del_flag = '0' ORDER BY dept_id")
    List<Long> deptIdsByName(@Param("deptName") String deptName);

    /** 本部门及全部下级部门 id（ancestors 祖级链匹配）。 */
    @Select("SELECT dept_id FROM sys_dept WHERE del_flag = '0' AND (dept_id = #{deptId} "
            + "OR FIND_IN_SET(#{deptId}, ancestors) > 0)")
    List<Long> deptAndChildIds(@Param("deptId") Long deptId);

    @Select("SELECT r.role_key FROM sys_user_role ur JOIN sys_role r ON r.role_id = ur.role_id "
            + "WHERE ur.user_id = #{userId} AND r.del_flag = '0'")
    List<String> roleKeysByUserId(@Param("userId") Long userId);

    @Select("SELECT DISTINCT m.perms FROM sys_user_role ur "
            + "JOIN sys_role_menu rm ON rm.role_id = ur.role_id "
            + "JOIN sys_menu m ON m.menu_id = rm.menu_id "
            + "WHERE ur.user_id = #{userId} AND m.perms IS NOT NULL AND m.perms <> ''")
    List<String> menuPermsByUserId(@Param("userId") Long userId);
}
