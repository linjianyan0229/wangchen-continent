<script setup lang="ts">
import { assetUrl } from '../utils/assets'
import { useSceneBackground } from '../composables/useSceneBackground'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, ApiError } from '../api'
import type { ApiSchema } from '../api/contracts'
import type { ItemData } from '../types'
import type { ChatMessage } from '../types/chat'
import { useAuthStore } from '../stores/game'
import PixelPanel from '../components/pixel/PixelPanel.vue'
import PixelButton from '../components/pixel/PixelButton.vue'
import AdminCatalog from '../components/AdminCatalog.vue'

const adminBackground = useSceneBackground(() => assetUrl('scenes/宗门大殿.webp'))

const tabs = [
  { id: 'users', label: '用户列表', icon: '功法书卷.png' },
  { id: 'ads', label: '发布广告', icon: '山门飞书.png' },
  { id: 'items', label: '大陆全物资', icon: '储物袋.png' },
] as const
type Tab = typeof tabs[number]['id']
type Page = Required<ApiSchema<'UserPage'>>
const roles: Record<string, string> = { PLAYER: '玩家', GM: 'GM', ADMIN: '管理员' }
const router = useRouter(), auth = useAuthStore()
const tab = ref<Tab>('users')
const busy = ref(false), error = ref('')
const result = ref<Page>(), query = ref(''), applied = ref('')
const pages = computed(() => result.value ? Math.max(1, Math.ceil(result.value.total / result.value.size)) : 1)
const items = ref<ItemData[]>([])
const draft = ref(''), sent = ref<ChatMessage>()
const length = computed(() => [...draft.value].length)
const date = (instant?: string) => instant && new Date(instant).toLocaleString('zh-CN', {
  year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false,
})

async function request(action: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await action()
  } catch (e) {
    if (e instanceof ApiError && (e.status === 401 || e.status === 403)) {
      result.value = undefined
      auth.clear()
      await router.replace('/login')
    } else {
      error.value = e instanceof Error ? e.message : '请求未完成，请重试。'
    }
  } finally {
    busy.value = false
  }
}

function users(page = 1, q = query.value.trim()) {
  return request(async () => {
    const params = new URLSearchParams({ page: String(page), size: '15', q })
    result.value = await api<Page>(`/admin/users?${params}`)
    applied.value = q
  })
}

function open(next: Tab) {
  if (busy.value) return
  tab.value = next
  error.value = ''
  if (next === 'users') void users(result.value?.page, applied.value)
  if (next === 'items') void request(async () => {
    items.value = await api<ItemData[]>('/admin/items')
  })
}

function publish() {
  if (!draft.value.trim() || length.value > 200) return
  void request(async () => {
    sent.value = await api<ChatMessage>('/admin/ads', { content: draft.value })
    draft.value = ''
  })
}

async function logout() {
  busy.value = true
  try { await auth.logout() } catch { /* The local session is already cleared. */ }
  await router.replace('/login')
}

// The stored role only selects the route. Wait for a successful protected request before showing any controls.
onMounted(() => users())
</script>

