<script setup lang="ts">
defineProps<{ gm?: boolean; compact?: boolean }>()
</script>
<template>
  <p class="hardcore-notice" :class="{ compact }">
    <strong>望尘法则</strong>
    <template v-if="compact">普通修士战败身亡即永久销号；不敌请及时服药或尝试逃跑，逃跑可能失败。</template>
    <template v-else>每个 IP 仅限持有 1 个存活账号，共用网络的道友共用名额。普通修士战斗气血归零、战败身亡将永久删除账号、角色及其物品；销号后释放账号名、道号和 IP 名额，可重新注册。切换网络可登录原账号。逃跑成功、超时撤退和普通突破失败不销号，高阶渡劫可能致死。</template>
    身怀替劫灵偶可于野外战败或高阶渡劫致死时代死一次。
    <small v-if="gm">GM 默认受战败保号保护；若服务端开启 GM 永久死亡，同样会销号，以实际战斗结算为准。</small>
  </p>
</template>
<style scoped>
.hardcore-notice { padding: 12px; border: 1px solid #a9694d; background: #622d2119; color: #f0c1a1; font-size: 12px; line-height: 1.9; overflow-wrap: anywhere; }
.hardcore-notice strong { display: block; color: inherit; margin-bottom: 4px; letter-spacing: 2px; }
.hardcore-notice small { display: block; font-size: 11px; margin-top: 6px; }
.hardcore-notice.compact { font-size: 10px; padding: 8px; line-height: 1.7; margin: 0; }
</style>
