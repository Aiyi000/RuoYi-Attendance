package org.dromara.attendance.service;

/** 字符串判空小工具（替代原系统 Hutool StrUtil.isBlank/isNotBlank，语义一致）。 */
public final class Strs {

    private Strs() {
    }

    public static boolean isBlank(CharSequence value) {
        return value == null || value.toString().isBlank();
    }

    public static boolean isNotBlank(CharSequence value) {
        return !isBlank(value);
    }
}
