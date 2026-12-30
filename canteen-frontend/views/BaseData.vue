<template>
  <div class="card">
    <h3>基础数据管理</h3>
    <div class="row">
      <input v-model="keyword" :placeholder="placeholder" @keyup.enter="load" />
      <input v-if="tab !== 'nutrition'" v-model="statusFilter" placeholder="状态（启用/停用）" style="width:150px" />
      <button @click="load">查询</button>
      <button @click="resetFilter">重置</button>
      <button v-if="tab !== 'nutrition'" class="plain" @click="startCreate">新增{{ currentLabel }}</button>
      <button class="plain" @click="openImport">批量导入</button>
    </div>

    <div class="tabs">
      <button v-for="t in tabs" :key="t.key" :class="['tab', { active: tab === t.key }]" @click="switchTab(t.key)">{{ t.label }}</button>
    </div>

    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="message">{{ message }}</p>

    <!-- 居民 -->
    <template v-if="tab === 'resident'">
      <table>
        <thead>
          <tr><th>ID</th><th>姓名</th><th>手机号</th><th>社区</th><th>健康标签</th><th>忌口</th><th>口味偏好</th><th>单餐预算</th><th>特殊人群</th><th>状态</th><th>操作</th></tr>
        </thead>
        <tbody>
          <template v-for="r in residents" :key="r.id">
            <tr>
              <td>{{ r.id }}</td><td>{{ r.name }}</td><td>{{ r.phone }}</td><td>{{ r.orgName }}</td>
              <td>{{ r.healthTagIds }}</td><td>{{ r.tabooFoods }}</td><td>{{ r.tastePref }}</td><td>{{ r.dailyBudget }}</td>
              <td>{{ r.specialPopulation ? '是' : '否' }}</td>
              <td>{{ r.status ? '启用' : '停用' }}</td>
              <td>
                <button class="plain" @click="startEdit(r)">编辑</button>
                <button class="plain" @click="removeResident(r)">删除</button>
              </td>
            </tr>
            <tr v-if="editingKey === keyOf('resident', r.id)">
              <td colspan="11" class="edit-cell">
                <p class="limit-hint">菜谱总营养限制按整份菜谱合计校验，与热量范围、禁忌食材、成本上限共同生效；上下限留空表示不限。</p>
                <div class="form-grid">
                  <label>姓名<input v-model="form.name" placeholder="姓名" /></label>
                  <label>手机号<input v-model="form.phone" placeholder="11位手机号" /></label>
                  <label>社区<input v-model="form.orgName" placeholder="所属社区" /></label>
                  <label>健康标签ID<input v-model="form.healthTagIds" placeholder="逗号分隔，如 1,2" /></label>
                  <label>忌口食物<input v-model="form.tabooFoods" placeholder="忌口" /></label>
                  <label>口味偏好<input v-model="form.tastePref" placeholder="口味偏好" /></label>
                  <label>单餐预算<input v-model="form.dailyBudget" type="number" min="0" step="0.01" /></label>
                  <label class="check"><input v-model="form.specialPopulation" type="checkbox" />特殊人群</label>
                  <label>状态
                    <select v-model="form.status"><option :value="1">启用</option><option :value="0">停用</option></select>
                  </label>
                </div>
                <div class="row">
                  <button @click="saveResident">保存</button>
                  <button class="plain" @click="cancelEdit">取消</button>
                </div>
                <p v-if="formError" class="error">{{ formError }}</p>
              </td>
            </tr>
          </template>
          <tr v-if="!residents.length"><td colspan="11" class="empty">暂无居民数据</td></tr>
          <tr v-if="editingKey === keyOf('resident', null)" class="create-row">
            <td colspan="11" class="edit-cell">
              <div class="sub-title">新增居民</div>
              <div class="form-grid">
                <label>姓名<input v-model="form.name" placeholder="姓名" /></label>
                <label>手机号<input v-model="form.phone" placeholder="11位手机号" /></label>
                <label>社区<input v-model="form.orgName" placeholder="所属社区" /></label>
                <label>健康标签ID<input v-model="form.healthTagIds" placeholder="逗号分隔，如 1,2" /></label>
                <label>忌口食物<input v-model="form.tabooFoods" placeholder="忌口" /></label>
                <label>口味偏好<input v-model="form.tastePref" placeholder="口味偏好" /></label>
                <label>单餐预算<input v-model="form.dailyBudget" type="number" min="0" step="0.01" /></label>
                <label class="check"><input v-model="form.specialPopulation" type="checkbox" />特殊人群</label>
                <label>状态
                  <select v-model="form.status"><option :value="1">启用</option><option :value="0">停用</option></select>
                </label>
              </div>
              <div class="row">
                <button @click="saveResident">保存</button>
                <button class="plain" @click="cancelEdit">取消</button>
              </div>
              <p v-if="formError" class="error">{{ formError }}</p>
            </td>
          </tr>
        </tbody>
      </table>
    </template>

    <!-- 健康标签 -->
    <template v-if="tab === 'tag'">
      <table>
        <thead>
          <tr><th>ID</th><th>标签编码</th><th>标签名称</th><th>热量范围(kcal)</th><th>菜谱总营养限制</th><th>禁忌食材</th><th>成本上限</th><th>需营养师确认</th><th>状态</th><th>备注</th><th>操作</th></tr>
        </thead>
        <tbody>
          <template v-for="r in tags" :key="r.id">
            <tr>
              <td>{{ r.id }}</td><td>{{ r.tagCode }}</td><td>{{ r.tagName }}</td>
              <td>{{ r.minKcal }} ~ {{ r.maxKcal }}</td><td class="limit-summary">{{ nutrientLimitSummary(r) }}</td><td>{{ r.forbiddenIngredients }}</td><td>{{ r.maxCost }}</td>
              <td>{{ r.needNutritionistConfirm ? '是' : '否' }}</td>
              <td>{{ r.status ? '启用' : '停用' }}</td><td>{{ r.remark }}</td>
              <td>
                <button class="plain" @click="startEdit(r)">编辑</button>
                <button class="plain" @click="toggleTag(r)">{{ r.status ? '停用' : '启用' }}</button>
              </td>
            </tr>
            <tr v-if="editingKey === keyOf('tag', r.id)">
              <td colspan="11" class="edit-cell">
                <div class="form-grid">
                  <label>标签编码<input v-model="form.tagCode" placeholder="如 HYPERTENSION" /></label>
                  <label>标签名称<input v-model="form.tagName" placeholder="标签名称" /></label>
                  <label>最低热量<input v-model="form.minKcal" type="number" min="0" /></label>
                  <label>最高热量<input v-model="form.maxKcal" type="number" min="0" /></label>
                  <template v-for="g in nutrientFields" :key="g.label">
                    <label>{{ g.label }}下限({{ g.unit }})<input v-model="form[g.minKey]" type="number" min="0" step="0.01" placeholder="留空不限" /></label>
                    <label>{{ g.label }}上限({{ g.unit }})<input v-model="form[g.maxKey]" type="number" min="0" step="0.01" placeholder="留空不限" /></label>
                  </template>
                  <label>禁忌食材<input v-model="form.forbiddenIngredients" placeholder="逗号分隔" /></label>
                  <label>成本上限<input v-model="form.maxCost" type="number" min="0" step="0.01" /></label>
                  <label class="check"><input v-model="form.needNutritionistConfirm" type="checkbox" />需营养师确认</label>
                  <label>状态
                    <select v-model="form.status"><option :value="1">启用</option><option :value="0">停用</option></select>
                  </label>
                  <label>备注<input v-model="form.remark" placeholder="备注" /></label>
                </div>
                <div class="row">
                  <button @click="saveTag">保存</button>
                  <button class="plain" @click="cancelEdit">取消</button>
                </div>
                <p v-if="formError" class="error">{{ formError }}</p>
              </td>
            </tr>
          </template>
          <tr v-if="!tags.length"><td colspan="11" class="empty">暂无健康标签</td></tr>
        </tbody>
      </table>
      <div v-if="editingKey === keyOf('tag', null)" class="edit-cell create-block">
        <div class="sub-title">新增健康标签</div>
        <p class="limit-hint">菜谱总营养限制按整份菜谱合计校验，与热量范围、禁忌食材、成本上限共同生效；上下限留空表示不限。</p>
        <div class="form-grid">
          <label>标签编码<input v-model="form.tagCode" placeholder="如 HYPERTENSION" /></label>
          <label>标签名称<input v-model="form.tagName" placeholder="标签名称" /></label>
          <label>最低热量<input v-model="form.minKcal" type="number" min="0" /></label>
          <label>最高热量<input v-model="form.maxKcal" type="number" min="0" /></label>
          <template v-for="g in nutrientFields" :key="g.label">
            <label>{{ g.label }}下限({{ g.unit }})<input v-model="form[g.minKey]" type="number" min="0" step="0.01" placeholder="留空不限" /></label>
            <label>{{ g.label }}上限({{ g.unit }})<input v-model="form[g.maxKey]" type="number" min="0" step="0.01" placeholder="留空不限" /></label>
          </template>
          <label>禁忌食材<input v-model="form.forbiddenIngredients" placeholder="逗号分隔" /></label>
          <label>成本上限<input v-model="form.maxCost" type="number" min="0" step="0.01" /></label>
          <label class="check"><input v-model="form.needNutritionistConfirm" type="checkbox" />需营养师确认</label>
          <label>状态
            <select v-model="form.status"><option :value="1">启用</option><option :value="0">停用</option></select>
          </label>
          <label>备注<input v-model="form.remark" placeholder="备注" /></label>
        </div>
        <div class="row">
          <button @click="saveTag">保存</button>
          <button class="plain" @click="cancelEdit">取消</button>
        </div>
        <p v-if="formError" class="error">{{ formError }}</p>
      </div>
    </template>

    <!-- 菜品 -->
    <template v-if="tab === 'dish'">
      <table>
        <thead>
          <tr><th>ID</th><th>菜品名称</th><th>分类</th><th>食材</th><th>忌口标签</th><th>单份成本</th><th>限量</th><th>状态</th><th>操作</th></tr>
        </thead>
        <tbody>
          <template v-for="r in dishes" :key="r.id">
            <tr>
              <td>{{ r.id }}</td><td>{{ r.dishName }}</td><td>{{ r.category }}</td><td>{{ r.ingredients }}</td>
              <td>{{ r.tabooTags }}</td><td>{{ r.unitCost }}</td><td>{{ r.capacityLimit }}</td>
              <td>{{ r.status ? '启用' : '停用' }}</td>
              <td>
                <button class="plain" @click="startEdit(r)">编辑</button>
                <button class="plain" @click="removeDish(r)">删除</button>
              </td>
            </tr>
            <tr v-if="editingKey === keyOf('dish', r.id)">
              <td colspan="9" class="edit-cell">
                <div class="form-grid">
                  <label>菜品名称<input v-model="form.dishName" placeholder="菜品名称" /></label>
                  <label>分类<input v-model="form.category" placeholder="如 热菜/主食/汤品" /></label>
                  <label>食材<input v-model="form.ingredients" placeholder="逗号分隔" /></label>
                  <label>忌口标签<input v-model="form.tabooTags" placeholder="逗号分隔" /></label>
                  <label>单份成本<input v-model="form.unitCost" type="number" min="0" step="0.01" /></label>
                  <label>限量<input v-model="form.capacityLimit" type="number" min="0" /></label>
                  <label>状态
                    <select v-model="form.status"><option :value="1">启用</option><option :value="0">停用</option></select>
                  </label>
                </div>
                <div class="row">
                  <button @click="saveDish">保存</button>
                  <button class="plain" @click="cancelEdit">取消</button>
                </div>
                <p v-if="formError" class="error">{{ formError }}</p>
              </td>
            </tr>
          </template>
          <tr v-if="!dishes.length"><td colspan="9" class="empty">暂无菜品数据</td></tr>
        </tbody>
      </table>
      <div v-if="editingKey === keyOf('dish', null)" class="edit-cell create-block">
        <div class="sub-title">新增菜品</div>
        <div class="form-grid">
          <label>菜品名称<input v-model="form.dishName" placeholder="菜品名称" /></label>
          <label>分类<input v-model="form.category" placeholder="如 热菜/主食/汤品" /></label>
          <label>食材<input v-model="form.ingredients" placeholder="逗号分隔" /></label>
          <label>忌口标签<input v-model="form.tabooTags" placeholder="逗号分隔" /></label>
          <label>单份成本<input v-model="form.unitCost" type="number" min="0" step="0.01" /></label>
          <label>限量<input v-model="form.capacityLimit" type="number" min="0" /></label>
          <label>状态
            <select v-model="form.status"><option :value="1">启用</option><option :value="0">停用</option></select>
          </label>
        </div>
        <div class="row">
          <button @click="saveDish">保存</button>
          <button class="plain" @click="cancelEdit">取消</button>
        </div>
        <p v-if="formError" class="error">{{ formError }}</p>
      </div>
    </template>

    <!-- 营养成分 -->
    <template v-if="tab === 'nutrition'">
      <table>
        <thead>
          <tr><th>ID</th><th>菜品ID</th><th>菜品名称</th><th>热量(kcal)</th><th>蛋白质(g)</th><th>脂肪(g)</th><th>碳水(g)</th><th>钠(mg)</th><th>膳食纤维(g)</th><th>操作</th></tr>
        </thead>
        <tbody>
          <template v-for="n in filteredNutrition" :key="n.id">
            <tr>
              <td>{{ n.id }}</td><td>{{ n.dishId }}</td><td>{{ dishName(n.dishId) }}</td><td>{{ n.kcal }}</td>
              <td>{{ n.protein }}</td><td>{{ n.fat }}</td><td>{{ n.carb }}</td><td>{{ n.sodium }}</td><td>{{ n.fiber }}</td>
              <td>
                <button class="plain" @click="startEdit(n)">编辑</button>
              </td>
            </tr>
            <tr v-if="editingKey === keyOf('nutrition', n.id)">
              <td colspan="10" class="edit-cell">
                <div class="form-grid">
                  <label>热量(kcal)<input v-model="form.kcal" type="number" min="0" /></label>
                  <label>蛋白质(g)<input v-model="form.protein" type="number" min="0" /></label>
                  <label>脂肪(g)<input v-model="form.fat" type="number" min="0" /></label>
                  <label>碳水(g)<input v-model="form.carb" type="number" min="0" /></label>
                  <label>钠(mg)<input v-model="form.sodium" type="number" min="0" /></label>
                  <label>膳食纤维(g)<input v-model="form.fiber" type="number" min="0" /></label>
                </div>
                <div class="row">
                  <button @click="saveNutrition(n.dishId)">保存营养成分</button>
                  <button class="plain" @click="cancelEdit">取消</button>
                </div>
                <p v-if="formError" class="error">{{ formError }}</p>
              </td>
            </tr>
          </template>
          <tr v-if="!filteredNutrition.length"><td colspan="10" class="empty">暂无营养成分数据</td></tr>
        </tbody>
      </table>
    </template>
  </div>
  <ImportModal v-if="importVisible" :type="tab" :label="currentLabel" @close="importVisible = false" @imported="onImported" />
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'
import ImportModal from './ImportModal.vue'

