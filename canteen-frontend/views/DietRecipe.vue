<template>
  <div class="card">
    <h3>周食谱配餐</h3>
    <div class="row">
      <select v-model="status">
        <option value="">全部状态</option>
        <option value="WAIT_CONFIRM">待确认</option>
        <option value="CONFIRMED">已确认</option>
        <option value="PUBLISHED">已发布</option>
        <option value="REVOKED">已撤回</option>
      </select>
      <input v-model="tagId" placeholder="健康标签ID（如2）" />
      <input v-model="date" type="date" />
      <button class="plain" v-if="canEdit" @click="solve">智能求解</button>
      <button v-if="canEdit" @click="generate">生成食谱</button>
      <button class="plain" @click="load">刷新</button>
    </div>
    <div class="row">
      <span v-if="solved.length">求解菜品ID：{{ solved.join(',') }}</span>
      <span v-if="error" class="error">{{ error }}</span>
    </div>
    <table>
      <thead>
        <tr><th>ID</th><th>食谱名称</th><th>周次</th><th>日期</th><th>餐次</th><th>菜品</th><th>热量</th><th>成本</th><th>状态</th><th>操作</th></tr>
      </thead>
      <tbody>
        <tr v-for="r in list" :key="r.id">
          <td>{{ r.id }}</td><td>{{ r.recipeName }}</td><td>{{ r.weekNo }}</td><td>{{ r.mealDate }}</td>
          <td>{{ r.mealType }}</td><td>{{ r.dishIds }}</td><td>{{ r.totalKcal }}</td><td>{{ r.totalCost }}</td>
          <td>{{ r.status }}</td>
          <td>
            <button class="plain" v-if="canConfirm && r.status === 'WAIT_CONFIRM'" @click="confirm(r.id)">确认</button>
            <button class="plain" v-if="canPublish && r.status === 'CONFIRMED'" @click="publish(r.id)">发布</button>
            <button class="plain" v-if="canPublish && (r.status === 'CONFIRMED' || r.status === 'PUBLISHED')" @click="withdraw(r.id)">撤回</button>
            <button class="plain" v-if="canEdit && r.status !== 'PUBLISHED' && r.status !== 'COMPLETED'" @click="editRecipe(r)">修改</button>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import request from '../src/api/request'

const status = ref('')
const tagId = ref('2')
const date = ref(new Date().toISOString().slice(0, 10))
const list = ref<any[]>([])
const solved = ref<number[]>([])
const error = ref('')
const role = localStorage.getItem('role') || ''
const canConfirm = role === 'NUTRITIONIST' || role === 'ADMIN'
const canPublish = role === 'ADMIN'
const canEdit = role === 'NUTRITIONIST' || role === 'ADMIN'

async function load() {
  error.value = ''
  try {
    const res: any = await request.get('/api/recipe', { params: { status: status.value || undefined } })
    list.value = res.data || []
  } catch (e: any) {
    error.value = e.message
  }
}

async function solve() {
  error.value = ''
  try {
    const res: any = await request.post('/api/recipe/solve', { healthTagId: Number(tagId.value), maxDishCount: 4 })
    solved.value = res.data || []
  } catch (e: any) {
    error.value = e.message
  }
}

async function generate() {
  error.value = ''
  try {
    await request.post('/api/recipe/generate', {
      tagId: Number(tagId.value), date: date.value, mealType: 'LUNCH', dishIds: solved.value
    })
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function confirm(id: number) {
  error.value = ''
  const opinion = window.prompt('请填写确认意见（必填）', '同意发布')
  if (!opinion) return
  try {
    await request.post(`/api/recipe/${id}/confirm`, { by: localStorage.getItem('username'), opinion })
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function publish(id: number) {
  error.value = ''
  try {
    await request.post(`/api/recipe/${id}/publish`)
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function withdraw(id: number) {
  error.value = ''
  const opinion = window.prompt('请填写撤回原因', '需要调整')
  if (!opinion) return
  try {
    await request.post(`/api/recipe/${id}/withdraw`, { opinion })
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function editRecipe(r: any) {
  error.value = ''
  const newDate = window.prompt('重新生成食谱的日期（yyyy-MM-dd）', r.mealDate) || ''
  if (!newDate) return
  const opinion = window.prompt('请填写修改说明', '调整食谱') || ''
  try {
    await request.put(`/api/recipe/${r.id}`, { date: newDate, opinion })
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

onMounted(load)
</script>
