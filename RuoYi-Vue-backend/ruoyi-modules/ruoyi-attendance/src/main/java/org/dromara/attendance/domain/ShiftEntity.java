package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalTime;

/**
 * 班次（对应表 {@code att_shift}，迁移自考勤系统 shifts）。
 *
 * <p>workHours 与 overnight 由服务端按时段与 restMinutes 自动算出，不采信前端传入。
 * 多段班次的段存 att_shift_segment 子表（不用 JSON：每日核对/月报要按段判定，
 * 且双库 JSON 写法不同）；适用部门存 att_shift_dept（IAM 部门 id，
 * 原系统存部门名）。段与适用部门由 ShiftService 显式读写。</p>
 */
@TableName("att_shift")
public class ShiftEntity extends AttBaseEntity {

    /** 班次名（白班/夜班/普工班） */
    private String name;
    /** 班次编码，全局唯一（Service 校验） */
    private String code;
    /** 上班时间（多段时为首段上班） */
    private LocalTime startTime;
    /** 下班时间（多段时为末段下班，<= 上班为跨夜） */
    private LocalTime endTime;
    /** 工作小时 = 各段时长之和 - 休息分钟，服务端计算 */
    private Double workHours;
    /** 是否跨夜（endTime <= startTime） */
    private Boolean overnight;
    /** 段内另扣休息分钟（段间间隔不计工时，不重复扣） */
    private Integer restMinutes;
    /** 排班表单元格配色 */
    private String color;
    /** 停用后排班不可选，已有排班不受影响 */
    private Boolean enabled;
    /** true=全部部门可用；false=仅适用部门表里的部门 */
    private Boolean allDepartments;
    /** 备注 */
    private String remark;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
    public LocalTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalTime startTime) {
        this.startTime = startTime;
    }
    public LocalTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalTime endTime) {
        this.endTime = endTime;
    }
    public Double getWorkHours() {
        return workHours;
    }

    public void setWorkHours(Double workHours) {
        this.workHours = workHours;
    }
    public Boolean getOvernight() {
        return overnight;
    }

    public void setOvernight(Boolean overnight) {
        this.overnight = overnight;
    }
    public Integer getRestMinutes() {
        return restMinutes;
    }

    public void setRestMinutes(Integer restMinutes) {
        this.restMinutes = restMinutes;
    }
    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }
    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }
    public Boolean getAllDepartments() {
        return allDepartments;
    }

    public void setAllDepartments(Boolean allDepartments) {
        this.allDepartments = allDepartments;
    }
    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }
}
