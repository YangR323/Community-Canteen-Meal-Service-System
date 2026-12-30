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
      <span>日期范围</span>
      <input v-model="startDate" type="date" aria-label="开始日期" @change="load" />
      <span>至</span>
      <input v-model="endDate" type="date" aria-label="结束日期" @change="load" />
      <button class="plain" @click="load">查询</button>
      <button v-if="startDate || endDate" class="plain" @click="clearDateRange">清空日期</button>
    </div>

    <template v-if="canGenerate">
      <div class="toolbar-card">
        <div class="row">
          <label class="field">生成日期
            <input v-model="generateDate" type="date" />
          </label>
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
          <!--  <button class="plain" @click="solve">智能求解</button>  -->
          <button class="plain" @click="openGeneratePicker" :disabled="!tagId">自选菜品</button>
          <button @click="generate">生成食谱</button>
        </div>
        <p class="generate-tip">未预选菜品时，“生成食谱”按当前目标标签自动求解；也可先“自选菜品”。下方 AI 辅助会先按每个启用健康标签给出首选候选，人工逐项勾选后才生成待确认食谱。自动求解、AI 生成和自选菜品都必须通过热量、成本、总营养、禁忌等配餐规则校验。</p>
        <div class="row" v-if="solved.length">
          <span>待生成菜品（{{ solved.length }} 道）：</span>
          <span v-for="d in solved" :key="d.id" class="chip">{{ d.dishName }}（{{ d.unitCost }}元）</span>
        </div>
        <!-- [AI-FEATURE-BEGIN] 可关闭的AI辅助：各启用健康标签给出候选，人工勾选后生成待确认食谱。 -->
        <AiRecommendPanel v-if="aiEnabled" :tags="tags" :date="generateDate" :meal-type="mealType"
                          :default-max-dishes="Number(maxDishCount) || 4" @generated="onAiRecipesGenerated" />
        <!-- [AI-FEATURE-END] -->
      </div>
    </template>

    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="message">{{ message }}</p>

    <table>
      <thead>
        <tr><th>ID</th><th>食谱名称</th><th>周次</th><th>日期</th><th>目标标签</th><th>餐次</th><th>菜品</th><th>菜品类型</th><th>热量</th><th>成本</th><th>状态</th><th>操作</th></tr>
      </thead>
      <tbody>
        <template v-for="r in list" :key="r.id">
          <tr>
            <td>{{ r.id }}</td><td>{{ r.recipeName }}</td><td>{{ r.weekNo }}</td><td>{{ r.mealDate }}</td>
            <td>{{ tagName(r.targetTagId) }}</td><td>{{ mealTypeName(r.mealType) }}</td><td>{{ dishNames(r.dishIds) }}</td><td>{{ dishCategories(r.dishIds) }}</td>
            <td>{{ r.totalKcal }}</td><td>{{ r.totalCost }}</td>
            <td><span :class="['badge', r.status]">{{ statusName(r.status) }}</span><span v-if="r.confirmBy" class="sub">确认人：{{ r.confirmByName || r.confirmBy }}</span></td>
            <td>
              <button class="plain" v-if="canConfirm && r.status === 'WAIT_CONFIRM'" @click="openAction(r, 'confirm')">确认</button>
              <button class="plain" v-if="canPublish && r.status === 'CONFIRMED'" @click="openAction(r, 'publish')">发布</button>
              <button class="plain" v-if="canWithdraw && (r.status === 'PUBLISHED' || r.status === 'REVOKED')" @click="openAction(r, 'withdraw')">撤回</button>
              <button class="plain" v-if="canEdit && r.status !== 'PUBLISHED' && r.status !== 'COMPLETED'" @click="startEdit(r)">修改</button>
              <button class="danger" v-if="canEdit && r.status !== 'PUBLISHED' && r.status !== 'COMPLETED'" @click="startDelete(r)">删除</button>
            </td>
          </tr>
          <tr v-if="(canEdit || canConfirm) && editingId === r.id">
            <td colspan="12" class="edit-cell">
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
                <label class="field">修改说明<input v-model="editForm.opinion" placeholder="必填" /></label>
                <div class="field">
                  <span>已选菜品（{{ editDishes.length }} 道）</span>
                  <div class="dish-chips">
                    <span v-for="d in editDishes" :key="d.id" class="chip">{{ d.dishName }}（{{ d.unitCost }}元）</span>
                    <span v-if="!editDishes.length" class="muted">未选择菜品</span>
                  </div>
                </div>
                <button v-if="canEdit" class="plain" @click="openDishPicker(r)">修改菜品</button>
              </div>
              <div class="row">
                <span class="summary">总价格：<b>{{ editTotalCost }}</b> 元</span>
                <span class="summary">总营养成分：热量 {{ editTotalKcal }} kcal，蛋白质 {{ editNutrition.protein }} g，脂肪 {{ editNutrition.fat }} g，碳水 {{ editNutrition.carb }} g，钠 {{ editNutrition.sodium }} mg，纤维 {{ editNutrition.fiber }} g</span>
              </div>
              <div class="row">
                <button v-if="canEdit" @click="saveEdit(r)">保存</button>
                <button class="plain" @click="closeInline">取消</button>
                <span v-if="formError" class="error">{{ formError }}</span>
              </div>
            </td>
          </tr>
          <tr v-if="canEdit && deleteTarget && deleteTarget.id === r.id">
            <td colspan="12" class="edit-cell">
              <div class="row">
                <span>确认删除食谱「<b>{{ deleteTarget.recipeName }}</b>」吗？此操作不可恢复。</span>
                <button class="danger" @click="confirmDelete(deleteTarget)">确认删除</button>
                <button class="plain" @click="closeInline">取消</button>
                <span v-if="formError" class="error">{{ formError }}</span>
              </div>
            </td>
          </tr>
          <tr v-if="canAction(actionType) && actionTarget && actionTarget.id === r.id">
            <td colspan="12" class="edit-cell">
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
        <tr v-if="!list.length"><td colspan="12" class="empty">暂无食谱数据</td></tr>
      </tbody>
    </table>

    <div v-if="(canEdit || canGenerate) && pickerVisible" class="modal-mask" @click.self="closePicker">
      <div class="modal">
        <div class="modal-head">
          <b>{{ pickerMode === 'generate' ? '自选生成食谱的菜品（多选）' : '修改菜品（多选）' }}</b>
          <button class="plain" @click="closePicker">关闭</button>
        </div>
        <p class="modal-tip">勾选需要加入食谱的菜品，可多选；下方实时汇总并按当前健康标签校验热量、成本、总营养和禁忌。加入后会超过上限的菜品标为不可选，需先取消已选菜品再调整；不满足时不能确定。</p>
        <div class="dish-list">
          <label v-for="d in availableDishes" :key="d.id" :class="['dish-item', d.id && pickerBlockedReasons[Number(d.id)] ? 'blocked' : '']">
            <input type="checkbox" :value="d.id" v-model="pickerSelected" :disabled="!!(d.id && pickerBlockedReasons[Number(d.id)])" />
            <span class="dish-name">{{ d.dishName }}</span>
            <span class="dish-meta">{{ d.category }} · {{ d.unitCost }}元 · {{ nutritionOf(d.id).kcal }} kcal</span>
            <span v-if="d.tabooTags" class="dish-meta">禁忌标签：{{ d.tabooTags }}</span>
            <span class="dish-meta">{{ nutritionOf(d.id).protein }}g 蛋白 / {{ nutritionOf(d.id).fat }}g 脂 / {{ nutritionOf(d.id).carb }}g 碳水 / {{ nutritionOf(d.id).sodium }}mg 钠 / {{ nutritionOf(d.id).fiber }}g 纤维</span>
            <span v-if="d.id && pickerBlockedReasons[Number(d.id)]" class="dish-blocked">不可选：{{ pickerBlockedReasons[Number(d.id)] }}</span>
          </label>
          <div v-if="!availableDishes.length" class="empty">暂无可用菜品</div>
        </div>
        <div v-if="pickerTargetTag" class="picker-rule">
          <span>{{ pickerConstraintText }}</span>
          <span v-if="pickerHint" :class="['picker-hint', pickerOk ? 'ok' : 'bad']">{{ pickerHint }}</span>
        </div>
        <div class="picker-summary">
          <span>已选 {{ pickerSelected.length }} 道</span>
          <span>总价格：<b>{{ pickerTotalCost }}</b> 元</span>
          <span>
            总营养成分：热量 <b>{{ pickerTotalKcal }}</b> kcal，蛋白质 {{ pickerTotals.protein }} g，脂肪 {{ pickerTotals.fat }} g，碳水 {{ pickerTotals.carb }} g，钠 {{ pickerTotals.sodium }} mg，纤维 {{ pickerTotals.fiber }} g
          </span>
        </div>
        <div v-if="pickerNutrientStatus.length" class="picker-nutrients">
          <span v-for="item in pickerNutrientStatus" :key="item.key" :class="['nutrient-chip', item.state]">
            {{ item.label }} <b>{{ item.value }}{{ item.unit }}</b> / {{ item.range }}{{ item.unit }} · {{ item.stateText }}
          </span>
        </div>
        <div class="modal-foot">
          <button @click="confirmPicker" :disabled="!pickerSelected.length || !pickerOk">确定选择</button>
          <button class="plain" @click="closePicker">取消</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import request from '../src/api/request'
