<template>
  <div class="review-mask" @click.self="requestClose">
    <section class="review-dialog" role="dialog" aria-modal="true" :aria-label="existing ? '查看我的评价' : '评价本次订餐'">
      <header class="dialog-head">
        <div>
          <h3>{{ existing ? '我的评价' : '评价本次订餐' }}</h3>
          <p class="order-meta">订单 {{ order.orderNo || ('#' + order.id) }}<template v-if="orderMeta">　|　{{ orderMeta }}</template></p>
        </div>
        <button type="button" class="plain" :disabled="submitting" aria-label="关闭窗口" @click="requestClose">关闭</button>
      </header>

      <div v-if="loadingOptions" class="loading-box">正在加载评价选项…</div>
      <div v-else-if="loadError" class="error-box">
        {{ loadError }}
        <button type="button" class="plain small-btn" @click="loadOptions">重新加载</button>
      </div>

      <template v-else-if="existing">
        <div class="existing-hero">
          <div>
            <span class="hero-label">总体满意度</span>
            <div class="hero-score">
              <RatingStars :model-value="existing.overallScore" readonly size="lg" />
              <strong>{{ existing.overallScore }} 星</strong>
              <span>{{ scoreLabel(existing.overallScore) }}</span>
            </div>
          </div>
          <span class="status-pill" :class="String(existing.handlingStatus || 'NONE').toLowerCase()">
            {{ existing.handlingStatusLabel || statusLabel(existing.handlingStatus) }}
          </span>
        </div>

        <div class="view-block">
          <h4>分项评分</h4>
          <div class="sub-view-grid">
            <div v-for="dim in subDims" :key="dim.key" class="sub-view-item">
              <span>{{ dim.label }}</span>
              <template v-if="existing[dim.key]">
                <RatingStars :model-value="existing[dim.key]" readonly size="sm" />
                <strong>{{ existing[dim.key] }} 星</strong>
              </template>
              <span v-else class="muted">未评分</span>
            </div>
          </div>
        </div>

        <div class="view-block">
          <h4>快捷标签</h4>
          <div v-if="existing.tags && existing.tags.length" class="tag-list">
            <span v-for="tag in existing.tags" :key="tag.code" class="tag-chip" :class="tag.sentiment === 'NEGATIVE' ? 'negative' : 'positive'">
              {{ tag.label }}
            </span>
          </div>
          <span v-else class="muted">未选择快捷标签</span>
        </div>

        <div class="view-block">
          <h4>我的文字反馈</h4>
          <div class="feedback-box">{{ existing.comment || '未填写文字反馈' }}</div>
        </div>

        <div class="view-meta">
          <span>评价时间：{{ existing.createdAt || '—' }}</span>
          <span>{{ existing.anonymous ? '匿名提交' : '实名提交' }}</span>
        </div>
        <p v-if="existing.negative" class="handled-note">
          本次为低分评价，管理员可登记回访或售后处理进度；原始评分、标签和文字内容不会因后续处理而改变。
        </p>
        <footer class="dialog-actions">
          <button type="button" @click="requestClose">关闭</button>
        </footer>
      </template>

      <form v-else class="review-form" @submit.prevent="submit">
        <section class="form-section overall-block">
          <div class="section-heading">
            <h4>总体满意度 <span class="required">*</span></h4>
            <span class="selected-score">{{ form.overallScore ? `${form.overallScore} 星 · ${scoreLabel(form.overallScore)}` : '必填，尚未评分' }}</span>
          </div>
          <p class="hint">请根据本次送餐的整体体验打分，这是唯一的必评项。</p>
          <div class="overall-input">
            <RatingStars v-model="form.overallScore" size="lg" />
            <span>1 星很不满意</span>
            <span class="dot-sep">·</span>
            <span>5 星非常满意</span>
          </div>
        </section>

        <p v-if="willNegative" class="low-hint negative-hint">
          总体评分为 1–2 星：提交后将自动标记为待管理员跟进的低分评价。你可以继续补充分项评分、标签和问题描述，方便食堂回访与改进；原始评价内容不会被后续处理修改。
        </p>
        <p v-else-if="lowSubHint" class="low-hint gentle-hint">
          部分分项评分较低，会帮助食堂改进；是否转为差评跟进以总体评分为准（当前总体评分不低于 3 星）。
        </p>

        <section class="form-section">
          <div class="section-heading">
            <h4>分项评分 <span class="optional">选填</span></h4>
            <span class="hint-inline">{{ hasAnySub ? '再次点击已选中的星可清除该项' : '可只评价你关注的方面' }}</span>
          </div>
          <div class="sub-grid">
            <div v-for="dim in subDims" :key="dim.key" class="sub-row">
              <span class="sub-label">{{ dim.label }}</span>
              <RatingStars :model-value="form[dim.key]" clearable size="md" @update:model-value="v => setSub(dim.key, v)" />
              <span class="sub-value">{{ form[dim.key] ? `${form[dim.key]} 星` : '未评分' }}</span>
            </div>
          </div>
        </section>

        <section class="form-section">
          <div class="section-heading">
            <h4>快捷标签 <span class="optional">选填，最多 10 个</span></h4>
            <span class="hint-inline">已选 {{ form.tags.length }} 个</span>
          </div>
          <div class="tag-group">
            <span class="tag-group-label">好评标签</span>
            <div class="tag-list">
              <button v-for="tag in positiveTags" :key="tag.code" type="button" class="tag-chip clickable positive"
                      :class="{ selected: form.tags.includes(tag.code) }" :aria-pressed="form.tags.includes(tag.code)"
                      :disabled="!form.tags.includes(tag.code) && form.tags.length >= 10" @click="toggleTag(tag.code)">
                {{ tag.label }}
              </button>
            </div>
          </div>
          <div class="tag-group">
            <span class="tag-group-label">待改进标签</span>
            <div class="tag-list">
              <button v-for="tag in negativeTags" :key="tag.code" type="button" class="tag-chip clickable negative"
                      :class="{ selected: form.tags.includes(tag.code) }" :aria-pressed="form.tags.includes(tag.code)"
                      :disabled="!form.tags.includes(tag.code) && form.tags.length >= 10" @click="toggleTag(tag.code)">
                {{ tag.label }}
              </button>
            </div>
          </div>
        </section>

        <section class="form-section">
          <div class="section-heading">
            <h4>文字反馈 <span class="optional">选填</span></h4>
            <span class="char-count" :class="{ near: form.comment.length > 450 }">{{ form.comment.length }} / 500</span>
          </div>
          <textarea v-model="form.comment" rows="4" maxlength="500"
                    placeholder="欢迎写下口味、分量、温度、配送体验或改进建议（最多 500 字）"></textarea>
        </section>

        <section class="anonymous-box">
          <label class="checkbox-line">
            <input v-model="form.anonymous" type="checkbox" />
            <span>匿名提交评价</span>
          </label>
          <p>勾选后，统计看板、导出文件和评价列表不会展示你的姓名与社区；仅用于食堂改进和必要的差评回访。每笔订单仅可评价一次，提交后不可修改。</p>
        </section>

        <p v-if="submitError" class="error-box">{{ submitError }}</p>

        <footer class="dialog-actions">
          <button type="button" class="plain" :disabled="submitting" @click="requestClose">取消</button>
          <button type="submit" :disabled="submitting || !form.overallScore">{{ submitting ? '提交中…' : '提交评价' }}</button>
        </footer>
      </form>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import request from '../src/api/request'
