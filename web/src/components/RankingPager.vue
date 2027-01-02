<script setup lang="ts">
defineProps<{ page: number; pages: number; busy: boolean }>()
defineEmits<{ change: [page: number] }>()
</script>

<template>
  <nav v-if="pages > 1" class="ranking-pages">
    <button :disabled="busy || page <= 1" @click="$emit('change', page - 1)">上一页</button>
    <span aria-live="polite">第 {{ page }} / {{ pages }} 页</span>
    <button :disabled="busy || page >= pages" @click="$emit('change', page + 1)">下一页</button>
  </nav>
</template>

<style scoped>
.ranking-pages {
  position: sticky; bottom: 0; display: flex; justify-content: center; align-items: center; gap: 12px;
  margin-top: 4px; padding: 4px; background: var(--ink-glass-strong); color: var(--gold-bright); font-size: 13px;
}
.ranking-pages button { min-height: 34px; padding: 5px 12px; }
</style>
