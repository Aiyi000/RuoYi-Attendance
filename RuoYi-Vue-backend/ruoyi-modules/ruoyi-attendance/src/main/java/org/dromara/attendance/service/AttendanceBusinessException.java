package org.dromara.attendance.service;

import org.dromara.attendance.service.AttendanceException;

/**
 * 考勤业务校验异常（对应原系统 IllegalStateException -&gt; HTTP 400 语义）。
 * 平台全局异常处理对 IllegalStateException 按系统异常处理，故移植代码统一抛本类，
 * 错误文案与原系统逐字一致。
 */
public class AttendanceBusinessException extends AttendanceException {

    public AttendanceBusinessException(String message) {
        super(400, message);
    }

    public AttendanceBusinessException(String message, Throwable cause) {
        super(400, message);
        initCause(cause);
    }
}
