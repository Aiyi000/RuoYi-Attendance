package org.dromara.attendance.service;

import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 钉钉考勤每日同步定时任务（阶段 2d 平移）：每天 02:00 同步前 3 天
 * （核对 01:00 错开；钉钉报表最长延迟 3 天，幂等补晚到数据）。
 * mock 模式跳过不写库（手动同步仍可用演示数据）；永不抛异常。
 * cron/开关/回溯天数来自 attendance.dingtalk.sync.*。
 */
@Component
public class DingTalkDailySyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(DingTalkDailySyncScheduler.class);

    private final DingTalkAttendanceSyncService syncService;
    private final DingTalkClient client;

    public DingTalkDailySyncScheduler(DingTalkAttendanceSyncService syncService, DingTalkClient client) {
        this.syncService = syncService;
        this.client = client;
    }

    @Scheduled(cron = "${attendance.dingtalk.sync.cron:0 0 2 * * *}")
    public void syncPreviousDays() {
        log.info("钉钉每日同步定时触发（生效开关={}，演示模式={}）",
                syncService.isSyncEnabled(), client.isMockMode());
        if (!syncService.isSyncEnabled()) {
            log.info("钉钉每日同步已关闭（sync.enabled=false），跳过本次定时同步");
            return;
        }
        if (client.isMockMode()) {
            log.info("演示模式：钉钉每日同步跳过，不调用真实接口、不写库（手动同步仍可用演示数据）");
            return;
        }
        try {
            LocalDate end = LocalDate.now().minusDays(1);
            LocalDate start = end.minusDays(Math.max(1, syncService.getLookbackDays()) - 1);
            log.info("钉钉每日同步开始：{} 至 {}", start, end);
            syncService.syncRange(start, end, null, "SCHEDULED", null, "系统定时任务");
        } catch (Exception e) {
            log.error("钉钉每日同步定时任务异常：{}", e.getMessage(), e);
        }
    }
}
