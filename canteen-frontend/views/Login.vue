<template>
  <div class="login-wrap">
    <div class="card login-card">
      <h2>社区食堂营养配餐系统</h2>
      <p class="hint">测试账号：admin / nutrition / kitchen / resident，密码均为 123456</p>
      <div class="row">
        <label>账号</label>
        <input v-model="username" placeholder="请输入账号" />
      </div>
      <div class="row">
        <label>密码</label>
        <input v-model="password" type="password" placeholder="请输入密码" @keyup.enter="login" />
      </div>
      <div v-if="error" class="error">{{ error }}</div>
      <button @click="login">登录</button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '../src/api/request'

const router = useRouter()
const username = ref('')
const password = ref('')
const error = ref('')

async function login() {
  error.value = ''
  try {
    const res: any = await request.post('/api/auth/login', {
      username: username.value,
      password: password.value
    })
    const data = res.data
    localStorage.setItem('token', data.token)
    localStorage.setItem('username', data.username)
    localStorage.setItem('role', data.role)
    localStorage.setItem('roleName', data.roleName)
    const next = data.role === 'ADMIN' || data.role === 'NUTRITIONIST' ? '/base' : '/recipe'
    router.push(next)
  } catch (e: any) {
    error.value = e.message
  }
}
</script>

<style scoped>
.login-wrap { display: flex; justify-content: center; align-items: center; min-height: 80vh; }
.login-card { width: 360px; }
.login-card h2 { text-align: center; color: #1f4e79; margin-bottom: 8px; }
.hint { font-size: 12px; color: #888; text-align: center; margin-bottom: 18px; }
label { width: 48px; font-size: 13px; }
input { flex: 1; }
</style>
