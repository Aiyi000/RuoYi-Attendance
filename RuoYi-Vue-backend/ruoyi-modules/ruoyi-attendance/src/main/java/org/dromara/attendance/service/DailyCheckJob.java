package org.dromara.attendance.service;

import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每日核对定时任务：每天凌晨 1 点自动核对前一天（原考勤系统同口径）。
 *
 * <p>平台无现成调度框架（全仓无 @Scheduled 先例），用 Spring @Scheduled，
 * 由考勤插件自动装配类上的 @EnableScheduling 启用，插件关闭时一并停用。
 * 钉钉打卡同步（阶段 2d，凌晨 2 点）在本任务之后，核对靠已录入/已同步的打卡数据。</p>
 */
@Component
public class DailyCheckJob {

    private static final Logger log = LoggerFactory.getLogger(DailyCheckJob.class);

    private final DailyCheckService checkService;

    public DailyCheckJob(DailyCheckService checkService) {
        this.checkService = checkService;
    }

    @Scheduled(cron = "0 0 1 * * *")
    public void autoCheckYesterday() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        try {
            int count = checkService.runCheck(yesterday, null).size();
            log.info("每日核对完成：{} 共 {} 人", yesterday, count);
        } catch (Exception e) {
            log.error("每日核对失败：{}", yesterday, e);
        }
    }
}
