<template>
  <div class="card">
    <h3>周食谱配餐</h3>
    <div class="row">
      <select v-model="status" @change="load">
        <option value="">全部状态</option>
        <option value="WAIT_CONFIRM">待确认</option>
        <option value="CONFIRMED">已确认</option>
        <option value="PUBLISHED">已发布</option>
        <option value="WITHDRAWN">已撤回</option>
      </select>
      <input v-model="date" type="date" />
      <button class="plain" @click="load">刷新</button>
    </div>

    <template v-if="canEdit">
      <div class="toolbar-card">
        <div class="row">
          <label class="field">目标健康标签
            <select v-model="tagId">
              <option v-for="t in tags" :key="t.id" :value="t.id">{{ t.tagName }}（{{ t.tagCode }}）</option>
            </select>
          </label>
          <label class="field">餐次
            <select v-model="mealType">
              <option value="BREAKFAST">早餐</option>
              <option value="LUNCH">午餐</option>
              <option value="DINNER">晚餐</option>
            </select>
          </label>
          <label class="field">最多菜品数
            <input v-model="maxDishCount" type="number" min="1" max="8" style="width:80px" />
          </label>
          <button class="plain" @click="solve">智能求解</button>
          <button @click="generate">生成食谱</button>
        </div>
        <div class="row" v-if="solved.length">
          <span>求解菜品：</span>
          <span v-for="d in solved" :key="d.id" class="chip">{{ d.dishName }}（{{ d.unitCost }}元）</span>
        </div>
      </div>
    </template>

    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="message">{{ message }}</p>

    <table>
      <thead>
        <tr><th>ID</th><th>食谱名称</th><th>周次</th><th>日期</th><th>目标标签</th><th>餐次</th><th>菜品</th><th>热量</th><th>成本</th><th>状态</th><th>操作</th></tr>
      </thead>
      <tbody>
        <template v-for="r in list" :key="r.id">
          <tr>
            <td>{{ r.id }}</td><td>{{ r.recipeName }}</td><td>{{ r.weekNo }}</td><td>{{ r.mealDate }}</td>
            <td>{{ tagName(r.targetTagId) }}</td><td>{{ mealTypeName(r.mealType) }}</td><td>{{ dishNames(r.dishIds) }}</td>
            <td>{{ r.totalKcal }}</td><td>{{ r.totalCost }}</td>
            <td><span :class="['badge', r.status]">{{ statusName(r.status) }}</span><span v-if="r.confirmBy" class="sub">确认人：{{ r.confirmBy }}</span></td>
            <td>
              <button class="plain" v-if="canConfirm && r.status === 'WAIT_CONFIRM'" @click="openAction(r, 'confirm')">确认</button>
              <button class="plain" v-if="canPublish && r.status === 'CONFIRMED'" @click="openAction(r, 'publish')">发布</button>
              <button class="plain" v-if="canPublish && (r.status === 'CONFIRMED' || r.status === 'PUBLISHED')" @click="openAction(r, 'withdraw')">撤回</button>
              <button class="plain" v-if="canEdit && r.status !== 'PUBLISHED' && r.status !== 'COMPLETED'" @click="startEdit(r)">修改</button>
            </td>
          </tr>
          <tr v-if="editingId === r.id">
            <td colspan="11" class="edit-cell">
              <div class="row">
                <label class="field">食谱名称<input v-model="editForm.recipeName" /></label>
                <label class="field">日期<input v-model="editForm.mealDate" type="date" /></label>
                <label class="field">餐次
                  <select v-model="editForm.mealType">
                    <option value="BREAKFAST">早餐</option>
                    <option value="LUNCH">午餐</option>
                    <option value="DINNER">晚餐</option>
                  </select>
                </label>
                <label class="field">菜品
                  <select v-model="editForm.dishIds" multiple size="4" class="multi">
                    <option v-for="d in dishes" :key="d.id" :value="d.id">{{ d.dishName }}（{{ d.unitCost }}元）</option>
                  </select>
                </label>
                <label class="field">修改说明<input v-model="editForm.opinion" placeholder="必填" /></label>
              </div>
              <div class="row">
                <button @click="saveEdit(r)">保存</button>
                <button class="plain" @click="closeInline">取消</button>
                <span v-if="formError" class="error">{{ formError }}</span>
              </div>
            </td>
          </tr>
          <tr v-if="actionTarget && actionTarget.id === r.id">
            <td colspan="11" class="edit-cell">
              <div class="row">
                <span>{{ actionTitle }}</span>
                <input v-model="actionForm.opinion" :placeholder="actionPlaceholder" style="min-width:280px" />
                <button @click="submitAction">确定</button>
                <button class="plain" @click="closeInline">取消</button>
                <span v-if="formError" class="error">{{ formError }}</span>
              </div>
            </td>
          </tr>
        </template>
        <tr v-if="!list.length"><td colspan="11" class="empty">暂无食谱数据</td></tr>
      </tbody>
    </table>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'

