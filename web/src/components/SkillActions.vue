<script setup lang="ts">
import type { OwnedSkill, SkillData } from '../types'
import PixelButton from './pixel/PixelButton.vue'

defineProps<{ skill: SkillData; owned: OwnedSkill; disabled: boolean }>()
defineEmits<{ main: [skill: SkillData]; slot: [code: string, slot: number | null] }>()
</script>

<template>
  <PixelButton v-if="skill.type === 'CULTIVATION'" type="button" tone="gold" :disabled="disabled || owned.isMainCultivation"
    @click="$emit('main', skill)">{{ owned.isMainCultivation ? '正在主修' : '设为主修' }}</PixelButton>
  <span v-else-if="skill.type === 'COMBAT'" class="skill-keys" role="group" aria-label="选择神通槽位">
    装配
    <button v-for="slot in [1, 2, 3, 4]" :key="slot" type="button" class="pixel-button" :disabled="disabled"
      :aria-pressed="owned.combatSlot === slot" :class="{ 'button-gold': owned.combatSlot === slot }"
      :aria-label="owned.combatSlot === slot ? `移出第${slot}槽的${skill.name}` : `${skill.name}装配到第${slot}槽`"
      @click="$emit('slot', skill.code, owned.combatSlot === slot ? null : slot)">{{ slot }}</button>
  </span>
</template>

<style scoped>
.skill-keys { display: inline-flex; align-items: center; gap: 5px; color: var(--gold-bright); font-size: 13px }
.skill-keys button.pixel-button { min-width: 36px; padding: 6px; font-size: 14px }
</style>
