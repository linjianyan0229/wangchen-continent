"""Encode scene loops and breakthrough and tribulation effects. Requires FFmpeg on PATH or pip install imageio-ffmpeg."""
from pathlib import Path
import argparse
import re
import shutil
import subprocess

from asset_names import asset_filename

ROOT = Path(__file__).resolve().parents[1]
RAW = ROOT / 'assets/video/raw'
OUT = ROOT / 'web/public/assets'
POSTER = 'scenes/' + asset_filename('scene-cave-idle-loop-poster.webp')
LIMITS = {'scene-cave-idle-loop': 1500000, 'scene-market-street-loop': 1500000,
          'scene-sect-hall-loop': 1500000, 'fx-breakthrough-ascend': 1000000,
          'fx-tribulation-lightning': 1000000}


def ffmpeg(*args):
    exe = shutil.which('ffmpeg')
    if not exe:
        try:
            from imageio_ffmpeg import get_ffmpeg_exe
        except ImportError:
            raise ValueError('Install FFmpeg or imageio-ffmpeg') from None
        exe = get_ffmpeg_exe()
    result = subprocess.run([exe, '-nostdin', '-hide_banner', '-y', *args], capture_output=True)
    if result.returncode:
        raise ValueError(result.stderr.decode(errors='replace')[-800:])
    return result


def verify_video(path):
    logical_name = next((name for name in LIMITS if asset_filename(name + path.suffix) == path.name), None)
    if logical_name is None or not 0 < path.stat().st_size <= LIMITS[logical_name]:
        raise ValueError(f'{path}: exceeds size limit or empty')
    info = ffmpeg('-xerror', '-i', path, '-f', 'null', '-').stderr.decode(errors='replace').split('Stream mapping:')[0]
    codec = 'vp9' if path.suffix == '.webm' else 'h264'
    if 'Audio:' in info or not re.search(rf'Video: {codec}.*1280x720.*\b18 fps', info):
        raise ValueError(f'{path}: expected silent 1280x720 18fps {codec}: {info}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--only', choices=tuple(LIMITS))
    parser.add_argument('--verify-only', action='store_true')
    args = parser.parse_args()
    (OUT / 'video').mkdir(parents=True, exist_ok=True)
    (OUT / 'scenes').mkdir(exist_ok=True)
    for name, limit in LIMITS.items():
        if args.only and name != args.only:
            continue
        if args.verify_only:
            for ext in ('webm', 'mp4'):
                verify_video(OUT / 'video' / f'{name}.{ext}')
            print('Verified', name)
            continue
        source = RAW / f'{name}.mp4'
        if not source.exists():
            raise ValueError(f'Missing source: {source}')
        if name == 'scene-cave-idle-loop':
            ffmpeg('-i', source, '-an', '-frames:v', '1', '-vf', 'scale=1280:720,format=rgb24',
                   '-c:v', 'libwebp', '-lossless', '1', OUT / POSTER)
        for ext, quality, options in [
            ('mp4', 26, ['-c:v', 'libx264', '-movflags', '+faststart']),
            ('webm', 34, ['-c:v', 'libvpx-vp9', '-b:v', '0', '-row-mt', '1', '-cpu-used', '3'])
        ]:
            path = OUT / 'video' / asset_filename(f'{name}.{ext}')
            while True:
                ffmpeg('-i', source, '-an', '-vf', 'fps=18,scale=1280:720', '-pix_fmt', 'yuv420p',
                       *options, '-threads', '4', '-crf', str(quality), path)
                if path.stat().st_size <= limit or quality >= 48:
                    break
                quality += 2
            verify_video(path)
            print(path.name, path.stat().st_size, 'CRF', quality, flush=True)


if __name__ == '__main__':
    main()