const tabs = [
  { key: 'resident', label: '居民档案' },
  { key: 'tag', label: '健康标签' },
  { key: 'dish', label: '菜品' },
  { key: 'nutrition', label: '营养成分' }
]
const tab = ref<'resident' | 'tag' | 'dish' | 'nutrition'>('resident')
const nutrientFields = [
  { label: '蛋白质', unit: 'g', minKey: 'minProtein', maxKey: 'maxProtein' },
  { label: '脂肪', unit: 'g', minKey: 'minFat', maxKey: 'maxFat' },
  { label: '碳水化合物', unit: 'g', minKey: 'minCarb', maxKey: 'maxCarb' },
  { label: '钠', unit: 'mg', minKey: 'minSodium', maxKey: 'maxSodium' },
  { label: '膳食纤维', unit: 'g', minKey: 'minFiber', maxKey: 'maxFiber' }
]
const keyword = ref('')
const statusFilter = ref('')
const error = ref('')
const message = ref('')
const formError = ref('')
const editingKey = ref('')
const form = reactive<any>({})
const importVisible = ref(false)

const residents = ref<any[]>([])
const tags = ref<any[]>([])
const dishes = ref<any[]>([])
const nutrition = ref<any[]>([])

const rowKeys: Record<string, string> = { resident: 'id', tag: 'id', dish: 'id', nutrition: 'id' }

