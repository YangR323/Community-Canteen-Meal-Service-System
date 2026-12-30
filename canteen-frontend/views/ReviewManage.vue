<template>
  <div class="review-manage">
    <section class="card head-card">
      <div class="head-title">
        <div>
          <h3>满意度管理</h3>
          <p>查看居民对订单的原始评价，并对低分评价登记回访、售后与处理进度。好评无需跟进。</p>
        </div>
        <span class="privacy-note">匿名评价已隐藏居民姓名、社区与居民 ID</span>
      </div>

      <div class="summary-grid" aria-label="差评处理概况">
        <button v-for="c in summaryCards" :key="c.key" type="button" class="sum-card" :class="[c.tone, { active: c.active }]"
                :title="`点击筛选：${c.label}`" @click="applyQuick(c.key)">
          <span class="sum-label">{{ c.label }}</span>
          <strong>{{ c.value }}</strong>
          <small>{{ c.hint }}</small>
        </button>
      </div>

      <form class="filter-panel" @submit.prevent="search">
        <div class="filter-field"><label for="rv-start">评价日期 · 开始</label><input id="rv-start" v-model="filters.startDate" type="date" /></div>
        <div class="filter-field"><label for="rv-end">评价日期 · 结束</label><input id="rv-end" v-model="filters.endDate" type="date" /></div>
        <div class="filter-field">
          <label for="rv-status">处理状态</label>
          <select id="rv-status" v-model="filters.handlingStatus">
            <option value="">全部状态</option>
            <option v-for="s in options.handlingStatuses" :key="s.code" :value="s.code">{{ s.label }}</option>
          </select>
        </div>
        <div class="filter-field">
          <label for="rv-score">总体评分</label>
          <select id="rv-score" v-model="filters.score">
            <option value="">全部评分</option>
            <option v-for="n in [5, 4, 3, 2, 1]" :key="n" :value="String(n)">{{ n }} 星</option>
          </select>
        </div>
        <div class="filter-field">
          <label for="rv-anon">评价身份</label>
          <select id="rv-anon" v-model="filters.anonymous">
            <option value="">全部（实名+匿名）</option>
            <option value="true">仅匿名评价</option>
            <option value="false">仅实名评价</option>
          </select>
        </div>
        <div class="filter-field">
          <label for="rv-tag">快捷标签</label>
          <select id="rv-tag" v-model="filters.tag">
            <option value="">全部标签</option>
            <optgroup label="好评标签">
              <option v-for="t in positiveTags" :key="t.code" :value="t.code">{{ t.label }}</option>
            </optgroup>
            <optgroup label="待改进标签">
              <option v-for="t in negativeTags" :key="t.code" :value="t.code">{{ t.label }}</option>
            </optgroup>
          </select>
        </div>
        <div class="filter-field keyword-field">
          <label for="rv-keyword">关键字</label>
          <input id="rv-keyword" v-model="filters.keyword" placeholder="订单号 / 居民 / 评价内容" @keyup.enter="search" />
        </div>
        <label class="check-field"><input v-model="filters.negativeOnly" type="checkbox" /><span>只看差评（1–2 星）</span></label>
        <div class="filter-actions">
          <button type="submit" :disabled="loading">查询</button>
          <button type="button" class="plain" :disabled="loading" @click="resetFilters">重置筛选</button>
          <button type="button" class="plain" :disabled="loading" @click="refresh">刷新</button>
        </div>
      </form>
    </section>

    <p v-if="error" class="error-banner">{{ error }}</p>
    <p v-if="message" class="success-banner">{{ message }}</p>

    <!-- [AI-FEATURE-BEGIN] 只读的AI评价文本辅助分析，不改评价/差评状态，不自动回访。 -->
    <AiReviewAssist v-if="aiEnabled" :reviews="rows" />
    <!-- [AI-FEATURE-END] -->

    <section class="card list-card">
      <div class="list-head">
        <div><h4>评价列表</h4><p>共 {{ total }} 条符合条件的评价<span v-if="hasFilter">（已应用筛选）</span></p></div>
      </div>

      <div class="table-wrap">
        <table class="review-table">
          <thead>
            <tr>
              <th>评价时间</th><th>订单号</th><th>居民展示</th><th>社区</th><th>总体评分</th>
              <th>快捷标签</th><th>文字反馈</th><th>处理状态</th><th>操作</th>
            </tr>
          </thead>
          <tbody>
            <template v-for="r in rows" :key="r.id">
              <tr :class="{ 'negative-row': r.negative }">
                <td class="time-cell">{{ r.createdAt }}</td>
                <td><span class="order-no">{{ r.orderNo || '—' }}</span></td>
                <td>
                  <strong>{{ r.residentDisplay }}</strong>
                  <span v-if="r.anonymous" class="anon-chip">匿名</span>
                </td>
                <td>{{ r.orgName || '—' }}</td>
                <td>
                  <div class="score-cell">
                    <RatingStars :model-value="r.overallScore" readonly size="sm" />
                    <span>{{ r.overallScore }} 星</span>
                  </div>
                </td>
                <td>
                  <div v-if="r.tags && r.tags.length" class="tag-list">
                    <span v-for="t in r.tags" :key="t.code" class="tag-chip" :class="t.sentiment === 'NEGATIVE' ? 'negative' : 'positive'">{{ t.label }}</span>
                  </div>
                  <span v-else class="muted">—</span>
                </td>
                <td class="feedback-cell" :title="r.comment || '未填写文字反馈'">{{ r.comment || '未填写文字' }}</td>
                <td><span class="status-pill" :class="statusClass(r.handlingStatus)">{{ r.handlingStatusLabel || statusText(r.handlingStatus) }}</span></td>
                <td class="action-cell">
                  <button type="button" class="plain small-action" @click="toggleDetail(r)">{{ expandedId === r.id ? '收起' : (r.negative ? '跟进处理' : '查看详情') }}</button>
                </td>
              </tr>
              <tr v-if="expandedId === r.id" class="detail-row">
                <td colspan="9">
                  <div class="detail-panel">
                    <div class="detail-overview">
                      <div class="original-review">
                        <div class="detail-title"><h5>原始评价</h5><span class="immutable-chip">{{ r.anonymous ? '匿名评价 · 不展示真实身份' : '实名评价' }} · 原始内容不可修改</span></div>
                        <div class="score-breakdown">
                          <div class="overall-detail">
                            <span class="detail-label">总体</span>
                            <RatingStars :model-value="r.overallScore" readonly size="md" />
                            <strong>{{ r.overallScore }} 星</strong>
                          </div>
                          <div v-for="s in subScoreItems(r)" :key="s.label" class="sub-detail">
                            <span class="detail-label">{{ s.label }}</span>
                            <template v-if="s.value"><RatingStars :model-value="s.value" readonly size="sm" /><span>{{ s.value }} 星</span></template>
                            <span v-else class="muted">未评分</span>
                          </div>
                        </div>
                        <div v-if="r.tags && r.tags.length" class="tag-list detail-tags">
                          <span v-for="t in r.tags" :key="t.code" class="tag-chip" :class="t.sentiment === 'NEGATIVE' ? 'negative' : 'positive'">{{ t.label }}</span>
                        </div>
                        <div class="comment-box"><span>文字反馈</span><p>{{ r.comment || '居民未填写文字反馈' }}</p></div>
                        <p class="review-meta">评价时间：{{ r.createdAt }}　·　居民展示：{{ r.residentDisplay }}<template v-if="!r.anonymous && r.orgName">　·　社区：{{ r.orgName }}</template></p>
                      </div>

                      <div class="followup-history">
                        <div class="detail-title"><h5>回访 / 售后记录</h5><span class="record-count">{{ (r.followups || []).length }} 条</span></div>
                        <div v-if="r.followups && r.followups.length" class="timeline">
                          <div v-for="f in r.followups" :key="f.id" class="timeline-item">
                            <div class="timeline-head">
                              <span class="status-pill" :class="statusClass(f.handlingStatus)">{{ f.handlingStatusLabel }}</span>
                              <strong>{{ f.followUpTypeLabel || '其他' }}</strong>
                              <time>{{ f.createdAt }}</time>
                            </div>
                            <p>{{ f.note }}</p>
                            <small>登记人：{{ f.handlerName || '—' }}</small>
                          </div>
                        </div>
                        <p v-else class="empty-history">{{ r.negative ? '暂无处理记录，请在下方登记首次回访或售后进展。' : '该评价不是差评，无需回访处理。' }}</p>
                      </div>
                    </div>

                    <form v-if="r.negative" class="followup-form" @submit.prevent="submitFollowup(r)">
                      <h5>{{ canAppendOnly(r) ? '追加处理说明' : '登记本次处理' }}</h5>
                      <p class="followup-hint">只更新处理状态并追加记录，不会修改居民的原始评分、标签或文字；每次处理都会记录操作人和时间。</p>
                      <div class="followup-fields">
                        <div class="form-field">
                          <label :for="`fu-status-${r.id}`">处理状态</label>
                          <select :id="`fu-status-${r.id}`" v-model="followForm.handlingStatus">
                            <option v-for="s in statusOptions(r)" :key="s.code" :value="s.code">{{ s.label }}</option>
                          </select>
                        </div>
                        <div class="form-field">
                          <label :for="`fu-type-${r.id}`">处理方式</label>
                          <select :id="`fu-type-${r.id}`" v-model="followForm.followUpType">
                            <option v-for="t in options.followUpTypes" :key="t.code" :value="t.code">{{ t.label }}</option>
                          </select>
                        </div>
                        <div class="form-field note-field">
                          <label :for="`fu-note-${r.id}`">处理说明 <span>*</span></label>
                          <textarea :id="`fu-note-${r.id}`" v-model="followForm.note" rows="3" maxlength="500"
                                    placeholder="请填写沟通情况、售后措施或处理结论（必填，最多 500 字）"></textarea>
                        </div>
                      </div>
                      <div class="form-footer">
                        <span class="note-count" :class="{ near: followForm.note.length > 450 }">{{ followForm.note.length }} / 500</span>
                        <p v-if="followError" class="follow-error">{{ followError }}</p>
                        <button type="submit" :disabled="followSubmitting || !followForm.note.trim()">
                          {{ followSubmitting ? '保存中…' : '保存处理记录' }}
                        </button>
                      </div>
                    </form>
                    <p v-else class="positive-note">好评评价仅作查看与统计，无需回访处理。</p>
                  </div>
                </td>
              </tr>
            </template>
            <tr v-if="loading"><td colspan="9" class="empty-cell">正在加载评价记录…</td></tr>
            <tr v-else-if="!rows.length"><td colspan="9" class="empty-cell">{{ hasFilter ? '没有符合当前筛选条件的评价记录，请尝试调整条件。' : '暂无居民评价记录。' }}</td></tr>
          </tbody>
        </table>
      </div>

      <footer v-if="total > 0" class="pager">
        <span>第 {{ page }} / {{ totalPages }} 页　·　每页 {{ size }} 条　·　共 {{ total }} 条</span>
        <div>
          <button type="button" class="plain small-action" :disabled="page <= 1 || loading" @click="goPage(page - 1)">上一页</button>
          <button type="button" class="plain small-action" :disabled="page >= totalPages || loading" @click="goPage(page + 1)">下一页</button>
        </div>
      </footer>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import request from '../src/api/request'
