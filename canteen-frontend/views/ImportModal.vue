<template>
  <div class="modal-mask" @click.self="close">
    <div class="modal-box">
      <div class="modal-head">
        <h4>批量导入 · {{ currentLabel }}</h4>
        <button class="plain" @click="close">关闭</button>
      </div>

      <div class="tabs">
        <button v-for="m in modes" :key="m.key" :class="['tab', { active: mode === m.key }]" @click="switchMode(m.key)">{{ m.label }}</button>
      </div>

      <!-- 文本模式 -->
      <div v-if="mode === 'text'" class="mode-body">
        <p class="tip" v-if="hint">{{ hint }}</p>
        <textarea
          v-model="text"
          class="import-text"
          :placeholder="placeholder"
          spellcheck="false"
          @input="invalidate"
        ></textarea>
        <div class="row">
          <button @click="doPreview" :disabled="busy || !text.trim()">{{ busy ? '解析中…' : '解析预览' }}</button>
          <button class="plain" @click="fillExample">填入示例</button>
          <button class="plain" @click="text = ''; resetResult()">清空</button>
          <span class="muted">支持每行一条；字段用中文或英文逗号、分号、顿号或 Tab 分隔；首行表头可选</span>
        </div>
      </div>

      <!-- Excel 模式 -->
      <div v-else class="mode-body">
        <div
          class="drop-area"
          :class="{ dragging: dragging }"
          @dragover.prevent="dragging = true"
          @dragleave.prevent="dragging = false"
          @drop.prevent="onDrop"
          @click="pickFile"
        >
          <div v-if="file">
            <div class="file-name">{{ file.name }}</div>
            <div class="muted">{{ (file.size / 1024).toFixed(1) }} KB · 点击可重新选择</div>
          </div>
          <div v-else>
            <div class="file-name">点击选择 Excel 文件，或将文件拖到此处</div>
            <div class="muted">支持 .xlsx / .xls，大小不超过 10MB，首行需为列名（可直接使用「下载模板」）</div>
          </div>
        </div>
        <input ref="fileInputRef" type="file" accept=".xlsx,.xls" style="display:none" @change="onFileChange" />
        <div class="row">
          <button @click="doPreview" :disabled="busy || !file">{{ busy ? '解析中…' : '解析预览' }}</button>
          <button class="plain" @click="pickFile">选择文件</button>
          <button class="plain" @click="downloadTemplate" :disabled="downloading">{{ downloading ? '下载中…' : '下载模板' }}</button>
        </div>
      </div>

      <div v-if="loadError" class="msg error">{{ loadError }}</div>

      <!-- 预览结果 -->
      <div v-if="result" class="result">
        <div class="result-head">
          <span>共解析 <b>{{ result.total }}</b> 条：</span>
          <span class="ok">可导入 {{ validCount }} 条</span>
          <span v-if="errorCount" class="bad">待修正 {{ errorCount }} 条</span>
        </div>
        <ul v-if="result.errors && result.errors.length" class="error-list">
          <li v-for="(e, i) in result.errors.slice(0, 30)" :key="i">{{ e }}</li>
          <li v-if="result.errors.length > 30">… 另有 {{ result.errors.length - 30 }} 条错误未显示</li>
        </ul>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th style="width:48px">行</th>
                <th v-for="c in result.columns" :key="c.key">{{ c.label }}<span v-if="c.required" class="req">*</span></th>
                <th style="width:60px">校验</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in result.rows" :key="r.row" :class="{ 'row-bad': !r.valid }">
                <td>{{ r.row }}</td>
                <td v-for="c in result.columns" :key="c.key">{{ r[c.key] }}</td>
                <td>
                  <span v-if="r.valid" class="ok">通过</span>
                  <span v-else class="bad" :title="r.error">{{ r.error }}</span>
                </td>
              </tr>
              <tr v-if="!result.rows.length"><td :colspan="result.columns.length + 2" class="empty">没有可导入的数据</td></tr>
            </tbody>
          </table>
        </div>
      </div>

      <div v-if="commitMsg" class="msg" :class="commitOk ? 'ok' : 'error'">{{ commitMsg }}</div>

      <div class="modal-foot">
        <button class="plain" @click="close">取消</button>
        <button
          @click="doCommit"
          :disabled="busy || !result || !result.valid || result.total === 0"
        >{{ busy ? '导入中…' : '确认导入' }}</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import request from '../src/api/request'

