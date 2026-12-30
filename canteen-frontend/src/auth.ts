import { computed, reactive } from 'vue'
import request from './api/request'

export interface AuthUser {
  userId?: number
  username: string
  realName?: string
  role: string
  roleName?: string
  residentId?: number | null
  permissions: string[]
  home: string
  // [AI-FEATURE-BEGIN]
  aiEnabled?: boolean
  // [AI-FEATURE-END]
}

const TOKEN_KEY = 'token'
const USER_KEY = 'auth_user'
let pending: Promise<AuthUser> | null = null

function readCached(): AuthUser | null {
  try {
    const parsed = JSON.parse(localStorage.getItem(USER_KEY) || 'null')
    return parsed && typeof parsed.role === 'string' && Array.isArray(parsed.permissions) ? parsed : null
  } catch {
    return null
  }
}

// 只用于界面渲染；真正的鉴权由后端按令牌对应用户的当前状态执行。
export const auth = reactive<{ user: AuthUser | null; ready: boolean }>({
  user: readCached(),
  ready: false
})

export function has(permission: string) {
  return auth.user?.permissions.includes(permission) ?? false
}

export const can = (permission: string) => computed(() => has(permission))

export function saveSession(data: AuthUser & { token?: string }) {
  const token = data.token || localStorage.getItem(TOKEN_KEY)
  if (!token) throw new Error('登录响应缺少令牌')
  localStorage.setItem(TOKEN_KEY, token)
  const user: AuthUser = {
    userId: data.userId,
    username: data.username,
    realName: data.realName || '',
    role: data.role,
    roleName: data.roleName || data.role,
    residentId: data.residentId ?? null,
    permissions: [...data.permissions],
    home: data.home,
    // [AI-FEATURE-BEGIN]
    aiEnabled: data.aiEnabled === true
    // [AI-FEATURE-END]
  }
  auth.user = user
  auth.ready = true
  localStorage.setItem(USER_KEY, JSON.stringify(user))
  return user
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
  auth.user = null
  auth.ready = false
}

export function fetchMe() {
  if (!pending) {
    pending = request.get('/api/auth/me')
      .then((res: any) => saveSession(res.data))
      .finally(() => { pending = null })
  }
  return pending
}
