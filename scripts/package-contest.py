"""Build and verify the complete contest delivery; run --help for options."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import subprocess
import zipfile
from datetime import datetime, timedelta, timezone
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[1]
PREFIX = "cloudteaV2/"
SOURCE_DIRS = (".github", "backend", "merchant-web", "admin-web", "wechat-miniprogram",
               "contracts", "docs", "scripts", "deploy", "evaluations")
ROOT_FILES = ("README.md", "package.json", "package-lock.json", "project.config.json",
              "CloudTea_茶商产业服务重构技术方案.md", ".gitattributes", ".gitignore")
BLOCKED_DIRS = {"node_modules", "target", "dist", ".git", "__pycache__", ".runtime",
                "work", ".cloudbase", ".idea", ".vscode", "test-results", "playwright-report"}
BLOCKED_SUFFIXES = {".zip", ".7z", ".log", ".pyc", ".pyo", ".pem", ".key", ".p12", ".pfx", ".jks"}
REQUIRED = (
    "README.md", "package.json", "package-lock.json", "project.config.json",
    "runtime/cloudtea-backend.jar", "backend/pom.xml", "backend/mvnw", "backend/mvnw.cmd",
    "backend/.mvn/wrapper/maven-wrapper.properties", "backend/Dockerfile", "backend/cloud-demo-entrypoint.sh",
    "backend/fonts/NotoSansCJKsc-Regular.otf", "backend/fonts/OFL.txt",
    "merchant-web/package.json", "merchant-web/package-lock.json", "merchant-web/dist/index.html",
    "merchant-web/Dockerfile", "merchant-web/nginx.conf",
    "admin-web/package.json", "admin-web/package-lock.json", "admin-web/dist/index.html",
    "admin-web/Dockerfile", "admin-web/nginx.conf", "wechat-miniprogram/app.json",
    "scripts/start-demo.ps1", "scripts/stop-demo.ps1", "scripts/serve-merchant.mjs",
    "scripts/verify-release.ps1", "scripts/prepare-cloud-release.py",
    "scripts/package-contest.py", "scripts/requirements.txt", "scripts/check-miniprogram.cjs",
    "scripts/check-contracts.py", "deploy/compose.dev.yml", "deploy/compose.production.yml",
    "docs/contest-demo.md", "docs/contest-submission.md",
    "docs/validation/release-closure-20261002/README.md",
)
SECRET_SIGNATURES = (
    rb"\bsk-[A-Za-z0-9]{24,}", rb"\bAKID[A-Za-z0-9]{28,}",
    rb"gh[pousr]_[A-Za-z0-9]{30,}", rb"-----BEGIN (?:RSA |EC )?PRIVATE KEY-----",
)
TEXT_SUFFIXES = {".json", ".jsonl", ".md", ".txt", ".yaml", ".yml", ".js", ".cjs", ".mjs",
                 ".ts", ".vue", ".java", ".py", ".ps1", ".sh", ".properties", ".example", ".xml"}


def digest_file(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def allowed(name):
    path = PurePosixPath(name)
    if any(part in BLOCKED_DIRS for part in path.parts):
        return False
    base = path.name.lower()
    if path.suffix.lower() in BLOCKED_SUFFIXES or base.endswith(".tsbuildinfo"):
        return False
    if base in {"project.private.config.json", ".npmrc", ".netrc", "credentials.json"}:
        return False
    if (base == ".env" or ".env" in base) and not base.endswith(".example"):
        return False
    if name.startswith("docs/diagrams/role-functions/") and (path.suffix.lower() in {".png", ".jpg", ".jpeg"} or "ai-draft" in base):
        return False
    return True


def collect_files():
    files, excluded = {}, []
    for directory in SOURCE_DIRS:
        for current, directories, names in os.walk(ROOT / directory, followlinks=False):
            directories[:] = sorted(d for d in directories if d not in BLOCKED_DIRS and not (Path(current) / d).is_symlink())
            for name in sorted(names):
                path = Path(current) / name
                relative = path.relative_to(ROOT).as_posix()
                if allowed(relative) and path.is_file() and not path.is_symlink():
                    files[relative] = path
                else:
                    excluded.append(relative)
    for name in ROOT_FILES:
        if (ROOT / name).is_file():
            files[name] = ROOT / name
    jar = ROOT / "backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar"
    if not jar.is_file():
        raise ValueError("Build the backend JAR first: backend/mvnw.cmd -f backend/pom.xml verify")
    files["runtime/cloudtea-backend.jar"] = jar
    for surface in ("merchant-web", "admin-web"):
        for path in (ROOT / surface / "dist").rglob("*"):
            if path.is_file() and not path.is_symlink():
                files[path.relative_to(ROOT).as_posix()] = path
    require_files(files)
    for name, path in files.items():
        if path.suffix.lower() in TEXT_SUFFIXES:
            if any(re.search(pattern, path.read_bytes()) for pattern in SECRET_SIGNATURES):
                raise ValueError(f"Possible credential signature in {name}; review locally before packaging (value withheld)")
    return dict(sorted(files.items())), sorted(excluded)


def require_files(files):
    missing = sorted(set(REQUIRED) - set(files))
    if missing:
        raise ValueError("Missing required delivery files: " + ", ".join(missing))


def safe_relative(name):
    path = PurePosixPath(name)
    if not name or path.is_absolute() or ".." in path.parts or "\\" in name or ":" in name:
        raise ValueError(f"Unsafe manifest path: {name}")


def verify_archive(archive):
    with zipfile.ZipFile(archive) as bundle:
        names = bundle.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate archive entries")
        manifest = json.loads(bundle.read(PREFIX + "BUILD-MANIFEST.json"))
        require_files(manifest["files"])
        expected = {PREFIX + name for name in manifest["files"]} | {PREFIX + "BUILD-MANIFEST.json"}
        if set(names) != expected:
            raise ValueError("Archive contents differ from the manifest")
        if bundle.testzip() is not None:
            raise ValueError("ZIP CRC validation failed")
        for name, digest in manifest["files"].items():
            safe_relative(name)
            if hashlib.sha256(bundle.read(PREFIX + name)).hexdigest() != digest:
                raise ValueError(f"Archive SHA-256 mismatch: {name}")
    return {"archive": str(archive), "files": len(manifest["files"]), "sha256": digest_file(archive), "verified": True}


def verify_directory(directory):
    directory = directory.resolve()
    manifest = json.loads((directory / "BUILD-MANIFEST.json").read_text(encoding="utf-8"))
    require_files(manifest["files"])
    for name, digest in manifest["files"].items():
        safe_relative(name)
        path = directory / name
        if not path.resolve().is_relative_to(directory) or path.is_symlink():
            raise ValueError(f"Manifest path escapes extraction directory: {name}")
        if not path.is_file() or digest_file(path) != digest:
            raise ValueError(f"Extracted file missing or changed: {name}")
    return {"directory": str(directory), "files": len(manifest["files"]), "verified": True,
            "scope": "Every manifested file verified; files generated after startup are not included."}


def git_metadata():
    try:
        commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True, stderr=subprocess.DEVNULL).strip()
        dirty = bool(subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, stderr=subprocess.DEVNULL))
        return {"gitBaseCommit": commit, "includesWorkspaceChanges": dirty}
    except (OSError, subprocess.CalledProcessError):
        return {"gitBaseCommit": None, "includesWorkspaceChanges": None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--date", default=datetime.now(timezone(timedelta(hours=8))).strftime("%Y%m%d"), help="Release YYYYMMDD; default Asia/Shanghai date")
    parser.add_argument("--output", type=Path, help="Output ZIP; default releases/CloudTeaV2-contest-DATE.zip")
    parser.add_argument("--evidence-index", default="docs/validation/user-feedback-20261002/README.md", help="Packaged acceptance index, relative to the project root")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check-only", action="store_true", help="Check inputs without writing an archive")
    mode.add_argument("--verify", type=Path, metavar="ZIP", help="Verify archive entries, CRC and manifest SHA-256")
    mode.add_argument("--verify-dir", type=Path, metavar="DIRECTORY", help="Verify all files in an extracted cloudteaV2 directory")
    args = parser.parse_args()
    if args.verify:
        result = verify_archive(args.verify.resolve())
    elif args.verify_dir:
        result = verify_directory(args.verify_dir)
    else:
        if not re.fullmatch(r"\d{8}", args.date):
            parser.error("--date must have YYYYMMDD format")
        datetime.strptime(args.date, "%Y%m%d")
        files, excluded = collect_files()
        safe_relative(args.evidence_index)
        if args.evidence_index not in files:
            raise ValueError("Acceptance index is missing from delivery inputs: " + args.evidence_index)
        pages = json.loads(files["wechat-miniprogram/app.json"].read_text(encoding="utf-8"))["pages"]
        if args.check_only:
            result = {"checked": True, "files": len(files), "uncompressedBytes": sum(p.stat().st_size for p in files.values()),
                      "registeredPages": len(pages), "excludedFiles": excluded,
                      "scope": "Input completeness and known credential signatures; not application acceptance."}
        else:
            archive = (args.output or ROOT / "releases" / f"CloudTeaV2-contest-{args.date}.zip").resolve()
            if archive.suffix.lower() != ".zip":
                parser.error("--output must name a .zip file")
            if archive in {p.resolve() for p in files.values()}:
                raise ValueError("Output cannot overwrite a delivery input")
            archive.parent.mkdir(parents=True, exist_ok=True)
            manifest = {"name": "CloudTeaV2 full contest delivery", "releaseDate": args.date, **git_metadata(),
                        "packagedAt": datetime.now(timezone.utc).isoformat(), "registeredCustomerPages": len(pages),
                        "evidenceIndex": args.evidence_index,
                        "scope": "Source, built runtime and dated evidence; packaging is not cloud or physical-device acceptance.",
                        "excludedPolicy": "No dependencies, build caches, Git history, private environment/configuration, work tools or nested archives. Historical role diagram bitmaps omitted; SVG/source retained.",
                        "excludedFiles": excluded,
                        "files": {name: digest_file(path) for name, path in files.items()}}
            with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as bundle:
                for name, path in files.items():
                    bundle.write(path, PREFIX + name)
                bundle.writestr(PREFIX + "BUILD-MANIFEST.json", json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")
            result = verify_archive(archive)
            result["bytes"] = archive.stat().st_size
            result["backendSha256"] = manifest["files"]["runtime/cloudtea-backend.jar"]
            archive.with_suffix(".zip.sha256").write_text(f'{result["sha256"]}  {archive.name}\n', encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, zipfile.BadZipFile) as error:
        raise SystemExit(str(error)) from None
