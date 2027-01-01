#!/bin/bash
# Builds a dev-channel build of app.galeria from the current commit and
# publishes it to the F-Droid repository at https://fdroid.cloudless.club.
#
#   scripts/publish-dev.sh              build, check, add, update and deploy
#   scripts/publish-dev.sh --no-deploy  stop after the local index is regenerated
#   scripts/publish-dev.sh --compare    compare the local index with the public one
#
# The dev build is the same app (same package, same release key), named after
# the next version: with versionName 0.1.5 in app/build.gradle.kts it builds
# 0.1.6-dev.N, versionCode ((0*100+1)*1000+6)*1000+N. N is one more than the
# highest dev build of that version already published (public index or local
# repository state), starting at 1.
#
# Needs a clean work tree (local.properties and keystore.properties aside), the
# release keystore.properties and the F-Droid repository tooling at
# ~/Documentos/Repos/cloudless-fdroid-git (or $CLOUDLESS_FDROID_DIR).
set -euo pipefail

RELEASE_CERT=6c9b126ed5dace5f06f321100eef74cb4efc33979e8a7096ed9c31763e7636a9
PACKAGE=app.galeria
REPO_URL=https://fdroid.cloudless.club
FDROID_DIR=${CLOUDLESS_FDROID_DIR:-$HOME/Documentos/Repos/cloudless-fdroid-git}
STATE=${CLOUDLESS_FDROID_STATE:-$HOME/.local/share/cloudless-fdroid}

die() { echo "publish-dev: $*" >&2; exit 1; }

deploy=1
case ${1:-} in
    "") ;;
    --no-deploy) deploy=0 ;;
    --compare) ;;
    *) sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac

ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

fetch_remote() {
    curl -fsS "$REPO_URL/repo/index-v2.json" -o "$TMP/remote-repo.json"
    curl -fsS "$REPO_URL/archive/index-v2.json" -o "$TMP/remote-archive.json" || echo '{"packages":{}}' >"$TMP/remote-archive.json"
}

# Compares the local repository state with the public one. Fails when a package
# other than $PACKAGE differs or a version of $PACKAGE would disappear (repo and
# archive together: fdroidserver moves older versions to the archive). With
# "strict" any difference at all fails, for checking that the local state is clean.
compare_indexes() {
    python3 - "$PACKAGE" "${1:-}" "$TMP/remote-repo.json" "$TMP/remote-archive.json" \
        "$STATE/repo/index-v2.json" "$STATE/archive/index-v2.json" <<'EOF'
import json, os, sys
package, mode, rr, ra, lr, la = sys.argv[1:]
def load(path):
    if not os.path.exists(path):
        return {}
    return json.load(open(path)).get("packages", {})
def versions(*indexes):
    out = {}
    for idx in indexes:
        for sha, v in idx.get(package, {}).get("versions", {}).items():
            out[sha] = (v["manifest"]["versionCode"], v["manifest"]["versionName"])
    return out
remote_repo, remote_archive, local_repo, local_archive = map(load, (rr, ra, lr, la))
problems, notes = [], []
for name, remote, local in (("repo", remote_repo, local_repo), ("archive", remote_archive, local_archive)):
    for p in sorted(set(remote) | set(local)):
        if remote.get(p) != local.get(p):
            (notes if p == package else problems).append(f"{p} differs in {name}")
before, after = versions(remote_repo, remote_archive), versions(local_repo, local_archive)
for sha in sorted(set(before) - set(after)):
    problems.append(f"{package} {before[sha][1]} ({before[sha][0]}) would disappear")
for sha in sorted(set(after) - set(before)):
    notes.append(f"{package} {after[sha][1]} ({after[sha][0]}) is new")
for line in notes:
    print("  " + line)
if mode == "strict":
    problems += notes
for line in problems:
    print("  PROBLEM: " + line)
if problems:
    sys.exit(1)
print("  local and public indexes agree" if not notes else "  only " + package + " changes")
EOF
}

if [ "${1:-}" = --compare ]; then
    fetch_remote
    compare_indexes strict
    exit
fi

