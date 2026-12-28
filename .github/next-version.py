"""Choose the next Android release tag for a push to main."""
import re
import subprocess
import sys


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def next_tag(previous, messages):
    major, minor, patch = map(int, previous[1:].split("."))
    if re.search(r"^(?:\w+(?:\([^)]*\))?!:|BREAKING[ -]CHANGE:)", messages, re.M):
        major, minor, patch = major + 1, 0, 0
    elif re.search(r"^feat(?:\([^)]*\))?:", messages, re.M):
        minor, patch = minor + 1, 0
    else:
        patch += 1
    # app/build.gradle.kts reserves two decimal digits each for minor and patch.
    minor, patch = minor + patch // 100, patch % 100
    major, minor = major + minor // 100, minor % 100
    return f"v{major}.{minor}.{patch}"


if __name__ == "__main__":
    tags = git("tag", "--list", "v*", "--sort=-version:refname").splitlines()
    latest = next(tag for tag in tags if re.fullmatch(r"v\d+\.\d+\.\d+", tag))
    # Re-running a published commit or an older workflow must not release it again.
    if subprocess.run(["git", "merge-base", "--is-ancestor", "HEAD", latest]).returncode == 0:
        print("Already released", file=sys.stderr)
    else:
        print(next_tag(latest, git("log", "--format=%B", f"{latest}..HEAD")))
