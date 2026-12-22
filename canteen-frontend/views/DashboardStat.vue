<template>
  <div class="card">
    <h3>统计看板与仿真</h3>
    <div class="row">
      <label class="inline-field">开始日期<input v-model="startDate" type="date" aria-label="开始日期" /></label>
      <label class="inline-field">结束日期<input v-model="endDate" type="date" aria-label="结束日期" /></label>
      <select v-model="mealType">
        <option value="">全部餐次</option>
        <option value="BREAKFAST">早餐</option>
        <option value="LUNCH">午餐</option>
        <option value="DINNER">晚餐</option>
      </select>
      <select v-model="groupBy">
        <option value="mealDate">按日期</option>
        <option value="mealType">按餐次</option>
        <option value="status">按状态</option>
        <option value="orgName">按组织</option>
        <option value="category">按分类</option>
      </select>
      <select v-model="status" aria-label="订单状态">
        <option value="">全部状态</option>
        <option value="CREATED">待处理</option>
        <option value="PREPARING">备餐中</option>
        <option value="DELIVERING">配送中</option>
        <option value="COMPLETED">已完成</option>
        <option value="CANCELED">已取消</option>
      </select>
      <input v-model="orgName" placeholder="组织/社区" />
      <input v-model="category" placeholder="菜品分类" />
      <label v-if="canSimulate" class="inline-field">计划订餐量（份）<input v-model="plannedQuantity" type="number" min="0" placeholder="如 1000" style="width:100px" /></label>
      <button @click="search">查询统计</button>
      <button class="plain" v-if="canSimulate" @click="simulate">备餐仿真</button>
      <button class="plain" v-if="canExport" @click="exportXlsx">导出Excel</button>
      <button class="plain" @click="printPage">打印</button>
    </div>

    <p v-if="error" class="error">{{ error }}</p>

    <h4>餐次汇总（口径：排除已取消订单）</h4>
    <table v-if="summary.length">
      <thead><tr><th>餐次</th><th>订单数</th><th>总份数</th><th>总金额</th></tr></thead>
      <tbody>
        <tr v-for="s in summary" :key="s.mealType">
          <td>{{ s.mealType }}</td><td>{{ s.orderCount }}</td><td>{{ s.totalQuantity }}</td><td>{{ s.totalAmount }}</td>
        </tr>
      </tbody>
    </table>

    <h4>多维分组统计</h4>
    <table v-if="multi.length">
      <thead><tr><th>维度</th><th>分组值</th><th>订单数</th><th>总份数</th><th>总金额</th></tr></thead>
      <tbody>
        <tr v-for="m in multi" :key="m.key">
          <td>{{ m.dimension }}</td><td>{{ m.key }}</td><td>{{ m.orderCount }}</td><td>{{ m.totalQuantity }}</td><td>{{ m.totalAmount }}</td>
        </tr>
      </tbody>
    </table>
    <div class="row" v-if="total > size">
      <button class="plain" :disabled="page <= 1" @click="changePage(-1)">上一页</button>
      <span>第 {{ page }} / {{ Math.ceil(total / size) }} 页，共 {{ total }} 组</span>
      <button class="plain" :disabled="page * size >= total" @click="changePage(1)">下一页</button>
    </div>

    <div v-if="sim" class="card" style="margin-top:16px">
      <h4>备餐仿真（订餐量 vs 备餐能力）</h4>
      <p>统计区间：{{ sim.startDate }} 至 {{ sim.endDate }}（{{ sim.days }} 天）</p>
      <p>订单数：{{ sim.orderCount }}，总份数：{{ sim.totalQuantity }}，计划订餐量：{{ sim.plannedQuantity }}，备餐能力：{{ sim.capacity }}，剩余能力：{{ sim.remainingCapacity }}，利用率：{{ (sim.utilization * 100).toFixed(1) }}%</p>
      <p :style="{ color: sim.feasible ? '#1e8449' : '#c0392b' }">
        {{ sim.feasible ? '备餐能力满足需求' : '备餐能力不足' }}
      </p>
      <p v-for="w in sim.warnings" :key="w" class="error">{{ w }}</p>
      <table v-if="sim.dishes && sim.dishes.length">
        <thead><tr><th>菜品ID</th><th>菜品</th><th>预估份数</th><th>预警</th></tr></thead>
        <tbody>
          <tr v-for="d in sim.dishes" :key="d.dishId">
            <td>{{ d.dishId }}</td><td>{{ d.dishName }}</td><td>{{ d.estimatedLoad ?? d.estimatedPortions }}</td><td>{{ d.overflow ? '超过产能' : d.warning || '正常' }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import request from '../src/api/request'
import { can } from '../src/auth'

function localDate(d = new Date()) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
const today = localDate()
const startDate = ref(today)
const endDate = ref(today)
const mealType = ref('')
const groupBy = ref('mealType')
const status = ref('')
const plannedQuantity = ref<number | string | null>(null)
const orgName = ref('')
const category = ref('')
const page = ref(1)
const size = 10
const total = ref(0)
const summary = ref<any[]>([])
const multi = ref<any[]>([])
const sim = ref<any>(null)
const error = ref('')
const canSimulate = can('stats:simulate')
const canExport = can('stats:export')

function currentRange() {
  if (!startDate.value || !endDate.value) {
    error.value = '请选择完整的开始日期和结束日期'
    return null
  }
  if (startDate.value > endDate.value) {
    error.value = '开始日期不能晚于结束日期'
    return null
  }
  return { startDate: startDate.value, endDate: endDate.value }
}

function search() {
  page.value = 1
  load()
}

async function load() {
  error.value = ''
  const range = currentRange()
  if (!range) return
  try {
    const res: any = await request.get('/api/stats/summary', { params: range })
    summary.value = res.data || []
    const m: any = await request.get('/api/stats/multi', {
      params: {
        groupBy: groupBy.value,
        ...range,
        mealType: mealType.value || undefined,
        status: status.value || undefined,
        orgName: orgName.value || undefined,
        category: category.value || undefined,
        page: page.value,
        size
      }
    })
    multi.value = m.data?.list || []
    total.value = m.data?.total || 0
  } catch (e: any) {
    error.value = e.message
  }
}

function changePage(delta: number) {
  page.value = Math.max(1, page.value + delta)
  load()
}

async function simulate() {
  error.value = ''
  const range = currentRange()
  if (!range) return
  if (plannedQuantity.value !== null && plannedQuantity.value !== '' as any && Number(plannedQuantity.value) < 0) { error.value = '计划订餐量不能为负数'; return }
  try {
    const res: any = await request.get('/api/stats/simulation', {
      params: { ...range, mealType: mealType.value || 'LUNCH', plannedQuantity: plannedQuantity.value || undefined }
    })
    sim.value = res.data
  } catch (e: any) {
    error.value = e.message
  }
}

function printPage() {
  window.print()
}

async function exportXlsx() {
  error.value = ''
  const range = currentRange()
  if (!range) return
  try {
    const result: any = await request.get('/api/stats/export', {
      params: {
        type: 'multi',
        groupBy: groupBy.value,
        ...range,
        mealType: mealType.value || undefined,
        status: status.value || undefined,
        orgName: orgName.value || undefined,
        category: category.value || undefined
      },
      responseType: 'blob'
    })
    const blobData = result instanceof Blob ? result : result?.data instanceof Blob ? result.data : null
    if (!blobData) throw new Error('导出失败：未返回文件数据')
    if (blobData.type.includes('json')) {
      const text = await blobData.text()
      let msg = '导出失败'
      try { msg = JSON.parse(text).msg || msg } catch { /* 非 JSON 错误体 */ }
      throw new Error(msg)
    }
    const url = URL.createObjectURL(blobData)
    const a = document.createElement('a')
    a.href = url
    a.download = `多维统计-${range.startDate === range.endDate ? range.startDate : `${range.startDate}至${range.endDate}`}.xlsx`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (e: any) {
    error.value = e.message
  }
}

onMounted(load)
</script>

<style>
@media print {
  .topbar, button { display: none !important; }
.inline-field { display: inline-flex; align-items: center; gap: 6px; font-size: 13px; color: #555; }
  .card { box-shadow: none !important; border: none !important; }
}
</style>
