<template>
  <div class="card">
    <h3>订餐与厨房</h3>
    <div v-if="isAdmin" class="row filter-row">
      <label>状态
        <select v-model="filters.status" aria-label="订单状态筛选">
          <option value="">全部</option>
          <option value="CREATED">已创建</option>
          <option value="PREPARING">备餐中</option>
          <option value="DELIVERING">配送中</option>
          <option value="DELIVERED">已送达</option>
          <option value="COMPLETED">已完成</option>
          <option value="CANCELED">已取消</option>
        </select>
      </label>
      <label>用餐日期
        <input v-model="filters.mealDate" type="date" aria-label="订单日期筛选" />
      </label>
      <label>餐次
        <select v-model="filters.mealType" aria-label="订单餐次筛选">
          <option value="">全部</option>
          <option value="BREAKFAST">早餐</option>
          <option value="LUNCH">午餐</option>
          <option value="DINNER">晚餐</option>
        </select>
      </label>
      <button class="plain" @click="load">筛选</button>
      <button v-if="filters.status || filters.mealDate || filters.mealType" class="plain" @click="resetFilters">清空筛选</button>
    </div>
    <div class="row">
      <button class="plain" @click="load">刷新</button>
      <template v-if="canCreate">
        <select v-if="isAdmin" v-model="form.residentId" aria-label="居民">
        <option v-for="r in residents" :key="r.id" :value="r.id">{{ r.name }}（{{ r.phone }}）</option>
        </select>
        <span v-else-if="auth.user" class="self-label">订餐居民：{{ auth.user.realName || auth.user.username }}</span>
        <input v-model="form.mealDate" type="date" aria-label="用餐日期" @change="syncRecipeSelection" />
        <select v-model="form.mealType" aria-label="餐次" @change="syncRecipeSelection">
        <option value="BREAKFAST">早餐</option>
        <option value="LUNCH">午餐</option>
        <option value="DINNER">晚餐</option>
        </select>
        <select v-model="form.recipeId" aria-label="食谱" :disabled="!availableRecipes.length">
        <option v-if="!availableRecipes.length" :value="0">{{ recipePlaceholder }}</option>
        <option v-for="r in availableRecipes" :key="r.id" :value="r.id">{{ r.recipeName }}（{{ r.totalCost }}元）</option>
        </select>
        <span class="recipe-hint" :class="{ empty: !availableRecipes.length }">
          {{ recipeHint }}
        </span>
        <input v-model="form.quantity" type="number" min="1" placeholder="份数" style="width:80px" />
        <input v-model="form.deliveryAddress" placeholder="配送地址" />
        <button :disabled="!availableRecipes.length || !form.mealDate" :title="availableRecipes.length ? '' : recipeEmptyText" @click="create">提交订餐</button>
      </template>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="message">{{ message }}</p>
    <table>
      <thead>
        <tr><th>订单号</th><th>居民</th><th>食谱</th><th>日期</th><th>餐次</th><th>份数</th><th>金额</th><th>配送地址</th><th>状态</th><th>满意度</th><th>操作</th></tr>
      </thead>
      <tbody>
        <template v-for="o in orders" :key="o.id">
          <tr>
            <td>{{ o.orderNo }}</td><td>{{ residentName(o.residentId) }}</td><td>{{ recipeName(o.recipeId) }}</td><td>{{ o.mealDate }}</td>
            <td>{{ mealTypeName(o.mealType) }}</td><td>{{ o.quantity }}</td><td>{{ o.amount }}</td><td>{{ o.deliveryAddress }}</td>
            <td><span :class="['badge', o.status]">{{ statusName(o.status) }}</span></td>
            <td class="review-cell">
              <template v-if="canReview">
                <template v-if="o.reviewState === 'REVIEWED'">
                  <RatingStars v-if="reviewFor(o)" :model-value="reviewFor(o).overallScore" readonly size="sm" />
                  <span v-if="reviewFor(o)?.comment" class="review-brief" :title="reviewFor(o).comment">{{ reviewFor(o).comment }}</span>
                  <span v-else-if="reviewFor(o)" class="review-done">已评价</span>
                  <span v-else class="review-done">已评价</span>
                </template>
                <span v-else-if="o.reviewState === 'ELIGIBLE'" class="review-todo">待评价</span>
                <span v-else-if="o.reviewState === 'EXPIRED'" class="review-closed" :title="o.reviewDisabledReason">评价已过期</span>
                <span v-else-if="o.reviewState === 'CLOSED'" class="review-closed" :title="o.reviewDisabledReason">历史订单 · 不参评</span>
                <span v-else class="review-muted">—</span>
              </template>
              <span v-else class="review-muted">—</span>
            </td>
            <td>
              <button class="plain" v-if="o.status === 'CREATED' && canAdvance" @click="advance(o.id, 'PREPARING')">开始备餐</button>
              <button class="plain" v-if="o.status === 'PREPARING' && canAdvance" @click="advance(o.id, 'DELIVERING')">开始配送</button>
              <button class="plain" v-if="o.status === 'DELIVERING' && canAdvance" @click="advance(o.id, 'DELIVERED')">确认送达</button>
              <button class="plain" v-if="o.status === 'DELIVERED' && canAdvance" @click="advance(o.id, 'COMPLETED')">完成订单</button>
              <button class="plain" v-if="o.status === 'CREATED' && canEdit" @click="startEdit(o)">修改</button>
              <button class="plain" v-if="canCancel && (o.status === 'CREATED' || o.status === 'PREPARING')" @click="startCancel(o)">取消</button>
              <button class="plain review-btn" v-if="canReview && o.reviewState === 'ELIGIBLE'" @click="openReview(o)">去评价</button>
              <button class="plain" v-if="canReview && o.reviewState === 'REVIEWED' && reviewFor(o)" @click="openReviewView(o)">查看评价</button>
            </td>
          </tr>
          <tr v-if="editingId === o.id">
            <td colspan="11" class="edit-cell">
              <div class="row">
                <label class="field">食谱
                  <select v-model="editForm.recipeId">
                    <option v-for="r in recipes" :key="r.id" :value="r.id">{{ r.recipeName }}（{{ r.totalCost }}元）</option>
                  </select>
                </label>
                <label class="field">份数<input v-model="editForm.quantity" type="number" min="1" /></label>
                <label class="field">配送地址<input v-model="editForm.deliveryAddress" style="width:240px" /></label>
                <button @click="saveOrder(o)">保存</button>
                <button class="plain" @click="closeInline">取消</button>
              </div>
              <p v-if="formError" class="error">{{ formError }}</p>
            </td>
          </tr>
          <tr v-if="cancelTarget && cancelTarget.id === o.id">
            <td colspan="11" class="edit-cell">
              <div class="row">
                <span>取消原因：</span>
                <input v-model="cancelReason" placeholder="取消原因" style="min-width:300px" />
                <button @click="submitCancel">确定取消</button>
                <button class="plain" @click="closeInline">返回</button>
                <span v-if="formError" class="error">{{ formError }}</span>
              </div>
            </td>
          </tr>
        </template>
        <tr v-if="!orders.length"><td colspan="11" class="empty">暂无订单</td></tr>
      </tbody>
    </table>
  </div>
  <ReviewModal v-if="reviewTarget" :order="reviewTarget.order" :existing="reviewTarget.existing"
               :recipe-name="recipeName(reviewTarget.order.recipeId)" @close="closeReview" @submitted="onReviewSubmitted" />
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'
import { auth, can, has } from '../src/auth'
import RatingStars from '../src/components/RatingStars.vue'
import ReviewModal from './ReviewModal.vue'

