#!/usr/bin/env bash
# Fails when the database schema has moved but the app's versionCode has not.
#
# Two builds with the same versionCode cannot be told apart on the About screen or in a store listing, and the schema moved
# twice without one. ci/build-identity.txt records the last pair that shipped; this check reads the two numbers out of the
# source and refuses a push where the schema is ahead of that baseline and the versionCode is not.
#
# The baseline only guards anything while it moves with each release: once (8, 3) has shipped, a later schema move to 9 with the
# versionCode still at 3 passes, because it is compared with a baseline that never advanced. So the release step is: tag the
# shipped commit release/<version>, then set ci/build-identity.txt to that build's schema and versionCode in the same commit. A
# baseline left behind the newest release tag fails here instead of quietly guarding nothing.
#
# Plain bash and grep on purpose: it runs before anything is built, so a broken identity costs seconds, not a whole job.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
db_source="$root/core/database/src/main/kotlin/app/qayyid/database/QayyidDatabase.kt"
app_build="$root/app/build.gradle.kts"
baseline_file="$root/ci/build-identity.txt"

schema=$(grep -oE 'const val DB_SCHEMA_VERSION = [0-9]+' "$db_source" | grep -oE '[0-9]+')
code=$(grep -oE 'versionCode = [0-9]+' "$app_build" | head -1 | grep -oE '[0-9]+')
name=$(grep -oE 'versionName = "[^"]+"' "$app_build" | head -1 | sed 's/.*"\(.*\)"/\1/')
base_schema=$(grep -oE '^schema=[0-9]+' "$baseline_file" | cut -d= -f2)
base_code=$(grep -oE '^versionCode=[0-9]+' "$baseline_file" | cut -d= -f2)

for pair in "schema:$schema" "versionCode:$code" "baseline schema:$base_schema" "baseline versionCode:$base_code"; do
    value="${pair#*:}"
    if [ -z "$value" ]; then
        echo "::error title=Build identity not readable::could not read the $pair from the source or from ci/build-identity.txt"
        exit 1
    fi
done

echo "source:   schema $schema, versionCode $code ($name)"
echo "baseline: schema $base_schema, versionCode $base_code"

if [ "$code" -lt "$base_code" ]; then
    echo "::error title=versionCode went backwards::the source says $code and the last shipped build was $base_code. A lower versionCode cannot be installed over the build it is meant to replace."
    exit 1
fi

# The file is the baseline, and the newest release tag is the proof a build shipped. A baseline behind that tag has stopped guarding:
# the next schema bump would be compared with a pair that never advanced. Read the tag's versionCode straight out of its own build file
# so nothing has to be trusted from the working tree; a repository with no tag, or a shallow clone without one, skips this quietly.
if command -v git >/dev/null 2>&1; then
    newest_tag=$(git -C "$root" tag --list 'release/*' --sort=-v:refname 2>/dev/null | head -1 || true)
    if [ -n "$newest_tag" ]; then
        tag_code=$(git -C "$root" show "$newest_tag:app/build.gradle.kts" 2>/dev/null | grep -oE 'versionCode = [0-9]+' | head -1 | grep -oE '[0-9]+' || true)
        if [ -n "$tag_code" ] && [ "$base_code" -lt "$tag_code" ]; then
            echo "::error title=Build identity baseline is stale::the newest release tag $newest_tag shipped versionCode $tag_code and ci/build-identity.txt still says $base_code. Set the baseline to the shipped pair before pushing; a baseline that never moves stops guarding the next schema bump."
            exit 1
        fi
    fi
fi

if [ "$schema" -gt "$base_schema" ] && [ "$code" -le "$base_code" ]; then
    echo "::error title=Schema moved without a versionCode bump::the database schema is at $schema and the last shipped build was schema $base_schema / versionCode $base_code. Raise versionCode in app/build.gradle.kts (and versionName with it), then set the baseline in ci/build-identity.txt to schema=$schema and versionCode=<the new code>."
    exit 1
fi

if [ "$schema" -gt "$base_schema" ]; then
    echo "the schema moved to $schema and the versionCode moved to $code with it: remember to set the baseline in ci/build-identity.txt to schema=$schema / versionCode=$code once this build ships"
fi
