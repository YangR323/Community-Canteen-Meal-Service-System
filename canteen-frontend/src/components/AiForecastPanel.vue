<!-- [AI-FEATURE-BEGIN] AI辅助订餐需求预测：只读建议，支持人工复核，不自动写订单/采购。 -->
<template>
  <details class="ai-assist">
    <summary>AI辅助 · 未来订餐需求预测<span class="ai-summary-tag">合成数据 · 仅作备餐参考</span></summary>
    <div class="ai-body">
      <div class="ai-banner"><strong>说明：</strong>模型由订餐历史训练，用于展示可解释需求预测流程，并非真实经营预测。预测仅供备餐参考，不会自动创建订单、采购或修改库存，请人工结合实际情况复核。</div>
      <div class="ai-controls">
        <label class="ai-field">预测天数
          <select v-model.number="days" aria-label="预测天数">
            <option :value="7">未来 7 天</option>
            <option :value="14">未来 14 天</option>
          </select>
        </label>
        <button type="button" :disabled="loading" @click="run">{{ loading ? '预测中…' : '生成未来需求预测' }}</button>
        <span class="ai-hint">按餐次分别预测普通人群与特殊人群份数。</span>
      </div>
      <p v-if="error" class="ai-error">{{ error }}</p>
      <template v-if="result">
        <p class="ai-meta">预测区间：<b>{{ result.startDate }} 至 {{ result.endDate }}</b>（{{ result.days }} 天）· 合成历史数据截至 {{ result.historyEnd }} · 模型：{{ result.model }}</p>
        <div class="ai-metrics">
          <div class="ai-metric model"><span>模型 MAE（越低越好）</span><b>{{ num(result.metrics?.model?.mae) }}</b></div>
          <div class="ai-metric"><span>规则基线 MAE</span><b>{{ num(result.metrics?.ruleBaseline?.mae) }}</b></div>
          <div class="ai-metric model"><span>模型 RMSE</span><b>{{ num(result.metrics?.model?.rmse) }}</b></div>
          <div class="ai-metric"><span>规则基线 RMSE</span><b>{{ num(result.metrics?.ruleBaseline?.rmse) }}</b></div>
        </div>
        <p class="ai-hint"><b>特征解释：</b>主要因素为
          <span v-for="(f, idx) in result.featureImportance || []" :key="f.feature" class="ai-chip" :class="Number(f.coefficient) >= 0 ? 'positive' : 'negative'">{{ f.label }}（{{ Number(f.coefficient) >= 0 ? '正向' : '负向' }}）{{ idx < (result.featureImportance || []).length - 1 ? '、' : '' }}</span>
        </p>
        <p class="ai-hint">基线为按餐次/人群的历史移动平均；指标来自合成历史时间切分评估，不代表真实食堂的误差水平。</p>
        <div style="overflow-x:auto">
          <table class="ai-table">
            <thead><tr><th>日期</th><th>星期</th><th>早餐（份）</th><th>午餐（份）</th><th>晚餐（份）</th><th>当日合计</th></tr></thead>
            <tbody>
              <tr v-for="g in groups" :key="g.date">
                <td>{{ g.date }}</td><td>{{ g.weekday }}</td>
                <td v-for="m in ['BREAKFAST', 'LUNCH', 'DINNER']" :key="m">
                  {{ g.meals[m]?.total ?? 0 }}<small>普通 {{ g.meals[m]?.normal ?? 0 }} / 特殊 {{ g.meals[m]?.special ?? 0 }}</small>
                </td>
                <td><b>{{ g.total }}</b><small>普通 {{ g.normal }} / 特殊 {{ g.special }}</small></td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="ai-disclaimer">{{ (result.explanation || []).join(' ') }} {{ result.disclaimer }}</p>
      </template>
      <p v-else-if="!error" class="ai-hint">点击生成后查看每日分餐次需求、普通/特殊人群拆分以及模型与平移基线的 MAE/RMSE 对比。</p>
    </div>
  </details>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import request from '../api/request'

const days = ref(7)
const loading = ref(false)
const error = ref('')
const result = ref<any>(null)

const groups = computed(() => {
  const byDate: Record<string, any> = {}
  for (const r of result.value?.rows || []) {
    if (!byDate[r.date]) byDate[r.date] = { date: r.date, weekday: r.weekday, meals: {} }
    byDate[r.date].meals[r.mealType] = r
  }
  return Object.values(byDate).map((g: any) => {
    const meals = Object.values(g.meals) as any[]
    return {
      ...g,
      total: meals.reduce((s, x) => s + Number(x.total || 0), 0),
      normal: meals.reduce((s, x) => s + Number(x.normal || 0), 0),
      special: meals.reduce((s, x) => s + Number(x.special || 0), 0)
    }
  })
})
function num(value: any, digits = 2) { return value === null || value === undefined ? '—' : Number(value).toFixed(digits) }

async function run() {
  error.value = ''
  loading.value = true
  try {
    const res: any = await request.post('/api/ai/forecast', { days: Math.max(1, Math.min(14, Number(days.value) || 7)) })
    result.value = res.data || null
  } catch (e: any) {
    result.value = null
    error.value = e.message || 'AI辅助需求预测暂不可用'
  } finally { loading.value = false }
}
</script>

<style scoped src="../styles/ai.css"></style>
<!-- [AI-FEATURE-END] -->
