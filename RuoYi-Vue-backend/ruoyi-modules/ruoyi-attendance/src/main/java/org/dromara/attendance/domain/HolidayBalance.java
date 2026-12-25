package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 旧版年假余额（与通用余额双写过渡，原口径保留）。对应表 att_holiday_balance。 */
@TableName("att_holiday_balance")
public class HolidayBalance extends AttBaseEntity {

    private Long employeeId;
    private int balanceYear;
    private double annualTotal;
    private double annualUsed;
    private double annualRemaining;
    private double sickUsed;
    private double personalUsed;

    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public int getBalanceYear() { return balanceYear; }
    public void setBalanceYear(int balanceYear) { this.balanceYear = balanceYear; }
    public double getAnnualTotal() { return annualTotal; }
    public void setAnnualTotal(double annualTotal) { this.annualTotal = annualTotal; }
    public double getAnnualUsed() { return annualUsed; }
    public void setAnnualUsed(double annualUsed) { this.annualUsed = annualUsed; }
    public double getAnnualRemaining() { return annualRemaining; }
    public void setAnnualRemaining(double annualRemaining) { this.annualRemaining = annualRemaining; }
    public double getSickUsed() { return sickUsed; }
    public void setSickUsed(double sickUsed) { this.sickUsed = sickUsed; }
    public double getPersonalUsed() { return personalUsed; }
    public void setPersonalUsed(double personalUsed) { this.personalUsed = personalUsed; }
}
