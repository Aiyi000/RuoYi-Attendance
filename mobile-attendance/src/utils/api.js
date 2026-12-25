import { BASE_URL, PUBLIC_BASE_URL, CLIENT_ID, TOKEN_KEY, USER_KEY } from './config.js'

export function getToken() { return uni.getStorageSync(TOKEN_KEY) || '' }

/** 当前登录用户（免登返回的 user：{ id, username, displayName, role, department, departmentId, employeeId }，
 *  role 为 ADMIN / HR / DEPT_MANAGER / EMPLOYEE，与原考勤系统同口径）。 */
export function getUser() {
  try { return uni.getStorageSync(USER_KEY) || null } catch { return null }
}

/**
 * 请求封装（RuoYi-Vue-Plus 口径）：
 * - token 放 `Authorization: Bearer <token>`，且每个请求必带 `clientid: attendance-app-client`
 *   头（若依 SecurityConfig 校验 header clientid 与 token 内 clientid 一致，漏带直接 401）
 * - 响应统一包装 R<T> { code, msg, data }，code=200 成功，本函数直接返回 data
 * - 401：登录过期或未登录，清掉本地登录态，回登录页
 * - options.public=true 时走钉钉免登基址（/attendance/dingtalk）且不带 Authorization
 */
export function api(path, options = {}) {
  const headers = { 'Content-Type': 'application/json', clientid: CLIENT_ID }
  const token = getToken()
  if (token && !options.public) headers['Authorization'] = 'Bearer ' + token
  const base = options.public ? PUBLIC_BASE_URL : BASE_URL
  return new Promise((resolve, reject) => {
    uni.request({
      url: base + path,
      method: options.method || 'GET',
      header: { ...headers, ...(options.headers || {}) },
      data: options.body,
      success: (res) => {
        if (res.statusCode === 401) {
          uni.removeStorageSync(TOKEN_KEY)
          uni.removeStorageSync(USER_KEY)
          uni.reLaunch({ url: '/pages/login/index' })
          reject(new Error('未登录或登录已过期，请重新登录'))
          return
        }
        const body = res.data
        // 若依统一包装 R<T>：code=200 成功，其余即业务失败（HTTP 多为 200）
        if (body && typeof body === 'object' && 'code' in body && 'data' in body) {
          if (Number(body.code) === 200) { resolve(body.data ?? null); return }
          reject(new Error(body.msg || `请求失败（${body.code}）`))
          return
        }
        if (res.statusCode < 200 || res.statusCode >= 300) {
          const msg = typeof body === 'string'
            ? body
            : (body && (body.msg || body.message)) || `请求失败（${res.statusCode}）`
          reject(new Error(msg))
          return
        }
        resolve(body === undefined || body === '' ? null : body)
      },
      fail: (err) => reject(new Error((err && err.errMsg) || '网络请求失败')),
    })
  })
}

// 本地日期 YYYY-MM-DD。不能用 toISOString()：那是 UTC 时间，东八区凌晨 0–8 点会返回昨天。
export function today(offsetDays = 0) {
  const d = new Date()
  d.setDate(d.getDate() + offsetDays)
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}
