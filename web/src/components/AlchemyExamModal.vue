<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import type { ApiSchema } from '../api/contracts'
import PixelModal from './pixel/PixelModal.vue'
import PixelButton from './pixel/PixelButton.vue'
import { alchemist } from '../utils/sectIdentity'
const props = defineProps<{ targetRank: string }>()
const emit = defineEmits<{ close: [] }>()
const paper = ref<Required<ApiSchema<'AlchemyPaper'>>>()
const grade = ref<ApiSchema<'AlchemyGrade'>>()
const answers = ref<number[]>(Array(10).fill(-1))
const active = ref(0), busy = ref(true), error = ref(''), now = ref(Date.now())
const question = computed(() => paper.value?.questions[active.value])
const remaining = computed(() => {
  if (!paper.value) return 0
  const seconds = Math.ceil((Date.parse(paper.value.expiresAt) - now.value) / 1000)
  return Math.max(0, Math.min(600, seconds))
})
const time = computed(() => [Math.floor(remaining.value / 60), remaining.value % 60].map(n => String(n).padStart(2, '0')).join(':'))
const incomplete = computed(() => answers.value.indexOf(-1))
let timer: ReturnType<typeof setInterval>
onMounted(async () => {
  timer = setInterval(() => { now.value = Date.now() }, 500)
  try {
    paper.value = await api('/alchemy/exam/start', { targetRank: props.targetRank })
    now.value = Date.now()
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
})
onBeforeUnmount(() => clearInterval(timer))
async function submit() {
  if (!paper.value || busy.value || !remaining.value || incomplete.value >= 0 || grade.value) return
  busy.value = true; error.value = ''
  try {
    grade.value = await api('/alchemy/exam/submit', { examId: paper.value.examId, answers: answers.value })
    clearInterval(timer)
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
</script>

<template>
  <PixelModal scene="炼丹室" :title="alchemist(targetRank)?.title + '考核'" :dismissible="!busy" @close="emit('close')">
    <template v-if="grade">
      <h3>{{ grade.passed ? '考核通过 · ' + alchemist(grade.alchemyRank)?.title : '尚未通过 · 五分钟后可重考' }}</h3>
      <p>总分 {{ (grade.totalScore ?? 0) * 10 }}/100　基础 {{ grade.generalScore }}/5　方程式 {{ grade.equationScore }}/5</p>
      <ol v-if="!grade.passed" class="review">
        <li v-for="(result, i) in grade.results" :key="i" :class="{ missed: !result.correct }">
          <strong>{{ result.correct ? '✓' : '✗' }} {{ paper?.questions[i]?.question }}</strong>
          <p>{{ result.explanation }}</p>
        </li>
      </ol>
      <PixelButton @click="emit('close')">返回丹房</PixelButton>
    </template>
    <template v-else-if="question && remaining">
      <div class="score"><b>{{ active < 5 ? '化学基础' : '化学方程式' }} · 第 {{ active + 1 }} 题</b><time :class="{ missed: remaining < 60 }">剩余 {{ time }}</time></div>
      <nav aria-label="考题进度"><button v-for="(choice, i) in answers" :key="i" :aria-current="active === i ? 'step' : undefined" :class="{ answered: choice >= 0 }" @click="active = i">{{ i + 1 }}</button></nav>
      <strong>{{ question.question }}</strong>
      <div class="choices"><button v-for="(option, i) in question.options" :key="i" :disabled="busy" :aria-pressed="answers[active] === i" @click="answers[active] = i">{{ 'ABCD'[i] }}. {{ option }}</button></div>
      <small>两类各答对至少 3 题，每题 10 分，总分达 80 分通过。关闭后计时继续。</small>
      <div class="dialog-actions">
        <PixelButton :disabled="!active || busy" @click="active--">上一题</PixelButton>
        <PixelButton v-if="active < 9" @click="active++">下一题</PixelButton>
        <PixelButton v-else-if="incomplete >= 0" @click="active = incomplete">补答第 {{ incomplete + 1 }} 题</PixelButton>
        <PixelButton v-if="incomplete < 0" tone="gold" :disabled="busy" @click="submit">交卷</PixelButton>
      </div>
    </template>
    <p v-else-if="paper">考核时间已到，请返回丹房查看重考时间。</p>
    <p v-else-if="busy">正在取卷…</p>
    <p v-if="error" class="error-text" role="alert">{{ error }}</p>
  </PixelModal>
</template>
<style scoped>
.score, nav { display: flex; justify-content: space-between; gap: 3px; margin-bottom: 16px; font-variant-numeric: tabular-nums; }
nav button, .choices button { color:var(--text-primary); border: 1px solid #ae965e; background:#172127de; min-width: 0; padding: 0; font-size: 13px; }
nav button { flex: 1; height: 32px; }
.answered { background:#304638; }
[aria-current], .choices [aria-pressed=true] { background: #234e42; color: #fff2ba; }
.choices { display: grid; gap: 8px; margin: 16px 0; }
.choices button { padding: 10px; text-align: left; overflow-wrap: anywhere; min-height: 44px; }
.review { max-height: 44dvh; overflow-y: auto; padding: 0 8px 0 24px; }
.review li { margin-bottom: 12px; font-size: 13px; line-height: 1.7; }
.missed { color:#ffb7a6; }
</style>