import RatingStars from '../src/components/RatingStars.vue'

const props = defineProps<{ order: any; existing?: any | null; recipeName?: string }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'submitted', review: any): void }>()

type ScoreKey = 'tasteScore' | 'portionScore' | 'freshnessScore' | 'serviceScore'
const subDims: { key: ScoreKey; label: string }[] = [
  { key: 'tasteScore', label: '口味' },
  { key: 'portionScore', label: '分量' },
  { key: 'freshnessScore', label: '温度/新鲜度' },
  { key: 'serviceScore', label: '配送/服务' }
]
const SCORE_LABELS = ['', '很不满意', '不满意', '一般', '满意', '非常满意']

const loadingOptions = ref(false)
const loadError = ref('')
const submitting = ref(false)
const submitError = ref('')
const options = ref<any>({ subScores: [], tags: [], scoreLabels: [] })
const form = reactive({
  overallScore: null as number | null,
  tasteScore: null as number | null,
  portionScore: null as number | null,
  freshnessScore: null as number | null,
  serviceScore: null as number | null,
  tags: [] as string[],
  comment: '',
  anonymous: false
})

const positiveTags = computed<any[]>(() => (options.value.tags || []).filter((t: any) => t.sentiment === 'POSITIVE'))
const negativeTags = computed<any[]>(() => (options.value.tags || []).filter((t: any) => t.sentiment === 'NEGATIVE'))
const willNegative = computed(() => Number(form.overallScore || 0) > 0 && Number(form.overallScore) <= 2)
const hasAnySub = computed(() => subDims.some(d => form[d.key]))
const lowSubHint = computed(() => !willNegative.value && subDims.some(d => form[d.key] && Number(form[d.key]) <= 2))
const orderMeta = computed(() => {
  const meal: Record<string, string> = { BREAKFAST: '早餐', LUNCH: '午餐', DINNER: '晚餐' }
  return [props.recipeName, props.order.mealDate, meal[props.order.mealType] || props.order.mealType].filter(Boolean).join(' · ')
})

