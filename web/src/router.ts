import { createRouter, createWebHistory } from 'vue-router'
import { ApiError } from './api'
import { useAuthStore, useGameDataStore, usePlayerStore } from './stores/game'
import AuthView from './views/AuthView.vue'
import CreateRoleView from './views/CreateRoleView.vue'
import GameShell from './views/GameShell.vue'
import JourneyView from './views/JourneyView.vue'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', component: AuthView },
    { path: '/create-role', component: CreateRoleView },
    { path: '/', component: GameShell, children: [
      { path: '', redirect: '/idle' },
      ...['idle', 'explore', 'bag', 'skills', 'secret', 'market', 'sect'].map(path => ({ path, component: JourneyView })),
    ] },
    { path: '/:pathMatch(.*)*', redirect: '/idle' },
  ],
})
router.beforeEach(async to => {
  const auth = useAuthStore()
  if (!auth.token) return to.path === '/login' ? true : '/login'
  if (to.path === '/login') return '/idle'
  const player = usePlayerStore()
  try {
    await useGameDataStore().load()
    if (!player.player) await player.refresh()
    if (to.path === '/create-role') return '/idle'
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return to.path === '/create-role' ? true : '/create-role'
    if (error instanceof ApiError && (error.status === 401 || error.status === 403)) { auth.clear(); player.player = null; return '/login' }
    // Keep the form reachable so temporary backend failures can be retried.
    if (to.path === '/create-role') return true
    auth.clear(); return '/login'
  }
})
