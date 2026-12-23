#!/bin/sh

#############################################################################
#                                                                           #
# Copyright (c) 2015-2026 miaixz.org and other contributors.                #
#                                                                           #
# Licensed under the Apache License, Version 2.0 (the "License");           #
# you may not use this file except in compliance with the License.          #
# You may obtain a copy of the License at                                   #
#                                                                           #
#      https://www.apache.org/licenses/LICENSE-2.0                          #
#                                                                           #
# Unless required by applicable law or agreed to in writing, software       #
# distributed under the License is distributed on an "AS IS" BASIS,         #
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  #
# See the License for the specific language governing permissions and       #
# limitations under the License.                                            #
#                                                                           #
#############################################################################
set -eu

project="/*[local-name()='project']"
parent="$project/*[local-name()='parent']"

fail() {
  echo "::error::$*" >&2
  exit 1
}

pom_value() {
  xmllint --nonet --xpath "string($2)" "$1"
}

pom_coordinates() (
  pom="$1"
  node="$2"
  version="$(pom_value "$pom" "$node/*[local-name()='version']")"
  if [ -z "$version" ] && [ "$node" = "$project" ]; then
    version="$(pom_value "$pom" "$parent/*[local-name()='version']")"
  fi
  printf '%s:%s:%s\n' \
    "$(pom_value "$pom" "$node/*[local-name()='groupId']")" \
    "$(pom_value "$pom" "$node/*[local-name()='artifactId']")" "$version"
)

managed_plugins() (
  pom="$1"
  path="$2"
  count="$(xmllint --nonet --xpath "count($path)" "$pom")"
  index=1
  while [ "$index" -le "$count" ]; do
    plugin="($path)[$index]"
    group="$(pom_value "$pom" "$plugin/*[local-name()='groupId']")"
    printf '%s:%s\n' "${group:-org.apache.maven.plugins}" \
      "$(pom_value "$pom" "$plugin/*[local-name()='artifactId']")"
    index=$((index + 1))
  done
)

verify_parent() (
  version="$1"
  bundle="$2"
  source="$3"
  normalized="$4"
  entry="org/miaixz/bus-parent/$version/bus-parent-$version.pom"
  listing="$(unzip -Z1 "$bundle")"
  [ "$(printf '%s\n' "$listing" | grep '\.pom$')" = "$entry" ] || fail "Expected only $entry in the bus-parent bundle"
  unzip -p "$bundle" "$entry" > "$normalized"

  [ "$(pom_coordinates "$normalized" "$project")" = "org.miaixz:bus-parent:$version" ] \
    || fail "Bundled bus-parent POM has unexpected coordinates"
  [ "$(pom_coordinates "$normalized" "$parent")" = "org.miaixz:bus-bom:$version" ] \
    || fail "Bundled bus-parent POM has unexpected parent coordinates"
  [ "$(pom_value "$normalized" "$project/*[local-name()='packaging']")" = "pom" ] \
    || fail "Bundled bus-parent POM must have pom packaging"
  if grep -Eq '\$\{(revision|sha1|changelist)\}' "$normalized"; then
    fail "Bundled bus-parent POM contains an unresolved version placeholder"
  fi

  build="$project/*[local-name()='build']"
  plugin_nodes="/*[local-name()='plugins']/*[local-name()='plugin']"
  active="$build$plugin_nodes"
  managed="$build/*[local-name()='pluginManagement']$plugin_nodes"
  [ "$(xmllint --nonet --xpath "count($active)" "$source")" -gt 0 ] \
    || fail "Source bus-parent POM has no active build plugins"
  [ "$(xmllint --nonet --xpath "count($active)" "$normalized")" = 0 ] \
    || fail "Bundled bus-parent POM contains active build plugins"
  source_plugins="$(managed_plugins "$source" "$managed")"
  bundled_plugins="$(managed_plugins "$normalized" "$managed")"
  [ "$(printf '%s\n' "$source_plugins" | LC_ALL=C sort)" = "$(printf '%s\n' "$bundled_plugins" | LC_ALL=C sort)" ] \
    || fail "Bundled bus-parent POM changed the managed plugin list"
  echo "bus-parent bundle POM verification passed"
)

verify_artifact() (
  file="$1"
  for extension in "" .asc .md5 .sha1; do
    [ -f "$file$extension" ] || fail "Missing file $file$extension"
  done
  gpg --batch --no-auto-key-retrieve --verify "$file.asc" "$file" 2>/dev/null \
    || fail "Invalid GPG signature for $file"
  for hash in md5 sha1 sha256 sha512; do
    [ -f "$file.$hash" ] || continue
    actual="$(openssl dgst "-$hash" -r "$file")"
    expected="$(tr -d '[:space:]' < "$file.$hash")"
    [ "${actual%% *}" = "$expected" ] || fail "Invalid $hash checksum for $file"
  done
)

stage_module() (
  module="$1"
  version="$2"
  bundle="$3"
  tree="$4"
  prefix="org/miaixz/$module/$version/$module-$version"
  pom="$prefix.pom"
  set -- "$pom"
  mkdir -p "$tree/${prefix%/*}"
  listing="$(unzip -Z1 "$bundle")"
  unzip -p "$bundle" "$pom" > "$tree/$pom"
  [ "$(pom_coordinates "$tree/$pom" "$project")" = "org.miaixz:$module:$version" ] \
    || fail "$module has unexpected POM coordinates"
  if [ "$(pom_value "$tree/$pom" "$project/*[local-name()='packaging']")" != "pom" ]; then
    set -- "$@" "$prefix.jar" "$prefix-sources.jar" "$prefix-javadoc.jar"
  fi

  # Validate member names before extracting. Only version-level release files enter the final ZIP.
  seen_pom=false
  while IFS= read -r entry; do
    case "$entry" in
      */) continue ;;
      "$pom")
        [ "$seen_pom" = false ] || fail "Duplicate entry $entry"
        seen_pom=true
        continue
        ;;
      *.asc|*.md5|*.sha1|*.sha256|*.sha512) artifact="${entry%.*}" ;;
      *) artifact="$entry" ;;
    esac
    allowed=false
    for candidate do
      if [ "$artifact" = "$candidate" ]; then
        allowed=true
        break
      fi
    done
    [ "$allowed" = true ] || fail "Unexpected entry $entry in $bundle"
    [ ! -e "$tree/$entry" ] || fail "Duplicate entry $entry"
    unzip -p "$bundle" "$entry" > "$tree/$entry"
  done <<EOF