const isAdmin = has('page:users')
const filters = reactive({ status: '', mealDate: '', mealType: '' })
const orders = ref<any[]>([])
const residents = ref<any[]>([])
const recipes = ref<any[]>([])
const error = ref('')
const message = ref('')
const formError = ref('')
const editingId = ref<number | null>(null)
const cancelTarget = ref<any>(null)
const cancelReason = ref('')
const editForm = reactive({ recipeId: 1, quantity: 1, deliveryAddress: '' })
const today = (() => {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
})()
const myReviews = ref<any[]>([])
const reviewTarget = ref<{ order: any; existing: any | null } | null>(null)
const canAdvance = can('order:advance')
const canEdit = can('order:edit')
const canCancel = can('order:cancel')
const canCreate = can('order:create')
const canReview = computed(() => !isAdmin && canCreate.value)
const form = reactive({
  residentId: 0,
  recipeId: 0,
  mealDate: today,
  mealType: 'LUNCH',
  quantity: 1,
  deliveryAddress: '幸福社区1栋101',
  idempotentKey: ''
})
let formDateInitialized = false
const availableRecipes = computed(() =>
  recipes.value.filter((r) =>
    r.status === 'PUBLISHED' && r.mealDate === form.mealDate && r.mealType === form.mealType)
)
const recipeEmptyText = computed(() => {
  if (!form.mealDate) return '请先选择用餐日期'
  return `当天${mealTypeName(form.mealType)}暂无已发布食谱，请更换日期或餐次`
})
const recipePlaceholder = computed(() =>
  form.mealDate ? `当天${mealTypeName(form.mealType)}暂无可订食谱` : '请先选择用餐日期'
)
const recipeHint = computed(() =>
  form.mealDate && availableRecipes.value.length
    ? `当天${mealTypeName(form.mealType)}可订食谱 ${availableRecipes.value.length} 个（仅显示已发布）`
    : recipeEmptyText.value
)