const props = defineProps<{ type: 'resident' | 'tag' | 'dish' | 'nutrition'; label: string }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'imported', count: number): void }>()

const modes = [
  { key: 'text', label: '文本粘贴导入' },
  { key: 'excel', label: 'Excel 文件导入' }
]
const mode = ref<'text' | 'excel'>('text')
const text = ref('')
const file = ref<File | null>(null)
const dragging = ref(false)
const busy = ref(false)
const downloading = ref(false)
const loadError = ref('')
const commitMsg = ref('')
const commitOk = ref(false)
const result = ref<any>(null)
const fileInputRef = ref<HTMLInputElement | null>(null)
const hint = ref('')
let templateObjectUrl = ''

onBeforeUnmount(() => {
  if (templateObjectUrl) URL.revokeObjectURL(templateObjectUrl)
})

const currentLabel = computed(() => props.label)
const validCount = computed(() => result.value ? result.value.rows.filter((r: any) => r.valid).length : 0)
const errorCount = computed(() => result.value ? result.value.total - validCount.value : 0)
const placeholder = computed(() => {
  const type = props.type
  if (type === 'resident') return '每行一条：姓名，手机号，所属社区，健康标签ID\n或：张三，13800000001，幸福社区，1,2\n张三；13800000001；幸福社区；1,2'
  if (type === 'tag') return '每行一条：标签编码，标签名称，最低热量，最高热量，禁忌食材，成本上限，需营养师确认，备注\n或：HYPERTENSION，高血压，1600，2000，肥肉，25，否，说明'
  if (type === 'dish') return '每行一条：菜品名称，分类，食材，忌口标签，单份成本，限量\n或：清蒸鲈鱼，荤菜，鲈鱼,姜，海鲜，12，100'
  return '每行一条：菜品ID，热量，蛋白质，脂肪，碳水，钠，膳食纤维\n或：1，180，22，7.5，2，180，0.5'
})

const exampleText = computed(() => {
  const type = props.type
  if (type === 'resident') return '姓名，手机号，所属社区，健康标签ID\n王小明，13800000001，幸福社区，1,2\n李小红；13800000002；和平社区；2'
  if (type === 'tag') return '标签编码，标签名称，最低热量，最高热量，禁忌食材，成本上限，需营养师确认\nIMPORT_TAG_S，导入标签S，1600，2000，肥肉，25，否'
  if (type === 'dish') return '菜品名称，分类，食材，忌口标签，单份成本，限量\n清蒸鲈鱼，荤菜，鲈鱼,姜，海鲜，12，100'
  return '菜品ID，热量，蛋白质，脂肪，碳水，钠，膳食纤维\n1，180，22，7.5，2，180，0.5'
})

function resetResult() {
  result.value = null
  commitMsg.value = ''
  loadError.value = ''
}

function invalidate() {
  result.value = null
  commitMsg.value = ''
  loadError.value = ''
}

function switchMode(m: 'text' | 'excel') {
  mode.value = m
  result.value = null
  commitMsg.value = ''
  loadError.value = ''
}

function close() {
  emit('close')
}

function pickFile() {
  fileInputRef.value?.click()
}

function onFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  file.value = input.files?.[0] || null
  resetResult()
  input.value = ''
}

function onDrop(e: DragEvent) {
  dragging.value = false
  const f = e.dataTransfer?.files?.[0]
  if (!f) return
  file.value = f
  resetResult()
}

function fillExample() {
  text.value = exampleText.value
  resetResult()
}

function buildForm(): FormData | null {
  loadError.value = ''
  commitMsg.value = ''
  if (mode.value === 'text') {
    const t = text.value.trim()
    if (!t) {
      loadError.value = '请先粘贴要导入的文本'
      return null
    }
    const fd = new FormData()
    fd.append('type', props.type)
    fd.append('text', t)
    return fd
  }
  if (!file.value) {
    loadError.value = '请先选择 Excel 文件'
    return null
  }
  const fd = new FormData()
  fd.append('type', props.type)
  fd.append('file', file.value)
  return fd
}

async function doPreview() {
  const fd = buildForm()
  if (!fd) return
  busy.value = true
  result.value = null
  try {
    const res: any = await request.post('/api/base/import/preview', fd)
    result.value = res.data
    hint.value = res.data?.hint || hint.value
  } catch (e: any) {
    loadError.value = e.message || '解析失败'
  } finally {
    busy.value = false
  }
}