$listing
EOF

  for artifact do
    verify_artifact "$tree/$artifact"
  done
)

merge_bundles() (
  version="$1"
  bundles="$2"
  output="$3"
  shift 3
  mkdir -p "$(dirname "$output")"
  work="$(mktemp -d "$(dirname "$output")/.central-bundle.XXXXXX")"
  work="$(cd "$work" && pwd)"
  trap 'rm -rf "$work"' 0

  for module do
    printf '%s\n' "$module" | grep -Eq '^bus-[a-z0-9]+(-[a-z0-9]+)*$' || fail "Invalid Bus module $module"
    [ ! -d "$work/tree/org/miaixz/$module" ] || fail "Duplicate Bus module $module"
    stage_module "$module" "$version" "$bundles/$module.zip" "$work/tree"
  done

  (cd "$work/tree" && zip -q -D -r "$work/deployment.zip" org)
  unzip -tq "$work/deployment.zip" >/dev/null
  totals="$(unzip -l "$work/deployment.zip" | tail -n 1)"
  read -r bytes files _ <<EOF
$totals
EOF
  mv -f "$work/deployment.zip" "$output"
  printf '**Maven Central bundle** `%s`\n\n' "${output##*/}"
  printf -- '- Modules: %s\n- Files: %s\n- Total size of bundled files: %s bytes\n- ZIP size: %s bytes\n' \
    "$#" "$files" "$bytes" "$(wc -c < "$output" | tr -d '[:space:]')"
)

operation="${1:-}"
[ "$#" -ge 5 ] || fail "Usage: bundle.sh {verify-parent|merge} VERSION ..."
shift
printf '%s\n' "$1" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+([.-][0-9A-Za-z]+)*$' || fail "Invalid release version $1"
case "$operation" in
  verify-parent) verify_parent "$@" ;;
  merge) merge_bundles "$@" ;;
  *) fail "Unknown bundle operation $operation" ;;
esac
