package org.dromara.attendance.service;

import org.dromara.attendance.service.AttendanceException;

/** 无权操作异常（对应原系统 ForbiddenException -&gt; HTTP 403 语义）。 */
public class ForbiddenException extends AttendanceException {

    public ForbiddenException(String message) {
        super(403, message);
    }
}
