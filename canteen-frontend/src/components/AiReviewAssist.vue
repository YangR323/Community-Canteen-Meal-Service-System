<!-- [AI-FEATURE-BEGIN] AI辅助评价文本情绪/主题分析：只读参考，不改原始评价，不自动回访。 -->
<template>
  <details class="ai-assist">
    <summary>AI辅助 · 评价文本情绪与关注主题<span class="ai-summary-tag">评论文本 · 人工复核</span></summary>
    <div class="ai-body">
      <div class="ai-banner"><strong>说明：</strong>情绪模型与主题词典在评论文本上训练/构建，指标不代表真实居民评论效果。分析仅将本页文字反馈发送至 AI 服务作参考，<strong>不会修改原始星级、快捷标签、差评状态或回访记录，也不会自动回访/结案</strong>；请管理员人工复核。</div>
      <div class="ai-controls">
        <button type="button" :disabled="loading || !reviews.length" @click="run">{{ loading ? '分析中…' : '分析本页文字反馈' }}</button>
        <span class="ai-hint">当前页共 {{ reviews.length }} 条评价，仅分析文字内容；未填写文字的评价不参与情绪判断。</span>
      </div>
      <p v-if="error" class="ai-error">{{ error }}</p>
      <template v-if="result">
        <p class="ai-meta">有文字并完成分析 <b>{{ okRows.length }}</b> 条，无文字反馈 <b>{{ noTextCount }}</b> 条。模型：{{ result.model || 'TF-IDF + 逻辑回归 / NMF主题' }}</p>
        <div class="ai-metrics">
          <div class="ai-metric model"><span>模型准确率 / 宏F1</span><b>{{ pct(result.metrics?.model?.accuracy) }} / {{ pct(result.metrics?.model?.f1Macro) }}</b></div>
          <div class="ai-metric"><span>规则关键词基线准确率 / 宏F1</span><b>{{ pct(result.metrics?.ruleBaseline?.accuracy) }} / {{ pct(result.metrics?.ruleBaseline?.f1Macro) }}</b></div>
          <div class="ai-metric model"><span>模型 / 基线 负面召回率</span><b>{{ pct(result.metrics?.model?.negativeRecall) }} / {{ pct(result.metrics?.ruleBaseline?.negativeRecall) }}</b></div>
        </div>
        <p class="ai-hint">指标来自标注评论的留出集；主题由领域词典命中与 NMF 主题权重共同给出，均为辅助线索。</p>
        <div v-if="okRows.length">
          <div v-for="a in okRows" :key="a.id" class="ai-analysis-item">
            <div class="ai-rank-head">
              <strong>评价 #{{ a.id }}</strong>
              <span v-if="a.row" class="ai-chip">原始评分 {{ a.row.overallScore }} 星{{ a.row.negative ? '（差评）' : '' }}</span>
              <span class="ai-chip" :class="labelClass(a.label)">文字AI倾向：{{ a.labelZh }} · {{ pct(a.confidence) }}</span>
            </div>
            <div class="ai-analysis-text">“{{ a.row?.comment || '' }}”</div>
            <div class="ai-tag-list">
              <span v-for="t in a.themes || []" :key="t.theme" class="ai-chip">主题：{{ t.theme }}（{{ (t.hits || []).join('、') }}）</span>
              <span v-for="top in a.topics || []" :key="top.topicId" class="ai-chip">语义簇：{{ top.label }} · 权重(share) {{ pct(top.share) }}</span>
              <span v-for="(ev, idx) in a.evidence || []" :key="'e'+idx" class="ai-chip neutral">情绪词：{{ ev }}</span>
            </div>
          </div>
        </div>
        <p v-else class="ai-hint">本页评价均未填写文字反馈，暂无文本分析结果。</p>
        <p class="ai-disclaimer">分析结果只供文字反馈研判参考；是否跟进差评仍由管理员结合原始星级、标签和实际情况人工决定。{{ result.disclaimer }}</p>
      </template>
      <p v-else-if="!error" class="ai-hint">点击后查看每条文字反馈的 AI 情绪倾向、置信度、命中主题及模型与关键词基线的指标对比。</p>
    </div>
  </details>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import request from '../api/request'

const props = defineProps<{ reviews: any[] }>()
const loading = ref(false)
const error = ref('')
const result = ref<any>(null)

const rowMap = computed(() => {
  const map: Record<string, any> = {}
  for (const r of props.reviews || []) map[String(r.id)] = r
  return map
})
const okRows = computed(() => (result.value?.results || []).filter((x: any) => x.status === 'OK').map((x: any) => ({ ...x, row: rowMap.value[String(x.id)] })))
const noTextCount = computed(() => (result.value?.results || []).filter((x: any) => x.status !== 'OK').length)
watch(() => props.reviews, () => { result.value = null; error.value = '' })
function pct(value: any) { return value === null || value === undefined ? '—' : `${(Number(value) * 100).toFixed(1)}%` }
function labelClass(label: string) { return label === 'POSITIVE' ? 'positive' : label === 'NEGATIVE' ? 'negative' : 'neutral' }

async function run() {
  error.value = ''
  if (!props.reviews.length) return
  loading.value = true
  try {
    const res: any = await request.post('/api/ai/review-analysis', {
      reviews: props.reviews.slice(0, 50).map((r: any) => ({ id: r.id, text: r.comment || '' }))
    })
    result.value = res.data || null
  } catch (e: any) {
    result.value = null
    error.value = e.message || 'AI辅助评价文本分析暂不可用'
  } finally { loading.value = false }
}
</script>

<style scoped src="../styles/ai.css"></style>
<!-- [AI-FEATURE-END] -->