import RatingStars from '../src/components/RatingStars.vue'
// [AI-FEATURE-BEGIN]
import { auth } from '../src/auth'
import AiReviewAssist from '../src/components/AiReviewAssist.vue'
// [AI-FEATURE-END]

const route = useRoute()
// [AI-FEATURE-BEGIN]
const aiEnabled = computed(() => auth.user?.aiEnabled === true)
// [AI-FEATURE-END]

const options = ref<any>({
  tags: [],
  handlingStatuses: [
    { code: 'PENDING', label: '待处理' }, { code: 'IN_PROGRESS', label: '跟进中' },
    { code: 'RESOLVED', label: '已处理' }, { code: 'CLOSED', label: '无需处理' }
  ],
  followUpTypes: [
    { code: 'PHONE', label: '电话回访' }, { code: 'AFTER_SALES', label: '售后处理' },
    { code: 'ON_SITE', label: '现场沟通' }, { code: 'OTHER', label: '其他' }
  ]
})
const rows = ref<any[]>([])
const total = ref(0)
const page = ref(1)
const size = 10
const loading = ref(false)
const error = ref('')
const message = ref('')
const counts = ref<any>({ negative: 0, pending: 0, inProgress: 0, resolved: 0, closed: 0 })
const expandedId = ref<number | null>(null)
const followSubmitting = ref(false)
const followError = ref('')
const followForm = reactive({ handlingStatus: 'IN_PROGRESS', followUpType: 'PHONE', note: '' })
const filters = reactive({
  startDate: '', endDate: '', handlingStatus: '', score: '', anonymous: '', tag: '', keyword: '', negativeOnly: false
})

