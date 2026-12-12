import { effectScope, watch, type EffectScope } from 'vue'
import { usePreferences } from '../composables/usePreferences'

const preferences = usePreferences()
const sources = new Map<AudioScheduledSourceNode, () => void>()
let audio: AudioContext | null = null
let noise: AudioBuffer | null = null
let scope: EffectScope | undefined
let users = 0

function unlock(event: Event) {
  if (!event.isTrusted || preferences.sound !== true || !users) return
  try {
    if (!audio || audio.state === 'closed') { audio = new AudioContext(); noise = null }
    if (audio.state !== 'running') void audio.resume().catch(() => {})
  } catch { /* Unsupported or blocked audio must never interrupt combat. */ }
}

/** Stop current and scheduled voices; keep the context and input listeners usable. */
export function stopPixelAudio(): void {
  for (const [source, disconnect] of sources) {
    try { source.stop() } catch { /* The voice may already have ended. */ }
    disconnect()
  }
}

/** Mount without creating audio; dispose once on unmount (shared mounts are safe). */
export function initializePixelAudio(): () => void {
  if (typeof document === 'undefined') return () => {}
  if (users++ === 0) {
    document.addEventListener('click', unlock, true)
    document.addEventListener('keydown', unlock, true)
    scope = effectScope(true)
    scope.run(() => watch(() => preferences.sound, enabled => {
      if (enabled !== true) stopPixelAudio()
    }, { flush: 'sync' }))
  }
  let mounted = true
  return () => {
    if (!mounted) return
    mounted = false
    if (--users > 0) return
    document.removeEventListener('click', unlock, true)
    document.removeEventListener('keydown', unlock, true)
    scope?.stop(); scope = undefined
    stopPixelAudio()
    const closing = audio
    audio = null; noise = null
    try { if (closing && closing.state !== 'closed') void closing.close().catch(() => {}) } catch { /* Already unavailable. */ }
  }
}

function voice(type: OscillatorType | 'noise', from: number, to: number, duration: number, volume: number, delay = 0, filterType: BiquadFilterType = 'lowpass') {
  const context = audio
  if (preferences.sound !== true || !users || !context || context.state !== 'running' || sources.size >= 48) return
  const nodes: AudioNode[] = []
  let source: AudioScheduledSourceNode | undefined
  const disconnect = () => {
    if (source) { source.onended = null; sources.delete(source) }
    nodes.forEach(node => node.disconnect())
  }
  try {
    const start = context.currentTime + delay, end = start + duration
    const gain = context.createGain(); nodes.push(gain)
    const filter = context.createBiquadFilter(); nodes.push(filter)
    filter.type = filterType; filter.Q.value = .7
    filter.frequency.setValueAtTime(type === 'noise' ? from : 12000, start)
    if (type === 'noise') {
      if (!noise) {
        noise = context.createBuffer(1, Math.ceil(context.sampleRate * .3), context.sampleRate)
        const data = noise.getChannelData(0)
        for (let i = 0; i < data.length; i++) data[i] = Math.random() * 2 - 1
      }
      const buffer = context.createBufferSource(); source = buffer; nodes.push(buffer)
      buffer.buffer = noise
      filter.frequency.exponentialRampToValueAtTime(to, end)
    } else {
      const oscillator = context.createOscillator(); source = oscillator; nodes.push(oscillator)
      oscillator.type = type
      oscillator.frequency.setValueAtTime(from, start)
      oscillator.frequency.exponentialRampToValueAtTime(to, end)
    }
    gain.gain.setValueAtTime(.0001, start)
    gain.gain.linearRampToValueAtTime(volume, start + .003)
    gain.gain.exponentialRampToValueAtTime(.0001, end)
    source.connect(filter); filter.connect(gain); gain.connect(context.destination)
    sources.set(source, disconnect); source.onended = disconnect
    source.start(start); source.stop(end)
  } catch {
    try { source?.stop() } catch { /* A partially built voice may not have started. */ }
    disconnect()
  }
}

export function playSlash(): void { voice('noise', 7200, 1400, .09, .045, 0, 'highpass') }
export function playCastChime(): void {
  voice('triangle', 523.25, 659.25, .08, .035)
  voice('triangle', 783.99, 1046.5, .08, .035, .04)
}
export function playHitLight(): void {
  voice('square', 180, 55, .07, .025)
  voice('noise', 900, 160, .05, .045)
}
export function playHitHeavy(): void {
  voice('square', 95, 32, .14, .035)
  voice('noise', 680, 70, .14, .07)
}
export function playThunder(): void {
  voice('noise', 1200, 65, .26, .075)
  voice('sawtooth', 1700, 80, .09, .025)
}
export function playShieldBlock(): void {
  voice('sine', 1568, 1480, .13, .035)
  voice('sine', 2352, 2220, .115, .018, .015)
}
export function playHeal(): void {
  ;[523.25, 587.33, 659.25, 783.99, 880].forEach((hz, i) => voice('triangle', hz, hz, .08, .022, i * .025))
}
export function playFlee(): void { voice('noise', 2600, 180, .14, .05, 0, 'bandpass') }
