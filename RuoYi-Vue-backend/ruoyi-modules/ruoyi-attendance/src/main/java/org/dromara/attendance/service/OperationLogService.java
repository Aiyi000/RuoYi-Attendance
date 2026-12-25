package org.dromara.attendance.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.dromara.attendance.domain.User;
import org.dromara.attendance.mapper.OperLogMapper;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.api.model.LoginUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 操作日志（移植代码口径）：落若依 sys_oper_log，与 @Log 注解审计同表，
 * 若依操作日志页按标题搜「考勤」可查。排班逐格 diff 明细降级为文本存 oper_param
 * （阶段 B 决策）。无登录上下文（定时任务/监听器）时 operator 为空，
 * 绝不因记日志失败影响业务。
 */
@Service
public class OperationLogService {

    private static final Logger log = LoggerFactory.getLogger(OperationLogService.class);

    private final OperLogMapper operLogMapper;

    public OperationLogService(OperLogMapper operLogMapper) {
        this.operLogMapper = operLogMapper;
    }

    public void log(String module, String action, String targetType, String targetId,
                    String detail, String deptName) {
        LoginUser user = LoginHelper.getLoginUser();
        write(user == null ? null : user.getUserId(),
                user == null ? "" : user.getNickname(), module, action, detail, deptName);
    }

    public void logAs(User operator, String module, String action, String targetType, String targetId,
                      String detail, String deptName) {
        write(operator == null ? null : operator.getId(),
                operator == null ? "" : operator.getDisplayName(), module, action, detail, deptName);
    }

    private void write(Long operatorId, String operatorName, String module, String action,
                       String detail, String deptName) {
        try {
            operLogMapper.insert(IdWorker.getId(),
                    truncate("考勤-" + module, 50),
                    truncate(action, 100),
                    truncate(operatorName, 50),
                    operatorId,
                    truncate(deptName, 50),
                    truncate(detail, 4000));
        } catch (Exception e) {
            log.warn("操作日志写入失败（不影响业务）：{} {}", module, action, e);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
