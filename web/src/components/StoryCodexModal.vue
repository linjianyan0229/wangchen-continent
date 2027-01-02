<script setup lang="ts">
import { assetUrl } from '../utils/assets'
import { computed, nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { useActiveBattle } from '../composables/useActiveBattle'
import PixelModal from './pixel/PixelModal.vue'

const emit = defineEmits<{ close: [] }>()
const journal = useExploreStore(), data = useGameDataStore(), store = usePlayerStore(), router = useRouter()
const { inActiveBattle } = useActiveBattle()
const story = ref(false), selected = ref(''), detail = ref<HTMLElement>(), busy = ref(false), error = ref('')
const person = (code: string) => journal.characters.find(n => n.code === code)
const current = computed(() => person(selected.value))
const region = (code: string) => data.bundle?.regions.find(r => r.code === code)
const realm = (order: number) => data.bundle?.realms.find(r => r.order === order)?.name
const unlocked = (order: number) => (store.player?.realmOrder ?? 0) >= order
const lines = computed(() => (data.bundle?.storyLines ?? []).map(line => {
  const done = line.chapters.map(c => !!store.player?.storyFlags?.[c.flag])
  const nextIndex = done.indexOf(false)
  const chapters = line.chapters.map((c, i) => ({
    ...c, done: done[i], next: i === nextIndex, canVisit: i === nextIndex && unlocked(c.requiredRealmOrder),
  }))
  return { ...line, npc: person(line.npcCode), chapters, complete: done.filter(Boolean).length }
}))
async function inspect(code: string) {
  selected.value = code
  await nextTick()
  detail.value?.scrollIntoView({ block: 'nearest' })
}
async function travel(regionCode: string) {
  if (busy.value) return
  if (inActiveBattle.value || store.player?.activeTribulation) { error.value = '请先结束当前战斗或渡劫。'; return }
  busy.value = true; error.value = ''
  try {
    await api('/explore/region', { regionCode })
    journal.log('前往' + region(regionCode)?.name + '历练。')
    if (router.currentRoute.value.path === '/explore') journal.regionRevision++
    else await router.push('/explore')
    emit('close')
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
</script>

<template>
  <PixelModal title="山海奇缘录" :dismissible="!busy" @close="emit('close')">
    <div class="codex">
      <nav aria-label="奇缘录分卷">
        <button :aria-pressed="!story" @click="story = false; error = ''">山海人物志 ({{ journal.met }})</button>
        <button :aria-pressed="story" @click="story = true; error = ''">奇缘脉络 (主线进度)</button>
      </nav>
      <template v-if="!story">
        <div class="portraits">
          <button v-for="npc in journal.characters" :key="npc.code" :class="{ mystery: !npc.count }" :aria-pressed="selected === npc.code" @click="inspect(npc.code)">
            <img :src="assetUrl(npc.portrait)" alt="" width="100" height="100" />
            <strong>{{ npc.count ? npc.name : '？？？' }}</strong>
            <span v-if="npc.count">{{ npc.title }} <b>结缘 {{ npc.count }} 次</b></span>
            <span v-else>{{ npc.clue }}</span>
          </button>
        </div>
        <article v-if="current" ref="detail" class="bio" aria-live="polite">
          <template v-if="current.count">
            <strong>{{ current.name }} · {{ current.title }}</strong><p>{{ current.bio }}</p>
            <div class="destinations">前往对应历练地
              <button v-for="code in current.regionCodes" :key="code" :disabled="busy || !unlocked(region(code)!.requiredRealmOrder)" @click="travel(code)">{{ region(code)?.name }} →</button>
            </div>
          </template>
          <p v-else>尚未与此人结缘，不妨前往传闻之地历练寻访。</p>
        </article>
      </template>
      <template v-else>
        <article v-for="line in lines" :key="line.code">
          <header><img v-if="line.npc" :src="assetUrl(line.npc.portrait)" alt="" width="46" height="46" />
            <strong>《{{ line.name }}》· {{ line.npc?.name }}</strong><span>已完成 {{ line.complete }} / {{ line.chapters.length }} 章</span>
          </header>
          <ol>
            <li v-for="c in line.chapters" :key="c.flag" :class="{ done: c.done, next: c.next }">
              <b :class="{ waiting: c.next && !c.canVisit }">{{ c.done ? '已历' : c.canVisit ? '可寻访' : c.next ? '待破境' : '未开启' }}</b>
              <strong>第{{ '一二三'[c.chapter - 1] ?? c.chapter }}章 · {{ c.name }}</strong>
              <p>{{ region(c.regionCode)?.name }} · {{ realm(c.requiredRealmOrder) }}</p>
              <p v-if="c.done">{{ c.summary }}</p>
              <p v-else-if="!c.next">需先完成上一章奇缘</p>
              <button v-else-if="c.canVisit" :disabled="busy" @click="travel(c.regionCode)">前往此地历练</button>
              <p v-else>需达到{{ realm(c.requiredRealmOrder) }}方可寻访</p>
            </li>
          </ol>
        </article>
      </template>
      <p v-if="error" role="alert" class="error-text">{{ error }}</p>
    </div>
  </PixelModal>
</template>

<style scoped>
:global(.modal-wrap:has(.codex)) { max-width: 680px; }
.codex { font-size: 13px; color:var(--text-primary); line-height: 1.65; }
nav, .portraits { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin-top: 12px; }
button { padding: 8px 5px; color:var(--text-primary); background:#172127de; border: 1px solid #957142; font-size: 12px; }
nav [aria-pressed=true], li button, .destinations button { color: #ffedb8; background: #224b3f; box-shadow: inset 0 0 0 1px #b39862; }
.portraits { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.portraits button { display: grid; align-content: start; justify-items: center; gap: 4px; border: 2px solid #976335; background:var(--ink-glass-strong); }
.portraits .mystery { border: 1px dashed #5c5841; background: #264b3b1a; }
.mystery img { filter: brightness(0.14) contrast(1.15); opacity: .86; }
.portraits [aria-pressed=true] { outline: 2px solid #275948; outline-offset: -4px; }
img { image-rendering: auto; object-fit: contain; }
strong { font-size: 14px; }
.portraits span { font-size: 11px; line-height: 1.6; }
b { display: inline-block; background: #846029; color: #fff1ba; padding: 2px 5px; font-size: 11px; }
.bio, li { margin-top: 12px; padding: 12px; border: 1px solid #a88d53; background:#172127de; }
.destinations, header { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin-top: 10px; }
.destinations button, li button { padding: 6px 9px; }
header span { margin-left: auto; }
ol { list-style: none; margin: 0 0 0 8px; padding-left: 16px; border-left: 2px solid #8e7342; }
li { position: relative; color:var(--text-secondary); background: #433e3214; }
li::before { position: absolute; content: ''; width: 10px; height: 10px; top: 18px; left: -23px; background: currentColor; transform: rotate(45deg); }
li b { float: right; background: #615b51; }
.done { color:var(--gold-bright); background:#172127de; }
.done b { background: #875915; }
.next { color:#a1e4bf; border: 2px solid #417561; background:#172127de; }
.next b { background: #285b49; }
.next b.waiting { background:#172127de; color:var(--text-secondary); }
@media(max-width: 560px) {
  .portraits { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  nav button { font-size: 11px; }
  .portraits img { height: 96px; }
  li { padding: 9px; }
  li strong { font-size: 12px; }
}
</style>
