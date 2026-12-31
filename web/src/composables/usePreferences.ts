import { computed, reactive, ref, watch } from 'vue'

const systemMotion = typeof matchMedia === 'function' ? matchMedia('(prefers-reduced-motion: reduce)') : null
const connection = typeof navigator === 'undefined' ? undefined :
  (navigator as Navigator & { connection?: EventTarget & { saveData?: boolean } }).connection
const reduced = ref(systemMotion?.matches ?? false)
export const savingData = ref(connection?.saveData ?? false)
const preferences = reactive({ sound: false, reduceMotion: false,
  dynamicVideo: typeof matchMedia === 'function' && !matchMedia('(max-width: 767px), (pointer: coarse)').matches })
export const sceneVideoEnabled = computed(() => preferences.dynamicVideo && !preferences.reduceMotion && !reduced.value && !savingData.value)
let audio: AudioContext | null = null
let initialized = false

export function usePreferences() { return preferences }

/** Small local UI tones; no audio files or background playback. */
export function initializePreferences() {
  if (initialized) return
  initialized = true
  systemMotion?.addEventListener?.('change', e => { reduced.value = e.matches })
  connection?.addEventListener('change', () => { savingData.value = !!connection.saveData })
  try {
    const saved = JSON.parse(localStorage.getItem('wangchen-preferences') ?? '{}')
    preferences.sound = saved.sound === true
    if (typeof saved.dynamicVideo === 'boolean') preferences.dynamicVideo = saved.dynamicVideo
    preferences.reduceMotion = saved.reduceMotion === true
  } catch { /* Defaults also work when storage is unavailable. */ }
  watch(preferences, value => {
    document.documentElement.dataset.motion = value.reduceMotion ? 'reduce' : 'system'
    try { localStorage.setItem('wangchen-preferences', JSON.stringify(value)) } catch { /* Preferences still apply for this page. */ }
  }, { immediate: true })
  document.addEventListener('click', event => {
    if (!preferences.sound || !(event.target instanceof Element)) return
    const control = event.target.closest('button:not(:disabled), a[href]')
    if (!control || control.getAttribute('aria-disabled') === 'true') return
    try {
      audio ??= new AudioContext()
      if (audio.state === 'suspended') void audio.resume().catch(() => {})
      const oscillator = audio.createOscillator(), gain = audio.createGain()
      oscillator.type = 'triangle'
      oscillator.frequency.setValueAtTime(control.matches('.button-gold') ? 660 : 440, audio.currentTime)
      oscillator.frequency.exponentialRampToValueAtTime(330, audio.currentTime + .07)
      gain.gain.setValueAtTime(.025, audio.currentTime)
      gain.gain.exponentialRampToValueAtTime(.001, audio.currentTime + .08)
      oscillator.connect(gain); gain.connect(audio.destination)
      oscillator.start(); oscillator.stop(audio.currentTime + .08)
      oscillator.onended = () => { oscillator.disconnect(); gain.disconnect() }
    } catch { /* Unsupported audio never blocks gameplay. */ }
  })
}
