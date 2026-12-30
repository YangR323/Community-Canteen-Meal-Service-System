<!-- [AI-FEATURE-BEGIN] AI先按健康标签给候选；人工逐项勾选后，只为选中的候选生成待确认食谱。 -->
<template>
  <details class="ai-assist">
    <summary>AI辅助 · 按健康标签生成食谱<span class="ai-summary-tag">合成模型 · 先看候选再人工确认</span></summary>
    <div class="ai-body">
      <div class="ai-banner"><strong>说明：</strong>排序模型使用合成偏好标签训练，仅作流程演示。系统按每个启用健康标签的硬规则过滤并由模型排第一的合规组合作为候选；<b>获取候选不会写数据库</b>。请逐项勾选，点击确认后只为所选项生成“待确认”食谱，仍需人工确认与发布。</div>
      <div class="ai-scope-row">
        <span>生成范围：<b>{{ date || '未选择生成日期' }}</b> · <b>{{ mealLabel }}</b> · 当前 <b>{{ activeTags.length }}</b> 个启用健康标签</span>
        <label class="ai-field">每份最多菜品数
          <input v-model.number="maxDishes" type="number" min="3" max="4" aria-label="AI配餐最多菜品数" />
        </label>
        <button type="button" :disabled="loading || !activeTags.length || !date" @click="loadCandidates">{{ loadingAction === 'candidates' ? '获取候选中…' : '获取 AI 候选' }}</button>
      </div>
      <p v-if="error" class="ai-error">{{ error }}</p>
      <p v-if="message" class="ai-success">{{ message }}</p>
      <p v-if="!date && !result" class="ai-hint">请先在上方选择生成日期和餐次，再获取 AI 候选。</p>
      <p v-else-if="!result && !error" class="ai-hint">点击“获取 AI 候选”，将为每个启用健康标签展示一份 AI 排名第一的合规搭配，由你决定生成哪些。</p>

      <template v-if="result">
        <p class="ai-meta">已检查 <b>{{ result.count }}</b> 个启用健康标签，其中 <b>{{ result.availableCount ?? availableIds.length }}</b> 个有合规 AI 候选<template v-if="result.unavailableCount">，<b>{{ result.unavailableCount }}</b> 个在当前阈值下没有合法的 3/4 菜组合</template>；同日期、同餐次已有食谱或没有合规候选的标签不可选。获取候选阶段<b>未写入任何食谱</b>。</p>
        <div v-if="result.metrics" class="ai-metrics">
          <div class="ai-metric model"><span>模型排序 · 合成评估集</span><b>P@{{ result.metrics?.model?.k || 10 }} {{ pct(result.metrics?.model?.precisionAtK) }} · R@{{ result.metrics?.model?.k || 10 }} {{ pct(result.metrics?.model?.recallAtK) }}</b></div>
          <div class="ai-metric"><span>规则基线排序</span><b>P@{{ result.metrics?.ruleBaseline?.k || 10 }} {{ pct(result.metrics?.ruleBaseline?.precisionAtK) }} · R@{{ result.metrics?.ruleBaseline?.k || 10 }} {{ pct(result.metrics?.ruleBaseline?.recallAtK) }}</b></div>
          <div class="ai-metric"><span>模型 F1@{{ result.metrics?.model?.k || 10 }} / 规则 F1@{{ result.metrics?.model?.k || 10 }}</span><b>{{ pct(result.metrics?.model?.f1AtK) }} / {{ pct(result.metrics?.ruleBaseline?.f1AtK) }}</b></div>
        </div>
        <p class="ai-hint"><b>排序口径：</b>{{ result.hardRule }} 规则基线按热量贴近目标优先排序；指标仅反映合成数据上的排序一致性。</p>
        <div class="ai-select-bar">
          <label><input type="checkbox" aria-label="全选可生成的AI候选" :checked="allAvailableSelected" :disabled="!availableIds.length" @change="toggleAllAvailable" />全选可生成（{{ availableIds.length }}）</label>
          <button type="button" class="plain" :disabled="!selectedTagIds.length" @click="clearSelection">清空选择</button>
          <span>已选 <b>{{ selectedTagIds.length }}</b> 项<template v-if="generatedTags.length"> · 本次已生成 <b>{{ generatedTags.length }}</b> 项</template></span>
        </div>
        <div class="ai-rank-list">
          <article v-for="(item, idx) in result.candidates || []" :key="item.tagId" class="ai-rank-card ai-candidate-card" :class="{ selected: selectedTagIds.includes(Number(item.tagId)), blocked: !!candidateBlockReason(item) }">
            <div class="ai-candidate-check">
              <input type="checkbox" :value="Number(item.tagId)" v-model="selectedTagIds" :disabled="!!candidateBlockReason(item)" :aria-label="`选择${item.tagName}候选`" />
            </div>
            <div class="ai-candidate-main">
              <div class="ai-rank-head">
                <span class="ai-rank-no">{{ idx + 1 }}</span>
                <strong>{{ item.tagName }}</strong><span class="ai-tag-code">{{ item.tagCode }}</span>
                <span class="ai-candidate-state" :class="candidateBlockReason(item) ? 'blocked' : 'ready'">{{ candidateState(item) }}</span>
                <span v-if="item.recommendation" class="ai-rank-score">AI排序分 {{ Number(item.recommendation?.score || 0).toFixed(3) }}</span>
              </div>
              <template v-if="item.recommendation">
                <div class="ai-candidate-dishes"><b>{{ (item.recommendation?.dishNames || []).join('、') }}</b></div>
                <div class="ai-facts">
                  <b>营养与成本：</b>{{ item.recommendation?.nutrition?.kcal }} kcal · {{ item.recommendation?.nutrition?.cost }} 元 · 蛋白 {{ item.recommendation?.nutrition?.protein }}g · 脂肪 {{ item.recommendation?.nutrition?.fat }}g · 碳水 {{ item.recommendation?.nutrition?.carb }}g · 钠 {{ item.recommendation?.nutrition?.sodium }}mg · 纤维 {{ item.recommendation?.nutrition?.fiber }}g
                </div>
                <ul class="ai-reasons">
                  <li v-for="(reason, ridx) in item.recommendation?.reasons || []" :key="ridx">{{ reason }}</li>
                </ul>
                <div class="ai-tag-list">
                  <span v-for="f in item.recommendation?.positiveModelFactors || []" :key="f.feature" class="ai-chip positive">模型正向：{{ f.label }} +{{ f.contribution }}</span>
                  <span v-if="item.recommendation?.mainConcern" class="ai-chip negative">需人工关注：{{ item.recommendation.mainConcern.label }} {{ item.recommendation.mainConcern.contribution }}</span>
                </div>
              </template>
              <div v-else class="ai-unavailable">{{ item.unavailableReason || '当前阈值下没有满足全部硬规则的3或4菜组合，无法生成AI候选。' }}</div>
            </div>
          </article>
        </div>
        <div class="ai-generate-bar">
          <span>将只为已勾选的 <b>{{ selectedTagIds.length }}</b> 个健康标签生成待确认食谱，不自动确认或发布。</span>
          <button type="button" :disabled="loading || !selectedTagIds.length" @click="generateSelected">{{ loadingAction === 'generate' ? '生成中…' : `确认生成所选 ${selectedTagIds.length} 个菜谱` }}</button>
        </div>
        <p class="ai-hint"><b>人工选择：</b>默认勾选当前尚可生成的候选，可逐项取消或清空；已被占用的健康标签不会自动被替换，请改选日期/餐次，或删除原食谱后重新获取候选。生成时后端再次校验硬规则，任一份失败则整批回滚。</p>
        <p class="ai-disclaimer">{{ result.explanation }} {{ result.disclaimer }}</p>
      </template>
    </div>
  </details>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import request from '../api/request'

