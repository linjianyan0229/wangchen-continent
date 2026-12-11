import type { Config } from 'tailwindcss'
export default {
  content: ['./index.html', './src/**/*.{vue,ts}'],
  theme: { extend: { colors: { void: '#0F1A19', jade: '#2F7A6A', panel: '#182D2B', scroll: '#E7D9BC', bronze: '#7A5E3E', gold: '#E2B44C' } } },
  plugins: [],
} satisfies Config
