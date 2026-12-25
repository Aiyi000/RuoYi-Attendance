package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 排班（对应表 {@code att_schedule}，迁移自考勤系统 schedules）。一员工一天一行；
 * shiftName/startTime/endTime/scheduledHours 为保存时班次快照，核对逐段判定读班次现行段定义。
 */
@TableName("att_schedule")
public class ScheduleEntity extends AttBaseEntity {

    /** att_employee.id */
    private Long employeeId;
    /** 排班日期 */
    private LocalDate workDate;
    /** att_shift.id，手工排班可空 */
    private Long shiftId;
    /** 班次名快照 */
    private String shiftName;
    /** 上班时间快照（多段为首段） */
    private LocalTime startTime;
    /** 下班时间快照（多段为末段） */
    private LocalTime endTime;
    /** 排班工时快照 */
    private Double scheduledHours;

    public Long getEmployeeId() {
        return employeeId;
    }

    public void setEmployeeId(Long employeeId) {
        this.employeeId = employeeId;
    }
    public LocalDate getWorkDate() {
        return workDate;
    }

    public void setWorkDate(LocalDate workDate) {
        this.workDate = workDate;
    }
    public Long getShiftId() {
        return shiftId;
    }

    public void setShiftId(Long shiftId) {
        this.shiftId = shiftId;
    }
    public String getShiftName() {
        return shiftName;
    }

    public void setShiftName(String shiftName) {
        this.shiftName = shiftName;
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
    public Double getScheduledHours() {
        return scheduledHours;
    }

    public void setScheduledHours(Double scheduledHours) {
        this.scheduledHours = scheduledHours;
    }
}