async function doCommit() {
  const fd = buildForm()
  if (!fd) return
  busy.value = true
  commitMsg.value = ''
  try {
    const res: any = await request.post('/api/base/import/commit', fd)
    const data = res.data
    commitMsg.value = data.message || '导入完成'
    commitOk.value = (data.success || 0) > 0
    if ((data.success || 0) > 0) {
      result.value = null
      emit('imported', data.success)
    }
  } catch (e: any) {
    commitMsg.value = e.message || '导入失败'
    commitOk.value = false
  } finally {
    busy.value = false
  }
}

async function downloadTemplate() {
  downloading.value = true
  loadError.value = ''
  try {
    const blob: any = await request.get('/api/base/import/template', { params: { type: props.type }, responseType: 'blob' })
    const blobData = blob instanceof Blob ? blob : new Blob([blob])
    if (blobData.type.includes('json')) {
      const text = await blobData.text()
      let msg = '模板下载失败'
      try { msg = JSON.parse(text).msg || msg } catch (e) { /* 非 JSON 错误体 */ }
      throw new Error(msg)
    }
    if (templateObjectUrl) URL.revokeObjectURL(templateObjectUrl)
    const url = URL.createObjectURL(blobData)
    templateObjectUrl = url
    const a = document.createElement('a')
    a.href = url
    const labels: Record<string, string> = { resident: '居民', tag: '健康标签', dish: '菜品', nutrition: '营养成分' }
    a.download = `${labels[props.type]}导入模板.xlsx`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
  } catch (e: any) {
    loadError.value = e.message || '模板下载失败'
  } finally {
    downloading.value = false
  }
}

defineExpose({ reset: resetResult })
</script>

<style scoped>
.modal-mask { position: fixed; inset: 0; background: rgba(0,0,0,.45); display: flex; align-items: center; justify-content: center; z-index: 100; }
.modal-box { background: #fff; border-radius: 8px; width: 820px; max-width: 94vw; max-height: 90vh; overflow: auto; padding: 18px 20px; box-shadow: 0 8px 30px rgba(0,0,0,.2); }
.modal-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.modal-head h4 { margin: 12px 0; }
.tabs { display: flex; gap: 8px; margin-bottom: 12px; }
.tab { background: #fff; color: #1f4e79; border-radius: 4px 4px 0 0; }
.tab.active { background: #1f4e79; color: #fff; }
.mode-body { margin-bottom: 8px; }
.tip { font-size: 12px; color: #555; margin: 0 0 8px; }
.import-text { width: 100%; min-height: 150px; box-sizing: border-box; padding: 10px; border: 1px solid #ccd4dd; border-radius: 4px; font-family: Consolas, "Microsoft YaHei", monospace; font-size: 13px; resize: vertical; }
.muted { color: #888; font-size: 12px; }
.row { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; margin: 10px 0 6px; }
.drop-area { border: 1px dashed #9fb3c8; background: #f7fafd; border-radius: 8px; padding: 22px; text-align: center; cursor: pointer; }
.drop-area.dragging { border-color: #1f4e79; background: #e8f0f8; }
.file-name { font-size: 14px; margin-bottom: 8px; }
.result-head { font-size: 13px; margin: 8px 0; display: flex; gap: 12px; align-items: center; }
.table-wrap { max-height: 260px; overflow: auto; border: 1px solid #e3e8ee; border-radius: 4px; }
.table-wrap table { border-collapse: collapse; }
.row-bad { background: #fdecea; }
.req { color: #c0392b; margin-left: 2px; }
.ok { color: #1e8449; }
.bad { color: #c0392b; }
.error-list { margin: 6px 0 10px; padding-left: 18px; color: #c0392b; font-size: 12px; max-height: 90px; overflow: auto; }
.msg { font-size: 13px; margin: 8px 0; padding: 6px 10px; border-radius: 4px; }
.msg.error { background: #fdecea; color: #c0392b; }
.msg.ok { background: #eaf7ee; color: #1e8449; }
.modal-foot { display: flex; justify-content: flex-end; gap: 10px; margin-top: 12px; }
.empty { text-align: center; color: #999; padding: 16px; }
button:disabled { opacity: .5; cursor: not-allowed; }
</style>
