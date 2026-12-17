<template>
  <div class="card">
    <h3>统计看板与仿真</h3>
    <div class="row">
      <input v-model="mealDate" type="date" />
      <select v-model="mealType">
        <option value="">全部餐次</option>
        <option value="BREAKFAST">早餐</option>
        <option value="LUNCH">午餐</option>
        <option value="DINNER">晚餐</option>
      </select>
      <button @click="load">查询统计</button>
      <button class="plain" @click="simulate">备餐仿真</button>
      <button class="plain" @click="exportCsv">导出CSV</button>
      <button class="plain" @click="printPage">打印</button>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <table v-if="summary.length">
      <thead><tr><th>餐次</th><th>订单数</th><th>总份数</th><th>总金额</th></tr></thead>
      <tbody>
        <tr v-for="s in summary" :key="s.mealType">
          <td>{{ s.mealType }}</td><td>{{ s.orderCount }}</td><td>{{ s.totalQuantity }}</td><td>{{ s.totalAmount }}</td>
        </tr>
      </tbody>
    </table>
    <div v-if="sim" class="card" style="margin-top:16px">
      <h4>仿真结果</h4>
      <p>订单数：{{ sim.orderCount }}，总份数：{{ sim.totalQuantity }}，备餐能力：{{ sim.capacity }}</p>
      <p :style="{ color: sim.feasible ? '#1e8449' : '#c0392b' }">
        {{ sim.feasible ? '备餐能力满足需求' : '备餐能力不足' }}
      </p>
      <p v-for="w in sim.warnings" :key="w" class="error">{{ w }}</p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import request from '../src/api/request'

const mealDate = ref(new Date().toISOString().slice(0, 10))
const mealType = ref('')
const summary = ref<any[]>([])
const sim = ref<any>(null)
const error = ref('')

async function load() {
  error.value = ''
  try {
    const res: any = await request.get('/api/stats/summary', { params: { mealDate: mealDate.value } })
    summary.value = res.data || []
  } catch (e: any) {
    error.value = e.message
  }
}

async function simulate() {
  error.value = ''
  try {
    const res: any = await request.get('/api/stats/simulation', {
      params: { mealDate: mealDate.value, mealType: mealType.value || undefined }
    })
    sim.value = res.data
  } catch (e: any) {
    error.value = e.message
  }
}

function printPage() {
  window.print()
}

async function exportCsv() {
  try {
    const res = await request.get('/api/stats/export', {
      params: { mealDate: mealDate.value },
      responseType: 'blob'
    })
    const url = URL.createObjectURL(res as any)
    const a = document.createElement('a')
    a.href = url
    a.download = `summary-${mealDate.value}.csv`
    a.click()
    URL.revokeObjectURL(url)
  } catch (e: any) {
    error.value = e.message
  }
}

onMounted(load)
</script>