const positiveTags = computed<any[]>(() => (options.value.tags || []).filter((t: any) => t.sentiment === 'POSITIVE'))
const negativeTags = computed<any[]>(() => (options.value.tags || []).filter((t: any) => t.sentiment === 'NEGATIVE'))
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / size)))
const hasFilter = computed(() => Boolean(filters.startDate || filters.endDate || filters.handlingStatus || filters.score ||
  filters.anonymous !== '' || filters.tag || filters.keyword.trim() || filters.negativeOnly))

const summaryCards = computed(() => [
  { key: 'negative', label: '差评总数', value: counts.value.negative || 0, hint: '总体 1–2 星', tone: 'danger', active: filters.negativeOnly && !filters.handlingStatus },
  { key: 'pending', label: '待处理', value: counts.value.pending || 0, hint: '等待管理员联系或核实', tone: 'warning', active: filters.negativeOnly && filters.handlingStatus === 'PENDING' },
  { key: 'inProgress', label: '跟进中', value: counts.value.inProgress || 0, hint: '已登记回访，尚未结案', tone: 'info', active: filters.negativeOnly && filters.handlingStatus === 'IN_PROGRESS' },
  { key: 'resolved', label: '已处理', value: counts.value.resolved || 0, hint: '已完成回访或售后处理', tone: 'success', active: filters.negativeOnly && filters.handlingStatus === 'RESOLVED' },
  { key: 'closed', label: '无需处理', value: counts.value.closed || 0, hint: '已登记结论，无需继续跟进', tone: 'neutral', active: filters.negativeOnly && filters.handlingStatus === 'CLOSED' }
])

