package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 假期类型（可自定义定额/余额/附件/审批流）。对应表 att_leave_type。 */
@TableName("att_leave_type")
public class LeaveType extends AttBaseEntity {

    /** 唯一编码 */
    private String code;
    private String name;
    private boolean enabled = true;
    private int sortOrder;
    /** 是否需要余额 */
    private boolean needBalance;
    /** 年度定额小时，空=不限额 */
    private Double annualQuotaHours;
    /** BY_SENIORITY/FIXED/FROM_OVERTIME */
    private String accrualRule;
    /** 该类型审批流，空回落 leave-approval */
    private String flowCode;
    /** 是否需要证明 */
    private boolean needAttachment;
    /** 有效期规则 JSON */
    private String expireRule;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isEnabled() { return enabled; }
    public boolean getEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public boolean isNeedBalance() { return needBalance; }
    public boolean getNeedBalance() { return needBalance; }
    public void setNeedBalance(boolean needBalance) { this.needBalance = needBalance; }
    public Double getAnnualQuotaHours() { return annualQuotaHours; }
    public void setAnnualQuotaHours(Double annualQuotaHours) { this.annualQuotaHours = annualQuotaHours; }
    public String getAccrualRule() { return accrualRule; }
    public void setAccrualRule(String accrualRule) { this.accrualRule = accrualRule; }
    public String getFlowCode() { return flowCode; }
    public void setFlowCode(String flowCode) { this.flowCode = flowCode; }
    public boolean isNeedAttachment() { return needAttachment; }
    public boolean getNeedAttachment() { return needAttachment; }
    public void setNeedAttachment(boolean needAttachment) { this.needAttachment = needAttachment; }
    public String getExpireRule() { return expireRule; }
    public void setExpireRule(String expireRule) { this.expireRule = expireRule; }
}
