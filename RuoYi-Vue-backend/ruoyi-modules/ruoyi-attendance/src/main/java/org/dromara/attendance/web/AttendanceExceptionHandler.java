package org.dromara.attendance.web;

import jakarta.servlet.http.HttpServletRequest;
import org.dromara.attendance.service.AttendanceException;
import org.dromara.common.core.domain.R;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 考勤业务异常处理：保留原系统 400/401/403/404 语义，包装为若依 R。 */
@RestControllerAdvice(basePackages = "org.dromara.attendance")
public class AttendanceExceptionHandler {

    @ExceptionHandler(AttendanceException.class)
    public R<Void> handle(AttendanceException e, HttpServletRequest request) {
        return R.fail(e.getCode(), e.getMessage());
    }
}