// [AI-FEATURE-BEGIN]
import { auth, can } from '../src/auth'
import AiRecommendPanel from '../src/components/AiRecommendPanel.vue'
// [AI-FEATURE-END]

const status = ref('')
const now = new Date()
const localDate = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
const monday = new Date(now.getFullYear(), now.getMonth(), now.getDate())
monday.setDate(monday.getDate() - ((monday.getDay() + 6) % 7))
const sunday = new Date(monday.getFullYear(), monday.getMonth(), monday.getDate() + 6)
const startDate = ref(localDate(monday))
const endDate = ref(localDate(sunday))
const generateDate = ref(localDate(now))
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
const canConfirm = can('recipe:confirm')
const canPublish = can('recipe:publish')
const canWithdraw = can('recipe:withdraw')
const canEdit = can('recipe:edit')
const canGenerate = can('recipe:generate')
// [AI-FEATURE-BEGIN]
const aiEnabled = computed(() => auth.user?.aiEnabled === true)
// [AI-FEATURE-END]

const editingId = ref<number | null>(null)
const editForm = reactive<any>({ recipeName: '', mealDate: '', mealType: 'LUNCH', dishIds: [] as number[], opinion: '' })
const actionTarget = ref<any>(null)
const actionType = ref<'confirm' | 'publish' | 'withdraw' | ''>('')
const actionForm = reactive({ opinion: '' })
const actionTitle = ref('')
const actionPlaceholder = ref('')
const deleteTarget = ref<any>(null)
const nutritionMap = ref<Record<number, any>>({})

