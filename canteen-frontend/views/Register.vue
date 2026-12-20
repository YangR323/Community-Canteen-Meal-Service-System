<template>
  <div class="register-wrap">
    <div class="card register-card">
      <h2>账号注册</h2>
      <div class="row">
        <label>角色</label>
        <select v-model="form.role" aria-label="注册角色">
          <option value="RESIDENT">居民（注册后直接使用）</option>
          <option value="NUTRITIONIST">营养师（需管理员审核）</option>
          <option value="KITCHEN">厨师（需管理员审核）</option>
          <option value="ADMIN">管理员（需管理员审核）</option>
        </select>
      </div>
      <div class="row">
        <label>账号</label>
        <input v-model.trim="form.username" placeholder="4-20位字母、数字或下划线" autocomplete="username" />
      </div>
      <div class="row">
        <label>姓名</label>
        <input v-model.trim="form.realName" placeholder="真实姓名" />
      </div>
      <template v-if="isResident">
        <div class="row">
          <label>手机号</label>
          <input v-model.trim="form.phone" placeholder="11位手机号，用于建立居民档案" />
        </div>
        <div class="row">
          <label>所属社区</label>
          <input v-model.trim="form.orgName" placeholder="如：幸福社区" />
        </div>
      </template>
      <div class="row">
        <label>密码</label>
        <input v-model="form.password" type="password" placeholder="6-32位" autocomplete="new-password" />
      </div>
      <div class="row">
        <label>确认密码</label>
        <input v-model="form.confirm" type="password" placeholder="再次输入密码" autocomplete="new-password" />
      </div>
      <div v-if="!isResident" class="row">
        <label>申请说明</label>
        <input v-model.trim="form.reason" placeholder="说明岗位/申请理由，便于管理员审核" />
      </div>
      <p v-if="!isResident" class="hint">营养师、厨师、管理员不能自助开通，提交后须管理员审核通过才能登录。</p>
      <p v-if="error" class="error">{{ error }}</p>
      <p v-if="message" class="message">{{ message }}</p>
      <div class="row actions">
        <button :disabled="submitting" @click="submit">{{ submitting ? '提交中…' : '提交注册' }}</button>
        <button class="plain" @click="router.push('/login')">返回登录</button>
        <button v-if="message && isResident" @click="router.push('/login')">去登录</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '../src/api/request'

const router = useRouter()
const submitting = ref(false)
const error = ref('')
const message = ref('')
const form = reactive({
  role: 'RESIDENT', username: '', realName: '', phone: '', orgName: '',
  password: '', confirm: '', reason: ''
})

const isResident = computed(() => form.role === 'RESIDENT')

async function submit() {
  error.value = ''
  message.value = ''
  if (!/^[A-Za-z0-9_]{4,20}$/.test(form.username)) { error.value = '账号须为4-20位字母、数字或下划线'; return }
  if (!form.realName) { error.value = '请填写姓名'; return }
  if (form.password.length < 6 || form.password.length > 32) { error.value = '密码须为6-32位'; return }
  if (form.password !== form.confirm) { error.value = '两次输入的密码不一致'; return }
  if (isResident.value && !/^1\d{10}$/.test(form.phone)) { error.value = '居民注册须填写正确的11位手机号'; return }
  submitting.value = true
  try {
    const payload: Record<string, string> = {
      role: form.role, username: form.username, realName: form.realName,
      password: form.password, orgName: form.orgName, reason: form.reason
    }
    if (isResident.value) payload.phone = form.phone
    const res: any = await request.post('/api/auth/register', payload)
    message.value = res.data?.message || '提交成功'
    if (res.data?.type === 'USER') {
      form.password = ''
      form.confirm = ''
    }
  } catch (e: any) {
    error.value = e.message
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.register-wrap { display: flex; justify-content: center; align-items: flex-start; padding-top: 40px; }
.register-card { width: 520px; }
.register-card h2 { text-align: center; color: #1f4e79; margin-bottom: 16px; }
.register-card label { width: 76px; font-size: 13px; flex-shrink: 0; }
.register-card input, .register-card select { flex: 1; }
.hint { font-size: 12px; color: #888; margin: 0 0 8px; }
.message { color: #1e8449; font-size: 13px; }
.actions { justify-content: center; margin-top: 14px; }
button:disabled { opacity: .6; cursor: not-allowed; }
</style>
