package org.dromara.attendance.service;

import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.WorkCalendarDayEntity;
import org.dromara.attendance.mapper.WorkCalendarMapper;
import org.dromara.attendance.model.SaveWorkCalendarDayCommand;
import org.dromara.attendance.model.WorkCalendarDayView;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * 工作日历判定（考勤全模块唯一真相）：排班、月报、加班子类型都问这里，不再各算星期。
 *
 * <p>表里只存例外日期（放假日/调休上班日/公司自定假），其余按星期推导：
 * 周一至周五上班、周六周日休息。加班子类型口径：法定节假日本日 -&gt; HOLIDAY；
 * 休息日（周末/连休非法定日/公司假）-&gt; WEEKEND；工作日（含调休上班日）-&gt; WEEKDAY。
 * 逻辑移植自独立考勤系统 WorkCalendarService，仅异常类型与实体基类适配平台规范。</p>
 */
@Service
public class WorkCalendarService {

    private static final List<String> DAY_TYPES = List.of("HOLIDAY", "ADJUSTED_WORKDAY", "COMPANY_HOLIDAY");

    private final WorkCalendarMapper mapper;

    public WorkCalendarService(WorkCalendarMapper mapper) {
        this.mapper = mapper;
    }

    /** 某日的例外记录（无例外返回 null）。 */
    public WorkCalendarDayEntity exceptionOf(LocalDate date) {
        return mapper.findByDate(date).orElse(null);
    }

    /** 是否休息日：放假日/公司假是；调休上班日不是；其余看周末。 */
    public boolean isRestDay(LocalDate date) {
        WorkCalendarDayEntity ex = exceptionOf(date);
        if (ex != null) {
            return !"ADJUSTED_WORKDAY".equals(ex.getDayType());
        }
        DayOfWeek w = date.getDayOfWeek();
        return w == DayOfWeek.SATURDAY || w == DayOfWeek.SUNDAY;
    }

    /** 是否法定节假日本日（加班最高档比例）。 */
    public boolean isStatutory(LocalDate date) {
        WorkCalendarDayEntity ex = exceptionOf(date);
        return ex != null && Boolean.TRUE.equals(ex.getStatutory());
    }

    /** 加班子类型自动判定（跨天加班按开始日判定，与折算取单口径一致）。 */
    public String overtimeSubType(LocalDate date) {
        if (isStatutory(date)) {
            return "HOLIDAY";
        }
        if (isRestDay(date)) {
            return "WEEKEND";
        }
        return "WEEKDAY";
    }

    /** 某月例外日期（前端渲染标注用），key 为日期字符串。 */
    public Map<String, WorkCalendarDayView> monthExceptions(int year, int month) {
        LocalDate first = LocalDate.of(year, month, 1);
        LocalDate last = first.withDayOfMonth(first.lengthOfMonth());
        return mapper.findBetween(first, last).stream()
                .map(WorkCalendarDayView::of)
                .collect(Collectors.toMap(v -> v.calDate().toString(), Function.identity()));
    }

    /** 某年全部例外日期（管理页用），按日期排序。 */
    public List<WorkCalendarDayView> yearExceptions(int year) {
        return mapper.findBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)).stream()
                .map(WorkCalendarDayView::of)
                .toList();
    }

    public WorkCalendarDayView save(SaveWorkCalendarDayCommand cmd) {
        if (!DAY_TYPES.contains(cmd.dayType())) {
            throw new AttendanceException(400, "类型只能是 HOLIDAY / ADJUSTED_WORKDAY / COMPANY_HOLIDAY");
        }
        // 同一日期只能有一条例外：编辑时排除自己
        mapper.findByDate(cmd.calDate()).ifPresent(existing -> {
            if (cmd.id() == null || !cmd.id().equals(existing.getId())) {
                throw new AttendanceException(400, cmd.calDate() + " 已有日历记录（" + existing.getName() + "），请直接编辑那条");
            }
        });
        WorkCalendarDayEntity entity = cmd.id() == null ? new WorkCalendarDayEntity() : mapper.selectById(cmd.id());
        if (entity == null) {
            throw new AttendanceException(404, "日历记录不存在");
        }
        entity.setCalDate(cmd.calDate());
        entity.setDayType(cmd.dayType());
        entity.setName(cmd.name());
        // 调休上班日和公司假不可能是法定日本日，避免误标导致加班高折
        entity.setStatutory("HOLIDAY".equals(cmd.dayType()) && Boolean.TRUE.equals(cmd.statutory()));
        if (cmd.id() == null) {
            mapper.insert(entity);
        } else {
            mapper.updateById(entity);
        }
        return WorkCalendarDayView.of(entity);
    }

    public void delete(Long id) {
        if (mapper.selectById(id) == null) {
            throw new AttendanceException(404, "日历记录不存在");
        }
        mapper.deleteById(id);
    }
}
