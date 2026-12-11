# Fusion Pixel 12px / 简体中文像素字体

Official release: https://github.com/TakWolf/fusion-pixel-font/releases/tag/2026.11.10
Pinned commit: a38a5de9cc099ce28da3cab9f9411aa83cc7a3e9
Font license: SIL Open Font License 1.1. The unchanged OFL.txt and all three
LICENSES/ notices from the release are included. This permits self hosting,
embedding and commercial use under the OFL; retain these notices.

This is the complete upstream zh-Hans monospaced file, not a game-text subset.
It contains 37,939 mapped characters and occupies
689,044 bytes (672.9 KiB). Current game Hanzi and CJK punctuation all pass.
The upstream font covers 6,727/6,763 GB2312 Hanzi; the 36 missing rare Hanzi
are listed in SOURCE.json. Do not describe it as complete GB2312 coverage.
Use the system fallback for unsupported future player names or emoji.

Recommended integration (this file does not modify frontend styles):

```css
@font-face {
  font-family: 'Fusion Pixel';
  src: url('/fonts/fusion-pixel-12px-monospaced-zh_hans.otf.woff2') format('woff2');
  font-style: normal;
  font-weight: 400;
  font-display: swap;
}

/* Apply in the frontend's existing styles. */
font-family: 'Fusion Pixel', 'PingFang SC', 'Microsoft YaHei', monospace;
font-variant-numeric: tabular-nums;
```

The internal family is 'Fusion Pixel 12px Mono zh-Hans'; the web alias above
is 'Fusion Pixel'. Native pixel size is 12px; 12px/24px/36px preserve integer
pixel scaling. Only regular 400 is shipped; synthetic bold is optional.

Reinstall with scripts/install_pixel_font.py, or verify offline with
scripts/install_pixel_font.py --verify-only using .local/pixel-venv Python.
The local Python environment needs fonttools[woff]. SOURCE.json records exact
source URLs, version, font/archive/license SHA-256 values and coverage.