function syncRecipeSelection() {
  const options = availableRecipes.value
  if (!options.some((r) => Number(r.id) === Number(form.recipeId))) {
    form.recipeId = options.length ? options[0].id : 0
  }
}

function statusName(s: string) {
  return ({ CREATED: '已创建', PREPARING: '备餐中', DELIVERING: '配送中', DELIVERED: '已送达', COMPLETED: '已完成', CANCELED: '已取消' } as Record<string, string>)[s] || s
}
function mealTypeName(s: string) {
  return ({ BREAKFAST: '早餐', LUNCH: '午餐', DINNER: '晚餐' } as Record<string, string>)[s] || s
}
function residentName(id: number) {
  const r = residents.value.find((x) => x.id === id)
  return r ? r.name : `#${id}`
}
function recipeName(id: number) {
  const r = recipes.value.find((x) => x.id === id)
  return r ? r.recipeName : `#${id}`
}
function reviewFor(order: any) {
  return myReviews.value.find((r) => r.orderId === order.id) || null
}

async function loadDict() {
  try {
    const rec: any = await request.get('/api/recipe')
    recipes.value = rec.data || []
    if (isAdmin || (canCreate.value && !isAdmin)) {
      // 管理员取全部居民用于下单选择；居民账号后端只返回本人档案
      const res: any = await request.get('/api/base/residents', { params: { status: 1 } })
      residents.value = res.data?.list || []
    }
    if (!isAdmin && auth.user) {
      const own = Number(auth.user.residentId) || 0
      form.residentId = own
      if (own && !residents.value.some(r => r.id === own)) {
        residents.value.push({ id: own, name: auth.user.realName || auth.user.username, phone: '' })
      }
    }
    if (!form.residentId && residents.value.length) form.residentId = residents.value[0].id
    if (!formDateInitialized) {
      if (!availableRecipes.value.length) {
        const dates = [...new Set(recipes.value
          .filter((r) => r.status === 'PUBLISHED' && r.mealDate && r.mealType === form.mealType)
          .map((r) => String(r.mealDate)))].sort()
        const nearest = dates.filter((d) => d <= today).pop() || dates[0]
        if (nearest) form.mealDate = nearest
      }
      formDateInitialized = true
    }
    syncRecipeSelection()
  } catch (e: any) {
    error.value = e.message
  }
}

function resetFilters() {
  filters.status = ''
  filters.mealDate = ''
  filters.mealType = ''
  load()
}

async function load() {
  error.value = ''
  try {
    const params: Record<string, string> = {}
    if (isAdmin && filters.status) params.status = filters.status
    if (isAdmin && filters.mealDate) params.mealDate = filters.mealDate
    if (isAdmin && filters.mealType) params.mealType = filters.mealType
    const res: any = await request.get('/api/order', { params })
    orders.value = res.data || []
    if (canReview.value) {
      const reviews: any = await request.get('/api/reviews/mine')
      myReviews.value = reviews.data || []
    }
  } catch (e: any) {
    error.value = e.message
  }
}

function openReview(order: any) {
  message.value = ''
  error.value = ''
  reviewTarget.value = { order, existing: null }
}

function openReviewView(order: any) {
  const existing = reviewFor(order)
  if (!existing) {
    error.value = '评价记录尚未同步，请刷新订单后重试'
    return
  }
  message.value = ''
  error.value = ''
  reviewTarget.value = { order, existing }
}

function closeReview() {
  reviewTarget.value = null
}