const props = defineProps<{ tags: any[]; date?: string; mealType?: string; defaultMaxDishes?: number }>()
const emit = defineEmits<{ (e: 'generated', result: any): void }>()

const activeTags = computed(() => (props.tags || []).filter((t: any) => t.status === undefined || Number(t.status) === 1))
const activeTagKey = computed(() => activeTags.value.map((t: any) => Number(t.id)).sort((a: number, b: number) => a - b).join(','))
const activeTagIds = computed(() => new Set(activeTags.value.map((t: any) => Number(t.id))))
const maxDishes = ref([3, 4].includes(Number(props.defaultMaxDishes)) ? Number(props.defaultMaxDishes) : 4)
const loading = ref(false)
const loadingAction = ref<'' | 'candidates' | 'generate'>('')
const error = ref('')
const message = ref('')
const result = ref<any>(null)
const selectedTagIds = ref<number[]>([])
const generatedMap = ref<Record<number, any>>({})

const mealLabel = computed(() => ({ BREAKFAST: '早餐', LUNCH: '午餐', DINNER: '晚餐' } as Record<string, string>)[String(props.mealType || 'LUNCH')] || '午餐')
const availableIds = computed<number[]>(() => (result.value?.candidates || [])
  .filter((c: any) => c.recommendation && !c.existing && !generatedMap.value[Number(c.tagId)] && activeTagIds.value.has(Number(c.tagId)))
  .map((c: any) => Number(c.tagId)))
