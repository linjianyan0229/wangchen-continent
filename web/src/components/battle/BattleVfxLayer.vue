<script setup lang="ts">
import { computed } from 'vue'
import type { BattleSide } from '../../types/battle'
import { isSupportVfx, solidVfx, type Playback } from './battleChoreography'
import { vfxAsset } from '../../utils/assets'
const props = defineProps<{ playback: Playback | null }>()
const frames = computed(() => {
  const p = props.playback
  if (!p) return []
  const { event, phase, move } = p
  const target = move.move === 'self' || move.move === 'flee' ? event.actor : event.target
  const main = phase === 'CAST' ? move.cast : phase === 'RELEASE' ? move.release : phase === 'IMPACT' ? move.impact ?? (event.actor === event.target ? move.release : undefined) : move.end
  const result: { name: string; side: BattleSide; extra?: string }[] = []
  if (main) result.push({ name: main, side: phase === 'CAST' ? event.actor : isSupportVfx(main) ? event.effectTarget ?? target : target })
  // Reduced playback only visits IMPACT, so include the caster's finishing aura here.
  if (phase === 'IMPACT' && p.reduced && event.effectTarget && move.end && isSupportVfx(move.end)) {
    result.push({ name: move.end, side: event.effectTarget })
  }
  if (phase === 'IMPACT' && !event.dodged) {
    if (event.damage > 0 || event.shieldAbsorbed > 0) {
      const generic = event.crit || event.killed || event.kind === 'CAST_SKILL' ? 'vfx_heavy_hit' : 'vfx_hit_spark'
      if (generic !== main) result.push({ name: generic, side: target, extra: 'feedback' })
      if (event.actionCode === 'skill_sword_qi') result.push({ name: 'vfx_hit_spark', side: target, extra: 'feedback' })
    }
    if (event.shieldAbsorbed > 0) result.push({ name: 'vfx_shield_block', side: target, extra: 'block' })
    if (event.shieldBroken) result.push({ name: 'vfx_shield_end', side: target, extra: 'break' })
  }
  return result
})
const special = computed(() => ['CAST', 'RELEASE'].includes(props.playback?.phase ?? '') && ['skill_sword_qi', 'skill_thunder', 'skill_frost_prison', 'skill_fire_lotus', 'skill_star_aegis',
  'skill_metal_sword_array', 'skill_wind_blade', 'skill_earth_bastion', 'skill_water_mirror', 'skill_wood_vine_bloom', 'skill_void_sword_fall'].includes(props.playback?.event.actionCode ?? ''))
</script>
<template>
  <div class="battle-vfx-layer" :class="{ 'vfx-reduced': playback?.reduced }" aria-hidden="true">
    <div v-if="special && !playback?.reduced" class="vfx-dim"></div>
    <span v-if="special" class="vfx-action-name">【{{ playback?.event.actionName }}】</span>
    <img v-for="(frame, index) in frames" :key="playback!.key + '-' + playback!.phase + '-' + index" class="vfx-frame"
      :class="['vfx-' + frame.side, 'phase-' + playback!.phase.toLowerCase(), 'move-' + playback!.move.move, frame.extra,
        { solid: solidVfx.has(frame.name), reverse: playback!.event.actor === 'enemy' && !['vfx_deer_sword_wave', 'vfx_wolf_claw_slash', 'vfx_sword_spirit_rain'].includes(frame.name) }]"
      :style="{
        '--origin-x': `var(--${playback!.event.actor}-x)`, '--origin-y': `var(--${playback!.event.actor}-y)`,
        '--windup': `var(--${playback!.event.actor}-windup)`,
        '--target-x': `var(--${frame.side}-x)`, '--target-y': `var(--${frame.side}-y)`,
      }"
      :src="vfxAsset(frame.name)" alt="" />
  </div>
