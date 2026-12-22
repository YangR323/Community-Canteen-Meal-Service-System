<template>
  <span class="rating-stars" :class="[size, { readonly }]" :role="readonly ? 'img' : 'group'"
        :aria-label="readonly ? `评分 ${Number(modelValue || 0)} 星` : '星级评分'">
    <template v-if="readonly">
      <span v-for="n in 5" :key="n" class="star" :class="{ on: n <= score }" :style="precision ? starStyle(n) : undefined" aria-hidden="true">★</span>
    </template>
    <template v-else>
      <button v-for="n in 5" :key="n" type="button" class="star star-btn" :class="{ on: n <= lit }"
              :aria-label="`${n} 星`" :aria-pressed="Number(modelValue || 0) === n" :title="`${n} 星`"
              @mouseenter="hovered = n" @mouseleave="hovered = 0" @click="choose(n)">★</button>
    </template>
  </span>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

const props = withDefaults(defineProps<{
  modelValue?: number | null
  readonly?: boolean
  clearable?: boolean
  size?: 'sm' | 'md' | 'lg'
  precision?: boolean
}>(), { modelValue: 0, readonly: false, clearable: false, size: 'md', precision: false })

const emit = defineEmits<{ (e: 'update:modelValue', value: number | null): void }>()
const hovered = ref(0)
const lit = computed(() => hovered.value || Number(props.modelValue || 0))
const score = computed(() => Math.max(0, Math.min(5, Number(props.modelValue || 0))))

function starStyle(n: number) {
  const fraction = score.value - n + 1
  if (fraction <= 0 || fraction >= 1) return undefined
  return { background: `linear-gradient(90deg, #e6a23c ${fraction * 100}%, #d9e0e8 ${fraction * 100}%)`, WebkitBackgroundClip: 'text', backgroundClip: 'text', color: 'transparent' }
}

function choose(n: number) {
  if (props.readonly) return
  if (props.clearable && Number(props.modelValue || 0) === n) emit('update:modelValue', null)
  else emit('update:modelValue', n)
}
</script>

<style scoped>
.rating-stars { display: inline-flex; align-items: center; gap: 1px; line-height: 1; white-space: nowrap; }
.star { font-size: 18px; color: #d9e0e8; display: inline-block; user-select: none; }
.rating-stars.sm .star { font-size: 14px; }
.rating-stars.lg .star { font-size: 32px; }
.star.on { color: #e6a23c; }
.star-btn { border: 0; padding: 2px; margin: 0; background: transparent; box-shadow: none; cursor: pointer; border-radius: 3px; transition: transform .12s ease, color .12s ease; }
.star-btn:hover { transform: scale(1.12); }
.star-btn:focus-visible { outline: 2px solid #2f79b9; outline-offset: 1px; }
.star-btn:disabled { cursor: default; }
</style>
