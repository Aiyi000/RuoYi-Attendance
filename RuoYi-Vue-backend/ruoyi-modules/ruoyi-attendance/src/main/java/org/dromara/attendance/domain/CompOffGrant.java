package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 调休授予账本（FIFO 消费、过期清零）。对应表 att_comp_off_grant。 */
@TableName("att_comp_off_grant")
public class CompOffGrant extends AttBaseEntity {

    private Long employeeId;
    private Long conversionId;
    private Long approvalId;
    private double totalHours;
    private double remainingHours;
    private LocalDateTime grantedAt;
    private LocalDateTime expiresAt;
    private boolean expiryNotified;
    private boolean expired;

    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }
    public Long getConversionId() { return conversionId; }
    public void setConversionId(Long conversionId) { this.conversionId = conversionId; }
    public Long getApprovalId() { return approvalId; }
    public void setApprovalId(Long approvalId) { this.approvalId = approvalId; }
    public double getTotalHours() { return totalHours; }
    public void setTotalHours(double totalHours) { this.totalHours = totalHours; }
    public double getRemainingHours() { return remainingHours; }
    public void setRemainingHours(double remainingHours) { this.remainingHours = remainingHours; }
    public LocalDateTime getGrantedAt() { return grantedAt; }
    public void setGrantedAt(LocalDateTime grantedAt) { this.grantedAt = grantedAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public boolean isExpiryNotified() { return expiryNotified; }
    public boolean getExpiryNotified() { return expiryNotified; }
    public void setExpiryNotified(boolean expiryNotified) { this.expiryNotified = expiryNotified; }
    public boolean isExpired() { return expired; }
    public boolean getExpired() { return expired; }
    public void setExpired(boolean expired) { this.expired = expired; }
}