function scoreLabel(score: any) {
  const labels = options.value.scoreLabels?.length ? options.value.scoreLabels : SCORE_LABELS
  return labels[Number(score)] || ''
}
function statusLabel(code: any) {
  return ({ NONE: '无需处理', PENDING: '待处理', IN_PROGRESS: '跟进中', RESOLVED: '已处理', CLOSED: '无需处理' } as Record<string, string>)[String(code)] || String(code || '—')
}
function setSub(key: ScoreKey, value: number | null) {
  form[key] = value
}
function toggleTag(code: string) {
  const idx = form.tags.indexOf(code)
  if (idx >= 0) form.tags.splice(idx, 1)
  else if (form.tags.length < 10) form.tags.push(code)
}

async function loadOptions() {
  loadError.value = ''
  loadingOptions.value = true
  try {
    const res: any = await request.get('/api/reviews/options')
    options.value = res.data || { tags: [], scoreLabels: [] }
  } catch (e: any) {
    loadError.value = e.message || '评价选项加载失败'
  } finally {
    loadingOptions.value = false
  }
}

function requestClose() {
  if (!submitting.value) emit('close')
}

async function submit() {
  submitError.value = ''
  if (!form.overallScore) { submitError.value = '请先选择总体满意度星级'; return }
  if (form.comment.length > 500) { submitError.value = '文字反馈不能超过500字'; return }
  submitting.value = true
  try {
    const payload = {
      orderId: Number(props.order.id),
      overallScore: Number(form.overallScore),
      tasteScore: form.tasteScore,
      portionScore: form.portionScore,
      freshnessScore: form.freshnessScore,
      serviceScore: form.serviceScore,
      tags: [...form.tags],
      comment: form.comment.trim(),
      anonymous: form.anonymous
    }
    const res: any = await request.post('/api/reviews', payload)
    emit('submitted', res.data)
  } catch (e: any) {
    submitError.value = e.message || '评价提交失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}

function onKey(e: KeyboardEvent) {
  if (e.key === 'Escape') requestClose()
}
onMounted(() => {
  document.addEventListener('keydown', onKey)
  if (!props.existing) loadOptions()
})
onBeforeUnmount(() => document.removeEventListener('keydown', onKey))
</script>

<style scoped>
.review-mask { position: fixed; inset: 0; background: rgba(17, 39, 61, .52); display: flex; align-items: center; justify-content: center; z-index: 1000; padding: 20px; }
.review-dialog { width: min(760px, 96vw); max-height: 94vh; overflow-y: auto; background: #fff; border-radius: 10px; padding: 22px 24px; box-shadow: 0 18px 60px rgba(10, 30, 50, .3); }
.dialog-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; border-bottom: 1px solid #e9eef3; padding-bottom: 13px; margin-bottom: 16px; }
.dialog-head h3 { margin: 0 0 5px; color: #1f4e79; font-size: 20px; }
.order-meta { margin: 0; color: #6c7f93; font-size: 13px; line-height: 1.5; }
.loading-box { padding: 38px 10px; text-align: center; color: #65798d; }
.error-box { padding: 10px 12px; border-radius: 5px; background: #fdf0ef; border: 1px solid #f2c4c0; color: #b63e32; font-size: 13px; line-height: 1.6; display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.small-btn { padding: 4px 10px; font-size: 12px; white-space: nowrap; }
.review-form { display: flex; flex-direction: column; gap: 14px; }
.form-section { border: 1px solid #e5edf3; border-radius: 7px; padding: 14px 16px; background: #fff; }
.overall-block { background: linear-gradient(135deg, #f8fbfe, #f2f9f8); border-color: #d8e7ef; }
.section-heading { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 6px; }
h4 { margin: 0; font-size: 15px; color: #214866; }
.required { color: #cf4a3e; margin-left: 2px; }
.optional { color: #8b9aab; font-size: 12px; font-weight: 400; margin-left: 4px; }
.selected-score { color: #1f6f98; font-size: 13px; font-weight: 600; }
.hint { margin: 0 0 10px; color: #788a9d; font-size: 12px; }
.hint-inline { color: #8696a8; font-size: 12px; }
.overall-input { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; color: #73879b; font-size: 12px; }
.overall-input .rating-stars { margin-right: 4px; }
.dot-sep { margin: 0 2px; }
.low-hint { margin: 0; padding: 10px 12px; border-radius: 6px; font-size: 13px; line-height: 1.65; }
.negative-hint { color: #9a5419; background: #fff6e8; border: 1px solid #f2d6aa; }
.gentle-hint { color: #49697f; background: #f0f7fb; border: 1px solid #d5e6f1; }
.sub-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 24px; margin-top: 8px; }
.sub-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.sub-label { width: 84px; flex: none; font-size: 13px; color: #344e67; }
.sub-value { color: #6f8296; font-size: 12px; min-width: 46px; }
.tag-group { display: flex; align-items: flex-start; gap: 10px; margin-top: 10px; }
.tag-group-label { flex: none; width: 84px; font-size: 12px; color: #70859a; padding-top: 5px; }
.tag-list { display: flex; flex-wrap: wrap; gap: 7px; }
.tag-chip { display: inline-flex; align-items: center; border-radius: 99px; padding: 4px 11px; font-size: 12px; line-height: 1.4; border: 1px solid #d5e2eb; background: #f4f8fb; color: #45627b; }
.tag-chip.positive { border-color: #bfe1d7; background: #f0faf6; color: #26765f; }
.tag-chip.negative { border-color: #f2d1c9; background: #fff4f1; color: #a84b3a; }
.tag-chip.clickable { cursor: pointer; padding: 4px 11px; font-weight: 400; }
.tag-chip.clickable:hover:not(:disabled) { filter: brightness(.97); }
.tag-chip.clickable.selected { background: #1f6f8f; border-color: #1f6f8f; color: #fff; box-shadow: inset 0 0 0 1px rgba(255,255,255,.16); font-weight: 600; }
.tag-chip.clickable.negative.selected { background: #b85a45; border-color: #b85a45; }
.tag-chip.clickable:disabled { opacity: .45; cursor: not-allowed; }
.char-count { font-size: 12px; color: #8a9aab; }
.char-count.near { color: #c46a2c; font-weight: 600; }
textarea { width: 100%; box-sizing: border-box; resize: vertical; border: 1px solid #cfd8e1; border-radius: 5px; padding: 9px 10px; font: 13px/1.65 "Microsoft YaHei", Arial, sans-serif; color: #2e4357; outline-color: #4d86b3; }
.anonymous-box { border-radius: 6px; background: #f6f9fb; border: 1px solid #e4ecf2; padding: 11px 14px; }
.checkbox-line { display: inline-flex; align-items: center; gap: 7px; font-size: 13px; color: #264965; font-weight: 600; cursor: pointer; }
.checkbox-line input { width: 15px; height: 15px; accent-color: #1f4e79; margin: 0; }
.anonymous-box p { margin: 6px 0 0; color: #748698; font-size: 12px; line-height: 1.65; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 9px; margin-top: 2px; }
.existing-hero { display: flex; align-items: center; justify-content: space-between; gap: 16px; flex-wrap: wrap; background: linear-gradient(135deg, #f8fbfe, #f1f9f7); border: 1px solid #d9e8ef; border-radius: 8px; padding: 16px 18px; margin-bottom: 16px; }
.hero-label { display: block; font-size: 12px; color: #75899e; margin-bottom: 7px; }
.hero-score { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.hero-score strong { font-size: 24px; color: #1d4e70; }
.hero-score span { font-size: 13px; color: #4b6b84; }
.status-pill { display: inline-flex; border-radius: 99px; padding: 5px 11px; font-size: 12px; background: #e9eff4; color: #506a80; }
.status-pill.pending { background: #fff0e2; color: #a65b16; }
.status-pill.in_progress { background: #e9f3fc; color: #246b9f; }
.status-pill.resolved { background: #e9f7f0; color: #237a5d; }
.view-block { border-top: 1px solid #edf2f6; padding: 13px 0 3px; }
.view-block h4 { margin-bottom: 9px; font-size: 14px; }
.sub-view-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 18px; }
.sub-view-item { display: flex; align-items: center; gap: 8px; font-size: 13px; color: #445f78; }
.sub-view-item > span:first-child { width: 84px; color: #6b8196; }
.sub-view-item strong { font-size: 12px; color: #365873; }
.view-block .tag-list { gap: 6px; }
.view-block .tag-chip { padding: 3px 10px; }
.feedback-box { white-space: pre-wrap; word-break: break-word; background: #f7fafc; border: 1px solid #e5edf3; border-radius: 6px; padding: 11px 12px; font-size: 13px; line-height: 1.75; color: #2e465d; }
.view-meta { display: flex; justify-content: space-between; gap: 14px; flex-wrap: wrap; color: #8192a4; font-size: 12px; padding: 4px 1px 0; }
.handled-note { margin: 3px 0 0; padding: 10px 12px; border-radius: 6px; background: #fff7eb; border: 1px solid #f1d9b4; color: #8b5b24; font-size: 13px; line-height: 1.65; }
.muted { color: #91a0af; font-size: 12px; }
@media (max-width: 640px) {
  .review-mask { padding: 8px; align-items: flex-end; }
  .review-dialog { padding: 18px 15px; max-height: 96vh; border-radius: 10px; }
  .sub-grid, .sub-view-grid { grid-template-columns: 1fr; }
  .tag-group { flex-direction: column; gap: 5px; }
  .tag-group-label { width: auto; padding-top: 0; }
  .sub-label { width: 74px; }
  .dialog-actions button { min-width: 88px; }
}
</style>