const status = ref('')
const date = ref(new Date().toISOString().slice(0, 10))
const mealType = ref('LUNCH')
const tagId = ref<number | null>(null)
const maxDishCount = ref(4)
const tags = ref<any[]>([])
const dishes = ref<any[]>([])
const list = ref<any[]>([])
const solved = ref<any[]>([])
const error = ref('')
const message = ref('')
const formError = ref('')
const role = localStorage.getItem('role') || ''
const canConfirm = role === 'NUTRITIONIST' || role === 'ADMIN'
const canPublish = role === 'ADMIN'
const canEdit = role === 'NUTRITIONIST' || role === 'ADMIN'

const editingId = ref<number | null>(null)
const editForm = reactive<any>({ recipeName: '', mealDate: '', mealType: 'LUNCH', dishIds: [] as number[], opinion: '' })
const actionTarget = ref<any>(null)
const actionType = ref<'confirm' | 'publish' | 'withdraw' | ''>('')
const actionForm = reactive({ opinion: '' })
const actionTitle = ref('')
const actionPlaceholder = ref('')

function statusName(s: string) {
  return ({ WAIT_CONFIRM: '待确认', CONFIRMED: '已确认', PUBLISHED: '已发布', WITHDRAWN: '已撤回', REVOKED: '已撤回', COMPLETED: '已完成' } as Record<string, string>)[s] || s
}
function mealTypeName(s: string) {
  return ({ BREAKFAST: '早餐', LUNCH: '午餐', DINNER: '晚餐' } as Record<string, string>)[s] || s
}
function tagName(id: number) {
  return tags.value.find((t) => t.id === id)?.tagName || (id ?? '')
}
function dishNames(ids: any) {
  if (!ids) return ''
  return String(ids).split(',').map((s) => s.trim()).filter(Boolean).map((s) => dishes.value.find((d) => String(d.id) === s)?.dishName || `#${s}`).join('、')
}

async function loadDict() {
  try {
    const [t, d]: any[] = await Promise.all([
      request.get('/api/base/tags'),
      request.get('/api/base/dishes', { params: { status: 1 } })
    ])
    tags.value = (t.data?.list || []).filter((x: any) => x.status === 1)
    dishes.value = d.data?.list || []
    if (!tagId.value && tags.value.length) tagId.value = tags.value[0].id
  } catch (e: any) {
    error.value = e.message
  }
}

async function load() {
  error.value = ''
  try {
    const res: any = await request.get('/api/recipe', { params: { status: status.value || undefined } })
    list.value = res.data || []
  } catch (e: any) {
    error.value = e.message
  }
}

function closeInline() {
  editingId.value = null
  actionTarget.value = null
  actionType.value = ''
  formError.value = ''
}

async function solve() {
  error.value = ''; message.value = ''
  if (!tagId.value) { error.value = '请选择目标健康标签'; return }
  try {
    const res: any = await request.post('/api/recipe/solve', { healthTagId: Number(tagId.value), maxDishCount: Number(maxDishCount.value) || 4 })
    const ids: number[] = res.data || []
    solved.value = ids.map((id) => dishes.value.find((d) => d.id === id) || { id, dishName: `#${id}`, unitCost: '-' })
    if (!ids.length) error.value = '未找到满足条件的菜品组合'
  } catch (e: any) {
    error.value = e.message
  }
}

