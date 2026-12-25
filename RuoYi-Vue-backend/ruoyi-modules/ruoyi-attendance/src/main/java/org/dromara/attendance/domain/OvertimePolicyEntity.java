package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;

/**
 * 考勤组级加班转换策略（对应表 {@code att_overtime_policy}），一组一条。
 *
 * <p>convertMode：AUTO_COMP_OFF 自动转调休 / AUTO_WORK_HOURS 自动转工时 /
 * MANUAL 人工选择（默认）；三个比例按加班子类型（工作日/周末/节假日）可配，默认 1:1。
 * 本阶段随考勤组一起建表（删组要连带删策略），策略维护接口随加班转换阶段补。</p>
 */
@TableName("att_overtime_policy")
public class OvertimePolicyEntity extends AttBaseEntity {

    /** 考勤组 id */
    private Long groupId;
    /** AUTO_COMP_OFF / AUTO_WORK_HOURS / MANUAL */
    private String convertMode;
    /** 工作日加班折算比例 */
    private Double ratioWeekday;
    /** 周末加班折算比例 */
    private Double ratioWeekend;
    /** 节假日加班折算比例 */
    private Double ratioHoliday;

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }
    public String getConvertMode() {
        return convertMode;
    }

    public void setConvertMode(String convertMode) {
        this.convertMode = convertMode;
    }
    public Double getRatioWeekday() {
        return ratioWeekday;
    }

    public void setRatioWeekday(Double ratioWeekday) {
        this.ratioWeekday = ratioWeekday;
    }
    public Double getRatioWeekend() {
        return ratioWeekend;
    }

    public void setRatioWeekend(Double ratioWeekend) {
        this.ratioWeekend = ratioWeekend;
    }
    public Double getRatioHoliday() {
        return ratioHoliday;
    }

    public void setRatioHoliday(Double ratioHoliday) {
        this.ratioHoliday = ratioHoliday;
    }
}
