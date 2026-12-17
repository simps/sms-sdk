"""Check the monorepo release inputs with Python 3.11+ before creating a tag."""

import argparse
import json
from pathlib import Path
import re
import tomllib
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


def check(condition, message):
    if not condition:
        raise SystemExit(message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", help="Expected release tag, for example v0.1.1")
    args = parser.parse_args()

    npm = json.loads((ROOT / "nodejs/package.json").read_text(encoding="utf-8"))
    python = tomllib.loads((ROOT / "python/pyproject.toml").read_text(encoding="utf-8"))["project"]
    php = json.loads((ROOT / "composer.json").read_text(encoding="utf-8"))
    java = ET.parse(ROOT / "java/pom.xml")
    check(java.findtext("{*}groupId") == "io.simps" and java.findtext("{*}artifactId") == "sms-sdk",
          "Unexpected Maven coordinates")
    check(java.findtext("{*}licenses/{*}license/{*}name") == "MIT License", "Expected MIT in Java POM")
    version = npm["version"]
    check(re.fullmatch(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}", version),
          "Expected a stable MAJOR.MINOR.PATCH version")
    check(python["version"] == version, "Python and Node.js versions differ")
    check(java.findtext("{*}version") == version, "Java and Node.js versions differ")
    tag = "v" + version
    if args.tag is not None:
        check(args.tag == tag, f"Expected {tag}, got {args.tag}")
    check("version" not in php, "Composer must infer the version from the Git tag")
    check(all(p.get("license") == "MIT" for p in (npm, python, php)), "Expected MIT in each manifest")
    license_text = (ROOT / "LICENSE").read_bytes()
    check(license_text.startswith(b"MIT License\n\nCopyright (c) 2026 Simps\n"),
          "Expected the Simps MIT copyright notice in LICENSE")
    for name in ("go", "nodejs", "python", "java/src/main/resources/META-INF"):
        check((ROOT / name / "LICENSE").read_bytes() == license_text, f"{name}/LICENSE differs from LICENSE")
    print(f"Verified {tag} and MIT license files")


if __name__ == "__main__":
    main()
