<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { api } from '../api'
import { useGameDataStore, usePlayerStore } from '../stores/game'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelModal from './pixel/PixelModal.vue'
import PixelSceneMedia from './pixel/PixelSceneMedia.vue'
import { amount, stamp, usePanel, type Row } from './social/panel'
import './social/panels.css'

type Sect = Omit<Row<'SectSummary'>, 'nextUpgradeCost'> & { nextUpgradeCost: number | null }
type Member = Row<'SectMember'>
type Me = Omit<Row<'SectMe'>, 'sect' | 'members' | 'applications' | 'role' | 'notice' | 'lastCheckinDate'> & {
  sect: Sect | null; members: Member[]; applications: Row<'SectApplication'>[]
  role: string | null; notice: string | null; lastCheckinDate: string | null
}
type Directory = Omit<Row<'SectPage'>, 'sects'> & { sects: Sect[] }
type Action = () => Promise<Me>
type Dialog = { title: string; text: string; action: Action; danger?: boolean; form?: 'create' | 'edit' | 'apply' }
const player = usePlayerStore(), data = useGameDataStore()
const me = ref<Me>(), directory = ref<Directory>(), page = ref(1)
const dialog = shallowRef<Dialog>()
const name = ref(''), joinMode = ref('APPROVAL'), announcement = ref(''), message = ref('')
const { act, busy, loading, error, notice, now, refresh } = usePanel(load, ['SECT_UPDATE', 'MAIL_NOTIFY'])
const pending = computed(() => busy.value || loading.value)
const home = computed(() => me.value?.sect)
const leader = computed(() => me.value?.role === 'LEADER')
const manager = computed(() => leader.value || me.value?.role === 'ELDER')
const elders = computed(() => me.value?.members.filter(m => m.role === 'ELDER').length ?? 0)
const pages = computed(() => directory.value ? Math.max(1, Math.ceil(directory.value.total / directory.value.pageSize)) : 1)
const balance = computed(() => player.player?.spiritStones ?? me.value?.spiritStones ?? 0)
const canCreate = computed(() => (player.player?.realmOrder ?? 0) >= 2 && balance.value >= 500)
const nameLength = computed(() => Array.from(name.value.trim()).length)
const realm = (code: string) => data.bundle?.realms.find(r => r.code === code)?.name ?? code
const full = (s: Sect) => s.memberCount >= s.memberCap
const waiting = (s: Sect) => s.joinMode === 'APPROVAL' && me.value?.pendingSectIds.includes(s.id)
const roleName = (role: string) => role === 'LEADER' ? '宗主' : role === 'ELDER' ? '长老' : '内门弟子'
const shanghaiDay = (t: number) => Math.floor((t + 8 * 3600000) / 86400000)
watch(now, (time, before) => {
  if (home.value && shanghaiDay(time) !== shanghaiDay(before)) void refresh()
})
async function list(): Promise<void> {
  const result = await api<Directory>(`/sects?page=${page.value}`)
  const last = Math.max(1, Math.ceil(result.total / result.pageSize))
  if (page.value > last) { page.value = last; return list() }
  directory.value = result
}
async function load() {
  const next = await api<Me>('/sects/me')
  if (next.sect?.id !== home.value?.id || next.role !== me.value?.role || next.sect?.spiritVeinLevel !== home.value?.spiritVeinLevel) {
    dialog.value = undefined
    notice.value = ''
  }
  me.value = next
  if (!next.sect) await list()
}
const header = ref<HTMLElement>()
function go(n: number) {
  page.value = n
  header.value?.scrollIntoView({ block: 'start' })
  void refresh()
}
function ask(info: Dialog) {
  notice.value = error.value = ''
  dialog.value = info
}
function close() { error.value = ''; dialog.value = undefined }
function execute(action: Action, label: string) {
  void act(async () => {
    const result = await action()
    me.value = result
    close()
    notice.value = label + '成功。'
    if (!result.sect && !result.pendingSectIds.length) page.value = 1
    await Promise.all([player.refresh(), !result.sect && list()])
  })
}
function settings() {
  const current = home.value
  name.value = current?.name ?? ''
  joinMode.value = current?.joinMode ?? 'APPROVAL'
  announcement.value = me.value?.notice ?? ''
  ask({ title: current ? '保存宗门设置' : '开山立派', form: current ? 'edit' : 'create',
    text: current ? '改名后，全宗成员的宗门身份将同步更新。' : '须达炼气中期，建宗消耗 500 灵石。',
    action: () => {
      const body = { name: name.value.trim(), joinMode: joinMode.value, notice: announcement.value.trim().replace(/[\r\n]+/g, ' ') }
      return current ? api<Me>('/sects/me/settings', body, 'PUT') : api<Me>('/sects', body)
    } })
}
function apply(s: Sect) {
  message.value = ''
  const action = () => api<Me>(`/sects/${s.id}/apply`, { message: message.value.trim() })
  if (s.joinMode === 'OPEN') execute(action, '加入' + s.name)
  else ask({ title: '提交申请', text: '申请加入「' + s.name + '」，审批结果将通过飞书送达。', form: 'apply', action })
}
function review(id: number, approve: boolean) {
  execute(() => api<Me>(`/sects/me/applications/${id}/review`, { approve }), approve ? '批准申请' : '拒绝申请')
}
function changeRole(m: Member, role: 'ELDER' | 'DISCIPLE' | 'LEADER') {
  const transfer = role === 'LEADER'
  ask({ title: transfer ? '禅让宗主' : role === 'ELDER' ? '任命长老' : '免去长老', danger: transfer,
    text: '将「' + m.daoName + '」的职位改为' + roleName(role) + '。' + (transfer ? '你将成为' + roleName(m.role) + '，失去宗主权限。' : ''),
    action: () => api<Me>(`/sects/me/members/${m.playerId}/role`, { role }) })
}
function kick(m: Member) {
  ask({ title: '逐出宗门', text: '确定将「' + m.daoName + '」逐出宗门？', danger: true,
    action: () => api<Me>(`/sects/me/members/${m.playerId}`, undefined, 'DELETE') })
}
function depart() {
  const disband = leader.value
  ask({ title: disband ? '解散宗门' : '退出宗门', danger: true,
    text: disband ? '解散「' + home.value?.name + '」后，所有成员将成为散修，宗门资金、灵脉及待审申请将一并清除。此操作不可撤销。' : '退出「' + home.value?.name + '」后将失去宗门贡献和灵脉加成，确认退出？',
    action: () => disband ? api<Me>('/sects/me', undefined, 'DELETE') : api<Me>('/sects/me/leave', {}) })
}
function upgrade(s: Sect) {
  ask({ title: '升级灵脉', text: '消耗 ' + amount(s.nextUpgradeCost!) + ' 宗门资金，将灵脉提升至 ' + (s.spiritVeinLevel + 1) + ' 级？',
    action: () => api<Me>('/sects/me/upgrade-vein', {}) })
}
function offer(paid: boolean) {
  const action = () => api<Me>('/sects/me/checkin', { type: paid ? 'STONES' : 'FREE' })
  if (paid) ask({ title: '灵石供奉', text: '花费 50 灵石，获得 45 贡献、50 修为，宗门资金增加 60。今日不能再供奉。', action })
  else ask({ title: '吐纳供奉', text: '免费获得 10 贡献，宗门资金增加 15。今日不能再供奉。', action })
}
</script>