function statusText(code: string) {
  return ({ NONE: '无需处理', PENDING: '待处理', IN_PROGRESS: '跟进中', RESOLVED: '已处理', CLOSED: '无需处理' } as Record<string, string>)[code] || code || '—'
}
function statusClass(code: string) {
  return ({ NONE: 'neutral', PENDING: 'pending', IN_PROGRESS: 'progress', RESOLVED: 'resolved', CLOSED: 'closed' } as Record<string, string>)[code] || 'neutral'
}
function canAppendOnly(r: any) {
  return ['RESOLVED', 'CLOSED'].includes(r.handlingStatus)
}
function statusOptions(r: any) {
  const all = (options.value.handlingStatuses || []).filter((s: any) => ['IN_PROGRESS', 'RESOLVED', 'CLOSED'].includes(s.code))
  return ['RESOLVED', 'CLOSED'].includes(r.handlingStatus) ? all.filter((s: any) => s.code === r.handlingStatus) : all
}
function subScoreItems(r: any) {
  return [
    { label: '口味', value: r.tasteScore }, { label: '分量', value: r.portionScore },
    { label: '温度/新鲜度', value: r.freshnessScore }, { label: '配送/服务', value: r.serviceScore }
  ]
}

async function loadOptions() {
  try {
    const res: any = await request.get('/api/reviews/options')
    const data = res.data || {}
    options.value = {
      tags: data.tags || [],
      handlingStatuses: data.handlingStatuses || options.value.handlingStatuses,
      followUpTypes: data.followUpTypes || options.value.followUpTypes
    }
  } catch (e: any) {
    error.value = e.message || '评价筛选项加载失败'
  }
}

function buildParams() {
  const params: Record<string, any> = { page: page.value, size }
  if (filters.startDate) params.startDate = filters.startDate
  if (filters.endDate) params.endDate = filters.endDate
  if (filters.handlingStatus) params.handlingStatus = filters.handlingStatus
  if (filters.score) params.score = Number(filters.score)
  if (filters.anonymous !== '') params.anonymous = filters.anonymous
  if (filters.tag) params.tag = filters.tag
  if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
  if (filters.negativeOnly) params.negativeOnly = true
  return params
}

async function load() {
  error.value = ''
  if (filters.startDate && filters.endDate && filters.startDate > filters.endDate) {
    error.value = '评价开始日期不能晚于结束日期'
    return
  }
  loading.value = true
  try {
    const res: any = await request.get('/api/reviews', { params: buildParams() })
    const data = res.data || {}
    rows.value = data.items || []
    total.value = Number(data.total || 0)
    counts.value = data.counts || counts.value
    if (!rows.value.length && total.value > 0 && page.value > 1) {
      page.value = Math.max(1, Math.ceil(total.value / size))
      loading.value = false
      return load()
    }
  } catch (e: any) {
    error.value = e.message || '评价列表加载失败'
  } finally {
    loading.value = false
  }
}