const allAvailableSelected = computed(() => availableIds.value.length > 0 && availableIds.value.every(id => selectedTagIds.value.includes(id)))
const generatedTags = computed(() => Object.values(generatedMap.value).map((row: any) => row.tagName))

function reset() {
  result.value = null
  selectedTagIds.value = []
  generatedMap.value = {}
  error.value = ''
  message.value = ''
}
watch(() => [props.date, props.mealType, activeTagKey.value], reset)
watch(() => props.defaultMaxDishes, (value) => {
  const next = [3, 4].includes(Number(value)) ? Number(value) : 4
  if (next !== maxDishes.value) { maxDishes.value = next; reset() }
})
watch(maxDishes, () => { if (!loading.value) reset() })

function pct(value: any) { return value === null || value === undefined ? '—' : `${(Number(value) * 100).toFixed(1)}%` }
function candidateBlockReason(item: any): string {
  if (generatedMap.value[Number(item.tagId)]) return 'generated'
  if (!item.recommendation) return 'unavailable'
  if (item.existing) return 'existing'
  if (!activeTagIds.value.has(Number(item.tagId))) return 'inactive'
  return ''
}
function candidateState(item: any): string {
  const reason = candidateBlockReason(item)
  if (reason === 'generated') return '已生成 · 待确认'
  if (reason === 'unavailable') return '当前约束下无合法搭配'
  if (reason === 'existing') return '该日期餐次已有食谱'
  if (reason === 'inactive') return '标签已停用'
  return selectedTagIds.value.includes(Number(item.tagId)) ? '已勾选 · 待生成' : '未勾选'
}
function toggleAllAvailable() {
  selectedTagIds.value = allAvailableSelected.value ? [] : [...availableIds.value]
}
function clearSelection() { selectedTagIds.value = [] }

async function loadCandidates() {
  if (!props.date) { error.value = '请先选择生成日期'; return }
  if (!activeTags.value.length) { error.value = '当前没有启用的健康标签，无法进行AI配餐'; return }
  error.value = ''; message.value = ''; generatedMap.value = {}
  loading.value = true; loadingAction.value = 'candidates'
  try {
    const res: any = await request.post('/api/ai/recipes/candidates', {
      date: props.date, mealType: props.mealType || 'LUNCH', maxDishes: Math.max(3, Math.min(4, Number(maxDishes.value) || 4))
    })
    result.value = res.data || null
    const rows = result.value?.candidates || []
    selectedTagIds.value = rows.filter((c: any) => c.recommendation && !c.existing).map((c: any) => Number(c.tagId))
    const occupied = rows.filter((c: any) => c.existing).length
    const unavailable = rows.filter((c: any) => !c.recommendation).length
    message.value = `已检查 ${rows.length} 个健康标签，尚未写入食谱。默认勾选可生成的 ${selectedTagIds.value.length} 项${occupied ? `，${occupied} 项因已有食谱不可选` : ''}${unavailable ? `，${unavailable} 项在当前阈值下没有合法的3或4菜组合` : ''}，请确认或调整后生成。`
  } catch (e: any) {
    result.value = null
    error.value = e.message || '获取AI配餐候选暂不可用'
  } finally { loading.value = false; loadingAction.value = '' }
}

