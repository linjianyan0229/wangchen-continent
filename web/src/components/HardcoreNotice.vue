<script setup lang="ts">
defineProps<{ gm?: boolean; compact?: boolean; registration?: boolean }>()
</script>
<template>
  <section v-if="registration" class="hardcore-notice registration" aria-label="望尘法则">
    <strong>仙途险恶 · 身陨道消</strong>
    <ul class="risk-summary">
      <li>同一 IP 仅限 1 个存活账号，共用网络会共用名额。</li>
      <li>普通修士野外战败身亡且未获替劫保护时，账号、角色和物品会被永久删除。</li>
    </ul>
    <details>
      <summary>查看完整规则</summary>
      <ul>
        <li>替劫灵偶可在野外战败或高阶渡劫致死时代死一次。高阶渡劫的致命雷击可能销号。</li>
        <li>普通突破失败、野外战斗逃跑成功或超时撤退均不销号。逃跑可能失败，不敌时请及时服药。</li>
        <li>单人副本和组队秘境均有失败保护，战败不销号。</li>
        <li>销号后释放账号名、道号和 IP 名额，可重新注册。切换网络也可登录原账号。</li>
      </ul>
    </details>
  </section>
  <p v-else class="hardcore-notice" :class="{ compact }">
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
.registration strong { color:#f6a595 }
.registration { background:#130f10c9; border:0; border-left:2px solid var(--cinnabar); color:var(--text-primary); padding: 8px 10px; font-size: 13px; line-height: 1.55; }
.registration ul { margin: 0; padding-inline-start: 1.3em; }
.registration li + li { margin-top: 3px; }
.registration details { margin-top: 6px; }
.registration summary { width: fit-content; cursor: pointer; text-decoration: underline; text-underline-offset: 3px; }
.registration summary:focus-visible { outline: 2px solid currentColor; outline-offset: 3px; }
.registration details ul { margin-top: 6px; }
</style>
