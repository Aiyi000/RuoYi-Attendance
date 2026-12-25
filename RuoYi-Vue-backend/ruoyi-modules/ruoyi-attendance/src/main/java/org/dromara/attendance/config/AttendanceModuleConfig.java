package org.dromara.attendance.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 考勤模块装配：钉钉配置属性 + 定时任务（每日核对 01:00、调休过期、钉钉打卡同步 02:00、
 * 审批超时扫描）。组件与 Mapper 由若依全局扫描（org.dromara / org.dromara.**.mapper）承接。
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(AttendanceDingTalkProperties.class)
public class AttendanceModuleConfig {
}
