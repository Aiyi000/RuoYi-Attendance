# 考勤移动端（RuoYi 版，uni-app 经典版钉钉小程序）

由 BootFather 版 `mobile-attendance` 复制适配而来，对接 RuoYi-Vue-Plus 考勤模块
（`ruoyi-modules/ruoyi-attendance`）。功能不变：钉钉免登、四类申请（请假/加班/出差/补卡）、
我的申请、待我审批、审批详情、部门排班（简化版）。PC 端是 `plus-ui`，移动端只做申请与排班。

## 适配要点（与 BootFather 版的差异）

| 项 | BootFather 版 | RuoYi 版 |
|---|---|---|
| 业务接口基址 | `/api/v1/plugins/attendance/**` | `/attendance/**` |
| 免登接口 | `POST /api/v1/public/attendance/dingtalk/login` | `POST /attendance/dingtalk/login`（security.excludes 公开入口） |
| 鉴权头 | `Authorization: Bearer <token>` | 同左，**且每请求必带 `clientid: attendance-app-client`**（若依 SecurityConfig 校验与 token 内 clientid 一致，漏带 401） |
| 响应包装 | `ApiResponse { code, message, data }`，code="0" | `R<T> { code, msg, data }`，code=200，`api()` 已拆包返回 `data` |
| 自选办理人 | `GET /employees` 过滤 iamUserId | `GET /attendance/employees` 过滤 userId，传若依 userId；自选节点接口 `/attendance/approvals/self-select-nodes`（恒空，不渲染选人） |
| 登录态 key | `bootfather_attendance_token` | `ruoyi_attendance_token`（避免同域 H5 串 token） |
| 演示登录 | H5 mock 登录框 | 保留，后端 mock 模式下填 userid 即可 |

角色口径不变：免登返回 `user.role` 为 ADMIN / HR / DEPT_MANAGER / EMPLOYEE；
首次免登后端自动建普通员工账号（employee 角色）并关联员工档案（无员工档案会报错，先同步人员）。

## 技术路线

- uni-app **经典版**（Vue 3），不是 uni-app x。
- 钉钉小程序走变通办法：`package.json` 里 `uni-app.scripts.mp-dingtalk` 以 `mp-alipay`
  为基准（`UNI_PLATFORM=mp-alipay`，`define: MP-DINGTALK`），产物目录是 `mp-alipay`，
  用支付宝开发者工具选“钉钉小程序”模式打开、关联钉钉开放平台的小程序应用（MiniAppId）后上传。
- 不用 Element Plus（小程序用不了），用 uni-app 自带组件 + uni-ui。
- 不要把任何密钥（AppKey / AppSecret）写进前端代码；`clientid` 是客户端标识不是密钥。

## 页面与接口

| 页面 | 功能 | 接口（基址 `/attendance`） |
|---|---|---|
| pages/login/index | 钉钉免登 / H5 演示登录 | `dd.getAuthCode` → `POST /dingtalk/login` |
| pages/my/index | 我的申请（年月下拉） | `GET /approvals?scope=mine&page&size&month=YYYY-MM` |
| pages/apply/index | 新建四类申请 | `POST /approvals`；`GET /leave-types?enabled=true`、`/work-calendar`、`/overtime-policies/effective`、`/approvals/self-select-nodes`、`/employees` |
| pages/pending/index | 待我审批（年月下拉） | `GET /approvals?scope=pending&page&size&month=YYYY-MM` |
| pages/detail/index | 审批详情（通过/驳回） | `GET /approvals/{id}`、`POST /approvals/{id}/approve|reject`、`/overtime-conversions/by-approval/{id}` |
| pages/schedule/index | 部门排班（仅负责人/管理员） | `GET /schedules/grid?year&month`、`POST /schedules/grid` |

## 构建与联调

```bash
npm install
npm run build:h5            # H5 产物 dist/build/h5，开发调试走 vite 代理 /attendance → localhost:8080
npm run build:mp-dingtalk   # 钉钉小程序产物 dist/build/mp-alipay
npm run dev:h5              # H5 开发服务
```

- H5 联调：后端起在 8080，`npm run dev:h5` 后用演示登录（后端 mock 模式）即可走通申请流程。
- 真机/真钉钉：需要企业内部小程序应用（MiniAppId）、真实 AppKey/AppSecret、
  后端公网 HTTPS 域名；把 `src/utils/config.js` 的 `HOST` 改成该域名，
  并把域名加到钉钉小程序安全域名。后端钉钉配置见内网运行与验收清单。
