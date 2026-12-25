-- ----------------------------
-- RuoYi-Vue-Plus 考勤模块初始化脚本 attendance.sql（MySQL 8）
-- ----------------------------
-- 导入顺序：ry_vue.sql -> ry_workflow.sql -> attendance.sql（本脚本依赖 sys_dept/sys_user/sys_role/sys_menu/sys_client/sys_dict_* 已建表，
--           种子审计列引用研发部门 1761000000000000103 与超级管理员账号 1761100000000000001）。
-- 可重复导入：建表 CREATE TABLE IF NOT EXISTS，种子全部 INSERT IGNORE + 固定 ID，重复执行不报错、不覆盖已改数据
--           （注意：改过的种子行不会被本脚本还原；表结构变更也不会被 IF NOT EXISTS 补齐，需另写增量脚本）。
-- 来源：BootFather 考勤插件 Flyway V15~V19 的 23 张 bf_att_* 表与种子，机械转换而来：
--   表名 bf_att_* -> att_*（bf_att_attendance_group -> att_group、bf_att_shift_department -> att_shift_dept，其余去 bf_ 前缀）；
--   删 att_flow_data_record（原 bf_att_flow_data_record 随自研流程设计器弃用，流程改用若依 Warm-Flow，见 ry_workflow.sql），实际建 22 张表；
--   列转换：删 tenant_id（索引同步去首列）、created_at -> create_time、created_by -> create_by BIGINT、
--           updated_at -> update_time、updated_by -> update_by BIGINT、补 create_dept BIGINT（BaseEntity 口径）、
--           deleted -> del_flag CHAR(1) DEFAULT '0'、version 保留 INT DEFAULT 0（乐观锁）、iam_user_id -> user_id；
--   V18 对 overtime_conversion 的 ALTER 补列（dept_id/dept_name/mode/decided_by/decided_at/expires_at）已并入建表。
-- 业务列/索引语义与源脚本一致；唯一性仍由 Service 层校验（逻辑删除表不用物理唯一键，同源口径）。
-- ----------------------------

-- ----------------------------
-- 一、考勤业务表（22 张）
-- ----------------------------