</template>
<style scoped>
.battle-vfx-layer { position: absolute; inset: 0; pointer-events: none; z-index: 3; }
.vfx-dim { position: absolute; inset: 0; background: #000; opacity: .18; }
.vfx-action-name { position: absolute; top: 19%; left: 0; width: 100%; text-align: center; color: #f5e0a4; font-size: clamp(13px, 1.6vw, 21px); text-shadow: 2px 2px #1d2233; animation: vfx-name 360ms both; }
.vfx-frame {
  position: absolute; left: var(--target-x); top: var(--target-y);
  width: clamp(106px, var(--actor-size) * 1.25, 300px); height: auto; aspect-ratio: 1;
  object-fit: contain; image-rendering: pixelated; mix-blend-mode: screen;
  transform: translate(-50%, -50%); animation: vfx-impact 220ms steps(5) both;
}
.vfx-frame.solid { mix-blend-mode: normal; }
.vfx-frame.phase-cast { animation: vfx-cast 200ms steps(5) both, vfx-windup 160ms ease-out both; }
.vfx-frame.phase-release { animation: vfx-release 240ms steps(5) both; }
.vfx-frame.move-self.phase-release { animation: vfx-release 240ms steps(5) both, vfx-windup 160ms ease-in reverse both; }
.vfx-frame.move-projectile.phase-release { animation: vfx-projectile 240ms linear both; }
.vfx-frame.move-projectile.phase-release.reverse { --mirror: -1; }
/* The lightning and falling sword touch the ground 87% down their square frames. */
.vfx-frame.move-thunder.phase-release { top: var(--strike-y); width: min(95cqh, 300px, var(--actor-width) * 1.3); animation: vfx-thunder 240ms steps(4) both; }
.vfx-frame.move-melee.reverse.phase-release { --mirror: -1; }
.vfx-frame.phase-finish { animation: vfx-finish 160ms steps(5) both; }
.vfx-frame.feedback { width: clamp(86px, var(--actor-size), 240px); }
.vfx-frame.block { animation: vfx-impact 180ms steps(4) both; }.vfx-frame.break { animation-delay: 65ms; animation-duration: 155ms; }
@keyframes vfx-windup { from { translate: 0; } to { translate: var(--windup); } }
@keyframes vfx-cast { from { opacity: .15; transform: translate(-50%, -50%) scale(.7); } to { opacity: 1; transform: translate(-50%, -50%) scale(1); } }
@keyframes vfx-release { from { opacity: .4; transform: translate(-50%, -50%) scaleX(var(--mirror, 1)) scale(.8); } to { opacity: 1; transform: translate(-50%, -50%) scaleX(var(--mirror, 1)); } }
@keyframes vfx-projectile {
  from { left: calc(var(--origin-x) + var(--windup)); top: var(--origin-y); transform: translate(-50%, -50%) scaleX(var(--mirror, 1)) scale(.65); }
  to { left: var(--target-x); top: var(--target-y); transform: translate(-50%, -50%) scaleX(var(--mirror, 1)) scale(1.1); }
}
@keyframes vfx-thunder { from { opacity: .2; transform: translate(-50%, -137%); } to { opacity: 1; transform: translate(-50%, -87%); } }
@keyframes vfx-impact { 0% { opacity: .85; transform: translate(-50%, -50%) scale(.8); } 30% { opacity: 1; transform: translate(-50%, -50%) scale(1.12); } 100% { opacity: 0; transform: translate(-50%, -50%) scale(1); } }
@keyframes vfx-finish { from { opacity: .75; } to { opacity: 0; transform: translate(-50%, -56%); } }
@keyframes vfx-name { from { opacity: 0; transform: translateY(6px); } 35%, 75% { opacity: 1; } to { opacity: 0; transform: translateY(-4px); } }
.vfx-reduced .vfx-frame { animation: vfx-static 180ms linear both !important; left: var(--target-x); transform: translate(-50%, -50%); }
@keyframes vfx-static { from { opacity: .4; } to { opacity: 1; } }
@media (prefers-reduced-motion: reduce) { .vfx-frame { animation: vfx-static 180ms linear both !important; } }
</style>