function search() {
  message.value = ''
  expandedId.value = null
  page.value = 1
  load()
}
function resetFilters() {
  Object.assign(filters, { startDate: '', endDate: '', handlingStatus: '', score: '', anonymous: '', tag: '', keyword: '', negativeOnly: false })
  search()
}
function refresh() {
  message.value = ''
  load()
}
function goPage(p: number) {
  if (p < 1 || p > totalPages.value) return
  page.value = p
  expandedId.value = null
  load()
}
function applyQuick(key: string) {
  message.value = ''
  expandedId.value = null
  filters.negativeOnly = true
  filters.handlingStatus = ({ negative: '', pending: 'PENDING', inProgress: 'IN_PROGRESS', resolved: 'RESOLVED', closed: 'CLOSED' } as Record<string, string>)[key] || ''
  search()
}

function toggleDetail(r: any) {
  message.value = ''
  followError.value = ''
  if (expandedId.value === r.id) { expandedId.value = null; return }
  expandedId.value = r.id
  const allowed = statusOptions(r).map((s: any) => s.code)
  followForm.handlingStatus = allowed.includes(r.handlingStatus) ? r.handlingStatus : (allowed[0] || 'IN_PROGRESS')
  followForm.followUpType = r.handlingStatus === 'CLOSED' ? 'OTHER' : 'PHONE'
  followForm.note = ''
}

async function submitFollowup(r: any) {
  followError.value = ''
  message.value = ''
  const note = followForm.note.trim()
  if (!note) { followError.value = '请填写处理说明'; return }
  if (note.length > 500) { followError.value = '处理说明不能超过 500 字'; return }
  followSubmitting.value = true
  try {
    const res: any = await request.post(`/api/reviews/${r.id}/followup`, {
      handlingStatus: followForm.handlingStatus,
      followUpType: followForm.followUpType,
      note
    })
    message.value = `评价 #${r.id} 已更新为「${res.data?.handlingStatusLabel || statusText(followForm.handlingStatus)}」，处理记录已保存。`
    expandedId.value = null
    await load()
  } catch (e: any) {
    followError.value = e.message || '处理记录保存失败'
  } finally {
    followSubmitting.value = false
  }
}

async function focusReviewFromQuery() {
  const raw = Array.isArray(route.query.reviewId) ? route.query.reviewId[0] : route.query.reviewId
  const id = Number(raw)
  if (!id) return
  try {
    const res: any = await request.get(`/api/reviews/${id}`)
    const detail = res.data
    if (detail?.orderNo) {
      filters.keyword = String(detail.orderNo)
      page.value = 1
      await load()
    }
    const row = rows.value.find((r: any) => Number(r.id) === id)
    if (row) toggleDetail(row)
    else if (!error.value) message.value = `评价 #${id} 未出现在当前列表中，请清除筛选后重试。`
  } catch (e: any) {
    error.value = e.message || '无法定位要查看的评价'
  }
}

onMounted(async () => {
  await loadOptions()
  await load()
  await focusReviewFromQuery()
})
</script>