async function generate() {
  error.value = ''; message.value = ''
  if (!tagId.value) { error.value = '请选择目标健康标签'; return }
  if (!date.value) { error.value = '请选择日期'; return }
  if (!solved.value.length) {
    await solve()
    if (!solved.value.length) return
  }
  try {
    await request.post('/api/recipe/generate', {
      tagId: Number(tagId.value), date: date.value, mealType: mealType.value, dishIds: solved.value.map((d) => d.id)
    })
    message.value = '食谱生成成功'
    solved.value = []
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

function openAction(r: any, type: 'confirm' | 'publish' | 'withdraw') {
  closeInline()
  actionTarget.value = r
  actionType.value = type
  actionForm.opinion = type === 'confirm' ? '同意发布' : type === 'withdraw' ? '需要调整' : ''
  actionTitle.value = type === 'confirm' ? '确认意见（必填）' : type === 'publish' ? '发布确认' : '撤回原因（必填）'
  actionPlaceholder.value = '请填写意见'
}

async function submitAction() {
  const r = actionTarget.value
  formError.value = ''
  if (!r) return
  try {
    if (actionType.value === 'confirm') {
      if (!actionForm.opinion.trim()) { formError.value = '确认意见必填'; return }
      await request.post(`/api/recipe/${r.id}/confirm`, { by: localStorage.getItem('username'), opinion: actionForm.opinion.trim() })
    } else if (actionType.value === 'withdraw') {
      if (!actionForm.opinion.trim()) { formError.value = '撤回原因必填'; return }
      await request.post(`/api/recipe/${r.id}/withdraw`, { opinion: actionForm.opinion.trim() })
    } else if (actionType.value === 'publish') {
      await request.post(`/api/recipe/${r.id}/publish`)
    }
    message.value = '操作成功'
    closeInline()
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

function startEdit(r: any) {
  actionTarget.value = null
  formError.value = ''
  editingId.value = r.id
  editForm.recipeName = r.recipeName || ''
  editForm.mealDate = r.mealDate || ''
  editForm.mealType = r.mealType || 'LUNCH'
  editForm.dishIds = String(r.dishIds || '').split(',').map((s) => Number(s.trim())).filter((n) => !isNaN(n))
  editForm.opinion = ''
}

async function saveEdit(r: any) {
  formError.value = ''
  message.value = ''
  if (!editForm.recipeName.trim()) { formError.value = '食谱名称不能为空'; return }
  if (!editForm.mealDate) { formError.value = '请选择日期'; return }
  if (!editForm.dishIds.length) { formError.value = '请至少选择一个菜品'; return }
  if (!editForm.opinion.trim()) { formError.value = '请填写修改说明'; return }
  try {
    await request.put(`/api/recipe/${r.id}`, {
      recipeName: editForm.recipeName.trim(), mealDate: editForm.mealDate, mealType: editForm.mealType,
      dishIds: editForm.dishIds.join(','), opinion: editForm.opinion.trim()
    })
    message.value = '修改成功'
    closeInline()
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

onMounted(async () => {
  await loadDict()
  await load()
})
</script>

<style scoped>
.toolbar-card { background: #f7fafd; border: 1px solid #e3e8ee; border-radius: 4px; padding: 10px 12px; margin-bottom: 12px; }
.field { display: flex; flex-direction: column; font-size: 12px; color: #555; gap: 4px; }
.field input, .field select { padding: 6px 8px; border: 1px solid #ccd4dd; border-radius: 4px; font-size: 13px; }
.multi { width: 220px; height: 84px; }
.chip { display: inline-block; background: #eef4fb; border: 1px solid #cfe0f0; border-radius: 12px; padding: 2px 10px; font-size: 12px; color: #1f4e79; }
.badge { display: inline-block; padding: 2px 8px; border-radius: 10px; font-size: 12px; background: #eef2f6; color: #555; }
.badge.WAIT_CONFIRM { background: #fdf2e3; color: #b9770e; }
.badge.CONFIRMED { background: #e8f4fd; color: #1f6fb2; }
.badge.PUBLISHED { background: #e8f6ee; color: #1e8449; }
.badge.WITHDRAWN, .badge.REVOKED { background: #fbe9e7; color: #c0392b; }
.sub { display: block; font-size: 11px; color: #888; margin-top: 2px; }
.message { color: #1e8449; font-size: 13px; }
.empty { text-align: center; color: #999; padding: 20px; }
.edit-cell { background: #f7fafd; padding: 12px 16px; }
</style>
