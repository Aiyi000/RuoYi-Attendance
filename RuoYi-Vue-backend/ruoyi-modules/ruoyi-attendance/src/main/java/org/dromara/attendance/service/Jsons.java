package org.dromara.attendance.service;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * TEXT 列 JSON 小工具（原 Jsons 的 Jackson 3 版：JavaTime 支持已内置于 databind，
 * 无需再注册 JavaTimeModule；解析失败返回空/null 的容错口径与原系统一致）。
 */
public final class Jsons {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private Jsons() {
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new AttendanceBusinessException("JSON 序列化失败");
        }
    }

    public static List<LocalTime> readTimes(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return MAPPER.readValue(json, new TypeReference<List<LocalTime>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    public static List<Map<String, Object>> readMaps(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return MAPPER.readValue(json, new TypeReference<List<Map<String, Object>>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 通用读 JSON：解析失败返回 null（调用方自行处理）。 */
    public static <T> T read(String json, TypeReference<T> ref) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, ref);
        } catch (Exception e) {
            return null;
        }
    }

    /** 通用读 JSON（Class 版）：解析失败返回 null。 */
    public static <T> T read(String json, Class<T> clazz) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, clazz);
        } catch (Exception e) {
            return null;
        }
    }
}
