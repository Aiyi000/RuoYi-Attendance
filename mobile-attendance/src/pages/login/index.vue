<template>
  <view class="page login-page">
    <view class="brand">
      <view class="logo"><text class="logo-mark">✓</text></view>
      <text class="brand-title">考勤助手</text>
      <text class="brand-sub">钉钉免登，一键进入</text>
    </view>

    <view class="card login-card">
      <view v-if="status && status.startsWith('登录失败')" class="error-card">
        <text class="error-text">{{ status }}</text>
      </view>
      <text v-else-if="status" class="progress-text">{{ status }}</text>
      <button class="primary-btn" :disabled="loading" :loading="loading" @click="doLogin">钉钉免登登录</button>
      <!-- #ifndef MP-DINGTALK -->
      <view class="mock-box">
        <input class="mock-input" v-model="mockUserid" placeholder="演示登录：填钉钉 userid（如 zhangsan）" />
        <button class="plain-btn" :disabled="loading" @click="doMockLogin">演示登录（mock）</button>
        <text class="muted tip">仅后端 mock 模式可用（BF_ATT_DINGTALK_MOCK_MODE=true）；真实模式请在钉钉内免登。</text>
      </view>
      <!-- #endif -->
    </view>

    <text class="foot-note">使用钉钉账号免登 · 无需输入账号密码</text>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api, getToken } from '../../utils/api.js'
import { TOKEN_KEY, USER_KEY } from '../../utils/config.js'
import { getAuthCode } from '../../utils/dingtalk.js'

const loading = ref(false)
const status = ref('')
const mockUserid = ref('zhangsan')

onLoad(() => {
  // 已登录过直接进“我的申请”，不用重复免登
  if (getToken()) {
    uni.reLaunch({ url: '/pages/my/index' })
  }
})

async function doLogin() {
  if (loading.value) return
  loading.value = true
  try {
    status.value = '正在获取免登授权码…'
    // 免登 code：5 分钟有效、一次性使用，过期请重新点登录，不要重试旧 code
    const code = await getAuthCode()
    status.value = '正在换取登录会话…'
    await exchangeLogin({ code })
  } catch (e) {
    status.value = '登录失败：' + (e.message || '未知错误')
    uni.showToast({ title: '登录失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

// 演示登录：后端 mock 模式下 code="mock:<userid>"（或传 mockUserid），与 PC 扫码 mock 同口径
async function doMockLogin() {
  if (loading.value) return
  const userid = mockUserid.value.trim()
  if (!userid) { uni.showToast({ title: '请填演示 userid', icon: 'none' }); return }
  loading.value = true
  try {
    status.value = '正在演示登录…'
    await exchangeLogin({ code: 'mock:' + userid })
  } catch (e) {
    status.value = '登录失败：' + (e.message || '未知错误')
    uni.showToast({ title: '登录失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

// POST /attendance/dingtalk/login，返回 { token, user }（api() 已拆 R<T> 包装）。
// 首次登录后端自动建普通员工账号并关联员工档案；无员工档案会明确报错。
async function exchangeLogin(body) {
  const res = await api('/login', { method: 'POST', body, public: true })
  const token = res && res.token
  if (!token) throw new Error('后端未返回登录 token')
  uni.setStorageSync(TOKEN_KEY, token)
  if (res.user) uni.setStorageSync(USER_KEY, res.user)
  uni.showToast({ title: '登录成功', icon: 'success' })
  uni.reLaunch({ url: '/pages/my/index' })
}
</script>

<style scoped>
.login-page { display: flex; flex-direction: column; align-items: center; padding-top: 140rpx; }
.brand { display: flex; flex-direction: column; align-items: center; margin-bottom: 64rpx; }
.logo { width: 160rpx; height: 160rpx; border-radius: 50%; background: linear-gradient(135deg, #14b8a6, #0f766e); display: flex; align-items: center; justify-content: center; box-shadow: 0 12rpx 32rpx rgba(15, 118, 110, 0.35); margin-bottom: 32rpx; }
.logo-mark { color: #ffffff; font-size: 76rpx; font-weight: bold; line-height: 1; }
.brand-title { font-size: 56rpx; font-weight: bold; color: #111827; }
.brand-sub { font-size: 28rpx; color: #6b7280; margin-top: 14rpx; }
.login-card { width: calc(100% - 48rpx); box-sizing: border-box; display: flex; flex-direction: column; }
.error-card { background: #fef2f2; border: 2rpx solid #fecaca; border-radius: 16rpx; padding: 24rpx; margin-bottom: 28rpx; }
.error-text { font-size: 28rpx; color: #dc2626; line-height: 1.6; }
.progress-text { display: block; font-size: 28rpx; color: #b45309; margin-bottom: 24rpx; text-align: center; }
.tip { display: block; margin-top: 28rpx; text-align: center; }
.mock-box { display: flex; flex-direction: column; margin-top: 36rpx; border-top: 2rpx solid #f1f5f9; padding-top: 28rpx; }
.mock-input { background: #f8fafc; border: 2rpx solid #e2e8f0; border-radius: 12rpx; padding: 22rpx 24rpx; font-size: 30rpx; margin-bottom: 20rpx; }
.foot-note { font-size: 24rpx; color: #94a3b8; margin-top: 36rpx; }
</style>
