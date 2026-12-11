<script setup lang="ts">
import type { BattleBuff, BattleUnit } from '../../types/battle'
import PixelPanel from '../pixel/PixelPanel.vue'
import PixelBar from '../pixel/PixelBar.vue'
import { battleAsset, number, text } from './battleSnapshot'

defineProps<{ unit: BattleUnit; enemy?: boolean }>()
function buffDetails(buff: BattleBuff) {
  return [text(buff.description), buff.remainingRounds != null ? '剩余 ' + buff.remainingRounds + ' 回合' : '',
    number(buff.shield) > 0 ? '护盾 ' + number(buff.shield) : '',
    number(buff.damageReduction) > 0 ? '减伤 ' + Math.round(number(buff.damageReduction) * 100) + '%' : '',
    number(buff.attackBonus) > 0 ? '攻击 +' + Math.round(number(buff.attackBonus) * 100) + '%' : '',
  ].filter(Boolean).join(' · ') || '状态生效中'
}
</script>

<template>
  <PixelPanel class="battle-unit-card" :class="{ 'battle-unit-enemy': enemy, 'battle-unit-fallen': unit.hp <= 0 }" :variant="enemy ? 'danger' : 'jade'" :aria-label="(enemy ? '敌方：' : '我方：') + unit.name">
    <header>
      <img :src="battleAsset(unit.portrait, 'actors', enemy ? 'monster_demon_wolf.png' : 'actor_cultivator_cyan.png')" alt="" />
      <div class="battle-unit-identity"><small>{{ enemy ? '妖兽 · 敌方' : '修士 · 我方' }}</small><h2>{{ unit.name }}</h2><span v-if="unit.title" class="battle-unit-title">{{ unit.title }}</span></div>
      <span v-if="unit.hp <= 0" class="battle-unit-state">倒下</span>
      <span v-if="unit.shield > 0" class="battle-shield" :title="'可吸收 ' + unit.shield + ' 点伤害'">护盾 {{ unit.shield }}</span>
    </header>
    <PixelBar :value="unit.hp" :max="unit.maxHp" label="气血 HP" kind="hp" mode="segmented" value-position="outside" />
    <PixelBar v-if="!enemy || unit.maxMp > 0" :value="unit.mp" :max="unit.maxMp" label="灵力 MP" kind="mp" mode="segmented" value-position="outside" />
    <div class="battle-buffs" :aria-label="unit.name + '的状态效果'">
      <span v-for="(buff, index) in unit.buffs" :key="String(buff.code ?? index)" class="battle-buff" tabindex="0" :aria-label="(buff.name ?? buff.code ?? '状态') + '：' + buffDetails(buff)">
        {{ buff.name ?? buff.code ?? '状态' }}<small v-if="buff.remainingRounds != null"> {{ buff.remainingRounds }} 回合</small>
        <span class="battle-buff-tooltip" role="tooltip">{{ buffDetails(buff) }}</span>
      </span>
      <small v-if="!unit.buffs.length">{{ unit.hp <= 0 ? '气息已止' : '气息平稳 · 无附加状态' }}</small>
    </div>
  </PixelPanel>
</template>