-- att_work_calendar（源 bf_att_work_calendar）
CREATE TABLE IF NOT EXISTS att_work_calendar (
    id         BIGINT       NOT NULL PRIMARY KEY,
    cal_date   DATE         NOT NULL,
    day_type   VARCHAR(32)  NOT NULL,
    name       VARCHAR(64)  NOT NULL,
    statutory  TINYINT      NOT NULL DEFAULT 0,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_calendar_date (cal_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '考勤工作日历例外日期表（放假日/调休上班日/公司自定假）';

-- att_employee（源 bf_att_employee）
CREATE TABLE IF NOT EXISTS att_employee (
    id               BIGINT       NOT NULL PRIMARY KEY,
    user_id      BIGINT                DEFAULT NULL COMMENT '关联系统账号 sys_user.user_id，未建号为 NULL',
    name             VARCHAR(64)  NOT NULL COMMENT '姓名（扩展表冗余，钉钉同步写此列）',
    dept_id          BIGINT                DEFAULT NULL COMMENT '所属部门 sys_dept.dept_id',
    dingtalk_userid  VARCHAR(64)           DEFAULT NULL COMMENT '钉钉 userid',
    dingtalk_unionid VARCHAR(64)           DEFAULT NULL COMMENT '钉钉 unionid（免登/扫码交汇点）',
    mobile           VARCHAR(32)           DEFAULT NULL,
    hire_date        DATE                  DEFAULT NULL COMMENT '入职日期（年假计算）',
    group_id         BIGINT                DEFAULT NULL COMMENT '所属考勤组 att_group.id，一人一组，NULL=未分组',
    sort_order       INT          NOT NULL DEFAULT 0 COMMENT '本部门内排班表行顺序',
    status           VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE 在职 / DISABLED 停用',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_emp_dept (dept_id),
    KEY idx_att_emp_group (group_id),
    KEY idx_att_emp_user (user_id),
    KEY idx_att_emp_dingtalk (dingtalk_userid)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '考勤员工扩展档案（关联 sys_user 账号/sys_dept 部门）';

-- att_shift（源 bf_att_shift）
CREATE TABLE IF NOT EXISTS att_shift (
    id              BIGINT        NOT NULL PRIMARY KEY,
    name            VARCHAR(64)   NOT NULL COMMENT '班次名（白班/夜班/普工班）',
    code            VARCHAR(32)   NOT NULL COMMENT '班次编码，全局唯一（Service 校验）',
    start_time      TIME                   DEFAULT NULL COMMENT '上班时间（多段时为首段上班）',
    end_time        TIME                   DEFAULT NULL COMMENT '下班时间（多段时为末段下班，<=上班为跨夜）',
    work_hours      DOUBLE        NOT NULL DEFAULT 0 COMMENT '工作小时=各段时长之和-休息分钟，服务端计算',
    overnight       TINYINT       NOT NULL DEFAULT 0 COMMENT '是否跨夜',
    rest_minutes    INT           NOT NULL DEFAULT 0 COMMENT '段内另扣休息分钟',
    color           VARCHAR(16)   NOT NULL DEFAULT '#2563eb',
    enabled         TINYINT       NOT NULL DEFAULT 1 COMMENT '停用后排班不可选，已有排班不受影响',
    all_departments TINYINT       NOT NULL DEFAULT 1 COMMENT '1=全部部门可用，0=仅 att_shift_dept 里的部门',
    remark          VARCHAR(512)           DEFAULT NULL,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_shift_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '考勤班次';

-- att_shift_segment（源 bf_att_shift_segment）
CREATE TABLE IF NOT EXISTS att_shift_segment (
    id         BIGINT      NOT NULL PRIMARY KEY,
    shift_id   BIGINT      NOT NULL,
    seq        INT         NOT NULL DEFAULT 0 COMMENT '段序号，从 0 起按时间先后',
    start_time TIME                 DEFAULT NULL,
    end_time   TIME                 DEFAULT NULL COMMENT '<=start_time 表示该段跨夜（只能是最后一段）',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_segment_shift (shift_id, seq)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '班次工作时段（多段班次）';

-- att_shift_dept（源 bf_att_shift_department）
CREATE TABLE IF NOT EXISTS att_shift_dept (
    id         BIGINT      NOT NULL PRIMARY KEY,
    shift_id   BIGINT      NOT NULL,
    dept_id    BIGINT      NOT NULL COMMENT 'sys_dept.dept_id（原系统存部门名，迁移后改 id）',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_shift_dept (shift_id, dept_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '班次适用部门（all_departments=0 时才有行）';

-- att_group（源 bf_att_attendance_group）
CREATE TABLE IF NOT EXISTS att_group (
    id         BIGINT       NOT NULL PRIMARY KEY,
    name       VARCHAR(128) NOT NULL COMMENT '考勤组名（唯一，Service 校验）',
    dept_id    BIGINT                DEFAULT NULL COMMENT '建组来源部门（整部门建组时记，纯备注口径）',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_group_name (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '自定义考勤组';

-- att_overtime_policy（源 bf_att_overtime_policy）
CREATE TABLE IF NOT EXISTS att_overtime_policy (
    id            BIGINT      NOT NULL PRIMARY KEY,
    group_id      BIGINT      NOT NULL COMMENT '考勤组 id，一组一条',
    convert_mode  VARCHAR(32) NOT NULL DEFAULT 'MANUAL' COMMENT 'AUTO_COMP_OFF/AUTO_WORK_HOURS/MANUAL',
    ratio_weekday DOUBLE      NOT NULL DEFAULT 1,
    ratio_weekend DOUBLE      NOT NULL DEFAULT 1,
    ratio_holiday DOUBLE      NOT NULL DEFAULT 1,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_policy_group (group_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '考勤组级加班转换策略';

-- att_schedule（源 bf_att_schedule）
CREATE TABLE IF NOT EXISTS att_schedule (
    id              BIGINT      NOT NULL PRIMARY KEY,
    employee_id     BIGINT      NOT NULL COMMENT 'att_employee.id',
    work_date       DATE        NOT NULL COMMENT '排班日期',
    shift_id        BIGINT               DEFAULT NULL COMMENT 'att_shift.id，手工排班可空',
    shift_name      VARCHAR(64)          DEFAULT NULL COMMENT '班次名快照',
    start_time      TIME                 DEFAULT NULL COMMENT '上班时间快照（多段为首段）',
    end_time        TIME                 DEFAULT NULL COMMENT '下班时间快照（多段为末段，<=上班为跨夜）',
    scheduled_hours DOUBLE      NOT NULL DEFAULT 0 COMMENT '排班工时快照（保存时取班次 workHours）',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_sched_emp_date (employee_id, work_date),
    KEY idx_att_sched_date (work_date),
    KEY idx_att_sched_shift (shift_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '排班（一员工一天一行）';

-- att_punch_record（源 bf_att_punch_record）
CREATE TABLE IF NOT EXISTS att_punch_record (
    id                  BIGINT       NOT NULL PRIMARY KEY,
    employee_id         BIGINT       NOT NULL,
    work_date           DATE         NOT NULL,
    check_in            TIME                  DEFAULT NULL COMMENT '首卡时刻冗余（punches 首项）',
    check_out           TIME                  DEFAULT NULL COMMENT '末卡时刻冗余（跨夜为次日凌晨时刻）',
    work_hours          DOUBLE       NOT NULL DEFAULT 0 COMMENT '打卡侧配对工时（与核对逐段工时两套口径）',
    source              VARCHAR(32)  NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL/MOCK/DINGTALK/MAKEUP',
    punches_json        TEXT                  DEFAULT NULL COMMENT '当天全部打卡时刻 JSON 数组，核对真正输入',
    time_result         VARCHAR(32)           DEFAULT NULL COMMENT '钉钉回填时间结果',
    location_result     VARCHAR(32)           DEFAULT NULL COMMENT '钉钉回填位置结果',
    is_legal            VARCHAR(8)            DEFAULT NULL COMMENT '钉钉 Y/N',
    invalid_record_type VARCHAR(64)           DEFAULT NULL,
    invalid_record_msg  VARCHAR(512)          DEFAULT NULL,
    source_type         VARCHAR(32)           DEFAULT NULL COMMENT '钉钉打卡来源类型',
    device_id           VARCHAR(64)           DEFAULT NULL,
    dingtalk_class_id   BIGINT                DEFAULT NULL,
    dingtalk_group_id   BIGINT                DEFAULT NULL,
    dingtalk_plan_id    BIGINT                DEFAULT NULL,
    raw_json            TEXT                  DEFAULT NULL COMMENT '钉钉原始记录 JSON（同步阶段写）',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_punch_emp_date (employee_id, work_date),
    KEY idx_att_punch_date (work_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '打卡记录（一员工一天一行）';

-- att_daily_check（源 bf_att_daily_check）
CREATE TABLE IF NOT EXISTS att_daily_check (
    id                   BIGINT       NOT NULL PRIMARY KEY,
    employee_id          BIGINT       NOT NULL,
    work_date            DATE         NOT NULL,
    status               VARCHAR(32)           DEFAULT NULL COMMENT 'NORMAL/ABNORMAL',
    reason               VARCHAR(512)          DEFAULT NULL,
    scheduled_hours      DOUBLE       NOT NULL DEFAULT 0 COMMENT '核对时从排班拷贝',
    actual_hours         DOUBLE       NOT NULL DEFAULT 0 COMMENT '逐段工时之和，请假/缺勤为 0',
    segment_details_json TEXT                  DEFAULT NULL COMMENT '各段判定明细 JSON 数组',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_check_emp_date (employee_id, work_date),
    KEY idx_att_check_date (work_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '每日核对结果（一员工一天一行）';

-- att_overtime_conversion（源 bf_att_overtime_conversion）
CREATE TABLE IF NOT EXISTS att_overtime_conversion (
    id             BIGINT      NOT NULL PRIMARY KEY,
    employee_id    BIGINT      NOT NULL,
    approval_id    BIGINT               DEFAULT NULL COMMENT '加班审批单 id（2c 接）',
    work_date      DATE                 DEFAULT NULL COMMENT '加班日期（月报归属月）',
    sub_type       VARCHAR(32)          DEFAULT NULL COMMENT 'WEEKDAY/WEEKEND/HOLIDAY',
    overtime_hours DOUBLE      NOT NULL DEFAULT 0,
    ratio          DOUBLE      NOT NULL DEFAULT 1,
    comp_off_hours DOUBLE      NOT NULL DEFAULT 0 COMMENT '转调休小时',
    work_hours     DOUBLE      NOT NULL DEFAULT 0 COMMENT '转工时小时（月报列）',
    status         VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/DECIDED',
    dept_id        BIGINT       DEFAULT NULL COMMENT '申请人部门 sys_dept.dept_id',
    dept_name      VARCHAR(64)  DEFAULT NULL COMMENT '申请人部门名快照',
    mode           VARCHAR(32)  DEFAULT NULL COMMENT 'PENDING/COMP_OFF/WORK_HOURS/SPLIT',
    decided_by     BIGINT       DEFAULT NULL COMMENT '决定人 sys_user.user_id，自动处理为空',
    decided_at     DATETIME     DEFAULT NULL,
    expires_at     DATETIME     DEFAULT NULL COMMENT '转调休到期时间',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_conv_emp_date (employee_id, work_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '加班转换记录（占位，2c 接决策链）';

-- att_approval（源 bf_att_approval）
CREATE TABLE IF NOT EXISTS att_approval (
    id BIGINT NOT NULL PRIMARY KEY,
    applicant_id BIGINT DEFAULT NULL COMMENT '申请人 att_employee.id',
    applicant_name VARCHAR(64) DEFAULT NULL,
    dept_id BIGINT DEFAULT NULL COMMENT '申请人部门 sys_dept.dept_id',
    dept_name VARCHAR(64) DEFAULT NULL COMMENT '申请人部门名快照',
    type VARCHAR(32) DEFAULT NULL COMMENT 'LEAVE/OVERTIME/TRIP/MAKEUP',
    sub_type VARCHAR(32) DEFAULT NULL COMMENT '假期类型编码/加班子类型（后端判定）',
    start_time DATETIME DEFAULT NULL,
    end_time DATETIME DEFAULT NULL,
    duration_hours DOUBLE NOT NULL DEFAULT 0,
    reason VARCHAR(1000) DEFAULT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'DRAFT/PENDING/PENDING_<node>/APPROVED/REJECTED/CANCELLED',
    current_step VARCHAR(64) NOT NULL DEFAULT '',
    leave_id BIGINT DEFAULT NULL COMMENT '关联 att_leave_record.id',
    flow_instance_id BIGINT DEFAULT NULL COMMENT 'WarmFlow flow_instance.id',
    flow_code VARCHAR(64) DEFAULT NULL,
    makeup_date DATE DEFAULT NULL COMMENT '补卡日期',
    punch_time TIME DEFAULT NULL COMMENT '补卡时刻',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_appr_applicant (applicant_id, id),
    KEY idx_att_appr_status (status),
    KEY idx_att_appr_flow (flow_instance_id),
    KEY idx_att_appr_dept (dept_name, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '审批单（四类申请统一）';

-- att_leave_record（源 bf_att_leave_record）
CREATE TABLE IF NOT EXISTS att_leave_record (
    id BIGINT NOT NULL PRIMARY KEY,
    employee_id BIGINT DEFAULT NULL,
    start_date DATE DEFAULT NULL,
    end_date DATE DEFAULT NULL,
    type VARCHAR(32) DEFAULT NULL COMMENT '假期类型编码',
    hours DOUBLE NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED/CANCELLED',
    reason VARCHAR(1000) DEFAULT NULL,
    approval_id BIGINT DEFAULT NULL,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_leave_emp (employee_id, status),
    KEY idx_att_leave_approval (approval_id),
    KEY idx_att_leave_range (status, start_date, end_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '请假记录（审批终审扣余额依据）';

-- att_leave_type（源 bf_att_leave_type）
CREATE TABLE IF NOT EXISTS att_leave_type (
    id BIGINT NOT NULL PRIMARY KEY,
    code VARCHAR(32) DEFAULT NULL COMMENT '类型编码，唯一性由 Service 校验',
    name VARCHAR(64) DEFAULT NULL,
    enabled TINYINT NOT NULL DEFAULT 1,
    sort_order INT NOT NULL DEFAULT 0,
    need_balance TINYINT NOT NULL DEFAULT 0,
    annual_quota_hours DOUBLE DEFAULT NULL COMMENT '年定额小时，可清空',
    accrual_rule VARCHAR(32) DEFAULT NULL COMMENT 'BY_SENIORITY/FIXED/FROM_OVERTIME，可清空',
    flow_code VARCHAR(64) DEFAULT NULL COMMENT '专属审批流程，可清空',
    need_attachment TINYINT NOT NULL DEFAULT 0,
    expire_rule VARCHAR(512) DEFAULT NULL COMMENT '过期规则 JSON，可清空',
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_ltype_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '假期类型（可自定义）';

-- att_leave_balance（源 bf_att_leave_balance）
CREATE TABLE IF NOT EXISTS att_leave_balance (
    id BIGINT NOT NULL PRIMARY KEY,
    employee_id BIGINT DEFAULT NULL,
    leave_type_code VARCHAR(32) DEFAULT NULL,
    balance_year INT NOT NULL DEFAULT 0,
    total_hours DOUBLE NOT NULL DEFAULT 0,
    used_hours DOUBLE NOT NULL DEFAULT 0,
    remaining_hours DOUBLE NOT NULL DEFAULT 0,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_lbal_emp (employee_id, leave_type_code, balance_year)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '假期余额（员工×类型×年）';

-- att_holiday_balance（源 bf_att_holiday_balance）
CREATE TABLE IF NOT EXISTS att_holiday_balance (
    id BIGINT NOT NULL PRIMARY KEY,
    employee_id BIGINT DEFAULT NULL,
    balance_year INT NOT NULL DEFAULT 0,
    annual_total DOUBLE NOT NULL DEFAULT 0,
    annual_used DOUBLE NOT NULL DEFAULT 0,
    annual_remaining DOUBLE NOT NULL DEFAULT 0,
    sick_used DOUBLE NOT NULL DEFAULT 0,
    personal_used DOUBLE NOT NULL DEFAULT 0,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_hbal_emp (employee_id, balance_year)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '年假/病假/事假余额（与通用余额双写，原口径）';

-- att_comp_off_grant（源 bf_att_comp_off_grant）
CREATE TABLE IF NOT EXISTS att_comp_off_grant (
    id BIGINT NOT NULL PRIMARY KEY,
    employee_id BIGINT DEFAULT NULL,
    conversion_id BIGINT DEFAULT NULL,
    approval_id BIGINT DEFAULT NULL,
    total_hours DOUBLE NOT NULL DEFAULT 0,
    remaining_hours DOUBLE NOT NULL DEFAULT 0,
    granted_at DATETIME DEFAULT NULL,
    expires_at DATETIME DEFAULT NULL,
    expiry_notified TINYINT NOT NULL DEFAULT 0,
    expired TINYINT NOT NULL DEFAULT 0,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_grant_emp (employee_id, expired, expires_at),
    KEY idx_att_grant_conv (conversion_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '调休额度发放（FIFO 消耗、到期失效）';

-- att_notification（源 bf_att_notification）
CREATE TABLE IF NOT EXISTS att_notification (
    id BIGINT NOT NULL PRIMARY KEY,
    user_id BIGINT DEFAULT NULL COMMENT '接收人 sys_user.user_id',
    type VARCHAR(32) DEFAULT NULL,
    title VARCHAR(255) DEFAULT NULL,
    content VARCHAR(2000) DEFAULT NULL,
    approval_id BIGINT DEFAULT NULL,
    read_flag TINYINT NOT NULL DEFAULT 0,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_notif_user (user_id, read_flag, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '站内通知';

-- att_flow_comment（源 bf_att_flow_comment）
CREATE TABLE IF NOT EXISTS att_flow_comment (
    id BIGINT NOT NULL PRIMARY KEY,
    approval_id BIGINT DEFAULT NULL,
    user_id BIGINT DEFAULT NULL COMMENT '评论人 sys_user.user_id',
    user_name VARCHAR(64) DEFAULT NULL,
    content VARCHAR(2000) DEFAULT NULL,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_fcomment_appr (approval_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '审批评论';

-- att_sync_run（源 bf_att_sync_run）
CREATE TABLE IF NOT EXISTS att_sync_run (
    id BIGINT NOT NULL PRIMARY KEY,
    start_date DATE DEFAULT NULL COMMENT '同步开始日期',
    end_date DATE DEFAULT NULL COMMENT '同步结束日期',
    dept_name VARCHAR(128) DEFAULT NULL COMMENT '限定部门（空=全部）',
    status VARCHAR(16) DEFAULT NULL COMMENT 'RUNNING/SUCCESS/FAILED',
    total_users INT NOT NULL DEFAULT 0,
    success_count INT NOT NULL DEFAULT 0,
    fail_count INT NOT NULL DEFAULT 0,
    new_records INT NOT NULL DEFAULT 0,
    updated_records INT NOT NULL DEFAULT 0,
    skipped_users INT NOT NULL DEFAULT 0,
    error_message TEXT COMMENT '失败原因（已回滚）',
    duration_ms BIGINT DEFAULT NULL,
    triggered_by VARCHAR(16) DEFAULT NULL COMMENT 'MANUAL/SCHEDULED',
    operator_id BIGINT DEFAULT NULL,
    operator_name VARCHAR(64) DEFAULT NULL,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_sync_run_status (status, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '钉钉打卡同步台账';

-- att_dingtalk_todo（源 bf_att_dingtalk_todo）
CREATE TABLE IF NOT EXISTS att_dingtalk_todo (
    id BIGINT NOT NULL PRIMARY KEY,
    approval_id BIGINT DEFAULT NULL,
    source_id VARCHAR(128) DEFAULT NULL COMMENT 'approval-<id>-<stepKey>，去重键',
    task_id VARCHAR(128) DEFAULT NULL COMMENT '钉钉待办 id（mock 时为 MOCK- 前缀）',
    executor_unionid VARCHAR(128) DEFAULT NULL,
    status VARCHAR(16) DEFAULT NULL COMMENT 'PENDING/DONE',
    due_time DATETIME DEFAULT NULL,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_dt_todo_source (source_id),
    KEY idx_att_dt_todo_approval (approval_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '钉钉待办台账';

-- att_dingtalk_message_log（源 bf_att_dingtalk_message_log）
CREATE TABLE IF NOT EXISTS att_dingtalk_message_log (
    id BIGINT NOT NULL PRIMARY KEY,
    type VARCHAR(32) DEFAULT NULL COMMENT 'TODO_CREATE/TODO_COMPLETE/WORK_NOTICE',
    receiver VARCHAR(128) DEFAULT NULL COMMENT 'unionid 或 userid',
    title VARCHAR(255) DEFAULT NULL,
    status VARCHAR(16) DEFAULT NULL COMMENT 'SENT/MOCK/FAILED',
    task_id VARCHAR(128) DEFAULT NULL,
    detail TEXT,
    create_dept BIGINT       DEFAULT NULL COMMENT '创建部门 sys_dept.dept_id',
    create_by   BIGINT       DEFAULT NULL COMMENT '创建者 sys_user.user_id',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_by   BIGINT       DEFAULT NULL COMMENT '更新者 sys_user.user_id',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    del_flag    CHAR(1)      NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 1代表删除）',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    KEY idx_att_dt_msg_type (type, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '钉钉消息发送台账';

-- ----------------------------
-- 二、业务种子（固定 ID 沿用源号段：日历 9801~9834、班次 9841~9844、分段 9845~9846、假期类型 9851~9858；
--     审计列统一 create_dept=研发部门、create_by=超级管理员、create_time=sysdate()、del_flag='0'、version=0）
-- ----------------------------

-- 节假日历 2027 年官方放假调休安排 34 行（13 个法定日本日 statutory=1；HOLIDAY 29 行 + ADJUSTED_WORKDAY 调休上班 5 行）
INSERT IGNORE INTO att_work_calendar (id, cal_date, day_type, name, statutory, create_dept, create_by, create_time, del_flag, version) VALUES
    (9801, '2027-01-01', 'HOLIDAY', '元旦', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9802, '2027-01-02', 'HOLIDAY', '元旦', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9803, '2027-01-03', 'HOLIDAY', '元旦', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9804, '2027-01-31', 'ADJUSTED_WORKDAY', '调休上班', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9805, '2027-02-05', 'HOLIDAY', '春节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9806, '2027-02-06', 'HOLIDAY', '春节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9807, '2027-02-07', 'HOLIDAY', '春节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9808, '2027-02-08', 'HOLIDAY', '春节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9809, '2027-02-09', 'HOLIDAY', '春节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9810, '2027-02-10', 'HOLIDAY', '春节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9811, '2027-02-11', 'HOLIDAY', '春节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9812, '2027-02-12', 'HOLIDAY', '春节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9813, '2027-02-13', 'HOLIDAY', '春节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9814, '2027-02-14', 'ADJUSTED_WORKDAY', '调休上班', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9815, '2027-04-03', 'HOLIDAY', '清明节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9816, '2027-04-04', 'HOLIDAY', '清明节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9817, '2027-04-05', 'HOLIDAY', '清明节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9818, '2027-05-01', 'HOLIDAY', '劳动节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9819, '2027-05-02', 'HOLIDAY', '劳动节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9820, '2027-05-03', 'HOLIDAY', '劳动节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9821, '2027-05-04', 'HOLIDAY', '劳动节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9822, '2027-05-05', 'HOLIDAY', '劳动节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9823, '2027-05-08', 'ADJUSTED_WORKDAY', '调休上班', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9824, '2027-06-09', 'HOLIDAY', '端午节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9825, '2027-09-15', 'HOLIDAY', '中秋节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9826, '2027-09-26', 'ADJUSTED_WORKDAY', '调休上班', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9827, '2027-10-01', 'HOLIDAY', '国庆节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9828, '2027-10-02', 'HOLIDAY', '国庆节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9829, '2027-10-03', 'HOLIDAY', '国庆节', 1, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9830, '2027-10-04', 'HOLIDAY', '国庆节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9831, '2027-10-05', 'HOLIDAY', '国庆节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9832, '2027-10-06', 'HOLIDAY', '国庆节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9833, '2027-10-07', 'HOLIDAY', '国庆节', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9834, '2027-10-09', 'ADJUSTED_WORKDAY', '调休上班', 0, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0);

-- 演示班次 4 行（白班/夜班跨夜/半天班/普工班）+ 普工班分段 2 行（08:00-12:00、13:00-18:00）
INSERT IGNORE INTO att_shift (id, name, code, start_time, end_time, work_hours, overnight, rest_minutes, color, create_dept, create_by, create_time, del_flag, version) VALUES
    (9841, '白班', 'DAY', '09:00:00', '18:00:00', 8, 0, 60, '#2563eb', 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9842, '夜班', 'NIGHT', '20:00:00', '08:00:00', 11, 1, 60, '#7c3aed', 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9843, '半天班', 'HALF', '09:00:00', '12:00:00', 3, 0, 0, '#059669', 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9844, '普工班', 'GENERAL', '08:00:00', '18:00:00', 9, 0, 0, '#0891b2', 1761000000000000103, 1761100000000000001, sysdate(), '0', 0);
INSERT IGNORE INTO att_shift_segment (id, shift_id, seq, start_time, end_time, create_dept, create_by, create_time, del_flag, version) VALUES
    (9845, 9844, 0, '08:00:00', '12:00:00', 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9846, 9844, 1, '13:00:00', '18:00:00', 1761000000000000103, 1761100000000000001, sysdate(), '0', 0);

-- 假期类型 8 行；flow_code 由源值映射为 att_ 前缀（对应若依 Warm-Flow 流程定义编码，阶段 B 导入流程时按此命名）：
--   leave-approval -> att_leave、marriage-approval -> att_marriage、maternity-approval -> att_maternity、bereavement-approval -> att_bereavement
--   （另三类申请流程编码预留：加班 att_overtime、出差 att_trip、补卡 att_makeup，不在本表种子内）
INSERT IGNORE INTO att_leave_type (id, code, name, enabled, sort_order, need_balance, annual_quota_hours, accrual_rule, flow_code, need_attachment, expire_rule, create_dept, create_by, create_time, del_flag, version) VALUES
    (9851, 'ANNUAL', '年假', 1, 1, 1, NULL, 'BY_SENIORITY', 'att_leave', 0, NULL, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9852, 'COMP_OFF', '调休假', 1, 2, 1, 0, 'FROM_OVERTIME', 'att_leave', 0, '{"months":12,"notifyBeforeDays":7}', 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9853, 'MARRIAGE', '婚假', 1, 3, 1, 24, 'FIXED', 'att_marriage', 0, NULL, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9854, 'MATERNITY', '产假', 1, 4, 1, 784, 'FIXED', 'att_maternity', 0, NULL, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9855, 'BEREAVEMENT', '丧假', 1, 5, 1, 24, 'FIXED', 'att_bereavement', 0, NULL, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9856, 'SICK', '病假', 1, 6, 0, NULL, NULL, 'att_leave', 1, NULL, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9857, 'PERSONAL', '事假', 1, 7, 0, NULL, NULL, 'att_leave', 0, NULL, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0),
    (9858, 'OTHER', '其他', 1, 8, 0, NULL, NULL, 'att_leave', 0, NULL, 1761000000000000103, 1761100000000000001, sysdate(), '0', 0);

-- ----------------------------
-- 三、考勤角色（sys_role 新建 3 行；超级管理员用内置 superadmin，不在此建）
-- data_scope：人事=1 全部数据、部门负责人=4 本部门及以下、普通员工=5 仅本人（行级范围另由服务层按考勤口径过滤）
-- ----------------------------
INSERT IGNORE INTO sys_role VALUES (1761300000000000010, '人事', 'hr', 10, '1', 1, 1, '0', '0', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤人事：全部考勤数据可看，班次/假期类型/考勤组/节假日历可增改（删除仅超级管理员）');
INSERT IGNORE INTO sys_role VALUES (1761300000000000011, '部门负责人', 'dept_manager', 11, '4', 1, 1, '0', '0', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤部门负责人：本部门及以下排班维护、报表与加班转换决定');
INSERT IGNORE INTO sys_role VALUES (1761300000000000012, '普通员工', 'employee', 12, '5', 1, 1, '0', '0', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤普通员工：仅本人数据，申请提交与自助查询');

-- ----------------------------
-- 四、考勤菜单（sys_menu：1 目录 + 14 菜单 + 17 按钮 = 32 行，ID 1761500000000000001 起连续号段）
-- 源权限种子 440~473 逐行翻译（DIRECTORY->M、MENU->C、BUTTON->F，perms 沿用 attendance:* 权限码）；
-- 其中 459 流程定制 / 460 流程发布维护不建：自研流程设计器弃用，流程定制走若依工作流菜单（ry_workflow.sql），
-- attendance:flow:read / attendance:flow:write 权限码随之去掉（故菜单 15->14、按钮 18->17）。
-- component 口径 attendance/<page>/index（源 component_path 去 View 后首字母小写），阶段 C 前端按此建页；
-- 目录 order_num=10（排在系统管理/监控/工具/工作流/我的任务之后），子菜单 order_num 沿用源 sort_order（流程定制占的 9 空缺保留）。
-- ----------------------------
INSERT IGNORE INTO sys_menu VALUES
    (1761500000000000001, '考勤管理', 0, 10, 'attendance', '', '', 'N', 'Y', 'M', '0', '0', '', 'date-range', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤管理目录'),
    (1761500000000000002, '节假日历', 1761500000000000001, 1, 'work-calendar', 'attendance/workCalendar/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:calendar:read', 'date', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '节假日历菜单'),
    (1761500000000000003, '节假日历维护', 1761500000000000002, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:calendar:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000004, '节假日历删除', 1761500000000000002, 2, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:calendar:delete', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000005, '人员档案', 1761500000000000001, 2, 'employees', 'attendance/employees/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:employee:read', 'user', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '人员档案菜单'),
    (1761500000000000006, '人员档案维护', 1761500000000000005, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:employee:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000007, '班次管理', 1761500000000000001, 3, 'shifts', 'attendance/shifts/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:shift:read', 'time', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '班次管理菜单'),
    (1761500000000000008, '班次维护', 1761500000000000007, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:shift:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000009, '考勤组管理', 1761500000000000001, 4, 'groups', 'attendance/attendanceGroups/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:group:read', 'peoples', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤组管理菜单'),
    (1761500000000000010, '考勤组维护', 1761500000000000009, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:group:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000011, '考勤组删除', 1761500000000000009, 2, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:group:delete', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000012, '月度排班', 1761500000000000001, 5, 'scheduling', 'attendance/scheduling/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:schedule:read', 'date-range', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '月度排班菜单'),
    (1761500000000000013, '排班维护', 1761500000000000012, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:schedule:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000014, '每日核对', 1761500000000000001, 6, 'daily-check', 'attendance/dailyCheck/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:check:read', 'form', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '每日核对菜单'),
    (1761500000000000015, '手动核对', 1761500000000000014, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:check:run', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000016, '打卡录入', 1761500000000000014, 2, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:punch:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000017, '月度报表', 1761500000000000001, 7, 'monthly-report', 'attendance/monthlyReport/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:report:read', 'chart', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '月度报表菜单'),
    (1761500000000000018, '我的申请与审批', 1761500000000000001, 8, 'approvals', 'attendance/approvalList/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:approval:read', 'clipboard', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '我的申请与审批菜单'),
    (1761500000000000019, '提交与审批处理', 1761500000000000018, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:approval:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000020, '假期类型', 1761500000000000001, 10, 'leave-types', 'attendance/leaveType/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:leave-type:read', 'star', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '假期类型菜单'),
    (1761500000000000021, '假期类型维护', 1761500000000000020, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:leave-type:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000022, '假期类型删除', 1761500000000000020, 2, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:leave-type:delete', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000023, '假期余额', 1761500000000000001, 11, 'leave-balances', 'attendance/leaveBalance/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:leave-balance:read', 'money', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '假期余额菜单'),
    (1761500000000000024, '余额重算', 1761500000000000023, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:leave-balance:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000025, '加班策略', 1761500000000000001, 12, 'overtime-policies', 'attendance/overtimePolicy/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:overtime-policy:read', 'time-range', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '加班策略菜单'),
    (1761500000000000026, '加班策略维护', 1761500000000000025, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:overtime-policy:write', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000027, '加班转换', 1761500000000000001, 13, 'overtime-conversions', 'attendance/overtimeConversion/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:overtime-conversion:read', 'switch', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '加班转换菜单'),
    (1761500000000000028, '转换拆分决定', 1761500000000000027, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:overtime-conversion:decide', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000029, '站内通知', 1761500000000000001, 14, 'notifications', 'attendance/notification/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:notification:read', 'message', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '站内通知菜单'),
    (1761500000000000030, '钉钉同步', 1761500000000000001, 15, 'dingtalk-sync', 'attendance/dingTalkSync/index', '', 'N', 'Y', 'C', '0', '0', 'attendance:dingtalk:read', 'job', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '钉钉同步菜单'),
    (1761500000000000031, '手动同步', 1761500000000000030, 1, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:dingtalk:sync', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, ''),
    (1761500000000000032, '钉钉管理与透传', 1761500000000000030, 2, '', '', '', 'N', 'Y', 'F', '0', '0', 'attendance:dingtalk:admin', '#', '', '', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '');

-- ----------------------------
-- 五、角色菜单授权（sys_role_menu，共 59 行）
-- 按源授权矩阵翻译：人事 26 项（源 27 项扣流程定制读 1 项；仍缺 calendar:delete/group:delete/schedule:write/
--   leave-type:delete/leave-balance:write/dingtalk:admin，删除与排班写不授人事）、部门负责人 18 项、普通员工 15 项；
-- 超级管理员（superadmin）若依口径全权限，不写授权行。
-- ----------------------------
-- 人事 hr：26 项
INSERT IGNORE INTO sys_role_menu VALUES (1761300000000000010, 1761500000000000001), (1761300000000000010, 1761500000000000002), (1761300000000000010, 1761500000000000003), (1761300000000000010, 1761500000000000005), (1761300000000000010, 1761500000000000006), (1761300000000000010, 1761500000000000007), (1761300000000000010, 1761500000000000008), (1761300000000000010, 1761500000000000009), (1761300000000000010, 1761500000000000010), (1761300000000000010, 1761500000000000012), (1761300000000000010, 1761500000000000014), (1761300000000000010, 1761500000000000015), (1761300000000000010, 1761500000000000016), (1761300000000000010, 1761500000000000017), (1761300000000000010, 1761500000000000018), (1761300000000000010, 1761500000000000019), (1761300000000000010, 1761500000000000020), (1761300000000000010, 1761500000000000021), (1761300000000000010, 1761500000000000023), (1761300000000000010, 1761500000000000025), (1761300000000000010, 1761500000000000026), (1761300000000000010, 1761500000000000027), (1761300000000000010, 1761500000000000028), (1761300000000000010, 1761500000000000029), (1761300000000000010, 1761500000000000030), (1761300000000000010, 1761500000000000031);
-- 部门负责人 dept_manager：18 项
INSERT IGNORE INTO sys_role_menu VALUES (1761300000000000011, 1761500000000000001), (1761300000000000011, 1761500000000000002), (1761300000000000011, 1761500000000000005), (1761300000000000011, 1761500000000000007), (1761300000000000011, 1761500000000000009), (1761300000000000011, 1761500000000000012), (1761300000000000011, 1761500000000000013), (1761300000000000011, 1761500000000000014), (1761300000000000011, 1761500000000000015), (1761300000000000011, 1761500000000000017), (1761300000000000011, 1761500000000000018), (1761300000000000011, 1761500000000000019), (1761300000000000011, 1761500000000000020), (1761300000000000011, 1761500000000000023), (1761300000000000011, 1761500000000000025), (1761300000000000011, 1761500000000000027), (1761300000000000011, 1761500000000000028), (1761300000000000011, 1761500000000000029);
-- 普通员工 employee：15 项
INSERT IGNORE INTO sys_role_menu VALUES (1761300000000000012, 1761500000000000001), (1761300000000000012, 1761500000000000002), (1761300000000000012, 1761500000000000005), (1761300000000000012, 1761500000000000007), (1761300000000000012, 1761500000000000009), (1761300000000000012, 1761500000000000012), (1761300000000000012, 1761500000000000014), (1761300000000000012, 1761500000000000015), (1761300000000000012, 1761500000000000018), (1761300000000000012, 1761500000000000019), (1761300000000000012, 1761500000000000020), (1761300000000000012, 1761500000000000023), (1761300000000000012, 1761500000000000025), (1761300000000000012, 1761500000000000027), (1761300000000000012, 1761500000000000029);

-- ----------------------------
-- 六、考勤移动端客户端（sys_client 新增 1 行，阶段 D 小程序/移动端用）
-- client_id 固定 'attendance-app-client'；grant_type=password,social（账号密码 + 钉钉等三方登录），
-- device_type=app，access_path 限定 /attendance/**，其余仿 ry_vue.sql 的 app 行。
-- 上线前必须更换 client_secret（并同步移动端配置），勿用本脚本里的占位值上生产。
-- ----------------------------
INSERT IGNORE INTO sys_client VALUES (1762000000000000003, 'attendance-app-client', 'attendance-app', 'attendance123', 'password,social', 'app', '/attendance/**', null, 1800, 604800, '0', '0', 1761000000000000103, 1761100000000000001, sysdate(), 1761100000000000001, sysdate());

-- ----------------------------
-- 七、考勤字典（sys_dict_type 4 组 / sys_dict_data 14 行，值口径与 att_* 表注释中的枚举一致，前端下拉/回显用；
--     ID 接 ry_vue/ry_workflow 已用号段之后：dict_type 1761500000000000101 起、dict_data 1761600000000000101 起）
-- ----------------------------
INSERT IGNORE INTO sys_dict_type VALUES (1761500000000000101, '考勤申请类型', 'att_approval_type', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤申请类型列表');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000101, 1, '请假', 'LEAVE', 'att_approval_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '请假');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000102, 2, '加班', 'OVERTIME', 'att_approval_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '加班');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000103, 3, '出差', 'TRIP', 'att_approval_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '出差');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000104, 4, '补卡', 'MAKEUP', 'att_approval_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '补卡');
INSERT IGNORE INTO sys_dict_type VALUES (1761500000000000102, '考勤日历日类型', 'att_day_type', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤日历日类型列表');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000105, 1, '放假日', 'HOLIDAY', 'att_day_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '放假日');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000106, 2, '调休上班', 'ADJUSTED_WORKDAY', 'att_day_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '调休上班');
INSERT IGNORE INTO sys_dict_type VALUES (1761500000000000103, '考勤加班子类型', 'att_overtime_sub_type', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤加班子类型列表');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000107, 1, '工作日', 'WEEKDAY', 'att_overtime_sub_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '工作日');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000108, 2, '休息日', 'WEEKEND', 'att_overtime_sub_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '休息日');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000109, 3, '法定节假日', 'HOLIDAY', 'att_overtime_sub_type', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '法定节假日');
INSERT IGNORE INTO sys_dict_type VALUES (1761500000000000104, '考勤申请状态', 'att_approval_status', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '考勤申请状态列表');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000110, 1, '草稿', 'DRAFT', 'att_approval_status', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '草稿');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000111, 2, '审批中', 'PENDING', 'att_approval_status', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '审批中');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000112, 3, '已通过', 'APPROVED', 'att_approval_status', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '已通过');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000113, 4, '已驳回', 'REJECTED', 'att_approval_status', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '已驳回');
INSERT IGNORE INTO sys_dict_data VALUES (1761600000000000114, 5, '已取消', 'CANCELLED', 'att_approval_status', '', 'primary', 'N', 1761000000000000103, 1761100000000000001, sysdate(), null, null, '已取消');

-- 阶段 C：隐藏已裁剪模块的菜单（ruoyi-ai/ruoyi-demo 已从 ruoyi-admin 依赖移除，点开会 404；幂等 UPDATE）
-- 测试菜单目录 / AI会话 / AI控制台
UPDATE sys_menu SET visible = '1' WHERE menu_id IN (1761400000000000005, 1761400000000000008, 1761400000000000121);
-- 阶段 C：考勤目录图标 calendar 在 plus-ui 图标集不存在，改 date-range（存量库靠此 UPDATE 修正）
UPDATE sys_menu SET icon = 'date-range' WHERE menu_id = 1761500000000000001 AND icon = 'calendar';
