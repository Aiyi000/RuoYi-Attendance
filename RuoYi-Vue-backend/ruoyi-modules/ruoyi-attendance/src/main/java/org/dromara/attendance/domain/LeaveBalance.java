package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 通用假期余额（员工×类型×年）。对应表 att_leave_balance。 */
@TableName("att_leave_balance")
public class LeaveBalance extends AttBaseEntity {

    private Long employeeId;
    private String leaveTypeCode;
    private int balanceYear;
    private double totalHours;
    private double usedHours;
    private double remainingHours;

    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public String getLeaveTypeCode() { return leaveTypeCode; }
    public void setLeaveTypeCode(String leaveTypeCode) { this.leaveTypeCode = leaveTypeCode; }
    public int getBalanceYear() { return balanceYear; }
    public void setBalanceYear(int balanceYear) { this.balanceYear = balanceYear; }
    public double getTotalHours() { return totalHours; }
    public void setTotalHours(double totalHours) { this.totalHours = totalHours; }
    public double getUsedHours() { return usedHours; }
    public void setUsedHours(double usedHours) { this.usedHours = usedHours; }
    public double getRemainingHours() { return remainingHours; }
    public void setRemainingHours(double remainingHours) { this.remainingHours = remainingHours; }
}
