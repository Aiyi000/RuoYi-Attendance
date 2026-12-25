package org.dromara.attendance.service;

import org.dromara.attendance.domain.ShiftEntity;
import org.dromara.attendance.domain.ShiftSegmentEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 逐段核对判定（原样移植自原考勤系统 SegmentCheck，纯函数无 DB 依赖，
 * 每日核对与月度报表共用）。
 *
 * <p>规则：每段单独匹配上下班打卡（目标时刻 ±180 分钟内贪心取最近未用卡，
 * 打卡候选含当天与次日两份以适配跨夜下班卡）；迟到/早退容忍默认各 15 分钟
 * （严格大于/小于才算，报的总分钟不扣容忍）；任一段异常当天即异常，
 * 原因按段拼接；段工时按实际配对时长计（不扣休息、不封顶），缺一卡记 0；
 * 无任何打卡判缺勤。请假豁免不在本类（审批阶段接，见 DailyCheckService 说明）。</p>
 */
public final class SegmentCheck {

    /** 打卡匹配窗口（分钟）：距段起止时刻超过此值不认作该段的卡。 */
    static final int MATCH_WINDOW_MINUTES = 180;

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private SegmentCheck() {
    }

    /** 一段的期望定义（段名 + 起止时刻；end&lt;=start 表示该段跨夜）。 */
    public record SegDef(String label, LocalTime start, LocalTime end) {
    }

    /** 一段的判定结果（时刻为 HH:mm 字符串，actual 为 null 表示缺卡）。 */
    public record SegResult(String label, String expectedIn, String expectedOut,
                            String actualIn, String actualOut,
                            boolean normal, String reason, double hours) {
    }

    /** 当天结论：status 仅 NORMAL/ABNORMAL。 */
    public record DayResult(String status, String reason, double actualHours,
                            List<SegResult> segments) {
    }

    /** 班次段定义：有段用段，无段用班次起止拼一段；段名 1 段无前缀、2 段上午/下午、≥3 段第N段。 */
    public static List<SegDef> segmentsOf(ShiftEntity shift, List<ShiftSegmentEntity> segments) {
        if (segments == null || segments.isEmpty()) {
            return singleSegment(shift.getStartTime(), shift.getEndTime());
        }
        List<SegDef> defs = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            ShiftSegmentEntity seg = segments.get(i);
            defs.add(new SegDef(labelOf(i, segments.size()), seg.getStartTime(), seg.getEndTime()));
        }
        return defs;
    }

    /** 单段定义（排班行起止时间兜底用，段名为空）。 */
    public static List<SegDef> singleSegment(LocalTime start, LocalTime end) {
        if (start == null || end == null) {
            return List.of();
        }
        return List.of(new SegDef("", start, end));
    }

    private static String labelOf(int index, int total) {
        if (total <= 1) {
            return "";
        }
        if (total == 2) {
            return index == 0 ? "上午" : "下午";
        }
        return "第" + (index + 1) + "段";
    }

    /** 只有期望时间的展示明细（报表请假/未到打卡日用，normal=true）。 */
    public static List<SegResult> defsView(List<SegDef> defs) {
        return defs.stream()
                .map(d -> new SegResult(d.label(), fmt(d.start()), fmt(d.end()),
                        null, null, true, "", 0))
                .toList();
    }

    /**
     * 逐段判定一天。
     *
     * @param defs           段定义（按段序）
     * @param punches        当天全部打卡时刻（仅时分，跨夜下班卡为次日凌晨时刻）
     * @param date           排班日期
     * @param lateTolerance  迟到容忍分钟
     * @param earlyTolerance 早退容忍分钟
     */
    public static DayResult evaluate(List<SegDef> defs, List<LocalTime> punches, LocalDate date,
                                     int lateTolerance, int earlyTolerance) {
        List<LocalTime> cards = punches == null ? List.of() : punches;
        // 打卡候选：每卡生成当天与次日两份（跨夜下班卡落在次日凌晨）
        List<LocalDateTime> candidates = new ArrayList<>();
        for (LocalTime punch : cards) {
            candidates.add(LocalDateTime.of(date, punch));
            candidates.add(LocalDateTime.of(date.plusDays(1), punch));
        }
        Set<LocalDateTime> used = new HashSet<>();

        List<SegResult> results = new ArrayList<>();
        List<String> dayReasons = new ArrayList<>();
        double totalHours = 0;
        int dayOffset = 0;
        LocalTime prevStart = null;
        for (SegDef def : defs) {
            if (prevStart != null && def.start().isBefore(prevStart)) {
                dayOffset++;
            }
            prevStart = def.start();
            LocalDate segDate = date.plusDays(dayOffset);
            LocalDateTime startAt = LocalDateTime.of(segDate, def.start());
            LocalDateTime endAt = LocalDateTime.of(
                    ShiftService.isOvernight(def.start(), def.end()) ? segDate.plusDays(1) : segDate,
                    def.end());

            LocalDateTime in = nearestUnused(candidates, used, startAt);
            if (in != null) {
                used.add(in);
            }
            LocalDateTime out = nearestUnused(candidates, used, endAt);
            if (out != null) {
                used.add(out);
            }
            if (in != null && out != null && !out.isAfter(in)) {
                // 下班卡不晚于上班卡判缺下班卡（该卡已被占用，不释放给后续段，原口径）
                out = null;
            }

            List<String> reasons = new ArrayList<>();
            if (in == null) {
                reasons.add(def.label() + "缺上班卡");
            } else if (in.isAfter(startAt.plusMinutes(lateTolerance))) {
                reasons.add(def.label() + "迟到 " + Duration.between(startAt, in).toMinutes() + " 分钟");
            }
            if (out == null) {
                reasons.add(def.label() + "缺下班卡");
            } else if (out.isBefore(endAt.minusMinutes(earlyTolerance))) {
                reasons.add(def.label() + "早退 " + Duration.between(out, endAt).toMinutes() + " 分钟");
            }
            double hours = in != null && out != null
                    ? round2(Duration.between(in, out).toMinutes() / 60.0) : 0;
            totalHours += hours;
            dayReasons.addAll(reasons);
            results.add(new SegResult(def.label(), fmt(def.start()), fmt(def.end()),
                    in == null ? null : fmt(in.toLocalTime()),
                    out == null ? null : fmt(out.toLocalTime()),
                    reasons.isEmpty(), String.join("；", reasons), hours));
        }

        if (cards.isEmpty()) {
            return new DayResult("ABNORMAL", "缺勤（无打卡记录）", 0, results);
        }
        if (!dayReasons.isEmpty()) {
            return new DayResult("ABNORMAL", String.join("；", dayReasons), round2(totalHours), results);
        }
        return new DayResult("NORMAL", "正常出勤", round2(totalHours), results);
    }

    /** ±180 分钟内距目标最近的未用候选（贪心，平局取先出现者）。 */
    private static LocalDateTime nearestUnused(List<LocalDateTime> candidates,
                                               Set<LocalDateTime> used, LocalDateTime target) {
        LocalDateTime best = null;
        long bestDiff = Long.MAX_VALUE;
        for (LocalDateTime candidate : candidates) {
            if (used.contains(candidate)) {
                continue;
            }
            long diff = Math.abs(Duration.between(target, candidate).toMinutes());
            if (diff <= MATCH_WINDOW_MINUTES && diff < bestDiff) {
                best = candidate;
                bestDiff = diff;
            }
        }
        return best;
    }

    private static String fmt(LocalTime time) {
        return time == null ? null : time.format(HH_MM);
    }

    static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
