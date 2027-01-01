#!/usr/bin/env bash
# Publishes the APK as a GitHub release. It is prepared as a draft and only becomes public once the
# file is there, whole. If anything fails the draft is deleted; other releases are never touched.
# Usage: publish-apk.sh <apk>   Environment: GH_TOKEN, KIND (test | release), NAME, TAG, CODE, GITHUB_*
set -euo pipefail

APK="$1"
REPO="repos/$GITHUB_REPOSITORY"
SHA="$(sha256sum "$APK" | cut -d' ' -f1)"
BODY="$(mktemp)"
fail() { echo "::error::$1"; exit 1; }

if [ "$KIND" = test ]; then
  printf '%s\n' "**Test version.** It may have defects. For the normal version, use the [latest release](https://github.com/$GITHUB_REPOSITORY/releases/latest)." \
    "" "\`Teldra-Android.apk\` is signed with Teldra's own key and installs over the version you have (Android 8.0 or newer)." \
    "" "Commit $GITHUB_SHA, version code $CODE." > "$BODY"
else
  # Release notes written beforehand, if there are any. They can also be edited on GitHub afterwards.
  printf '%s\n\n' "**Download:** \`Teldra-Android.apk\` below (Android 8.0 or newer), signed with Teldra's own key. It installs over the version you have." > "$BODY"
  NOTES=".github/release-notes/$NAME.md"
  if [ -f "$NOTES" ]; then cat "$NOTES" >> "$BODY"; fi
fi

PRE=false; [ "$KIND" = test ] && PRE=true
ID="$(jq -n --arg tag "$TAG" --arg sha "$GITHUB_SHA" --arg name "Teldra for Android $NAME" --rawfile body "$BODY" --argjson pre "$PRE" \
  '{tag_name: $tag, target_commitish: $sha, name: $name, body: $body, draft: true, prerelease: $pre}' \
  | gh api -X POST "$REPO/releases" --input - --jq .id)"
DONE=false
trap '[ "$DONE" = true ] || gh api -X DELETE "$REPO/releases/$ID" >/dev/null 2>&1 || true' EXIT

gh release upload "$TAG" "$APK" --repo "$GITHUB_REPOSITORY"
gh api "$REPO/releases/$ID" --jq '.assets[] | [.name, .state, .digest] | @tsv' > "$BODY"
grep -qxF "$(printf '%s\tuploaded\tsha256:%s' "$(basename "$APK")" "$SHA")" "$BODY" || fail "The file on GitHub is not the APK that was built."

LATEST=true; [ "$KIND" = test ] && LATEST=false
publish() { gh api -X PATCH "$REPO/releases/$ID" -F draft=false -F prerelease="$PRE" -f make_latest="$LATEST" "$@" --jq .html_url; }
if ! URL="$(publish)"; then
  # GitHub may refuse a tag on a branch whose workflow differs from the main one. The notes of a test
  # already say which commit it is, so its tag can stay on main. A release never falls back.
  [ "$KIND" = test ] || fail "GitHub refused to publish the release."
  URL="$(publish -f target_commitish=main)" || fail "GitHub refused to publish the test version."
fi
DONE=true
printf '%s\n' "## Publicado: Teldra $NAME" "" "[Página da versão]($URL)" "" \
  "[Descarregar o APK](https://github.com/$GITHUB_REPOSITORY/releases/download/$TAG/$(basename "$APK"))" >> "$GITHUB_STEP_SUMMARY"
echo "Published: $URL"