dirty=$(git status --porcelain | grep -vE ' (local|keystore)\.properties$' || true)
[ -z "$dirty" ] || die "the work tree has local changes; commit or stash them first:
$dirty"
[ -x "$FDROID_DIR/publish.sh" ] || die "no publish.sh in $FDROID_DIR (set CLOUDLESS_FDROID_DIR)"
[ -f keystore.properties ] || die "no keystore.properties: the dev build is signed with the release key"

BT=$(ls -d "$HOME"/Android/Sdk/build-tools/*/ | tail -1)
[ -x "${BT}aapt2" ] && [ -x "${BT}apksigner" ] || die "no aapt2/apksigner in $BT"

release=$(sed -n 's/^ *versionName = "\([0-9]*\.[0-9]*\.[0-9]*\)".*/\1/p' app/build.gradle.kts | head -1)
[ -n "$release" ] || die "no versionName X.Y.Z in app/build.gradle.kts"
next="${release%.*}.$(( ${release##*.} + 1 ))"

# The highest dev build of $next already published, in the public index (repo
# and archive) or in the local repository state.
fetch_remote
published=$(
    {
        python3 -c '
import json, sys
for path in sys.argv[2:]:
    for v in json.load(open(path)).get("packages", {}).get(sys.argv[1], {}).get("versions", {}).values():
        print(v["manifest"]["versionName"])
' "$PACKAGE" "$TMP/remote-repo.json" "$TMP/remote-archive.json"
        for apk in "$STATE"/repo/"${PACKAGE}"_*.apk "$STATE"/archive/"${PACKAGE}"_*.apk; do
            [ -f "$apk" ] || continue
            "${BT}aapt2" dump badging "$apk" | sed -n "1s/.*versionName='\([^']*\)'.*/\1/p"
        done
    } | sed -n "s/^${next//./\\.}-dev\.\([0-9]*\)$/\1/p" | sort -n | tail -1
)
N=$(( ${published:-0} + 1 ))
echo "release $release, next $next, dev build $N"

./gradlew :app:assembleDev -PdevBuild="$N"

APK=app/build/outputs/apk/dev/app-dev.apk
[ -f "$APK" ] || die "no signed dev APK at $APK (is keystore.properties set up?)"

cert=$("${BT}apksigner" verify --print-certs "$APK" | sed -n 's/.*certificate SHA-256 digest: //p' | sed -n 1p)
[ "$cert" = "$RELEASE_CERT" ] || die "signed with ${cert:-nothing}, expected the release key $RELEASE_CERT"

badging=$("${BT}aapt2" dump badging "$APK" | sed -n 1p)
pkg=$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<<"$badging")
code=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging")
name=$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<<"$badging")
[ "$pkg" = "$PACKAGE" ] || die "the APK is $pkg, expected $PACKAGE"
[ "$name" = "$next-dev.$N" ] || die "the APK is named $name, expected $next-dev.$N"
echo "package:     $pkg"
echo "versionCode: $code"
echo "versionName: $name"
echo "signer:      $cert"

# add copies the APK into the repository state and regenerates the index.
"$FDROID_DIR/publish.sh" add "$ROOT/$APK"
"$FDROID_DIR/publish.sh" update

echo "local index against $REPO_URL:"
compare_indexes || die "the local repository state has other changes; not deploying"

if [ "$deploy" = 0 ]; then
    echo "index regenerated, not deployed (--no-deploy): $STATE/repo/${PACKAGE}_$code.apk"
    exit 0
fi

"$FDROID_DIR/publish.sh" deploy

curl -fsS "$REPO_URL/repo/index-v2.json" | python3 -c '
import json, sys
package, code = sys.argv[1], int(sys.argv[2])
versions = json.load(sys.stdin)["packages"].get(package, {}).get("versions", {}).values()
match = [v for v in versions if v["manifest"]["versionCode"] == code]
if not match:
    sys.exit(f"the public index does not list {package} {code}")
channels = match[0].get("releaseChannels") or []
if "Beta" not in channels:
    sys.exit(f"{package} {code} is listed without the Beta release channel: {channels}")
' "$PACKAGE" "$code" || die "the published index is not as expected"
echo "published $PACKAGE $name ($code), release channel Beta"
