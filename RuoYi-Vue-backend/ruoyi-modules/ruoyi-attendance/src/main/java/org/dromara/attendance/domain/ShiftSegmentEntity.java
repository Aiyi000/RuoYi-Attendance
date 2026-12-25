package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalTime;

/**
 * 班次的一段工作时间（对应表 {@code att_shift_segment}），如普工班上午段 08:00-12:00。
 *
 * <p>一段内只有一次上班打卡和一次下班打卡；多段班次一天打 2×段数次卡。
 * 某段 endTime &lt;= startTime 表示该段跨夜，只允许出现在最后一段。</p>
 */
@TableName("att_shift_segment")
public class ShiftSegmentEntity extends AttBaseEntity {

    /** 所属班次 id */
    private Long shiftId;
    /** 段序号，从 0 起按时间先后 */
    private Integer seq;
    /** 段上班时间 */
    private LocalTime startTime;
    /** 段下班时间 */
    private LocalTime endTime;

    public Long getShiftId() {
        return shiftId;
    }

    public void setShiftId(Long shiftId) {
        this.shiftId = shiftId;
    }
    public Integer getSeq() {
        return seq;
    }

    public void setSeq(Integer seq) {
        this.seq = seq;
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
}
