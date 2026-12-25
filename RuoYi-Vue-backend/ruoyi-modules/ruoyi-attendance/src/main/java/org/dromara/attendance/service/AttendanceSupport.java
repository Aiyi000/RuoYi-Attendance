package org.dromara.attendance.service;

import org.dromara.attendance.domain.EmployeeEntity;
import org.dromara.attendance.mapper.IamDirectoryMapper;
import org.dromara.attendance.model.DepartmentOptionView;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 考勤模块内部共享小工具：员工排序、部门名映射、打卡/段明细 JSON 编解码。
 *
 * <p>JSON 列（punches_json / segment_details_json）沿用原考勤系统的存储格式，
 * 用手写编解码避免为两个简单结构引入序列化配置；格式固定、字段受控。</p>
 */
final class AttendanceSupport {

    private static final DateTimeFormatter HH_MM_SS = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Pattern TIME_PATTERN = Pattern.compile("(\\d{2}):(\\d{2})(?::(\\d{2}))?");

    private AttendanceSupport() {
    }

    /** 排班表/报表行顺序：先按部门，再按部门内手动顺序，最后按姓名兜底（原口径）。 */
    static Comparator<EmployeeEntity> employeeOrder() {
        return Comparator
                .comparing(EmployeeEntity::getDeptId, Comparator.nullsFirst(Long::compareTo))
                .thenComparing(e -> e.getSortOrder() == null ? 0 : e.getSortOrder())
                .thenComparing(EmployeeEntity::getName, Comparator.nullsFirst(String::compareTo));
    }

    /** IAM 部门 id -> 部门名（展示冗余用）。 */
    static Map<Long, String> deptNames(IamDirectoryMapper iamDirectoryMapper) {
        Map<Long, String> names = new HashMap<>();
        for (DepartmentOptionView dept : iamDirectoryMapper.listDepartments()) {
            names.put(dept.id(), dept.deptName());
        }
        return names;
    }

    static String deptName(Map<Long, String> names, Long deptId) {
        if (deptId == null) {
            return "";
        }
        return names.getOrDefault(deptId, "");
    }

    /** 打卡时刻列表 -> JSON 数组字符串（按传入顺序存，保证夜班首末不反，原口径）。 */
    static String punchesToJson(List<LocalTime> punches) {
        if (punches == null || punches.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < punches.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(punches.get(i).format(HH_MM_SS)).append('"');
        }
        return sb.append(']').toString();
    }

    /** 解析 punches_json；为空时由首末打卡推导（原 AttendanceRecord.getPunches 口径）。 */
    static List<LocalTime> punchesFromJson(String json, LocalTime checkIn, LocalTime checkOut) {
        List<LocalTime> punches = new ArrayList<>();
        if (json != null && !json.isBlank()) {
            Matcher matcher = TIME_PATTERN.matcher(json);
            while (matcher.find()) {
                punches.add(LocalTime.of(
                        Integer.parseInt(matcher.group(1)),
                        Integer.parseInt(matcher.group(2)),
                        matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3))));
            }
            return punches;
        }
        if (checkIn != null) {
            punches.add(checkIn);
            if (checkOut != null) {
                punches.add(checkOut);
            }
        }
        return punches;
    }

    /** 段明细 -> JSON 数组字符串（字段与原 SegmentCheck.toMaps 一致）。 */
    static String segmentsToJson(List<SegmentCheck.SegResult> segments) {
        if (segments == null || segments.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < segments.size(); i++) {
            SegmentCheck.SegResult s = segments.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append('{')
                    .append("\"label\":").append(jsonString(s.label()))
                    .append(",\"expectedIn\":").append(jsonString(s.expectedIn()))
                    .append(",\"expectedOut\":").append(jsonString(s.expectedOut()))
                    .append(",\"actualIn\":").append(jsonString(s.actualIn()))
                    .append(",\"actualOut\":").append(jsonString(s.actualOut()))
                    .append(",\"normal\":").append(s.normal())
                    .append(",\"reason\":").append(jsonString(s.reason()))
                    .append(",\"hours\":").append(s.hours())
                    .append('}');
        }
        return sb.append(']').toString();
    }

    /** 解析 segment_details_json（无数据返回空列表）。 */
    static List<SegmentCheck.SegResult> segmentsFromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        List<SegmentCheck.SegResult> out = new ArrayList<>();
        Matcher objects = Pattern.compile("\\{[^{}]*}").matcher(json);
        while (objects.find()) {
            String obj = objects.group();
            out.add(new SegmentCheck.SegResult(
                    jsonField(obj, "label"),
                    jsonField(obj, "expectedIn"),
                    jsonField(obj, "expectedOut"),
                    jsonField(obj, "actualIn"),
                    jsonField(obj, "actualOut"),
                    obj.contains("\"normal\":true"),
                    jsonField(obj, "reason") == null ? "" : jsonField(obj, "reason"),
                    jsonNumber(obj, "hours")));
        }
        return out;
    }

    private static String jsonString(String value) {
        if (value == null) {
            return "null";
        }
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private static String jsonField(String obj, String field) {
        Matcher matcher = Pattern.compile(
                "\"" + field + "\":(?:\"((?:[^\"\\\\]|\\\\.)*)\"|null)").matcher(obj);
        if (!matcher.find() || matcher.group(1) == null) {
            return null;
        }
        return matcher.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static double jsonNumber(String obj, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\":([0-9]+(?:\\.[0-9]+)?)").matcher(obj);
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : 0;
    }
}