async function onReviewSubmitted(review: any) {
  reviewTarget.value = null
  message.value = review?.negative ? '评价已提交，管理员会跟进处理，感谢你的反馈。' : '评价已提交，感谢你的反馈。'
  await load()
}

async function create() {
  error.value = ''
  message.value = ''
  if (!isAdmin && !Number(auth.user?.residentId)) { error.value = '当前账号未关联居民档案，请联系管理员'; return }
  if (!form.residentId) { error.value = '请选择居民'; return }
  if (!form.mealDate) { error.value = '请选择用餐日期'; return }
  if (!availableRecipes.value.length) { error.value = recipeEmptyText.value; return }
  if (!availableRecipes.value.some((r) => Number(r.id) === Number(form.recipeId))) { error.value = '请选择当天和所选餐次可用的食谱'; return }
  if (!form.quantity || Number(form.quantity) < 1) { error.value = '份数必须大于0'; return }
  if (!form.idempotentKey) {
    form.idempotentKey = `ui-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
  }
  try {
    await request.post('/api/order', { ...form, residentId: Number(form.residentId), recipeId: Number(form.recipeId), quantity: Number(form.quantity) })
    form.idempotentKey = ''
    message.value = '订餐提交成功'
    await loadDict()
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

function closeInline() {
  editingId.value = null
  cancelTarget.value = null
  formError.value = ''
}

function startEdit(o: any) {
  message.value = ''
  error.value = ''
  cancelTarget.value = null
  formError.value = ''
  editingId.value = o.id
  editForm.recipeId = o.recipeId
  editForm.quantity = o.quantity
  editForm.deliveryAddress = o.deliveryAddress || ''
}

async function saveOrder(o: any) {
  formError.value = ''
  message.value = ''
  if (!editForm.recipeId) { formError.value = '请选择食谱'; return }
  if (!editForm.quantity || Number(editForm.quantity) < 1) { formError.value = '份数必须大于0'; return }
  try {
    await request.put(`/api/order/${o.id}`, { recipeId: Number(editForm.recipeId), quantity: Number(editForm.quantity), deliveryAddress: editForm.deliveryAddress })
    message.value = '订单修改成功'
    closeInline()
    await load()
  } catch (e: any) {
    formError.value = e.message
  }
}

function startCancel(o: any) {
  editingId.value = null
  cancelTarget.value = o
  cancelReason.value = '用户取消'
  formError.value = ''
}

async function submitCancel() {
  message.value = ''
  if (!cancelTarget.value) return
  if (!cancelReason.value.trim()) { formError.value = '请填写取消原因'; return }
  try {
    await request.post(`/api/order/${cancelTarget.value.id}/cancel`, { reason: cancelReason.value.trim() })
    message.value = '订单已取消'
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
.badge { display: inline-block; padding: 2px 8px; border-radius: 10px; font-size: 12px; background: #eef2f6; color: #555; }
.badge.CREATED { background: #fdf2e3; color: #b9770e; }
.badge.PREPARING { background: #e8f4fd; color: #1f6fb2; }
.badge.DELIVERING { background: #eef3fb; color: #1f4e79; }
.badge.DELIVERED { background: #e6f7f4; color: #1d7a6d; }
.badge.COMPLETED { background: #e8f6ee; color: #1e8449; }
.badge.CANCELED { background: #fbe9e7; color: #c0392b; }
.message { color: #1e8449; font-size: 13px; }
.empty { text-align: center; color: #999; padding: 20px; }
.filter-row label { font-size: 13px; color: #555; }
.self-label { font-size: 13px; color: #555; }
.recipe-hint { font-size: 12px; color: #60788a; }
.recipe-hint.empty { color: #b9770e; }
.edit-cell { background: #f7fafd; padding: 12px 16px; }
.field { display: flex; flex-direction: column; font-size: 12px; color: #555; gap: 4px; }
.field input, .field select { padding: 6px 8px; border: 1px solid #ccd4dd; border-radius: 4px; font-size: 13px; }
.review-cell { white-space: nowrap; }
.review-brief { display: inline-block; max-width: 116px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: middle; margin-left: 5px; color: #6b7f92; font-size: 12px; }
.review-todo { display: inline-block; padding: 2px 8px; border-radius: 10px; background: #fff2df; color: #aa6217; font-size: 12px; }
.review-closed, .review-done { color: #70869a; font-size: 12px; }
.review-muted { color: #9aa8b6; }
.review-btn { border-color: #2f8b9a; color: #166a79; }
</style>