<template>
  <PixelPanel class="wc-social sect">
    <header ref="header" class="sc-hero">
      <PixelSceneMedia class="sc-media" poster="/assets/scenes/scene-sect-hall.webp" video-base="/assets/video/scene-sect-hall-loop" />
      <div>
        <div class="sc-row sc-gold"><img src="/assets/icons/icon_sect_token.png" alt="" width="26" />{{ home ? '仙门大殿 · ' + home.level + ' 级' : '仙门名册' }}</div>
        <h2>{{ home?.name ?? '天下宗门' }}</h2>
        <p v-if="home">宗主 {{ home.leaderName }} · 同门 {{ home.memberCount }}/{{ home.memberCap }} · {{ home.joinMode === 'OPEN' ? '免审直入' : '需审批' }}</p>
        <p v-else-if="me">炼气中期可建宗 · 需 500 灵石</p>
      </div>
      <button v-if="me && (!home || leader)" class="sc-btn gold" :disabled="pending" @click="settings">{{ home ? '宗门设置' : '开山立派' }}</button>
    </header>
    <div class="sc-row sc-between">
      <span v-if="me" class="sc-gold">{{ me.role ? roleName(me.role) + ' · 贡献 ' + amount(me.contribution) : '散修' }} · 灵石 {{ amount(balance) }}</span>
      <button class="sc-btn" :disabled="pending" @click="refresh">{{ loading ? '更新中…' : '刷新' }}</button>
    </div>
    <div v-if="(error && !dialog) || notice" class="sc-feedback" :class="{ fail: error }" role="status">{{ error || notice }}</div>
    <template v-if="me && !home">
      <div class="sc-grid">
        <article v-for="s in directory?.sects" :key="s.id" class="sc-card school">
          <div class="sc-row sc-between"><h3>{{ s.name }}</h3><span class="sc-muted">灵脉 {{ s.spiritVeinLevel }} 级</span></div>
          <div>宗主 {{ s.leaderName }} · 同门 {{ s.memberCount }}/{{ s.memberCap }}</div>
          <div class="sc-row sc-between">
            <span class="sc-muted">{{ s.joinMode === 'OPEN' ? '免审直入' : '需审批' }}</span>
            <button class="sc-btn main" :disabled="pending || full(s) || waiting(s)" @click="apply(s)">{{ waiting(s) ? '待审批' : full(s) ? '已满员' : s.joinMode === 'OPEN' ? '加入宗门' : '申请入宗' }}</button>
          </div>
        </article>
      </div>
      <p v-if="directory && !directory.total" class="sc-empty sc-muted">尚无宗门，静候道友开山立派。</p>
      <div v-if="pages > 1" class="sc-pages">
        <button class="sc-btn" :disabled="pending || page === 1" @click="go(page - 1)">上一页</button>{{ page }} / {{ pages }}
        <button class="sc-btn" :disabled="pending || page >= pages" @click="go(page + 1)">下一页</button>
      </div>
    </template>
    <template v-if="me && home">
      <div class="edict"><b>宗门公告</b>　{{ me.notice || '暂无公告' }}</div>
      <div class="sc-grid">
        <section class="sc-card school">
          <h3 class="sc-row"><img src="/assets/icons/icon_sect_vein.png" alt="" width="32" />灵脉 {{ home.spiritVeinLevel }} 级</h3>
          <div class="sc-row"><span class="boon">挂机修为 +{{ home.expPercent }}%</span><span class="boon">自然调息 +{{ home.recoveryPercent }}%</span></div>
          <div>宗门资金 <b class="sc-gold">{{ amount(me.funds) }}</b></div>
          <template v-if="home.nextUpgradeCost != null">
            <progress :max="home.nextUpgradeCost" :value="me.funds" aria-label="升级资金进度" />
            <div class="sc-row sc-between"><span class="sc-muted">升级需 {{ amount(home.nextUpgradeCost) }} 资金</span>
              <button v-if="manager" class="sc-btn main" :disabled="pending || me.funds < home.nextUpgradeCost" @click="upgrade(home)">升级灵脉</button>
            </div>
          </template>
          <span v-else class="sc-gold">灵脉已至最高等级</span>
        </section>
        <section class="sc-card school">
          <div class="sc-row sc-between"><h3>每日供奉</h3><span class="sc-muted">每日一次 · 北京时间零点重置</span></div>
          <div v-if="me.checkedInToday" class="sc-empty sc-gold">今日已供奉 · 明日再来</div>
          <template v-else>
            <button class="sc-btn offering" :disabled="pending" @click="offer(false)"><b>吐纳供奉 · 免费</b>贡献 +10　资金 +15</button>
            <button class="sc-btn offering" :disabled="pending || balance < 50" @click="offer(true)"><b>灵石供奉 · 50 灵石</b>贡献 +45　资金 +60　修为 +50</button>
          </template>
        </section>
      </div>
      <section v-if="manager" class="ledger">
        <h3>入宗审批 · {{ me.applications.length }}</h3>
        <p v-if="!me.applications.length" class="sc-muted">暂无待审申请</p>
        <article v-for="a in me.applications" :key="a.id" class="sc-row sc-between person">
          <div><b>{{ a.daoName }}</b> · {{ realm(a.realmCode) }} <span class="sc-muted">{{ stamp(a.createdAt) }}</span>
            <p>{{ a.message || '未留附言' }}</p></div>
          <div class="sc-row">
            <button class="sc-btn" :disabled="pending" @click="review(a.id, false)">拒绝</button>
            <button class="sc-btn main" :disabled="pending || full(home)" @click="review(a.id, true)">{{ full(home) ? '已满员' : '通过' }}</button>
          </div>
        </article>
      </section>
      <section class="ledger">
        <div class="sc-row sc-between"><h3>成员名册 · {{ home.memberCount }}/{{ home.memberCap }}</h3><span class="sc-muted">长老 {{ elders }}/2</span></div>
        <article v-for="m in me.members" :key="m.playerId" class="sc-row sc-between person">
          <div>
            <div class="sc-row"><b>{{ m.daoName }}{{ m.playerId === me.playerId ? '（我）' : '' }}</b>
              <span class="sc-gold">{{ roleName(m.role) }}</span>
              <span v-if="m.alchemyRank === 'JUNIOR_ALCHEMIST'" class="badge"><img src="/assets/icons/icon_badge_alchemist_jr.png" width="22" alt="" />初级炼丹师</span>
            </div>
            <div class="sc-muted">{{ realm(m.realmCode) }} · 贡献 {{ amount(m.contribution) }} · {{ stamp(m.joinedAt) }} 入宗</div>
          </div>
          <div v-if="m.playerId !== me.playerId && (leader || (manager && m.role === 'DISCIPLE'))" class="sc-row">
            <template v-if="leader">
              <button v-if="m.role === 'ELDER'" class="sc-btn" :disabled="pending" @click="changeRole(m, 'DISCIPLE')">免去长老</button>
              <button v-else class="sc-btn" :disabled="pending || elders >= 2" @click="changeRole(m, 'ELDER')">任命长老</button>
              <button class="sc-btn" :disabled="pending" @click="changeRole(m, 'LEADER')">禅让</button>
            </template>
            <button class="sc-btn danger" :disabled="pending" @click="kick(m)">逐出</button>
          </div>
        </article>
      </section>
      <div class="sc-row sc-end"><button class="sc-btn danger" :disabled="pending" @click="depart">{{ leader ? '解散宗门' : '退出宗门' }}</button></div>
    </template>
  </PixelPanel>

  <PixelModal v-if="dialog" :title="dialog.title" :dismissible="!busy" @close="close">
    <form class="wc-paper" @submit.prevent="execute(dialog.action, dialog.title)">
      <p>{{ dialog.text }}</p>
      <template v-if="dialog.form === 'create' || dialog.form === 'edit'">
        <label>宗门名 · 2～12 字<input v-model="name" required placeholder="请输入宗门名" :disabled="busy" /></label>
        <label>入宗方式<select v-model="joinMode" :disabled="busy"><option value="APPROVAL">需宗主或长老审批</option><option value="OPEN">免审直入</option></select></label>
        <label>宗门公告 · 选填<textarea v-model="announcement" rows="3" maxlength="300" :disabled="busy" placeholder="最多 300 字" /></label>
        <p v-if="dialog.form === 'create' && !canCreate" class="error-text">{{ (player.player?.realmOrder ?? 0) < 2 ? '境界尚未达到炼气中期。' : '灵石不足 500。' }}</p>
        <p v-if="name && (nameLength < 2 || nameLength > 12)" class="error-text">宗门名须为 2～12 字。</p>
      </template>
      <label v-else-if="dialog.form === 'apply'">申请留言 · 选填<input v-model="message" :disabled="busy" maxlength="120" placeholder="最多 120 字" /></label>
      <p v-if="error" role="alert" class="error-text">{{ error }}</p>
      <div class="sc-row sc-end">
        <button type="button" class="sc-btn" :disabled="busy" @click="close">取消</button>
        <button class="sc-btn" :class="dialog.danger ? 'danger' : 'main'"
          :disabled="pending || (dialog.form === 'create' && !canCreate) || ((dialog.form === 'create' || dialog.form === 'edit') && (nameLength < 2 || nameLength > 12))">
          {{ dialog.title }}
        </button>
      </div>
    </form>
  </PixelModal>
