"""在 Windows 项目 .local/ 内准备 Java 21、Maven 和 PostgreSQL 16。"""
from __future__ import annotations

import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import sys
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / '.local'
TOOLS = LOCAL / 'tools'
RUNTIME = Path(os.environ.get('LOCALAPPDATA', str(LOCAL))) / 'WangchenDev' / hashlib.sha256(str(ROOT).encode('utf-8')).hexdigest()[:12]
SOURCES = {
    'jdk': 'https://download.visualstudio.microsoft.com/download/pr/8655481c-e073-4a0f-9299-24a100f77097/b06c72832c1cb5c16bd85a1fba2c309d/microsoft-jdk-21.0.13.1-windows-x64.zip',
    'maven': 'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.11/apache-maven-3.9.11-bin.zip',
    'postgres': 'https://get.enterprisedb.com/postgresql/postgresql-16.11-1-windows-x64-binaries.zip',
}


def prepare(name: str, url: str) -> tuple[str, str]:
    # PostgreSQL initdb on Windows embeds its installation path in UTF-8 SQL;
    # keep both its binaries and runtime files outside non-ASCII repo paths.
    target = RUNTIME / 'tools' / name if name == 'postgres' else TOOLS / name
    marker = target / '.complete'
    if marker.exists():
        return name, str(target)
    archive = LOCAL / 'downloads' / f'{name}.zip'
    archive.parent.mkdir(parents=True, exist_ok=True)
    if not archive.exists():
        partial = archive.with_suffix('.zip.part')
        print(f'下载 {name} ...', flush=True)
        with urllib.request.urlopen(url, timeout=120) as response, partial.open('wb') as output:
            while block := response.read(1024 * 1024):
                output.write(block)
        partial.replace(archive)
    if name == 'maven':
        with urllib.request.urlopen(url + '.sha512', timeout=30) as response:
            expected = response.read().decode('ascii').strip().split()[0]
        if hashlib.sha512(archive.read_bytes()).hexdigest() != expected:
            raise RuntimeError('Maven SHA-512 校验失败，请移除 .local/downloads/maven.zip 后重试')
    print(f'解压 {name} ...', flush=True)
    target.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(archive) as zipped:
        for entry in zipped.infolist():
            parts = Path(entry.filename).parts
            if len(parts) < 2:
                continue
            relative = Path(*parts[1:])
            if name == 'postgres' and relative.parts[0] not in {'bin', 'lib', 'share'}:
                continue
            destination = (target / relative).resolve()
            if not destination.is_relative_to(target.resolve()):
                raise RuntimeError(f'压缩包路径越界：{entry.filename}')
            if entry.is_dir():
                destination.mkdir(parents=True, exist_ok=True)
            else:
                destination.parent.mkdir(parents=True, exist_ok=True)
                with zipped.open(entry) as source, destination.open('wb') as output:
                    while block := source.read(1024 * 1024):
                        output.write(block)
    marker.write_text(url + '\n', encoding='utf-8')
    return name, str(target)


def main() -> None:
    if os.name != 'nt':
        sys.exit('此可选引导脚本适用于 Windows x64；其他平台请使用 Docker 或已安装的 Java 21 / Maven。')
    TOOLS.mkdir(parents=True, exist_ok=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        installed = dict(pool.map(lambda entry: prepare(*entry), SOURCES.items()))
    (LOCAL / 'toolchain.json').write_text(json.dumps(installed, indent=2), encoding='utf-8')
    (LOCAL / 'runtime.json').write_text(json.dumps({'root': str(RUNTIME)}, indent=2), encoding='utf-8')
    print('工具链已就绪。运行 .\\scripts\\start-local.ps1 启动项目。', flush=True)


if __name__ == '__main__':
    main()

