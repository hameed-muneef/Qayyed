#!/usr/bin/env bash
# Fails when the database schema has moved but the app's versionCode has not.
#
# Two builds with the same versionCode cannot be told apart on the About screen or in a store listing, and the schema moved
# twice without one. ci/build-identity.txt records the last pair that shipped; this check reads the two numbers out of the
# source and refuses a push where the schema is ahead of that baseline and the versionCode is not.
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

if [ "$schema" -gt "$base_schema" ] && [ "$code" -le "$base_code" ]; then
    echo "::error title=Schema moved without a versionCode bump::the database schema is at $schema and the last shipped build was schema $base_schema / versionCode $base_code. Raise versionCode in app/build.gradle.kts (and versionName with it), then set the baseline in ci/build-identity.txt to schema=$schema and versionCode=<the new code>."
    exit 1
fi

if [ "$schema" -gt "$base_schema" ]; then
    echo "the schema moved to $schema and the versionCode moved to $code with it: remember to set the baseline in ci/build-identity.txt to schema=$schema / versionCode=$code once this build ships"
fi