<template>
  <main class="admin" :style="{ backgroundImage: 'linear-gradient(180deg,#081b19a8,#0c1b19f5 410px,#0c1b19),url(' + JSON.stringify(adminBackground) + ')' }">
    <div v-if="!result" class="access" role="status">
      {{ error || '正在核对管理权限…' }}
      <template v-if="error">
        <button class="text-button" @click="users()">重试</button>
        <button class="text-button" @click="logout">退出登录</button>
      </template>
    </div>
    <div v-else class="desk">
      <header class="masthead">
        <div><p class="eyebrow">望尘大陆</p><h1>管理后台</h1></div>
        <button class="text-button" :disabled="busy" @click="logout">退出登录</button>
      </header>
      <nav aria-label="管理功能">
        <button v-for="entry in tabs" :key="entry.id" :aria-pressed="tab === entry.id"
          :disabled="busy" @click="open(entry.id)">
          <img :src="assetUrl('icons/' + entry.icon)" alt="" width="28" height="28" />
          {{ entry.label }}
        </button>
      </nav>
      <PixelPanel class="workspace" :aria-busy="busy">
        <p v-if="error" role="alert" class="error-text">{{ error }}</p>
        <template v-if="tab === 'users'">
          <div class="toolbar">
            <h2>用户列表 <small>共 {{ result.total }} 人</small></h2>
            <form role="search" @submit.prevent="users()">
              <input v-model="query" type="search" aria-label="搜索用户" placeholder="UID、账号或道号" maxlength="64" :disabled="busy" />
              <PixelButton type="submit" :disabled="busy">查询</PixelButton>
              <button v-if="applied" type="button" :disabled="busy" class="text-button" @click="query = ''; users()">重置</button>
            </form>
          </div>
          <table aria-label="注册用户">
            <thead><tr><th>UID</th><th>账号</th><th>身份</th><th>道号</th><th>境界</th><th>状态</th><th>注册时间</th></tr></thead>
            <tbody>
              <tr v-for="user in result.users" :key="user.uid">
                <td data-label="UID">{{ user.uid }}</td>
                <td data-label="账号">{{ user.account }}</td>
                <td data-label="身份">{{ roles[user.role ?? ''] }}</td>
                <td data-label="道号">{{ user.daoName ?? (user.role === 'ADMIN' ? '—' : '未创角') }}</td>
                <td data-label="境界">{{ user.realm ?? '—' }}</td>
                <td data-label="状态"><span :class="user.enabled ? 'jade-text' : 'error-text'">{{ user.enabled ? '正常' : '停用' }}</span></td>
                <td data-label="注册时间">{{ date(user.createdAt) }}</td>
              </tr>
            </tbody>
          </table>
          <p v-if="!result.users.length" class="empty">没有找到匹配的用户</p>
          <footer class="pager">
            <button :disabled="busy || result.page <= 1" @click="users(result.page - 1, applied)">上一页</button>
            <span>第 {{ result.page }} / {{ pages }} 页</span>
            <button :disabled="busy || result.page >= pages" @click="users(result.page + 1, applied)">下一页</button>
          </footer>
        </template>
        <form v-else-if="tab === 'ads'" class="ads" @submit.prevent="publish">
          <h2>发布广告</h2>
          <p>发布后立即广播给在线玩家，所有玩家均可在「山海传音 · 系统」中回看。</p>
          <label for="ad-content">广告内容</label>
          <textarea id="ad-content" v-model="draft" rows="4" required :disabled="busy" aria-describedby="ad-hint"
            placeholder="输入活动名称、时间与参与方式" @input="sent = undefined" />
          <div id="ad-hint"><span>限单行纯文本，请勿填写链接或联系方式。</span><span :class="{ 'error-text': length > 200 }">{{ length }} / 200</span></div>
          <section class="preview" aria-label="广告预览">
            <strong>{{ sent ? '已发布 · ' + date(sent.createdAt) : '玩家端预览' }}</strong>
            <p>{{ sent?.content ?? ('【广告】' + (draft.trim() || '广告内容将在此显示')) }}</p>
          </section>
          <PixelButton type="submit" tone="gold" :disabled="busy || !draft.trim() || length > 200 || /[\r\n]/.test(draft)">
            {{ busy ? '发布中…' : '确认发布' }}
          </PixelButton>
          <p v-if="sent" role="status" class="jade-text">已发布到系统频道。</p>
        </form>
        <p v-else-if="busy" role="status" class="empty">正在读取物资目录…</p>
        <AdminCatalog v-else-if="!error" :items="items" />
        <PixelButton v-else @click="open('items')">重新加载</PixelButton>
      </PixelPanel>
    </div>
  </main>
</template>