// 菜品多选弹窗
const pickerVisible = ref(false)
const pickerMode = ref<'edit' | 'generate'>('edit')
const pickerTarget = ref<any>(null)
const pickerSelected = ref<number[]>([])
const pickerInitial = ref<number[]>([])

const round = (n: number, d = 2) => {
  const p = Math.pow(10, d)
  return Math.round((Number(n) || 0) * p) / p
}
const totalNutrientFields = [
  { key: 'protein', label: '总蛋白质', unit: 'g', minKey: 'minProtein', maxKey: 'maxProtein' },
  { key: 'fat', label: '总脂肪', unit: 'g', minKey: 'minFat', maxKey: 'maxFat' },
  { key: 'carb', label: '总碳水化合物', unit: 'g', minKey: 'minCarb', maxKey: 'maxCarb' },
  { key: 'sodium', label: '总钠', unit: 'mg', minKey: 'minSodium', maxKey: 'maxSodium' },
  { key: 'fiber', label: '总膳食纤维', unit: 'g', minKey: 'minFiber', maxKey: 'maxFiber' }
]
const hasNumber = (v: any) => v !== null && v !== undefined && v !== ''
const nutrientRange = (tag: any, field: any) => {
  const min = tag?.[field.minKey]
  const max = tag?.[field.maxKey]
  if (!hasNumber(min) && !hasNumber(max)) return ''
  if (hasNumber(min) && hasNumber(max)) return `${min}~${max}`
  return hasNumber(min) ? `≥${min}` : `≤${max}`
}
function nutritionOf(id: number) {
  const n = nutritionMap.value[id] || {}
  return {
    kcal: round(n.kcal || 0),
    protein: round(n.protein || 0),
    fat: round(n.fat || 0),
    carb: round(n.carb || 0),
    sodium: round(n.sodium || 0),
    fiber: round(n.fiber || 0)
  }
}
function sumFor(ids: number[]) {
  const total = { price: 0, kcal: 0, protein: 0, fat: 0, carb: 0, sodium: 0, fiber: 0 }
  const missing = new Set<string>()
  let count = 0
  for (const id of new Set(ids)) {
    const d = dishes.value.find((x) => Number(x.id) === Number(id))
    if (!d) continue
    count++
    total.price += Number(d.unitCost) || 0
    const n = nutritionMap.value[Number(id)] || {}
    total.kcal += Number(n.kcal) || 0
    total.protein += Number(n.protein) || 0
    total.fat += Number(n.fat) || 0
    total.carb += Number(n.carb) || 0
    total.sodium += Number(n.sodium) || 0
    total.fiber += Number(n.fiber) || 0
    if (!nutritionMap.value[Number(id)] || !hasNumber(n.kcal)) missing.add('kcal')
    for (const field of totalNutrientFields) {
      if (!hasNumber(n[field.key])) missing.add(field.key)
    }
  }
  total.price = round(total.price)
  total.kcal = round(total.kcal)
  total.protein = round(total.protein)
  total.fat = round(total.fat)
  total.carb = round(total.carb)
  total.sodium = round(total.sodium)
  total.fiber = round(total.fiber)
  return { ...total, count, missing }
}

