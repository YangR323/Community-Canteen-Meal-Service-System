<template>
  <div class="card">
    <h3>订餐与厨房</h3>
    <div class="row">
      <input v-model="form.residentId" placeholder="居民ID" />
      <input v-model="form.recipeId" placeholder="食谱ID" />
      <input v-model="form.mealDate" type="date" />
      <select v-model="form.mealType">
        <option value="BREAKFAST">早餐</option>
        <option value="LUNCH">午餐</option>
        <option value="DINNER">晚餐</option>
      </select>
      <input v-model="form.deliveryAddress" placeholder="配送地址" />
      <button @click="create">提交订餐</button>
      <button class="plain" @click="load">刷新</button>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <table>
      <thead>
        <tr><th>订单号</th><th>居民ID</th><th>食谱ID</th><th>日期</th><th>餐次</th><th>份数</th><th>金额</th><th>状态</th><th>操作</th></tr>
      </thead>
      <tbody>
        <tr v-for="o in orders" :key="o.id">
          <td>{{ o.orderNo }}</td><td>{{ o.residentId }}</td><td>{{ o.recipeId }}</td><td>{{ o.mealDate }}</td>
          <td>{{ o.mealType }}</td><td>{{ o.quantity }}</td><td>{{ o.amount }}</td><td>{{ o.status }}</td>
          <td>
            <button class="plain" v-if="o.status === 'CREATED'" @click="advance(o.id, 'PREPARING')">开始备餐</button>
            <button class="plain" v-if="o.status === 'PREPARING'" @click="advance(o.id, 'DELIVERING')">开始配送</button>
            <button class="plain" v-if="o.status === 'DELIVERING'" @click="advance(o.id, 'COMPLETED')">送达完成</button>
            <button class="plain" v-if="o.status === 'CREATED' || o.status === 'PREPARING'" @click="cancel(o.id)">取消</button>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'

const orders = ref<any[]>([])
const error = ref('')
const form = reactive({
  residentId: 1,
  recipeId: 1,
  mealDate: new Date().toISOString().slice(0, 10),
  mealType: 'LUNCH',
  quantity: 1,
  deliveryAddress: '幸福社区1栋101',
  idempotentKey: ''
})

async function load() {
  error.value = ''
  try {
    const res: any = await request.get('/api/order')
    orders.value = res.data || []
  } catch (e: any) {
    error.value = e.message
  }
}

async function create() {
  error.value = ''
  if (!form.idempotentKey) {
    form.idempotentKey = `ui-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
  }
  try {
    await request.post('/api/order', { ...form, residentId: Number(form.residentId), recipeId: Number(form.recipeId) })
    form.idempotentKey = ''
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function advance(id: number, status: string) {
  try {
    await request.post(`/api/order/${id}/advance`, { status })
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function cancel(id: number) {
  try {
    await request.post(`/api/order/${id}/cancel`, { reason: '用户取消' })
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

onMounted(load)
</script>