</template>

<style scoped>
.school { display:flex; flex-direction:column; gap:10px; align-items:stretch }
.school > :last-child { margin-top:auto }
.edict { margin-top:12px; padding:12px 15px; color:#45341e; background:linear-gradient(105deg,#ceba8d,#ece1bf,#d4be92); border:3px double #967347 }
.boon { padding:3px 7px; font-size:12px; background:#23473b; border:1px solid #597c64; color:#b0e6c6 }
progress { width:100%; height:9px; accent-color:#80c69f }
.offering { text-align:left; line-height:1.6; flex:1 }
.offering b { display:block; margin-bottom:5px; color:#ffdb93 }
.ledger { margin-top:18px; padding:13px 1px; border-top:3px double #8d784d }
.ledger h3 { font-size:16px; color:#ecd29f; margin:0 0 6px }
.person { padding:12px 0; border-bottom:1px dashed #586759 }
.person > :first-child { flex:1 1 215px }
.person p { white-space:pre-wrap; margin-top:6px }
.badge { display:inline-flex; align-items:center; gap:3px; color:#b7ddc4; font-size:12px }
textarea { resize:vertical }
@container social (max-width: 470px) {
  .person > :first-child { flex-basis:100% }
  .person > :last-child { gap:6px }
}
</style>
