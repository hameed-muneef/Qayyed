#!/usr/bin/env python3
"""Compile the app module locally, before a push, in about half a minute.

Why this exists: on the night of 14-15 Dec 2026 five compile errors each cost a full CI run - an unresolved name, a
member that does not exist on a type (`TextLayoutResult.didExceedMaxLines`), a bare type name with no import, a
function called as a member of the test rule (`onAllNodes`), and a nullable receiver. Every one of them is a
thirty-second answer from a real compiler, and a forty-minute run is the wrong place to learn it.

It runs the Kotlin embeddable compiler directly - no Gradle daemon, so it works on a small box - over the module's
whole source set, against the classpath the module itself compiles against.

  JAVA_HOME=<jdk17> ./gradlew --offline -q :app:writeCompileClasspath     # once per commit
  python3 ci/ktcheck.py app/src/main                                       # the app's own sources
  python3 ci/ktcheck.py app/src/androidTest --refresh                      # the instrumented sources

The classpath is written by the `writeCompileClasspath` gradle task, which records the commit it was written at. A
classpath from another commit is refused rather than used: it would report errors that do not exist and miss ones
that do, which is worse than no check. `--refresh` runs the gradle task when the classpath is missing or stale.

The whole source set, not only the touched files: a single file cannot resolve the symbols its own module declares,
so compiling one file alone reports hundreds of errors that are not there. The instrumented sources are compiled in
a second pass against the first, as a friend of main, because Gradle makes the test compilation a friend so `internal`
is visible to it - and because both source sets in one invocation needs more memory than a small box has.

What it cannot catch: anything a full build decides rather than the compiler - resource ids beyond the generated R,
manifest merging, R8 and shrinking, a dependency that is on the classpath but absent at runtime, and Lint's own
rules. It does not run the tests either. Exit 0 means the module compiles.
"""
import argparse
import glob
import os
import subprocess
import sys

JAVA = os.environ.get("KTCHECK_JAVA", "/tmp/jdk17/bin/java")
COMPOSE_PLUGIN_GLOB = os.path.expanduser(
    "~/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compose-compiler-plugin-embeddable/*/**/*.jar"
)
STDLIB_GLOB = os.path.expanduser("~/.gradle/wrapper/dists/gradle-*/*/gradle-*/lib/kotlin-stdlib-*.jar")
GRADLE_LIB_GLOB = os.path.expanduser("~/.gradle/wrapper/dists/gradle-*/*/gradle-*/lib")


def one(pattern, what):
    hits = sorted(glob.glob(pattern, recursive=True))
    if not hits:
        sys.exit("ktcheck: " + what + " not found at " + pattern)
    return hits[-1]


