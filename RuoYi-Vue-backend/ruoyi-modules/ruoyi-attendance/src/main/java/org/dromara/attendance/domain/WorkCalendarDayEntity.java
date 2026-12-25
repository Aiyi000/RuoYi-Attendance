package org.dromara.attendance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.attendance.domain.AttBaseEntity;
import java.time.LocalDate;

/**
 * 工作日历例外日期实体（对应表 {@code att_work_calendar}，迁移自考勤系统 work_calendar）。
 *
 * <p>只存例外日期，普通周一至周五上班、周六周日休息靠星期推导。
 * dayType：HOLIDAY 法定节假日放假日 / ADJUSTED_WORKDAY 调休上班日 / COMPANY_HOLIDAY 公司自定假。
 * statutory 表示是否法定节假日本日——连休里只有一部分是法定日（如春节 9 天里除夕至初三 4 天），
 * 加班折算比例按这个标记分档，不能只看是不是放假日。</p>
 */
@TableName("att_work_calendar")
public class WorkCalendarDayEntity extends AttBaseEntity {

    /** 例外日期（同一租户内唯一）。 */
    private LocalDate calDate;

    /** 类型：HOLIDAY / ADJUSTED_WORKDAY / COMPANY_HOLIDAY。 */
    private String dayType;

    /** 名称（元旦 / 春节 / 调休上班 / 公司年会假…）。 */
    private String name;

    /** 是否法定节假日本日（加班最高档折算）。 */
    private Boolean statutory;

    public LocalDate getCalDate() {
        return calDate;
    }

    public void setCalDate(LocalDate calDate) {
        this.calDate = calDate;
    }

    public String getDayType() {
        return dayType;
    }

    public void setDayType(String dayType) {
        this.dayType = dayType;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Boolean getStatutory() {
        return statutory;
    }

    public void setStatutory(Boolean statutory) {
        this.statutory = statutory;
    }
}
