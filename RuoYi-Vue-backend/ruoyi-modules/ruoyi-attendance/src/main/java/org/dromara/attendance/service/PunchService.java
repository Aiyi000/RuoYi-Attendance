package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.domain.PunchRecordEntity;
import org.dromara.attendance.mapper.EmployeeMapper;
import org.dromara.attendance.mapper.PunchRecordMapper;
import org.dromara.attendance.model.PunchCommand;
import org.dromara.attendance.model.PunchView;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 打卡记录服务：手动录入/查询（钉钉同步阶段 2d 前的数据入口）。
 *
 * <p>一员工一天一行，重复录入覆盖更新；punches 按传入顺序保存（首末即
 * checkIn/checkOut，保证夜班首末不反）；workHours 为打卡侧配对工时
 * （排序后相邻配对求和，原 AttendanceRecord.pairHours 口径，
 * 与每日核对的逐段工时是两套口径，月报部门汇总用打卡侧、逐日明细用核对侧）。</p>
 */
@Service
public class PunchService {

    private final PunchRecordMapper punchMapper;
    private final EmployeeMapper employeeMapper;
    private final AttendanceScopeService scope;

    public PunchService(PunchRecordMapper punchMapper, EmployeeMapper employeeMapper,
                        AttendanceScopeService scope) {
        this.punchMapper = punchMapper;
        this.employeeMapper = employeeMapper;
        this.scope = scope;
    }

    /** 某日打卡列表（范围过滤：负责人本部门及下级、员工仅自己）。 */
    public List<PunchView> list(LocalDate date) {
        Set<Long> scoped = scope.scopedEmployeeIds();
        return punchMapper.selectList(new LambdaQueryWrapper<PunchRecordEntity>()
                        .eq(PunchRecordEntity::getWorkDate, date)
                        .orderByAsc(PunchRecordEntity::getEmployeeId))
                .stream()
                .filter(r -> scoped == null || scoped.contains(r.getEmployeeId()))
                .map(this::toView)
                .toList();
    }

    /** 手动录入/覆盖某员工某日打卡（权限由 Controller 的 attendance:punch:write 把关）。 */
    @Transactional
    public PunchView save(PunchCommand cmd) {
        EmployeeEntity employee = employeeMapper.selectById(cmd.employeeId());
        if (employee == null) {
            throw new AttendanceException(400, "员工不存在：id=" + cmd.employeeId());
        }
        List<LocalTime> punches = cmd.punches() == null ? List.of() : cmd.punches();
        PunchRecordEntity record = punchMapper.selectOne(new LambdaQueryWrapper<PunchRecordEntity>()
                .eq(PunchRecordEntity::getEmployeeId, cmd.employeeId())
                .eq(PunchRecordEntity::getWorkDate, cmd.workDate())
                .last("LIMIT 1"));
        if (record == null) {
            record = new PunchRecordEntity();
            record.setEmployeeId(cmd.employeeId());
            record.setWorkDate(cmd.workDate());
        }
        record.setCheckIn(punches.isEmpty() ? null : punches.get(0));
        record.setCheckOut(punches.isEmpty() ? null : punches.get(punches.size() - 1));
        record.setWorkHours(pairHours(punches));
        record.setSource(cmd.source() == null || cmd.source().isBlank() ? "MANUAL" : cmd.source().trim());
        record.setPunchesJson(AttendanceSupport.punchesToJson(punches));
        if (record.getId() == null) {
            punchMapper.insert(record);
        } else {
            // 清空打卡时 checkIn/checkOut/punchesJson 须显式 set null（updateById 跳 null）
            punchMapper.update(null, new LambdaUpdateWrapper<PunchRecordEntity>()
                    .eq(PunchRecordEntity::getId, record.getId())
                    .set(PunchRecordEntity::getCheckIn, record.getCheckIn())
                    .set(PunchRecordEntity::getCheckOut, record.getCheckOut())
                    .set(PunchRecordEntity::getWorkHours, record.getWorkHours())
                    .set(PunchRecordEntity::getSource, record.getSource())
                    .set(PunchRecordEntity::getPunchesJson, record.getPunchesJson()));
        }
        return toView(record);
    }

    /** 打卡侧配对工时：排序后相邻配对（1-2、3-4…）求和，负数加 24 小时（原口径）。 */
    static double pairHours(List<LocalTime> punches) {
        if (punches == null || punches.size() < 2) {
            return 0;
        }
        List<LocalTime> sorted = new ArrayList<>(punches);
        sorted.sort(LocalTime::compareTo);
        long minutes = 0;
        for (int i = 0; i + 1 < sorted.size(); i += 2) {
            long diff = (long) sorted.get(i + 1).toSecondOfDay() - sorted.get(i).toSecondOfDay();
            if (diff < 0) {
                diff += 24L * 3600;
            }
            minutes += diff / 60;
        }
        return SegmentCheck.round2(minutes / 60.0);
    }

    private PunchView toView(PunchRecordEntity record) {
        EmployeeEntity employee = employeeMapper.selectById(record.getEmployeeId());
        return new PunchView(record.getId(), record.getEmployeeId(),
                employee == null ? "" : employee.getName(),
                record.getWorkDate(), record.getCheckIn(), record.getCheckOut(),
                record.getWorkHours(), record.getSource(),
                AttendanceSupport.punchesFromJson(
                        record.getPunchesJson(), record.getCheckIn(), record.getCheckOut()));
    }
}