<style scoped>
.battle-unit-card { padding: 20px; min-width: 0; border-color: #779985; background: linear-gradient(125deg, #213e38f5, #102c27f5); box-shadow: 0 0 0 2px #10251e, inset 0 0 0 1px #b2bc8d, inset 0 0 0 5px #183b33; }
.battle-unit-card header { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 10px; margin-bottom: 10px; }
.battle-unit-card header img { width: 38px; height: 42px; flex: none; object-fit: contain; background: #0a211e; border: 1px solid #7b9880; box-shadow: inset 0 0 0 2px #1d3d32; }
.battle-unit-identity { flex: 1; min-width: 0; }
.battle-unit-card h2 { font-size: clamp(15px, 1.6vw, 23px); letter-spacing: 2px; overflow-wrap: anywhere; line-height: 1.4; color: #e1e5cb; }
.battle-unit-card header small { display: block; color: #aec5b0; font-size: 10px; letter-spacing: 2px; line-height: 1.6; }
.battle-unit-title { display: block; color: #dba8a0; font-size: 10px; overflow-wrap: anywhere; margin-top: 2px; }
.battle-shield, .battle-unit-state { color: #eed28d; font-size: 11px; max-width: 100%; overflow-wrap: anywhere; padding: 3px 5px; background: #293d2d; border: 1px solid #a4935c; }
.battle-unit-state { color: #e7b2a8; border-color: #aa7566; background: #3a2724; }
.battle-unit-enemy { border-color: #a65b55; background: linear-gradient(130deg, #422c2df5, #281e23f5); box-shadow: 0 0 0 2px #2c1718, inset 0 0 0 1px #d18c7e, inset 0 0 0 5px #382326; }
.battle-unit-enemy h2 { color: #f1d5ca; }.battle-unit-enemy header small { color: #e2a39c; }
.battle-unit-card :deep(.bar-row) { display: grid; grid-template-columns: 52px minmax(0, 1fr) auto; align-items: center; gap: 8px; margin-bottom: 8px; font-size: 10px; }
.battle-unit-card :deep(.bar-row > span) { position: static; color: #c0d4b6; font-size: inherit; }
.battle-unit-card :deep(.pixel-bar) { position: relative; min-width: 0; height: 20px; border: 2px solid #729077; background: #091b16; }
.battle-unit-card :deep(.pixel-bar > div) { height: 100%; transition: none; background: #78b47a; border-top-color: #b8d995; }
.battle-unit-card :deep(.pixel-bar.mp > div) { background: #6cbbd7; border-top-color: #b0e0e8; }
.battle-unit-enemy :deep(.pixel-bar.hp) { border-color: #b56b63; background: #241315; }
.battle-unit-enemy :deep(.pixel-bar.hp > div) { background: #d76e67; border-top-color: #eea08c; }
/* Retain the same DOM and a local overlay when the shared segmented mask is unavailable. */
.battle-unit-card :deep(.pixel-bar)::after { content: ''; position: absolute; inset: 0; background: repeating-linear-gradient(90deg, transparent 0, transparent calc(5% - 2px), #10251fdd calc(5% - 2px), #10251fdd 5%); pointer-events: none; }
.battle-unit-card :deep(.bar-value) { padding: 1px 4px; background: #0a1e1b; color: #fff4da; font-family: inherit; font-size: 11px; line-height: 16px; }
.battle-buffs { position: relative; display: flex; flex-wrap: wrap; gap: 5px; min-height: 20px; align-items: center; }
.battle-buff { max-width: 100%; font-size: 10px; padding: 3px 5px; border: 1px solid #7f956c; background: #142b24; color: #d9e1b9; overflow-wrap: anywhere; line-height: 1.5; }
.battle-buff > small { font-size: inherit; white-space: nowrap; color: #bbd297; }
.battle-buff-tooltip { position: absolute; z-index: 10; top: calc(100% + 5px); left: 0; min-width: 150px; max-width: min(220px, 70vw); padding: 7px 9px; border: 1px solid #b7a476; background: #0d251ff5; color: #e6dfc2; line-height: 1.7; font-size: 11px; pointer-events: none; visibility: hidden; box-shadow: 2px 3px #061710; }
.battle-buff:focus-visible .battle-buff-tooltip { visibility: visible; }
@media (hover: hover) { .battle-buff:hover .battle-buff-tooltip { visibility: visible; } }
.battle-unit-enemy .battle-buff-tooltip { left: auto; right: 0; }
.battle-buff:focus-visible { outline: 2px solid #f0d08c; outline-offset: 3px; }
.battle-buffs > small { color: #b0c3a7; font-size: 10px; overflow-wrap: anywhere; }
@media (max-width: 700px) {
  .battle-unit-card header { gap: 6px; margin-bottom: 8px; }
  .battle-unit-card header img { width: 26px; height: 32px; }
  .battle-unit-card header small { font-size: 9px; letter-spacing: 0; }
  .battle-unit-card h2 { font-size: 14px; letter-spacing: 0; }
  .battle-unit-title, .battle-shield, .battle-unit-state { font-size: 10px; }
  .battle-unit-card :deep(.bar-row) { grid-template-columns: minmax(0, 1fr) auto; gap: 3px 6px; margin-bottom: 6px; font-size: 10px; }
  .battle-unit-card :deep(.bar-value) { font-size: 10px; }
  .battle-unit-card :deep(.pixel-bar) { height: 20px; }
  .battle-buffs > small, .battle-buff { font-size: 9px; }
}
@media (prefers-reduced-motion: reduce) { .battle-unit-card :deep(*) { transition: none; } }
</style>