def head(repo):
    return subprocess.run(["git", "-C", repo, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()


def sdk_dir():
    return os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or os.path.expanduser("~/android-sdk")


def android_jar():
    sdk = sdk_dir()
    hits = sorted(glob.glob(os.path.join(sdk, "platforms", "android-*", "android.jar")))
    if not hits:
        sys.exit("ktcheck: no android.jar under " + sdk + "/platforms")
    return hits[-1]


def classpath(repo, variant, refresh):
    base = os.path.join(repo, "app", "build")
    cp_file = os.path.join(base, "compileClasspath-" + variant + ".txt")
    head_file = os.path.join(base, "compileClasspath-head.txt")
    want = head(repo)

    def problem():
        if not os.path.exists(cp_file) or not os.path.exists(head_file):
            return "no classpath written yet"
        written = open(head_file, encoding="utf-8").read().strip()
        return None if written == want else "written at " + written[:7] + ", tree is at " + want[:7]

    why = problem()
    if why and refresh:
        print("ktcheck: refreshing the classpath (" + why + ")")
        # A fresh clone has no local.properties (it is not committed), so the gradle task needs the SDK from the environment.
        env = {**os.environ, "JAVA_HOME": os.path.dirname(os.path.dirname(JAVA)), "ANDROID_HOME": sdk_dir()}
        res = subprocess.run(["./gradlew", "--offline", "-q", ":app:writeCompileClasspath"],
                             cwd=repo, capture_output=True, text=True, env=env)
        if res.returncode != 0:
            sys.exit("ktcheck: writeCompileClasspath failed:\n" + (res.stdout + res.stderr)[-2000:])
        # Release the daemon the gradle run left behind: the compiler needs the memory more than the daemon does, and on a
        # small box a resident daemon is what gets the compiler JVM killed.
        subprocess.run(["./gradlew", "--stop"], cwd=repo, capture_output=True, text=True, env=env)
        why = problem()
    if why:
        sys.exit("ktcheck: refusing to compile against a classpath that is not this tree's (" + why + ").\n"
                 "  Run: JAVA_HOME=<jdk17> ./gradlew --offline -q :app:writeCompileClasspath\n"
                 "  or pass --refresh.")

    entries = [l.strip() for l in open(cp_file, encoding="utf-8") if l.strip()]
    entries.append(android_jar())
    rjar = os.path.join(base, "intermediates", "compile_and_runtime_not_namespaced_r_class_jar", "debug",
                        "processDebugResources", "R.jar")
    if os.path.exists(rjar):
        entries.append(rjar)
    else:
        print("ktcheck: warning: no generated R.jar, so a file that reads R.* reports unresolved 'R'")
    entries.append(one(STDLIB_GLOB, "kotlin-stdlib"))
    return entries


def stop_daemons(repo):
    """Release the gradle daemons so the compiler gets the memory.

    Guarded: a directory with no wrapper in it is not the repo, and the retry below used to die here with
    FileNotFoundError './gradlew' - the one case it exists for (the compiler killed for memory on a small box).
    """
    if not os.path.exists(os.path.join(repo, "gradlew")):
        print("ktcheck: no gradlew in " + repo + ", so there is no daemon to stop")
        return
    subprocess.run(["./gradlew", "--stop"], cwd=repo, capture_output=True, text=True)


def compile_pass(srcs, cp, out_dir, flags, heap="900m", repo=None):
    cmd = [JAVA, "-Xmx" + heap, "-cp", one(GRADLE_LIB_GLOB, "the gradle lib directory") + "/*",
           "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib",
           "-Xplugin=" + one(COMPOSE_PLUGIN_GLOB, "the Compose compiler plugin"),
           "-classpath", os.pathsep.join(cp), "-d", out_dir, "-nowarn"] + flags + srcs
    res = subprocess.run(cmd, capture_output=True, text=True)
    text = res.stdout + res.stderr
    errors = [l for l in text.splitlines() if ": error:" in l]
    for l in errors:
        print(l)
    if res.returncode != 0 and not errors:
        print(text[-3000:] if text.strip() else "ktcheck: the compiler exited " + str(res.returncode) + " with no output (out of memory?)")
    if res.returncode == 0:
        return 0
    if res.returncode == -9 and not errors:
        # The JVM was killed for memory. A resident gradle daemon is the usual cause; release it and try once more.
        print("ktcheck: the compiler was killed for memory, stopping gradle daemons and retrying once")
        # The repo, passed in: dirname(dirname(out_dir)) is the repo only when --out sits inside it, and the default
        # --out=/tmp/ktcheck-out does not.
        stop_daemons(repo or os.path.dirname(os.path.dirname(out_dir)))
        res = subprocess.run(cmd, capture_output=True, text=True)
        text = res.stdout + res.stderr
        errors = [l for l in text.splitlines() if ": error:" in l]
        for l in errors:
            print(l)
        if res.returncode == 0:
            return 0
        if res.returncode != 0 and not errors:
            print(text[-2000:] if text.strip() else "ktcheck: still killed for memory; free some memory and retry")
    return len(errors) or 1


def kt(repo, source_set):
    return sorted(glob.glob(os.path.join(repo, source_set, "**", "*.kt"), recursive=True))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("source_set", help="e.g. app/src/main or app/src/androidTest")
    ap.add_argument("--repo", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    ap.add_argument("--refresh", action="store_true")
    ap.add_argument("--out", default="/tmp/ktcheck-out")
    args = ap.parse_args()

    repo = os.path.abspath(args.repo)
    instrumented = "androidTest" in args.source_set
    variant = "debugAndroidTest" if instrumented else "debug"
    srcs = kt(repo, args.source_set)
    if instrumented:
        srcs = sorted(set(srcs) | set(kt(repo, "app/src/testShared")))
    if not srcs:
        sys.exit("ktcheck: no Kotlin files under " + args.source_set)

    heap = "900m"
    if instrumented:
        # One invocation of main, the shared helpers and the instrumented sources: Gradle compiles the test source set as a
        # friend of main so `internal` is visible to it, and a single invocation gives the same visibility. -Xfriend-paths
        # against a separately compiled main did not (every internal symbol still read "internal in file"), and two
        # invocations at 900m ran the JVM out of memory. 1400m is what 90 files need on this box.
        srcs = sorted(set(srcs) | set(kt(repo, "app/src/main")))
        heap = "1400m"
    cp = classpath(repo, variant, args.refresh)
    print("ktcheck: " + str(len(srcs)) + " file(s) from " + args.source_set + ", " + str(len(cp)) + " classpath entries, heap " + heap)
    failed = compile_pass(srcs, cp, os.path.join(args.out, variant), [], heap, repo)
    verdict = "FAILED with " + str(failed) + " error(s)" if failed else "clean"
    print("ktcheck: " + verdict)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
