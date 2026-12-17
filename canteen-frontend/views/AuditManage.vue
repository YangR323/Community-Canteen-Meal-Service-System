<template>
  <div class="card">
    <h3>审计管理</h3>
    <div class="row">
      <input v-model="moduleName" placeholder="模块关键字" />
      <input v-model="operator" placeholder="操作人" />
      <button @click="load">查询审计</button>
      <button class="plain" @click="retry">重试失败任务</button>
      <span v-if="retryResult !== null">已重试 {{ retryResult }} 条</span>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <table>
      <thead>
        <tr><th>ID</th><th>操作人</th><th>角色</th><th>模块</th><th>动作</th><th>业务ID</th><th>结果</th><th>时间</th></tr>
      </thead>
      <tbody>
        <tr v-for="a in logs" :key="a.id">
          <td>{{ a.id }}</td><td>{{ a.operator }}</td><td>{{ a.role }}</td><td>{{ a.module }}</td>
          <td>{{ a.action }}</td><td>{{ a.bizId }}</td>
          <td>{{ a.success ? '成功' : '失败' }}</td><td>{{ a.createTime }}</td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import request from '../src/api/request'

const moduleName = ref('')
const operator = ref('')
const logs = ref<any[]>([])
const error = ref('')
const retryResult = ref<number | null>(null)

async function load() {
  error.value = ''
  try {
    const res: any = await request.get('/api/stats/audit', {
      params: { module: moduleName.value || undefined, operator: operator.value || undefined }
    })
    logs.value = res.data || []
  } catch (e: any) {
    error.value = e.message
  }
}

async function retry() {
  try {
    const res: any = await request.post('/api/stats/retry')
    retryResult.value = res.data
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

onMounted(load)
</script>