<style scoped>
.admin {
  min-height: 100dvh;
  background-position: 0 0, center top;
  background-size: auto, 100% auto;
  background-repeat: repeat, no-repeat;
  padding: clamp(18px, 4vw, 54px) clamp(12px, 4vw, 60px) 50px;
}
.desk { max-width: 1130px; margin: auto; }
.access { padding: 15vh 0; text-align: center; }
.masthead, .toolbar, #ad-hint { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.eyebrow { font-size: 14px; color: #f4d193; letter-spacing: .36em; }
h1 { font-size: clamp(26px, 3vw, 36px); color: #fff0ce; letter-spacing: .18em; margin-top: 5px; text-shadow: 2px 3px #102523; }
.masthead button, .pager button { color: #eeddbc; padding: 9px 16px; border: 1px solid #867557; background: #132822d9; }
nav, nav button, .toolbar form, .pager { display: flex; align-items: center; gap: 12px; }
nav { margin: 28px 0 12px; }
nav button { color: #bfccc2; padding: 10px 22px; background: #142b27e6; border: 1px solid #47665a; }
nav button[aria-pressed=true] { background: #294b3b; border-color: #d2ac69; box-shadow: inset 0 -3px #c69c54; color: #ffe4a9; }
nav button:hover, .pager button:enabled:hover { border-color: #dfc389; color: #ffe5af; }
.workspace { padding: clamp(18px, 3vw, 34px); }
.workspace > .error-text { margin-bottom: 16px; }
.toolbar { flex-wrap: wrap; margin-bottom: 20px; }
h2 { font-size: 20px; letter-spacing: 2px; color: #f8dfae; }
h2 small { font-weight: normal; color: #a6beb0; margin-left: 8px; letter-spacing: 1px; }
.toolbar form { width: min(100%, 390px); }
.toolbar input { min-width: 0; }
.toolbar button { flex-shrink: 0; }
table { width: 100%; text-align: left; font-size: 13px; }
th, td { padding: 14px 12px; border-bottom: 1px solid #476055; overflow-wrap: anywhere; }
th { background: #0f231f; color: #d8bd8c; white-space: nowrap; }
td:nth-child(2) { max-width: 225px; }
td:first-child, td:last-child { font-size: 12px; color: #aeccbd; }
tbody tr:hover { background: #2d4f42; }
.empty { padding: 46px 0; color: #afc8ba; text-align: center; }
.pager { justify-content: flex-end; margin-top: 24px; color: #c4d6c9; font-size: 12px; }
.pager button:disabled { opacity: .45; }
.ads { max-width: 680px; margin: 5px auto 12px; line-height: 1.8; }
.ads > p { margin: 10px 0 22px; }
.ads textarea { width: 100%; padding: 14px; margin: 8px 0; background: #0c201e; border: 1px solid #688473; resize: vertical; }
#ad-hint { font-size: 12px; color: #bdd0c1; }
#ad-hint span:last-child { flex-shrink: 0; }
.preview { border-left: 3px solid #d3af72; margin: 22px 0; background: #101e1a99; padding: 14px 18px; color: #e9d3a0; overflow-wrap: anywhere; }
.preview strong { color: #abc4b5; font-size: 12px; }
.preview p { margin-top: 8px; }
@media (max-width: 800px) {
  nav { gap: 6px; margin-top: 20px; }
  nav button { flex: 1; flex-direction: column; gap: 5px; font-size: 12px; padding: 8px 2px; }
  .toolbar form { width: 100%; }
  table, tbody { display: block; }
  thead { display: none; }
  tr { display: grid; grid-template-columns: 1fr 1fr; border-top: 1px solid #557365; padding: 10px 0; }
  td, td:nth-child(2) { border: 0; max-width: none; padding: 5px 2px; }
  td::before { content: attr(data-label); color: #a3b6a9; font-size: 11px; margin-right: 8px; }
  td:nth-child(2), td:last-child { grid-column: 1/-1; }
  .pager { justify-content: center; }
  .pager button { padding: 8px; }
}
</style>