const currentLabel = computed(() => tabs.find((t) => t.key === tab.value)?.label || '')
const placeholder = computed(() => {
  if (tab.value === 'resident') return '姓名/手机号/社区'
  if (tab.value === 'tag') return '标签编码/名称'
  if (tab.value === 'dish') return '菜品名称/食材'
  return '菜品名称'
})
const filteredNutrition = computed(() => {
  const kw = keyword.value.trim()
  if (!kw) return nutrition.value
  return nutrition.value.filter((n) => dishName(n.dishId).includes(kw) || String(n.dishId) === kw)
})

function keyOf(kind: string, id: any) {
  return `${kind}:${id ?? 'new'}`
}
function dishName(id: number) {
  return dishes.value.find((d) => d.id === id)?.dishName || ''
}
function statusValue(): number | undefined {
  const s = statusFilter.value.trim()
  if (s === '启用') return 1
  if (s === '停用') return 0
  return undefined
}

function nutrientLimitSummary(row: any) {
  const parts: string[] = []
  for (const g of nutrientFields) {
    const lo = row[g.minKey] === null || row[g.minKey] === undefined ? null : Number(row[g.minKey])
    const hi = row[g.maxKey] === null || row[g.maxKey] === undefined ? null : Number(row[g.maxKey])
    if (lo !== null && hi !== null) parts.push(`${g.label} ${lo}~${hi}${g.unit}`)
    else if (lo !== null) parts.push(`${g.label} ≥${lo}${g.unit}`)
    else if (hi !== null) parts.push(`${g.label} ≤${hi}${g.unit}`)
  }
  return parts.length ? parts.join('；') : '未额外限制'
}

