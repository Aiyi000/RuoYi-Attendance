package org.dromara.attendance.service;

import java.io.Serial;

/**
 * 考勤业务异常（带 HTTP 语义错误码）：400 业务校验 / 401 未登录 / 403 无权 / 404 不存在。
 * 由 {@code AttendanceExceptionHandler} 转为若依 {@code R.fail(code, msg)}。
 */
public class AttendanceException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int code;

    public AttendanceException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