const editDishes = computed(() => editForm.dishIds.map((id: number) => dishes.value.find((d) => Number(d.id) === Number(id))).filter(Boolean))
const editSummary = computed(() => sumFor(editForm.dishIds))
const editTotalCost = computed(() => editSummary.value.price)
const editTotalKcal = computed(() => editSummary.value.kcal)
const editNutrition = computed(() => editSummary.value)

const pickerTotal = computed(() => sumFor(pickerSelected.value))
const pickerTotalCost = computed(() => pickerTotal.value.price)
const pickerTotalKcal = computed(() => pickerTotal.value.kcal)
const pickerTotals = computed(() => pickerTotal.value)
const pickerTargetTag = computed(() => {
  const id = pickerMode.value === 'generate' ? tagId.value : pickerTarget.value?.targetTagId
  return tags.value.find((t) => Number(t.id) === Number(id)) || null
})
function forbiddenKeywords(tag: any) {
  return [...new Set(String(tag?.forbiddenIngredients || '').split(/[\s,，、;；]+/).filter(Boolean))]
}
function dishForbiddenKeyword(tag: any, dish: any) {
  const text = [dish?.dishName, dish?.ingredients, dish?.tabooTags].map((value) => String(value || '')).join(' ')
  return forbiddenKeywords(tag).find((keyword) => text.includes(keyword)) || ''
}
function ruleIssues(tag: any, ids: number[]) {
  if (!tag || !ids.length) return []
  const summary = sumFor(ids)
  const issues: string[] = []
  for (const id of new Set(ids.map(Number))) {
    const dish = dishes.value.find((d) => Number(d.id) === Number(id))
    if (!dish || Number(dish.status) !== 1) issues.push(`菜品已停用或不存在：#${id}`)
  }
  if (tag.minKcal != null && summary.kcal < Number(tag.minKcal)) issues.push(`热量低于下限 ${tag.minKcal} kcal`)
  if (tag.maxKcal != null && summary.kcal > Number(tag.maxKcal)) issues.push(`热量超过上限 ${tag.maxKcal} kcal`)
  if (tag.maxCost != null && summary.price > Number(tag.maxCost)) issues.push(`成本超过标签预算 ${tag.maxCost} 元`)
  if (summary.price > 30) issues.push('总成本超过单餐上限 30 元')
  if (summary.missing.has('kcal')) issues.push('所选菜品缺少热量营养数据，无法校验热量限制')
  for (const keyword of forbiddenKeywords(tag)) {
    const hit = ids.some((id) => {
      const dish = dishes.value.find((d) => Number(d.id) === Number(id))
      return dish && [dish.dishName, dish.ingredients, dish.tabooTags].some((value) => String(value || '').includes(keyword))
    })
    if (hit) issues.push(`包含禁忌食材：${keyword}`)
  }
  for (const field of totalNutrientFields) {
    if (!nutrientRange(tag, field)) continue
    const min = tag[field.minKey]
    const max = tag[field.maxKey]
    const value = Number(summary[field.key]) || 0
    if (summary.missing.has(field.key)) {
      issues.push(`所选菜品缺少${field.label}数据，无法校验${field.label}限制`)
      continue
    }
    if (hasNumber(min) && value < Number(min)) issues.push(`${field.label}低于下限 ${min}${field.unit}（当前 ${summary[field.key]}${field.unit}）`)
    if (hasNumber(max) && value > Number(max)) issues.push(`${field.label}超过上限 ${max}${field.unit}（当前 ${summary[field.key]}${field.unit}）`)
  }
  return issues
}
const pickerConstraintText = computed(() => {
  const t = pickerTargetTag.value
  if (!t) return ''
  const parts = [`热量 ${t.minKcal ?? 350}~${t.maxKcal ?? 800} kcal`, `成本上限 ${t.maxCost ?? 30} 元`]
  for (const field of totalNutrientFields) {
    const range = nutrientRange(t, field)
    if (range) parts.push(`${field.label} ${range}${field.unit}`)
  }
  return '目标约束：' + parts.join('；')
})
const pickerNutrientStatus = computed(() => {
  const t = pickerTargetTag.value
  if (!t || !pickerSelected.value.length) return []
  const totals = pickerTotal.value
  return totalNutrientFields.flatMap((field) => {
    const range = nutrientRange(t, field)
    if (!range) return []
    const value = totals[field.key]
    const min = t[field.minKey]
    const max = t[field.maxKey]
    let state = 'ok'
    let stateText = '符合'
    if (totals.missing.has(field.key)) {
      state = 'missing'
      stateText = '缺少数据'
    } else if (hasNumber(min) && value < Number(min)) {
      state = 'low'
      stateText = `低于下限 ${round(Number(min) - value)}`
    } else if (hasNumber(max) && value > Number(max)) {
      state = 'high'
      stateText = `超过上限 ${round(value - Number(max))}`
    }
    return [{ ...field, value, range, state, stateText }]
  })
})
function blockedReason(tag: any, dish: any, totals: ReturnType<typeof sumFor>) {
  if (!tag || !dish) return ''
  const forbidden = dishForbiddenKeyword(tag, dish)
  if (forbidden) return `含禁忌食材「${forbidden}」`
  const raw = nutritionMap.value[Number(dish.id)]
  if (!raw || !hasNumber(raw.kcal)) return '缺少营养数据'
  const missingLabels = totalNutrientFields.filter((field) => nutrientRange(tag, field) && !hasNumber(raw[field.key])).map((field) => field.label)
  if (missingLabels.length) return `缺少${missingLabels.join('、')}数据`
  const overflow: string[] = []
  if (totals.kcal + Number(raw.kcal) > Number(tag.maxKcal ?? 800)) overflow.push('总热量')
  const maxCost = Math.min(hasNumber(tag.maxCost) ? Number(tag.maxCost) : Infinity, 30)
  if (totals.price + Number(dish.unitCost || 0) > maxCost) overflow.push('总成本')
  for (const field of totalNutrientFields) {
    const max = tag[field.maxKey]
    if (hasNumber(max) && totals[field.key] + Number(raw[field.key] || 0) > Number(max)) overflow.push(field.label)
  }
  return overflow.length ? `加入后将超过${overflow.join('、')}上限` : ''
}
const pickerBlockedReasons = computed<Record<number, string>>(() => {
  const tag = pickerTargetTag.value
  const reasons: Record<number, string> = {}
  if (!tag) return reasons
  const selected = new Set(pickerSelected.value.map(Number))
  const totals = pickerTotal.value
  for (const dish of availableDishes.value) {
    const id = Number(dish.id)
    if (selected.has(id)) continue
    const reason = blockedReason(tag, dish, totals)
    if (reason) reasons[id] = reason
  }
  return reasons
})
const pickerHint = computed(() => {
  const t = pickerTargetTag.value
  if (!t || !pickerSelected.value.length) return ''
  const bad = ruleIssues(t, pickerSelected.value)
  return bad.length ? '不符合配餐规则：' + bad.join('；') : '满足该健康标签的热量、成本、总营养与禁忌规则'
})
const pickerOk = computed(() => {
  const t = pickerTargetTag.value
  return !t || !pickerSelected.value.length || !ruleIssues(t, pickerSelected.value).length
})

