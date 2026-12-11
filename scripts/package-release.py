#!/usr/bin/env python3
"""Package a committed release using only the Python standard library."""

from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path, PurePosixPath


def git(root: Path, *args: str) -> bytes:
    return subprocess.check_output(["git", "-C", str(root), *args], stderr=subprocess.PIPE)


def check_version(root: Path, tag: str) -> str:
    # Exclude build metadata (+) because it is not a valid container tag.
    match = re.fullmatch(r"v((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?)", tag)
    if not match or len(tag) > 128:
        raise ValueError("Use a version tag such as v0.1.0 or v0.2.0-rc.1 (no + metadata).")
    version = match.group(1)
    pom = ET.parse(root / "server/pom.xml").getroot()
    namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
    versions = {
        "tag": version,
        "server/pom.xml": pom.findtext("m:version", namespaces=namespace),
        "web/package.json": json.loads((root / "web/package.json").read_text(encoding="utf-8"))["version"],
    }
    lock = json.loads((root / "web/package-lock.json").read_text(encoding="utf-8"))
    versions["web/package-lock.json"] = lock.get("version")
    versions["web/package-lock.json packages['']"] = lock.get("packages", {}).get("", {}).get("version")
    if any(value != version for value in versions.values()):
        raise ValueError("Release versions differ: " + json.dumps(versions, ensure_ascii=False))
    print(f"Release version matches Maven, npm and lockfile: {tag}")
    return version


def validate_source(root: Path) -> int:
    # Package the committed revision, never the caller's untracked runtime files.
    for args in [("diff", "--quiet", "HEAD", "--"), ("diff", "--cached", "--quiet", "HEAD", "--")]:
        result = subprocess.run(["git", "-C", str(root), *args], check=False)
        if result.returncode:
            raise ValueError("Commit tracked changes before packaging a release.")
    entries = git(root, "ls-tree", "-r", "--name-only", "-z", "HEAD").decode("utf-8").split("\0")
    forbidden = {".local", ".git", "node_modules", "target"}
    for name in filter(None, entries):
        path = PurePosixPath(name)
        if (forbidden.intersection(path.parts) or name.startswith("web/dist/")
                or (path.name.startswith(".env") and path.name != ".env.example")
                or path.suffix.lower() in {".pem", ".key", ".p12", ".pfx"}):
            raise ValueError(f"Refusing to package a tracked runtime or credential file: {name}")
    required = {
        "docker-compose.yml", ".env.example", "server/Dockerfile", "server/pom.xml",
        "web/Dockerfile", "web/package.json", "web/package-lock.json",
        "deploy/nginx/nginx.conf", "deploy/nginx/default.conf", "deploy/nginx/proxy-headers.conf",
        "docs/RELEASE.md", "README.md",
    }
    missing = sorted(required.difference(entries))
    if missing:
        raise ValueError("Deployment source is incomplete: " + ", ".join(missing))
    return int(git(root, "show", "-s", "--format=%ct", "HEAD").strip())


def gzip_file(source: Path, destination: Path) -> None:
    with source.open("rb") as incoming, destination.open("wb") as outgoing:
        with gzip.GzipFile(filename="", mode="wb", fileobj=outgoing, mtime=0) as compressed:
            shutil.copyfileobj(incoming, compressed)


def frontend_archive(dist: Path, destination: Path, timestamp: int) -> None:
    if not (dist / "index.html").is_file():
        raise ValueError("Frontend dist/index.html is missing; run npm --prefix web run build.")
    with destination.open("wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as compressed:
            with tarfile.open(fileobj=compressed, mode="w|", format=tarfile.PAX_FORMAT) as archive:
                for path in sorted(dist.rglob("*")):
                    if path.is_symlink() or not (path.is_file() or path.is_dir()):
                        raise ValueError(f"Unsupported frontend artifact entry: {path}")
                    info = archive.gettarinfo(str(path), arcname="dist/" + path.relative_to(dist).as_posix())
                    info.uid = info.gid = 0
                    info.uname = info.gname = ""
                    info.mtime = timestamp
                    info.mode = 0o755 if path.is_dir() else 0o644
                    info.pax_headers = {}
                    if path.is_file():
                        with path.open("rb") as data:
                            archive.addfile(info, data)
                    else:
                        archive.addfile(info)


def package(root: Path, tag: str, jar_argument: str | None, dist_argument: str, output_argument: str) -> None:
    version = check_version(root, tag)
    timestamp = validate_source(root)
    jar = (root / (jar_argument or f"server/target/wangchen-server-{version}.jar")).resolve()
    dist = (root / dist_argument).resolve()
    output = (root / output_argument).resolve()
    if not jar.is_file():
        raise ValueError(f"Verified executable JAR is missing: {jar}")
    with zipfile.ZipFile(jar) as archive:
        manifest = archive.read("META-INF/MANIFEST.MF")
        if b"Main-Class:" not in manifest or b"Start-Class:" not in manifest:
            raise ValueError("Expected the executable Spring Boot JAR, not the original Maven JAR.")
        implementation = re.search(rb"^Implementation-Version: ([^\r\n]+)", manifest, re.MULTILINE)
        if not implementation or implementation.group(1).decode("utf-8") != version:
            raise ValueError("Executable JAR Implementation-Version must match the release tag.")
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        raise ValueError("Release output must be a new or empty directory to avoid stale assets.")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="release-stage-", dir=output.parent) as temporary:
        stage = Path(temporary)
        jar_name = f"wangchen-server-{version}.jar"
        web_name = f"wangchen-web-{version}.tar.gz"
        deploy_name = f"wangchen-continent-{version}-deploy.tar.gz"
        shutil.copyfile(jar, stage / jar_name)
        frontend_archive(dist, stage / web_name, timestamp)
        source_tar = stage / "source.tar"
        with source_tar.open("wb") as stream:
            subprocess.run(
                ["git", "-C", str(root), "archive", "--format=tar",
                 f"--prefix=wangchen-continent-{version}/", "HEAD"],
                stdout=stream, check=True,
            )
        gzip_file(source_tar, stage / deploy_name)
        names = sorted([jar_name, web_name, deploy_name])
        checksums = []
        for name in names:
            with (stage / name).open("rb") as data:
                digest = hashlib.file_digest(data, "sha256").hexdigest()
            checksums.append(f"{digest}  {name}\n")
        (stage / "SHA256SUMS").write_text("".join(checksums), encoding="utf-8", newline="\n")
        output.mkdir(parents=True, exist_ok=True)
        for name in [*names, "SHA256SUMS"]:
            shutil.move(str(stage / name), str(output / name))
            print(f"Packaged {name}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    subcommands = parser.add_subparsers(dest="command", required=True)
    check = subcommands.add_parser("check-version", help="Require the tag and project versions to match")
    check.add_argument("tag")
    build = subcommands.add_parser("package", help="Create release assets from this committed checkout")
    build.add_argument("tag")
    build.add_argument("--jar", help="Path to the already verified executable JAR")
    build.add_argument("--web-dist", default="web/dist")
    build.add_argument("--output", default=".local/release")
    args = parser.parse_args()
    root = Path.cwd().resolve()
    if args.command == "check-version":
        check_version(root, args.tag)
    else:
        package(root, args.tag, args.jar, args.web_dist, args.output)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError, ET.ParseError,
            KeyError, zipfile.BadZipFile) as error:
        print(f"Release packaging failed: {error}", file=sys.stderr)
        sys.exit(1)