async function load() {
  error.value = ''
  try {
    if (tab.value === 'resident') {
      const res: any = await request.get('/api/base/residents', { params: { keyword: keyword.value || undefined, status: statusValue() } })
      residents.value = res.data?.list || []
    } else if (tab.value === 'tag') {
      const res: any = await request.get('/api/base/tags', { params: { keyword: keyword.value || undefined, status: statusValue() } })
      tags.value = res.data?.list || []
    } else if (tab.value === 'dish') {
      const res: any = await request.get('/api/base/dishes', { params: { keyword: keyword.value || undefined, status: statusValue() } })
      dishes.value = res.data?.list || []
    } else {
      const [d, n]: any[] = await Promise.all([request.get('/api/base/dishes'), request.get('/api/base/nutrition')])
      dishes.value = d.data?.list || []
      nutrition.value = n.data || []
    }
  } catch (e: any) {
    error.value = e.message
  }
}

function switchTab(key: any) {
  tab.value = key
  keyword.value = ''
  statusFilter.value = ''
  message.value = ''
  error.value = ''
  cancelEdit()
  load()
}

function resetFilter() {
  keyword.value = ''
  statusFilter.value = ''
  load()
}

function cancelEdit() {
  editingKey.value = ''
  formError.value = ''
}

function startCreate() {
  message.value = ''
  formError.value = ''
  for (const k of Object.keys(form)) delete form[k]
  editingKey.value = keyOf(tab.value, null)
  if (tab.value === 'resident') {
    Object.assign(form, { id: null, name: '', phone: '', orgName: '', healthTagIds: '', tabooFoods: '', tastePref: '', dailyBudget: 30, specialPopulation: false, status: 1 })
  } else if (tab.value === 'tag') {
    const nutrientBlank = Object.fromEntries(nutrientFields.flatMap((g) => [[g.minKey, ''], [g.maxKey, '']]))
    Object.assign(form, { id: null, tagCode: '', tagName: '', minKcal: '', maxKcal: '', forbiddenIngredients: '', maxCost: '', needNutritionistConfirm: false, status: 1, remark: '', ...nutrientBlank })
  } else if (tab.value === 'dish') {
    Object.assign(form, { id: null, dishName: '', category: '', ingredients: '', tabooTags: '', unitCost: '', capacityLimit: '', status: 1 })
  }
}