async function generateSelected() {
  if (!result.value) return
  if (!selectedTagIds.value.length) { error.value = '请至少勾选一个要生成食谱的健康标签'; return }
  error.value = ''; message.value = ''
  loading.value = true; loadingAction.value = 'generate'
  try {
    const res: any = await request.post('/api/ai/recipes/generate', {
      date: props.date, mealType: props.mealType || 'LUNCH', maxDishes: Math.max(3, Math.min(4, Number(maxDishes.value) || 4)),
      tagIds: [...selectedTagIds.value]
    })
    const data = res.data || {}
    const next = { ...generatedMap.value }
    for (const row of data.recipes || []) next[Number(row.tagId)] = row
    generatedMap.value = next
    const done = new Set((data.recipes || []).map((row: any) => Number(row.tagId)))
    selectedTagIds.value = selectedTagIds.value.filter(id => !done.has(id))
    message.value = `已生成 ${data.count ?? 0} 份待确认食谱：${(data.recipes || []).map((row: any) => row.tagName).join('、')}。未勾选的候选未写入；请核对营养、价格与忌口并走原确认/发布流程。`
    emit('generated', data)
  } catch (e: any) {
    error.value = e.message || '生成AI食谱失败，候选仍保留，可调整选择后重试'
  } finally { loading.value = false; loadingAction.value = '' }
}
</script>

<style scoped src="../styles/ai.css"></style>
<style scoped>
.ai-scope-row { display: flex; flex-wrap: wrap; align-items: flex-end; gap: 10px; margin-bottom: 10px; color: #365d83; font-size: 12px; }
.ai-scope-row > span { flex: 1 1 280px; padding-bottom: 6px; }
.ai-select-bar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; padding: 7px 10px; margin: 8px 0; border: 1px solid #cfe0ef; border-radius: 5px; background: #f7fbff; color: #365d83; font-size: 12px; }
.ai-select-bar label { display: inline-flex; align-items: center; gap: 5px; cursor: pointer; }
.ai-select-bar button { margin-left: auto; }
.ai-candidate-card { display: flex; gap: 10px; align-items: flex-start; }
.ai-candidate-card.selected { border-color: #78a9d2; box-shadow: 0 0 0 1px #a8c8e5 inset; }
.ai-candidate-card.blocked { background: #f8f9fb; }
.ai-candidate-check { padding-top: 4px; }
.ai-candidate-check input { width: 16px; height: 16px; cursor: pointer; }
.ai-candidate-check input:disabled { cursor: not-allowed; }
.ai-candidate-main { flex: 1; min-width: 0; }
.ai-tag-code { color: #71859a; font-size: 11px; }
.ai-candidate-state { padding: 1px 8px; border-radius: 9px; font-size: 11px; }
.ai-candidate-state.ready { color: #1c6b43; background: #e7f5ec; }
.ai-candidate-state.blocked { color: #805a16; background: #fff3d9; }
.ai-candidate-dishes { margin-bottom: 4px; color: #203f5a; font-size: 13px; }
.ai-unavailable { margin: 5px 0 2px; color: #805a16; font-size: 13px; line-height: 1.7; }
.ai-generate-bar { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: 12px; padding: 9px 0 2px; margin-top: 10px; border-top: 1px solid #d9e7f5; color: #365d83; font-size: 12px; }
.ai-generate-bar button { padding: 7px 16px; border: 0; border-radius: 4px; background: #1f5f96; color: #fff; font-weight: 600; cursor: pointer; }
.ai-generate-bar button:disabled { opacity: .45; cursor: not-allowed; }
</style>
<!-- [AI-FEATURE-END] -->
