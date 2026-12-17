<template>
  <div class="card">
    <h3>基础数据管理</h3>
    <div class="row">
      <input v-model="keyword" placeholder="姓名/手机号/社区" />
      <button @click="load">查询</button>
      <button class="plain" @click="resetForm">新增居民</button>
      <button class="plain" @click="batchAdd">批量导入示例</button>
    </div>

    <template v-if="tab === 'resident'">
      <table>
        <thead>
          <tr><th>ID</th><th>姓名</th><th>手机号</th><th>社区</th><th>健康标签</th><th>忌口</th><th>预算</th><th>状态</th><th>操作</th></tr>
        </thead>
        <tbody>
          <tr v-for="r in residents" :key="r.id">
            <td>{{ r.id }}</td><td>{{ r.name }}</td><td>{{ r.phone }}</td><td>{{ r.orgName }}</td>
            <td>{{ r.healthTagIds }}</td><td>{{ r.tabooFoods }}</td><td>{{ r.dailyBudget }}</td>
            <td>{{ r.status ? '启用' : '停用' }}</td>
            <td>
              <button class="plain" @click="edit(r)">编辑</button>
              <button class="plain" @click="remove(r.id)">删除</button>
            </td>
          </tr>
        </tbody>
      </table>
    </template>

    <div v-if="formVisible" class="row" style="margin-top:12px">
      <input v-model="form.name" placeholder="姓名" />
      <input v-model="form.phone" placeholder="手机号" />
      <input v-model="form.orgName" placeholder="社区" />
      <input v-model="form.healthTagIds" placeholder="健康标签ID,逗号分隔" />
      <input v-model="form.tabooFoods" placeholder="忌口" />
      <input v-model="form.dailyBudget" type="number" placeholder="单餐预算" />
      <button @click="save">保存</button>
      <button class="plain" @click="formVisible = false">取消</button>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'

const tab = ref('resident')
const keyword = ref('')
const residents = ref<any[]>([])
const error = ref('')
const formVisible = ref(false)
const form = reactive<any>({ id: null, name: '', phone: '', orgName: '', healthTagIds: '', tabooFoods: '', dailyBudget: 30 })

async function load() {
  error.value = ''
  try {
    const res: any = await request.get('/api/base/residents', { params: { keyword: keyword.value } })
    residents.value = res.data || []
  } catch (e: any) {
    error.value = e.message
  }
}

function resetForm() {
  Object.assign(form, { id: null, name: '', phone: '', orgName: '', healthTagIds: '', tabooFoods: '', dailyBudget: 30 })
  formVisible.value = true
}

function edit(r: any) {
  Object.assign(form, r)
  formVisible.value = true
}

async function save() {
  error.value = ''
  try {
    await request.post('/api/base/residents', { ...form })
    formVisible.value = false
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function remove(id: number) {
  try {
    await request.delete(`/api/base/residents/${id}`)
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function batchAdd() {
  try {
    await request.post('/api/base/residents/batch', [
      { name: '测试居民A', phone: '13900000001', orgName: '幸福社区', healthTagIds: '1', tabooFoods: '', dailyBudget: 30 },
      { name: '测试居民B', phone: '13900000002', orgName: '和平社区', healthTagIds: '2', tabooFoods: '海鲜', dailyBudget: 25 }
    ])
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

onMounted(load)
</script>