function startEdit(row: any) {
  message.value = ''
  error.value = ''
  if (tab.value === 'nutrition') {
    startNutrition(row.dishId, row)
    return
  }
  formError.value = ''
  for (const k of Object.keys(form)) delete form[k]
  Object.assign(form, row)
  if (tab.value === 'resident') form.specialPopulation = !!row.specialPopulation
  if (tab.value === 'tag') {
    form.needNutritionistConfirm = !!row.needNutritionistConfirm
    for (const g of nutrientFields) {
      form[g.minKey] = row[g.minKey] ?? ''
      form[g.maxKey] = row[g.maxKey] ?? ''
    }
  }
  editingKey.value = keyOf(tab.value, row.id)
}

function startNutrition(dishId: number, row?: any) {
  const target = keyOf('nutrition', row ? row.id : `dish${dishId}`)
  if (!row && editingKey.value === target) {
    cancelEdit()
    return
  }
  message.value = ''
  formError.value = ''
  for (const k of Object.keys(form)) delete form[k]
  const src = row || nutrition.value.find((n) => n.dishId === dishId) || {}
  Object.assign(form, {
    dishId,
    kcal: src.kcal ?? '',
    protein: src.protein ?? '',
    fat: src.fat ?? '',
    carb: src.carb ?? '',
    sodium: src.sodium ?? '',
    fiber: src.fiber ?? ''
  })
  editingKey.value = target
}

