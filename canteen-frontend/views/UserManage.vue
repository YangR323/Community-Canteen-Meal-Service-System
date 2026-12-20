<template>
  <div>
    <div class="card section">
      <h3>高权限账号注册审核</h3>
      <p class="tip">居民自助注册直接生效；营养师、厨师、管理员只能由管理员在此审核通过或由下方后台直接创建。</p>
      <p v-if="applyError" class="error">{{ applyError }}</p>
      <p v-if="applyMessage" class="message">{{ applyMessage }}</p>
      <table>
        <thead>
          <tr><th>申请账号</th><th>姓名</th><th>申请角色</th><th>申请说明</th><th>申请时间</th><th>状态</th><th>审核意见</th><th>操作</th></tr>
        </thead>
        <tbody>
          <tr v-for="a in applies" :key="a.id">
            <td>{{ a.username }}</td>
            <td>{{ a.realName }}</td>
            <td>{{ roleLabel(a.role) }}</td>
            <td>{{ a.reason || '—' }}</td>
            <td>{{ a.createTime || '' }}</td>
            <td><span :class="['badge', a.status]">{{ applyStatusName(a.status) }}</span></td>
            <td>
              <template v-if="a.status === 'PENDING'">
                <input v-model="applyOpinions[a.id]" placeholder="意见（拒绝时必填）" style="width:160px" />
              </template>
              <template v-else>{{ a.opinion || '—' }}<span v-if="a.auditBy" class="muted">（{{ a.auditBy }}）</span></template>
            </td>
            <td>
              <template v-if="a.status === 'PENDING'">
                <button class="plain" :disabled="busyId === a.id" @click="approve(a)">通过</button>
                <button class="danger" :disabled="busyId === a.id" @click="reject(a)">拒绝</button>
              </template>
              <span v-else class="muted">已处理</span>
            </td>
          </tr>
          <tr v-if="!applies.length"><td colspan="8" class="empty">暂无注册申请</td></tr>
        </tbody>
      </table>
    </div>

    <div class="card section">
      <h3>后台新建账号</h3>
      <p class="tip">管理员可直接创建任意角色账号，无需经过注册申请；居民账号须关联一份居民档案。</p>
      <div class="row">
        <input v-model.trim="createForm.username" placeholder="账号（4-20位字母数字下划线）" />
        <input v-model.trim="createForm.realName" placeholder="姓名" />
        <input v-model="createForm.password" type="password" placeholder="初始密码（6-32位）" autocomplete="new-password" />
        <select v-model="createForm.role" aria-label="新建账号角色">
          <option value="RESIDENT">居民</option>
          <option value="NUTRITIONIST">营养师</option>
          <option value="KITCHEN">厨师</option>
          <option value="ADMIN">管理员</option>
        </select>
        <select v-if="createForm.role === 'RESIDENT'" v-model="createForm.residentId" aria-label="关联居民档案">
          <option :value="null">选择要关联的居民档案</option>
          <option v-for="r in residents" :key="r.id" :value="r.id">{{ r.name }}（{{ r.phone }}）</option>
        </select>
        <button :disabled="creating" @click="createAccount">{{ creating ? '创建中…' : '新建账号' }}</button>
      </div>
      <p v-if="createError" class="error">{{ createError }}</p>
      <p v-if="createMessage" class="message">{{ createMessage }}</p>
    </div>

    <div class="card section">
      <h3>账号列表</h3>
      <p v-if="error" class="error">{{ error }}</p>
      <p v-if="message" class="message">{{ message }}</p>
      <table>
        <thead>
          <tr><th>ID</th><th>账号</th><th>姓名</th><th>角色</th><th>关联居民档案</th><th>状态</th><th>操作</th></tr>
        </thead>
        <tbody>
          <tr v-for="u in users" :key="u.id">
            <td>{{ u.id }}</td>
            <td>{{ u.username }}</td>
            <td>{{ u.realName }}</td>
            <td>{{ u.roleName || roleLabel(u.role) }}</td>
            <td>{{ u.residentId ? '#' + u.residentId : '—' }}</td>
            <td>{{ u.status === 1 ? '启用' : '停用' }}</td>
            <td>
              <template v-if="u.username === 'admin'"><span class="muted">内置管理员</span></template>
              <template v-else>
                <button class="plain" @click="toggleStatus(u)">{{ u.status === 1 ? '停用' : '启用' }}</button>
                <button class="plain" @click="resetPassword(u)">重置密码</button>
              </template>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'

const users = ref<any[]>([])
const applies = ref<any[]>([])
const residents = ref<any[]>([])
const error = ref('')
const message = ref('')
const applyError = ref('')
const applyMessage = ref('')
const createError = ref('')
const createMessage = ref('')
const busyId = ref<number | null>(null)
const creating = ref(false)
const applyOpinions = reactive<Record<number, string>>({})
const createForm = reactive<any>({
  username: '', realName: '', password: '', role: 'RESIDENT', residentId: null
})

