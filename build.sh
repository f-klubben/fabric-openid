#!/bin/sh
set -eu
cd "$(dirname "$0")"
. ./build.properties

ROOT=$(pwd)

if [ -n "${JAVA_HOME:-}" ]; then
    PATH="$JAVA_HOME/bin:$PATH"
    export PATH
fi

if ! javac -version 2>&1 | grep -q '^javac 25'; then
    echo "fabric-openid needs JDK 25 ($(javac -version 2>&1))" >&2
    exit 1
fi

CLASSPATH=$(find "$ROOT/libs" -name '*.jar' | sort | paste -sd:)
OUT=build/classes
TESTS=build/test-classes
JAR=build/libs/fabric-openid-$mod_version.jar
JUNIT=libs/junit-platform-console-standalone.jar

rm -rf build
mkdir -p "$OUT" "$TESTS" build/libs build/test-run

find src/main/java -name '*.java' > build/sources.txt
javac --release 25 -d "$OUT" -cp "$CLASSPATH" @build/sources.txt

cp -r src/main/resources/. "$OUT"/

for jar in libs/third-party/*.jar; do
    unzip -oq "$jar" -d "$OUT" -x 'META-INF/*' 'module-info.class' || test $? -eq 11
done

sed -i \
    -e "s/\${version}/$mod_version/g" \
    -e "s/\${loader_version}/$loader_version/g" \
    -e "s/\${minecraft_version}/$minecraft_version/g" \
    "$OUT/fabric.mod.json"

jar --create --file "$JAR" -C "$OUT" .
echo "built $JAR"

if [ "${1:-build}" = "build" ]; then
    exit 0
fi

if [ ! -f "$JUNIT" ]; then
    curl -fsSL -o "$JUNIT" \
        "https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/6.1.3/junit-platform-console-standalone-6.1.3.jar"
fi

find src/test/java -name '*.java' > build/test-sources.txt
javac --release 25 -d "$TESTS" -cp "$ROOT/$OUT:$CLASSPATH:$ROOT/$JUNIT" @build/test-sources.txt
(
    cd build/test-run
    java -jar "$ROOT/$JUNIT" execute \
        --class-path "$ROOT/$OUT:$ROOT/$TESTS:$CLASSPATH" \
        --scan-class-path "$ROOT/$TESTS" \
        --disable-banner \
        --details=tree
)

if [ "${1:-build}" != "release" ]; then
    exit 0
fi

if [ -n "$(git status --porcelain)" ]; then
    echo "a release needs a clean tree" >&2
    exit 1
fi

if ! git merge-base --is-ancestor HEAD '@{u}'; then
    echo "push HEAD before releasing" >&2
    exit 1
fi

tag="v$mod_version"
asset=$(mktemp -d)/fabric-openid.jar
cp "$JAR" "$asset"
if gh release view "$tag" >/dev/null 2>&1; then
    gh release upload "$tag" "$asset" --clobber
else
    gh release create "$tag" "$asset" --target "$(git rev-parse HEAD)" --generate-notes
fi
echo "released $tag"