async function saveResident() {
  formError.value = ''
  message.value = ''
  if (!form.name?.trim() || !form.phone?.trim()) {
    formError.value = '姓名和手机号不能为空'
    return
  }
  if (!/^1\d{10}$/.test(String(form.phone).trim())) {
    formError.value = '手机号格式应为11位数字且以1开头'
    return
  }
  if (form.dailyBudget === '' || form.dailyBudget === null || Number(form.dailyBudget) < 0) {
    formError.value = '单餐预算必填且不能为负数'
    return
  }
  try {
    const payload: any = {
      id: form.id, name: String(form.name).trim(), phone: String(form.phone).trim(), orgName: form.orgName || '',
      healthTagIds: form.healthTagIds || '', tabooFoods: form.tabooFoods || '', tastePref: form.tastePref || '',
      dailyBudget: Number(form.dailyBudget), specialPopulation: form.specialPopulation ? 1 : 0, status: Number(form.status)
    }
    await request.post('/api/base/residents', payload)
    editingKey.value = ''
    message.value = '保存成功'
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

async function removeResident(r: any) {
  error.value = ''
  message.value = ''
  if (!window.confirm(`确定删除居民「${r.name}」吗？`)) return
  try {
    await request.delete(`/api/base/residents/${r.id}`)
    message.value = '删除成功'
    if (editingKey.value === keyOf('resident', r.id)) cancelEdit()
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function saveTag() {
  formError.value = ''
  message.value = ''
  if (!form.tagCode?.trim() || !form.tagName?.trim()) {
    formError.value = '标签编码和名称不能为空'
    return
  }
  if (form.minKcal !== '' && form.minKcal !== null && form.maxKcal !== '' && form.maxKcal !== null && Number(form.minKcal) > Number(form.maxKcal)) {
    formError.value = '最低热量不能大于最高热量'
    return
  }
  for (const g of nutrientFields) {
    const lo = numOrNull(form[g.minKey])
    const hi = numOrNull(form[g.maxKey])
    if ((lo !== null && lo < 0) || (hi !== null && hi < 0) || (lo !== null && !Number.isFinite(lo)) || (hi !== null && !Number.isFinite(hi))) {
      formError.value = `${g.label}的总营养上下限不能为负数`
      return
    }
    if (lo !== null && hi !== null && lo > hi) {
      formError.value = `${g.label}总营养下限不能大于上限`
      return
    }
  }
  try {
    const payload: any = {
      id: form.id, tagCode: String(form.tagCode).trim(), tagName: String(form.tagName).trim(),
      minKcal: form.minKcal === '' || form.minKcal === null ? null : Number(form.minKcal),
      maxKcal: form.maxKcal === '' || form.maxKcal === null ? null : Number(form.maxKcal),
      forbiddenIngredients: form.forbiddenIngredients || '',
      maxCost: form.maxCost === '' || form.maxCost === null ? null : Number(form.maxCost),
      needNutritionistConfirm: form.needNutritionistConfirm ? 1 : 0, status: Number(form.status), remark: form.remark || '',
      ...Object.fromEntries(nutrientFields.flatMap((g) => [[g.minKey, numOrNull(form[g.minKey])], [g.maxKey, numOrNull(form[g.maxKey])]]))
    }
    await request.post('/api/base/tags', payload)
    editingKey.value = ''
    message.value = '保存成功'
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

async function toggleTag(r: any) {
  error.value = ''
  message.value = ''
  try {
    await request.post(`/api/base/tags/${r.id}/status`, { status: r.status ? 0 : 1 })
    message.value = '状态已更新'
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

async function saveDish() {
  formError.value = ''
  message.value = ''
  if (!form.dishName?.trim() || !form.category?.trim()) {
    formError.value = '菜品名称和分类不能为空'
    return
  }
  if (form.unitCost !== '' && form.unitCost !== null && Number(form.unitCost) < 0) {
    formError.value = '单份成本不能为负数'
    return
  }
  if (form.capacityLimit !== '' && form.capacityLimit !== null && Number(form.capacityLimit) < 0) {
    formError.value = '限量不能为负数'
    return
  }
  try {
    const payload: any = {
      id: form.id, dishName: String(form.dishName).trim(), category: String(form.category).trim(),
      ingredients: form.ingredients || '', tabooTags: form.tabooTags || '',
      unitCost: form.unitCost === '' || form.unitCost === null ? null : Number(form.unitCost),
      capacityLimit: form.capacityLimit === '' || form.capacityLimit === null ? null : Number(form.capacityLimit),
      status: Number(form.status)
    }
    await request.post('/api/base/dishes', payload)
    editingKey.value = ''
    message.value = '保存成功'
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

async function removeDish(r: any) {
  error.value = ''
  message.value = ''
  const exist = nutrition.value.find((n) => n.dishId === r.id)
  if (!window.confirm(`确定删除菜品「${r.dishName}」吗？${exist ? '其营养成分记录也会一并删除。' : ''}`)) return
  try {
    await request.delete(`/api/base/dishes/${r.id}`)
    message.value = '删除成功'
    cancelEdit()
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

function numOrNull(v: any) {
  return v === '' || v === null || v === undefined ? null : Number(v)
}

async function saveNutrition(dishId: number) {
  formError.value = ''
  message.value = ''
  if (form.kcal === '' || form.kcal === null || Number(form.kcal) < 0) {
    formError.value = '热量必填且不能为负数'
    return
  }
  try {
    await request.post('/api/base/nutrition', {
      dishId, kcal: numOrNull(form.kcal), protein: numOrNull(form.protein), fat: numOrNull(form.fat),
      carb: numOrNull(form.carb), sodium: numOrNull(form.sodium), fiber: numOrNull(form.fiber)
    })
    editingKey.value = ''
    message.value = '保存成功'
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

function openImport() {
  error.value = ''
  message.value = ''
  importVisible.value = true
}

async function onImported(count: number) {
  try {
    const msg = `批量导入成功 ${count} 条${currentLabel.value}数据`
    await load()
    message.value = msg
  } catch (e: any) {
    message.value = `批量导入成功`
  }
}

onMounted(load)
</script>

<style scoped>
.tabs { display: flex; gap: 8px; margin: 4px 0 14px; border-bottom: 1px solid #e3e8ee; padding-bottom: 10px; }
.tab { background: #fff; color: #1f4e79; }
.tab.active { background: #1f4e79; color: #fff; }
.message { color: #1e8449; font-size: 13px; }
.empty { text-align: center; color: #999; padding: 20px; }
.limit-summary { min-width: 185px; max-width: 270px; white-space: normal; line-height: 1.55; }
.limit-hint { margin: 0 0 8px; color: #526173; font-size: 12px; }
.edit-cell { background: #f7fafd; padding: 12px 16px; }
.form-grid { display: flex; flex-wrap: wrap; gap: 12px 18px; margin-bottom: 10px; }
.form-grid label { display: flex; flex-direction: column; font-size: 12px; color: #555; gap: 4px; }
.form-grid label.check { flex-direction: row; align-items: center; gap: 6px; margin-top: 18px; }
.form-grid input, .form-grid select { padding: 6px 8px; border: 1px solid #ccd4dd; border-radius: 4px; font-size: 13px; }
.form-grid label > input:not([type=checkbox]), .form-grid label > select { width: 170px; }
</style>