<style scoped>
.review-manage { display: flex; flex-direction: column; gap: 16px; max-width: 1600px; margin: 0 auto; }
h3 { margin: 0 0 6px; color: #1f4e79; font-size: 21px; }
h4 { margin: 0; color: #24425c; font-size: 17px; }
h5 { margin: 0; color: #284d69; font-size: 15px; }
p { margin: 0; }
.head-card { padding: 18px 20px 16px; }
.head-title { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; flex-wrap: wrap; }
.head-title p, .list-head p { color: #728096; font-size: 13px; line-height: 1.6; }
.privacy-note { background: #eef6fa; color: #3e6a84; border-radius: 4px; padding: 5px 9px; font-size: 12px; white-space: nowrap; }
.summary-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; margin: 16px 0 15px; }
.sum-card { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; text-align: left; border: 1px solid #e3ebf1; border-left: 3px solid #7f9db3; border-radius: 6px; background: #f9fbfd; color: #38536a; padding: 10px 13px; }
.sum-card:hover { background: #f0f6fa; }
.sum-card.active { background: #eaf4fa; border-color: #85b4d1; box-shadow: 0 0 0 1px #85b4d1 inset; }
.sum-label { font-size: 12px; color: #627b91; }
.sum-card strong { font-size: 24px; line-height: 1.2; color: #254b67; }
.sum-card small { font-size: 11px; color: #8394a5; }
.sum-card.danger { border-left-color: #c95a4d; }
.sum-card.danger strong { color: #b34a3f; }
.sum-card.warning { border-left-color: #d69239; }
.sum-card.info { border-left-color: #3f81bd; }
.sum-card.success { border-left-color: #2f9e79; }
.sum-card.neutral { border-left-color: #9baab8; }
.filter-panel { display: flex; align-items: flex-end; flex-wrap: wrap; gap: 10px 12px; padding-top: 14px; border-top: 1px solid #edf1f5; }
.filter-field { display: flex; flex-direction: column; gap: 5px; font-size: 12px; color: #65778d; }
.filter-field input, .filter-field select, .form-field select, .form-field textarea { font-family: inherit; font-size: 13px; color: #2d4054; border: 1px solid #cbd5df; border-radius: 4px; padding: 7px 9px; min-height: 34px; background: #fff; }
.filter-field select { min-width: 130px; }
.filter-field input[type="date"] { min-width: 138px; }
.keyword-field { flex: 1; min-width: 185px; }
.keyword-field input { width: 100%; box-sizing: border-box; }
.check-field { display: inline-flex; align-items: center; gap: 6px; min-height: 34px; color: #536d83; font-size: 13px; cursor: pointer; white-space: nowrap; }
.check-field input { accent-color: #1f4e79; margin: 0; }
.filter-actions { display: flex; align-items: center; gap: 7px; margin-left: auto; }
.filter-actions button { min-height: 34px; white-space: nowrap; }
button:disabled { opacity: .55; cursor: not-allowed; }
.error-banner, .success-banner { padding: 10px 13px; border-radius: 5px; font-size: 13px; line-height: 1.6; }
.error-banner { color: #b63e32; background: #fff3f2; border: 1px solid #f3c4c0; }
.success-banner { color: #216e57; background: #ecf9f3; border: 1px solid #bde3d3; }
.list-card { padding: 16px 18px 12px; }
.list-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 10px; }
.table-wrap { width: 100%; overflow-x: auto; }
.review-table { min-width: 1080px; font-size: 13px; }
.review-table th { text-align: left; background: #f2f6fa; color: #536c85; font-weight: 600; font-size: 12px; padding: 9px 10px; white-space: nowrap; border-bottom: 1px solid #e2eaf1; }
.review-table td { border: 0; border-bottom: 1px solid #edf1f5; padding: 10px; color: #30475e; vertical-align: middle; }
.review-table tbody tr.negative-row td { background: #fffaf7; }
.review-table tbody tr:hover > td { background: #f7fbfd; }
.time-cell { white-space: nowrap; color: #61778d; font-size: 12px; }
.order-no { font-family: Consolas, "Courier New", monospace; font-size: 12px; color: #2e5e7e; white-space: nowrap; }
.anon-chip { display: inline-block; margin-left: 5px; color: #297680; background: #e8f6f5; border: 1px solid #bee5e0; font-size: 11px; padding: 1px 5px; border-radius: 4px; }
.score-cell { display: flex; align-items: center; gap: 5px; white-space: nowrap; color: #435e76; font-size: 12px; }
.tag-list { display: flex; flex-wrap: wrap; gap: 5px; max-width: 250px; }
.tag-chip { display: inline-flex; align-items: center; border-radius: 99px; padding: 2px 8px; font-size: 11px; line-height: 1.5; border: 1px solid #d5e2eb; background: #f4f8fb; color: #45627b; white-space: nowrap; }
.tag-chip.positive { border-color: #bfe1d7; background: #f0faf6; color: #26765f; }
.tag-chip.negative { border-color: #f2d1c9; background: #fff4f1; color: #a84b3a; }
.feedback-cell { max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #4a6278; }
.status-pill { display: inline-flex; border-radius: 99px; padding: 3px 9px; font-size: 12px; background: #e9eff4; color: #506a80; white-space: nowrap; }
.status-pill.pending { background: #fff0e2; color: #a65b16; }
.status-pill.progress { background: #e9f3fc; color: #246b9f; }
.status-pill.resolved { background: #e9f7f0; color: #237a5d; }
.status-pill.neutral, .status-pill.closed { background: #eef1f4; color: #697b8d; }
.action-cell { white-space: nowrap; }
.small-action { padding: 5px 9px; font-size: 12px; white-space: nowrap; }
.empty-cell { text-align: center; padding: 32px 12px !important; color: #8798a9 !important; }
.detail-row > td { padding: 0 !important; background: #f5f9fc !important; border-bottom: 1px solid #dbe7ef; }
.detail-panel { padding: 16px 18px 17px; display: flex; flex-direction: column; gap: 13px; }
.detail-overview { display: grid; grid-template-columns: minmax(0, 1.12fr) minmax(0, 1fr); gap: 22px; }
.original-review, .followup-history { min-width: 0; }
.detail-title { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; flex-wrap: wrap; margin-bottom: 9px; }
.immutable-chip { font-size: 11px; color: #697f93; background: #edf3f7; border-radius: 4px; padding: 2px 6px; }
.record-count { color: #7c8fa1; font-size: 12px; }
.score-breakdown { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 15px; margin-bottom: 10px; }
.overall-detail, .sub-detail { display: flex; align-items: center; gap: 6px; color: #3d586f; font-size: 12px; }
.overall-detail strong { color: #1e5274; }
.detail-label { width: 78px; flex: none; color: #6b8196; }
.detail-tags { max-width: none; margin-bottom: 10px; }
.comment-box { background: #fff; border: 1px solid #e0eaf2; border-radius: 6px; padding: 10px 12px; }
.comment-box > span { font-size: 11px; color: #7a8fa3; }
.comment-box p { margin-top: 4px; white-space: pre-wrap; word-break: break-word; font-size: 13px; line-height: 1.7; color: #2e465d; }
.review-meta { margin-top: 8px; color: #8192a4; font-size: 12px; line-height: 1.6; }
.timeline { display: flex; flex-direction: column; gap: 8px; max-height: 280px; overflow-y: auto; padding-right: 3px; }
.timeline-item { border: 1px solid #dde9f1; border-left: 3px solid #6da1c4; border-radius: 5px; background: #fff; padding: 9px 11px; }
.timeline-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; color: #4d677d; font-size: 12px; }
.timeline-head strong { font-weight: 600; color: #365b77; }
.timeline-head time { margin-left: auto; color: #8a9bac; font-size: 11px; }
.timeline-item p { margin: 6px 0 4px; white-space: pre-wrap; word-break: break-word; font-size: 13px; color: #304a61; line-height: 1.65; }
.timeline-item small { color: #8999a9; font-size: 11px; }
.empty-history { background: #fff; border: 1px dashed #cfdce6; border-radius: 6px; padding: 18px 12px; color: #8394a6; font-size: 12px; line-height: 1.6; }
.followup-form { border-top: 1px solid #dbe7ef; padding-top: 12px; }
.followup-form h5 { margin-bottom: 4px; }
.followup-hint { color: #74879a; font-size: 12px; line-height: 1.55; margin-bottom: 9px; }
.followup-fields { display: grid; grid-template-columns: 160px 170px minmax(0, 1fr); gap: 10px; align-items: end; }
.form-field { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: #65798d; min-width: 0; }
.form-field label span { color: #c14e45; }
.form-field textarea { resize: vertical; line-height: 1.55; font-family: inherit; }
.form-field select { font-family: inherit; }
.form-footer { display: flex; align-items: center; justify-content: flex-end; gap: 10px; flex-wrap: wrap; margin-top: 8px; }
.note-count { font-size: 12px; color: #8a9bac; }
.note-count.near { color: #c46a2c; font-weight: 600; }
.follow-error { color: #b63e32; font-size: 12px; margin-right: auto; }
.positive-note { background: #f0faf6; border: 1px solid #c7e8da; border-radius: 5px; padding: 9px 11px; font-size: 12px; color: #397760; }
.pager { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; padding-top: 12px; color: #75899d; font-size: 12px; }
.pager > div { display: flex; gap: 7px; }
.muted { color: #91a0af; font-size: 12px; }
@media (max-width: 1100px) {
  .summary-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .detail-overview { grid-template-columns: 1fr; }
  .followup-fields { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .note-field { grid-column: 1 / -1; }
}
@media (max-width: 680px) {
  .head-card, .list-card { padding: 14px; }
  .summary-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .filter-actions { margin-left: 0; }
  .score-breakdown { grid-template-columns: 1fr; }
  .followup-fields { grid-template-columns: 1fr; }
}
</style>
