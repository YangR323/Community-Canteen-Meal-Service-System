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

    <div v-if="canEdit && pickerVisible" class="modal-mask" @click.self="closePicker">
      <div class="modal">
        <div class="modal-head">
          <b>菜品清单（多选）</b>
          <button class="plain" @click="closePicker">关闭</button>
        </div>
        <p class="modal-tip">勾选需要加入食谱的菜品，可多选；下方实时汇总所选菜品的总价格与总营养成分。</p>
        <div class="dish-list">
          <label v-for="d in availableDishes" :key="d.id" class="dish-item">
            <input type="checkbox" :value="d.id" v-model="pickerSelected" />
            <span class="dish-name">{{ d.dishName }}</span>
            <span class="dish-meta">{{ d.category }} · {{ d.unitCost }}元 · {{ nutritionOf(d.id).kcal }} kcal</span>
            <span class="dish-meta">{{ nutritionOf(d.id).protein }}g 蛋白 / {{ nutritionOf(d.id).fat }}g 脂 / {{ nutritionOf(d.id).carb }}g 碳水 / {{ nutritionOf(d.id).sodium }}mg 钠 / {{ nutritionOf(d.id).fiber }}g 纤维</span>
          </label>
          <div v-if="!availableDishes.length" class="empty">暂无可用菜品</div>
        </div>
        <div v-if="pickerTargetTag" class="picker-rule">
          <span>目标约束：热量 {{ pickerTargetTag.minKcal }}~{{ pickerTargetTag.maxKcal }} kcal，成本上限 {{ pickerTargetTag.maxCost }} 元</span>
          <span v-if="pickerHint" :class="['picker-hint', pickerOk ? 'ok' : 'bad']">{{ pickerHint }}</span>
        </div>
        <div class="picker-summary">
          <span>已选 {{ pickerSelected.length }} 道</span>
          <span>总价格：<b>{{ pickerTotalCost }}</b> 元</span>
          <span>
            总营养成分：热量 <b>{{ pickerTotalKcal }}</b> kcal，蛋白质 {{ pickerTotals.protein }} g，脂肪 {{ pickerTotals.fat }} g，碳水 {{ pickerTotals.carb }} g，钠 {{ pickerTotals.sodium }} mg，纤维 {{ pickerTotals.fiber }} g
          </span>
        </div>
        <div class="modal-foot">
          <button @click="confirmPicker" :disabled="!pickerSelected.length">确定选择</button>
          <button class="plain" @click="closePicker">取消</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'
import { can } from '../src/auth'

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
const pickerTarget = ref<any>(null)
const pickerSelected = ref<number[]>([])
const pickerInitial = ref<number[]>([])

const round = (n: number, d = 2) => {
  const p = Math.pow(10, d)
  return Math.round((Number(n) || 0) * p) / p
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
  }
  total.price = round(total.price)
  total.kcal = round(total.kcal)
  total.protein = round(total.protein)
  total.fat = round(total.fat)
  total.carb = round(total.carb)
  total.sodium = round(total.sodium)
  total.fiber = round(total.fiber)
  return { ...total, count }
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
  const id = pickerTarget.value?.targetTagId
  return tags.value.find((t) => t.id === id) || null
})
const pickerHint = computed(() => {
  const t = pickerTargetTag.value
  if (!t || !pickerSelected.value.length) return ''
  const s = pickerTotal.value
  const bad: string[] = []
  if (t.minKcal != null && s.kcal < Number(t.minKcal)) bad.push('热量低于下限 ' + t.minKcal)
  if (t.maxKcal != null && s.kcal > Number(t.maxKcal)) bad.push('热量超过上限 ' + t.maxKcal)
  if (t.maxCost != null && s.price > Number(t.maxCost)) bad.push('成本超过上限 ' + t.maxCost)
  return bad.length ? '超出约束：' + bad.join('；') : '满足该健康标签的热量与成本约束'
})
const pickerOk = computed(() => {
  const t = pickerTargetTag.value
  if (!t) return true
  const s = pickerTotal.value
  return !((t.minKcal != null && s.kcal < Number(t.minKcal)) || (t.maxKcal != null && s.kcal > Number(t.maxKcal)) || (t.maxCost != null && s.price > Number(t.maxCost)))
})

function openDishPicker(r: any) {
  pickerTarget.value = r
  pickerSelected.value = [...editForm.dishIds].map(Number)
  pickerInitial.value = [...pickerSelected.value]
  pickerVisible.value = true
}
function closePicker() {
  pickerVisible.value = false
}
function confirmPicker() {
  if (!pickerSelected.value.length) {
    formError.value = '请至少选择一个菜品'
    return
  }
  editForm.dishIds = availableDishes.value.filter((d) => pickerSelected.value.includes(d.id)).map((d) => d.id)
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

async function generate() {
  error.value = ''; message.value = ''
  if (!tagId.value) { error.value = '请选择目标健康标签'; return }
  if (!generateDate.value) { error.value = '请选择日期'; return }
  if (!solved.value.length) {
    await solve()
    if (!solved.value.length) return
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
.dish-name { min-width: 130px; font-weight: 600; color: #222; }
.dish-meta { color: #666; font-size: 12px; }
.picker-rule { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; margin-top: 10px; font-size: 12px; color: #555; }
.picker-hint { padding: 2px 8px; border-radius: 10px; }
.picker-hint.ok { background: #e8f6ee; color: #1e8449; }
.picker-hint.bad { background: #fbe9e7; color: #c0392b; }
.picker-summary { background: #f7fafd; border: 1px solid #e3e8ee; border-radius: 6px; padding: 10px 12px; margin-top: 10px; display: flex; flex-wrap: wrap; gap: 20px; font-size: 13px; color: #333; }
.modal-foot { display: flex; gap: 10px; justify-content: flex-end; margin-top: 12px; }
</style>