function openDishPicker(r: any) {
  pickerMode.value = 'edit'
  pickerTarget.value = r
  pickerSelected.value = [...editForm.dishIds].map(Number)
  pickerInitial.value = [...pickerSelected.value]
  pickerVisible.value = true
}
function openGeneratePicker() {
  if (!tagId.value) { error.value = '请先选择目标健康标签'; return }
  pickerMode.value = 'generate'
  pickerTarget.value = null
  pickerSelected.value = solved.value.map((d) => Number(d.id))
  pickerInitial.value = [...pickerSelected.value]
  pickerVisible.value = true
}
function closePicker() {
  pickerVisible.value = false
}
function confirmPicker() {
  if (!pickerSelected.value.length) { formError.value = '请至少选择一个菜品'; return }
  if (!pickerOk.value) { formError.value = pickerHint.value || '配餐不符合目标健康标签限制'; return }
  formError.value = ''
  const picked = availableDishes.value.filter((d) => pickerSelected.value.includes(d.id)).map((d) => d.id)
  if (pickerMode.value === 'generate') {
    error.value = ''
    solved.value = picked.map((id) => dishes.value.find((d) => Number(d.id) === Number(id))).filter(Boolean)
    message.value = `已自选 ${picked.length} 道菜品，请点击“生成食谱”提交配餐规则校验；不会自动确认或发布。`
  } else {
    editForm.dishIds = picked
  }
  pickerVisible.value = false
}

