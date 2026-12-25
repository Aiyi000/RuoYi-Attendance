// 接口基地址（RuoYi-Vue-Plus 考勤模块 ruoyi-attendance）：
// - 业务接口 /attendance/**（需登录，Authorization: Bearer <token> + clientid 头）
// - 钉钉免登公开接口 /attendance/dingtalk/login（已加 security.excludes，无需先登录）
// H5 调试时走 vite 代理（相对路径）；小程序运行时没有“代理”概念，真机联调前必须把
// HOST 改成后端公网 HTTPS 域名（如 https://api.example.com），并把该域名加到
// 钉钉小程序的安全域名里。不要把任何密钥（AppKey / AppSecret）写在前端代码里。
export const HOST = ''
export const BASE_URL = HOST + '/attendance'
// 免登走同一基址下的 /dingtalk/login，public 选项只是不带 Authorization
export const PUBLIC_BASE_URL = HOST + '/attendance/dingtalk'

// 若依 clientid：必须与后端签发 token 时写入的 clientid 一致（sys_client 种子行
// attendance-app-client，DingTalkAuthService.CLIENT_ID），否则 SecurityConfig 拦截器
// 会报「客户端ID与Token不匹配」。这是客户端标识不是密钥，可以写在前端。
export const CLIENT_ID = 'attendance-app-client'

// 本地登录态 key（与旧考勤/BootFather 小程序区分，避免同域 H5 调试串 token）
export const TOKEN_KEY = 'ruoyi_attendance_token'
export const USER_KEY = 'ruoyi_attendance_user'