const roleLabels: Record<string, string> = {
  ADMIN: '管理员', NUTRITIONIST: '营养师', KITCHEN: '厨师', RESIDENT: '居民'
}
function roleLabel(r: string) { return roleLabels[r] || r }
function applyStatusName(s: string) {
  return ({ PENDING: '待审核', APPROVED: '已通过', REJECTED: '已拒绝' } as Record<string, string>)[s] || s
}

async function loadUsers() {
  error.value = ''
  try {
    const res: any = await request.get('/api/users')
    users.value = res.data || []
  } catch (e: any) { error.value = e.message }
}
async function loadApplies() {
  try {
    const res: any = await request.get('/api/users/applies')
    applies.value = res.data || []
  } catch (e: any) { applyError.value = e.message }
}
async function loadResidents() {
  try {
    const res: any = await request.get('/api/base/residents', { params: { status: 1 } })
    residents.value = res.data?.list || []
  } catch (e: any) { error.value = e.message }
}

async function approve(a: any) {
  applyError.value = ''; applyMessage.value = ''
  busyId.value = a.id
  try {
    await request.post(`/api/users/applies/${a.id}/approve`, { opinion: (applyOpinions[a.id] || '').trim() })
    applyMessage.value = `已通过 ${a.username} 的申请，账号已创建`
    await Promise.all([loadApplies(), loadUsers()])
  } catch (e: any) { applyError.value = e.message } finally { busyId.value = null }
}
async function reject(a: any) {
  applyError.value = ''; applyMessage.value = ''
  const opinion = (applyOpinions[a.id] || '').trim()
  if (!opinion) { applyError.value = '拒绝申请须填写审核意见'; return }
  busyId.value = a.id
  try {
    await request.post(`/api/users/applies/${a.id}/reject`, { opinion })
    applyMessage.value = `已拒绝 ${a.username} 的申请`
    await loadApplies()
  } catch (e: any) { applyError.value = e.message } finally { busyId.value = null }
}

async function createAccount() {
  createError.value = ''; createMessage.value = ''
  const f = createForm
  if (!/^[A-Za-z0-9_]{4,20}$/.test(f.username)) { createError.value = '账号须为4-20位字母、数字或下划线'; return }
  if (!f.realName) { createError.value = '请填写姓名'; return }
  if (!f.password || f.password.length < 6 || f.password.length > 32) { createError.value = '初始密码须为6-32位'; return }
  if (f.role === 'RESIDENT' && !f.residentId) { createError.value = '新建居民账号须关联居民档案'; return }
  creating.value = true
  try {
    await request.post('/api/users', {
      username: f.username, realName: f.realName, password: f.password, role: f.role,
      residentId: f.role === 'RESIDENT' ? f.residentId : null
    })
    createMessage.value = `账号 ${f.username} 已创建`
    f.username = ''; f.realName = ''; f.password = ''; f.residentId = null
    await loadUsers()
  } catch (e: any) { createError.value = e.message } finally { creating.value = false }
}

async function toggleStatus(u: any) {
  error.value = ''; message.value = ''
  try {
    await request.post(`/api/users/${u.id}/status`, { status: u.status === 1 ? 0 : 1 })
    message.value = `账号 ${u.username} 已${u.status === 1 ? '停用' : '启用'}`
    await loadUsers()
  } catch (e: any) { error.value = e.message }
}
async function resetPassword(u: any) {
  error.value = ''; message.value = ''
  const pwd = window.prompt(`请输入账号 ${u.username} 的新密码（6-32位）`)
  if (!pwd) return
  if (pwd.length < 6 || pwd.length > 32) { error.value = '密码须为6-32位'; return }
  try {
    await request.post(`/api/users/${u.id}/password`, { password: pwd })
    message.value = `账号 ${u.username} 的密码已重置`
  } catch (e: any) { error.value = e.message }
}

onMounted(async () => {
  await Promise.all([loadUsers(), loadApplies(), loadResidents()])
})
</script>

<style scoped>
.section { margin-bottom: 16px; }
h3 { margin: 0 0 8px; color: #1f4e79; }
.tip { font-size: 12px; color: #888; margin: 0 0 10px; }
.badge { display: inline-block; padding: 2px 8px; border-radius: 10px; font-size: 12px; background: #eef2f6; }
.badge.PENDING { background: #fdf2e3; color: #b9770e; }
.badge.APPROVED { background: #e8f6ee; color: #1e8449; }
.badge.REJECTED { background: #fbe9e7; color: #c0392b; }
.message { color: #1e8449; font-size: 13px; }
.muted { color: #999; font-size: 12px; }
.empty { text-align: center; color: #999; padding: 16px; }
button.danger { background: #fff; color: #c0392b; border-color: #c0392b; }
button:disabled { opacity: .6; cursor: not-allowed; }
</style>