function startDelete(r: any) {
  closeInline()
  message.value = ''
  deleteTarget.value = r
}

async function confirmDelete(r: any) {
  formError.value = ''
  message.value = ''
  try {
    await request.delete(`/api/recipe/${r.id}`)
    message.value = '食谱已删除'
    closeInline()
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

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
function dishCategories(ids: any) {
  if (!ids) return '-'
  const categories = String(ids).split(',').map((s) => s.trim()).filter(Boolean)
    .map((s) => dishes.value.find((d) => String(d.id) === s)?.category).filter(Boolean)
  return [...new Set(categories)].join('、') || '-'
}
const availableDishes = computed(() => dishes.value.filter((d: any) => Number(d.status) === 1))

async function loadDict() {
  try {
    const [t, d, n]: any[] = await Promise.all([
      canGenerate.value ? request.get('/api/base/tags') : Promise.resolve({ data: { list: [] } }),
      request.get('/api/base/dishes'),
      canGenerate.value ? request.get('/api/base/nutrition') : Promise.resolve({ data: [] })
    ])
    tags.value = (t.data?.list || []).filter((x: any) => x.status === 1)
    dishes.value = d.data?.list || []
    const map: Record<number, any> = {}
    for (const item of n.data || []) {
      map[Number(item.dishId)] = item
    }
    nutritionMap.value = map
    if (!tagId.value && tags.value.length) tagId.value = tags.value[0].id
  } catch (e: any) {
    error.value = e.message
  }
}

let loadSeq = 0
async function load() {
  const seq = ++loadSeq
  error.value = ''
  if (startDate.value && endDate.value && startDate.value > endDate.value) {
    list.value = []
    error.value = '开始日期不能晚于结束日期'
    return
  }
  try {
    const res: any = await request.get('/api/recipe', {
      params: {
        status: status.value || undefined,
        startDate: startDate.value || undefined,
        endDate: endDate.value || undefined
      }
    })
    if (seq !== loadSeq) return
    list.value = res.data || []
  } catch (e: any) {
    if (seq !== loadSeq) return
    error.value = e.message
  }
}

function clearDateRange() {
  startDate.value = ''
  endDate.value = ''
  load()
}

function closeInline() {
  editingId.value = null
  actionTarget.value = null
  actionType.value = ''
  deleteTarget.value = null
  formError.value = ''
  pickerVisible.value = false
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

// [AI-FEATURE-BEGIN]
function onAiRecipesGenerated() {
  error.value = ''
  message.value = ''
  load()
}
// [AI-FEATURE-END]

async function generate() {
  error.value = ''; message.value = ''
  if (!tagId.value) { error.value = '请选择目标健康标签'; return }
  if (!generateDate.value) { error.value = '请选择日期'; return }
  if (!solved.value.length) {
    await solve()
    if (!solved.value.length) return
  }
  const currentTag = tags.value.find((t) => Number(t.id) === Number(tagId.value))
  const issues = ruleIssues(currentTag, solved.value.map((d) => Number(d.id)))
  if (issues.length) {
    error.value = '配餐不符合规则，请调整菜品：' + issues.join('；')
    return
  }
  try {
    await request.post('/api/recipe/generate', {
      tagId: Number(tagId.value), date: generateDate.value, mealType: mealType.value, dishIds: solved.value.map((d) => d.id)
    })
    message.value = '食谱生成成功'
    solved.value = []
    await load()
  } catch (e: any) {
    error.value = e.message
  }
}

function canAction(type: string) {
  return type === 'confirm' ? canConfirm.value : type === 'publish' ? canPublish.value : canWithdraw.value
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
      await request.post(`/api/recipe/${r.id}/confirm`, { opinion: actionForm.opinion.trim() })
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
  deleteTarget.value = null
  formError.value = ''
  message.value = ''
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
watch(tagId, () => {
  solved.value = []
  error.value = ''
  message.value = ''
})
</script>

<style scoped>
.toolbar-card { background: #f7fafd; border: 1px solid #e3e8ee; border-radius: 4px; padding: 10px 12px; margin-bottom: 12px; }
.generate-tip { margin: 6px 0 2px; color: #647789; font-size: 12px; line-height: 1.6; }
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
.edit-cell .row { flex-wrap: wrap; gap: 10px; }
.dish-chips { display: flex; flex-wrap: wrap; gap: 4px; max-width: 420px; }
.muted { color: #999; font-size: 12px; }
.summary { font-size: 13px; color: #333; }
.danger { background: #c0392b; }
.danger:hover { background: #a53024; }
.modal-mask { position: fixed; inset: 0; background: rgba(0, 0, 0, 0.45); display: flex; align-items: center; justify-content: center; z-index: 1000; }
.modal { background: #fff; border-radius: 8px; width: min(900px, 92vw); max-height: 88vh; display: flex; flex-direction: column; padding: 16px 20px; box-shadow: 0 10px 40px rgba(0, 0, 0, 0.25); }
.modal-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; font-size: 15px; color: #1f4e79; }
.modal-tip { font-size: 12px; color: #666; margin: 0 0 10px; }
.dish-list { overflow-y: auto; border: 1px solid #e3e8ee; border-radius: 6px; flex: 1; min-height: 120px; }
.dish-item { display: flex; align-items: center; gap: 10px; padding: 8px 10px; border-bottom: 1px solid #eef1f5; cursor: pointer; font-size: 13px; }
.dish-item:hover { background: #f7fafd; }
.dish-item.blocked { background: #fafafa; color: #999; cursor: not-allowed; }
.dish-item.blocked .dish-name, .dish-item.blocked .dish-meta { color: #999; }
.dish-blocked { color: #c0392b; font-size: 12px; font-weight: 600; }
.dish-name { min-width: 130px; font-weight: 600; color: #222; }
.dish-meta { color: #666; font-size: 12px; }
.picker-rule { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; margin-top: 10px; font-size: 12px; color: #555; }
.picker-hint { padding: 2px 8px; border-radius: 10px; }
.picker-hint.ok { background: #e8f6ee; color: #1e8449; }
.picker-hint.bad { background: #fbe9e7; color: #c0392b; }
.picker-summary { background: #f7fafd; border: 1px solid #e3e8ee; border-radius: 6px; padding: 10px 12px; margin-top: 10px; display: flex; flex-wrap: wrap; gap: 20px; font-size: 13px; color: #333; }
.picker-nutrients { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.nutrient-chip { padding: 2px 8px; border-radius: 10px; font-size: 12px; background: #eef2f6; color: #555; }
.nutrient-chip.ok { background: #e8f6ee; color: #1e8449; }
.nutrient-chip.low, .nutrient-chip.missing { background: #fdf2e3; color: #b9770e; }
.nutrient-chip.high { background: #fbe9e7; color: #c0392b; }
.modal-foot { display: flex; gap: 10px; justify-content: flex-end; margin-top: 12px; }
button:disabled { opacity: .5; cursor: not-allowed; }
</style>
