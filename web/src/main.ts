import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { router } from './router'
import './styles/pixel-theme.css'
import './styles/cultivation.css'
import './styles/phase-five.css'
import './styles/mountain.css'
import './styles/halls.css'
import { initializePreferences } from './composables/usePreferences'
import { installAssetFallback } from './utils/assetFallback'

installAssetFallback()
initializePreferences()
createApp(App).use(createPinia()).use(router).mount('#app')
