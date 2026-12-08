#!/usr/bin/env python3

import json
import shutil
import sys
import tempfile
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LIBS = ROOT / "libs"
MANIFEST = "https://launchermeta.mojang.com/mc/game/version_manifest_v2.json"
MAVEN_FABRIC = "https://maven.fabricmc.net"
MAVEN_CENTRAL = "https://repo1.maven.org/maven2"

THIRD_PARTY = [
    "com.nimbusds:oauth2-oidc-sdk:11.39.1",
    "com.nimbusds:nimbus-jose-jwt:10.11",
    "com.nimbusds:content-type:2.3",
    "com.nimbusds:lang-tag:1.7",
    "net.minidev:json-smart:2.6.1",
    "net.minidev:accessors-smart:2.6.1",
    "com.github.stephenc.jcip:jcip-annotations:1.0-1",
]


def properties() -> dict[str, str]:
    values = {}
    for line in (ROOT / "build.properties").read_text().splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip()
    return values


def download(url: str, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    with urllib.request.urlopen(url) as response, target.open("wb") as file:
        shutil.copyfileobj(response, file)


def maven_jar(gav: str, repository: str) -> str:
    group, artifact, version = gav.split(":")
    path = group.replace(".", "/")
    return f"{repository}/{path}/{artifact}/{version}/{artifact}-{version}.jar"


def main() -> int:
    props = properties()
    minecraft = props["minecraft_version"]
    fabric_api = props["fabric_api_version"]
    loader = props["loader_version"]
    for directory in (LIBS, LIBS / "libraries", LIBS / "fabric-api", LIBS / "third-party"):
        directory.mkdir(parents=True, exist_ok=True)

    with urllib.request.urlopen(MANIFEST) as response:
        versions = json.load(response)["versions"]
    version_url = next(v["url"] for v in versions if v["id"] == minecraft)

    with tempfile.TemporaryDirectory() as tmp:
        version_json = Path(tmp) / "version.json"
        download(version_url, version_json)
        server_jar = Path(tmp) / "server.jar"
        download(json.loads(version_json.read_text())["downloads"]["server"]["url"], server_jar)

        libraries = 0
        with zipfile.ZipFile(server_jar) as bundle:
            files = [(n, LIBS / Path(n).name) for n in bundle.namelist() if n.startswith("META-INF/libraries/") and n.endswith(".jar")]
            files.append((
                next(n for n in bundle.namelist() if n.startswith("META-INF/versions/") and n.endswith(f"/server-{minecraft}.jar")),
                LIBS / f"minecraft-server-{minecraft}.jar",
            ))
            for name, target in files:
                with bundle.open(name) as source, target.open("wb") as file:
                    shutil.copyfileobj(source, file)
            libraries = len(files) - 1

    api_jar = LIBS / "fabric-api-bundle.jar"
    download(f"{MAVEN_FABRIC}/net/fabricmc/fabric-api/fabric-api/{urllib.parse.quote(fabric_api)}/{urllib.parse.quote(f'fabric-api-{fabric_api}.jar')}", api_jar)
    modules = 0
    with zipfile.ZipFile(api_jar) as bundle:
        for name in bundle.namelist():
            if name.startswith("META-INF/jars/") and name.endswith(".jar"):
                with bundle.open(name) as source, (LIBS / "fabric-api" / Path(name).name).open("wb") as file:
                    shutil.copyfileobj(source, file)
                modules += 1
    api_jar.unlink()

    download(f"{MAVEN_FABRIC}/net/fabricmc/fabric-loader/{loader}/fabric-loader-{loader}.jar", LIBS / "fabric-loader.jar")

    for gav in THIRD_PARTY:
        artifact, version = gav.split(":")[1:3]
        download(maven_jar(gav, MAVEN_CENTRAL), LIBS / "third-party" / f"{artifact}-{version}.jar")

    print(f"minecraft {minecraft}: 1 server jar, {libraries} libraries")
    print(f"fabric-api {fabric_api}: {modules} modules")
    print(f"fabric-loader {loader}")
    print(f"maven: {len(THIRD_PARTY)} jars")
    return 0


if __name__ == "__main__":
    sys.exit(main())
