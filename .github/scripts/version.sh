#!/bin/bash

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

#-------------------------------------------------------------------
# Advance the local Bus version and record it in the Native Image indexes owned by the project.
#
# Run from the repository root with Bash, find, jq and xmllint. The script locates VERSION relative
# to its own path and also works from another directory when invoked by its full path.
# Supply a numeric version greater than the current one. A trailing -SNAPSHOT is stripped
# before comparison and is never written to VERSION or tested-versions.
#
# Each module's POM determines which index it owns. Only the latest baseline receives the new
# tested version. Each tested version must belong to one baseline. Third-party indexes
# and versioned metadata directories remain unchanged.
# Reject duplicate JSON keys before jq materializes an index or rewrites any file.
# Validate baseline directories and stage all edits before replacing any file. Replace VERSION
# last. A write failure or trapped signal restores the original files in reverse order. If
# recovery fails, the script reports the backup directory and leaves it available for repair.
#
# A checkout-wide lock covers reading VERSION, preparing changes, replacement and rollback.
# After an untrappable interruption, confirm no updater is active and check the original
# files before removing the empty .version.lock directory with rmdir.
#
# The output reports the version change and number of updated indexes. The banner appears
# only on a terminal. This local command does not build artifacts, create tags or publish.
#
# Examples for a checkout at 8.7.9. Either command sets the release version to 8.8.0.
#   bash .github/scripts/version.sh 8.8.0
#   bash .github/scripts/version.sh 8.8.0-SNAPSHOT
#-------------------------------------------------------------------

set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)

banner="$root/.github/scripts/banner.txt"
if [[ -t 1 && -r "$banner" ]]; then
    cat "$banner"
fi

if [[ $# != 1 || -z "$1" ]]; then
    echo "ERROR: New version not specified. Please provide it as the first argument."
    exit 1
fi

version=${1%-SNAPSHOT}

if [[ ! -f "$root/VERSION" || ! -w "$root/VERSION" || -L "$root/VERSION" ]]; then
    echo "ERROR: VERSION must be a writable regular file." >&2
    exit 1
fi
for tool in find jq xmllint; do
    command -v "$tool" >/dev/null || { echo "ERROR: Missing $tool." >&2; exit 1; }
done

# Acquire the lock before reading the version. A competing updater must never
# remove another process's lock, including during recovery from a failed write.
lock="$root/.version.lock"
if ! mkdir "$lock"; then
    echo "ERROR: Cannot acquire $lock. Check for an active version update." >&2
    exit 1
fi
trap 'rmdir "$lock"' EXIT

current_version=$(<"$root/VERSION")
echo "Version: $current_version -> $version"
for value in "$current_version" "$version"; do
    if [[ ! "$value" =~ ^(0|[1-9][0-9]{0,9})(\.(0|[1-9][0-9]{0,9})){2}$ ]]; then
        echo "ERROR: Version must use the MAJOR.MINOR.PATCH format." >&2
        exit 1
    fi
done
if ! jq -en --arg current "$current_version" --arg next "$version" '
    def parts: split(".") | map(tonumber);
    if all([$current, $next][] | parts[]; . <= 2147483647)
    then ($next | parts) > ($current | parts)
    else error("Version component exceeds 2147483647") end
' >/dev/null; then
    echo "ERROR: New version $version must be greater than current VERSION $current_version." >&2
    exit 1
fi

# Validate and stage all project-owned indexes before changing the working tree.
# Third-party coordinates and versioned subdirectories are never updated.
work=$(mktemp -d)
updated_indexes=0
indexes=()
written=0
temporary=""

# Keep each replacement on the destination filesystem. Preserve the original mode and
# verify the staged bytes before making them visible to other processes.
replace_file() {
    local source="$1" destination="$2"
    temporary=$(mktemp "$destination.XXXXXXXX") || return 1
    cp -p "$destination" "$temporary" || return 1
    if [[ "$source" == *.original ]]; then
        # Backups may have no trailing newline. Restore their exact bytes.
        cat "$source" > "$temporary" || return 1
    else
        printf '%s\n' "$(<"$source")" > "$temporary" || return 1
    fi
    cmp "$source" "$temporary" &&
        mv -f "$temporary" "$destination" || return 1
    temporary=""
}

# Record the current file before replacement so an interrupt just after mv is recoverable.
# An unsuccessful recovery must leave its backups available to the operator.
finish_version() {
    local status=$? failed=0
    trap - EXIT
    trap '' INT TERM HUP
    if [[ -n "$temporary" ]]; then rm -f "$temporary"; fi
    if (( status != 0 )); then
        while (( written > 0 )); do
            written=$((written - 1))
            replace_file "$work/$written.original" "${indexes[$written]}" || failed=1
            if [[ -n "$temporary" ]]; then rm -f "$temporary"; fi
        done
    fi
    if (( failed )); then
        echo "ERROR: Restore failed. Backups retained in $work" >&2
    else
        rm -rf "$work"
    fi
    rmdir "$lock" || status=1
    exit "$status"
}
trap finish_version EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP
# Read all project coordinates in POM order. Include an explicit separator for
# xmllint versions that omit the trailing newline between documents.
poms=()
for pom in "$root"/*/pom.xml; do
    native="${pom%/*}/src/main/resources/META-INF/native-image"
    [[ ! -L "$native" ]] || { echo "ERROR: Linked metadata root: $native" >&2; exit 1; }
    [[ -d "$native" ]] || continue
    for ancestor in "${pom%/*}" "${pom%/*}/src" "${pom%/*}/src/main" "${pom%/*}/src/main/resources" "${native%/*}"; do
        [[ ! -L "$ancestor" ]] || { echo "ERROR: Linked project directory: $ancestor" >&2; exit 1; }
    done
    poms+=("$pom")
done
: > "$work/coordinates"
if (( ${#poms[@]} )); then
    xmllint --nonet --xpath '
        concat(normalize-space((/*/*[local-name()="groupId"] |
            /*/*[local-name()="parent"]/*[local-name()="groupId"])[last()]),
            "/", normalize-space(/*/*[local-name()="artifactId"]), "
")
    ' "${poms[@]}" > "$work/coordinates"
fi

inputs=()
files=()
i=0
while IFS= read -r coordinates; do
    [[ -n "$coordinates" ]] || continue
    (( i < ${#poms[@]} )) || { echo "ERROR: Excess POM coordinates." >&2; exit 1; }
    pom=${poms[$i]}
    i=$((i + 1))
    native="${pom%/*}/src/main/resources/META-INF/native-image"
    [[ "$coordinates" =~ ^[a-zA-Z0-9_][a-zA-Z0-9_.-]*/[a-zA-Z0-9_][a-zA-Z0-9_.-]*$ ]] || {
        echo "Invalid project coordinates in $pom" >&2
        exit 1
    }
    index="$native/$coordinates/index.json"
    for directory in "$native" "$native/${coordinates%/*}" "${index%/*}"; do
        [[ ! -L "$directory" ]] || { echo "ERROR: Linked metadata directory: $directory" >&2; exit 1; }
    done
    # A module may contain third-party metadata only. A sibling under its own group
    # belongs to a stale or mismatched project and must never be silently skipped.
    # Detect a renamed group before treating the previous index as third-party data.
    # An unrelated dependency can share the artifact ID, so also check source ownership.
    for candidate in "$native"/*/"${coordinates#*/}"; do
        [[ -d "$candidate" && "$candidate" != "${index%/*}" ]] || continue
        previous="${candidate%/*}"
        group="${previous##*/}"
        if [[ -L "$previous" || -L "$candidate" || -L "$candidate/index.json" ||
                -d "${pom%/*}/src/main/java/${group//.//}" ]]; then
            echo "ERROR: Unexpected metadata coordinates: $candidate (expected $coordinates)" >&2
            exit 1
        fi
    done
    # A renamed group and artifact can both differ from their Java package.
    # Check the declared types of foreign registrations against this module's
    # sources in one jq pass. Leave genuine third-party metadata untouched.
    foreign=()
    for metadata in "$native"/*/*/*/reachability-metadata.json; do
        [[ -f "$metadata" && "$metadata" != "${index%/*}/"* ]] || continue
        baseline="${metadata%/*}"
        owner="${baseline%/*}"
        for directory in "$metadata" "$baseline" "$owner" "${owner%/*}"; do
            [[ ! -L "$directory" ]] || { echo "ERROR: Linked metadata path: $directory" >&2; exit 1; }
        done
        foreign+=("$metadata")
    done
    java_root="${pom%/*}/src/main/java"
    if (( ${#foreign[@]} )) && [[ -d "$java_root" ]]; then
        # Index the module once. Large third-party baselines can contain thousands
        # of registrations, so avoid a filesystem lookup for every referenced type.
        (cd "$java_root" && find . -type f -name '*.java') > "$work/sources"
        jq -nr --rawfile sources "$work/sources" '
            INDEX($sources | split("\n")[] | select(length > 0)
                | .[2:-5] | split("/") | join("."); .) as $owned
            | inputs | .reflection[]? | (.type // .name)
            | if type == "object" then (.proxy[]?, .lambda.declaringClass?) else . end
            | strings | split("$")[0] | select($owned[.] != null)
        ' "${foreign[@]}" > "$work/foreign"
        if [[ -s "$work/foreign" ]]; then
            echo "ERROR: Local type $(head -n 1 "$work/foreign") registered under foreign coordinates in $native" >&2
            exit 1
        fi
    fi
    group_directory="$native/${coordinates%/*}"
    if [[ -d "$group_directory" ]]; then
        for sibling in "$group_directory"/*/; do
            [[ -d "$sibling" ]] || continue
            if [[ "${sibling%/}" != "${index%/*}" ]]; then
                echo "ERROR: Unexpected project metadata directory: $sibling (expected $coordinates)" >&2
                exit 1
            fi
        done
        [[ -d "${index%/*}" ]] || { echo "ERROR: Missing project metadata for $coordinates" >&2; exit 1; }
    else
        continue
    fi
    [[ -f "$index" && ! -L "$index" && -w "$index" ]] || {
        echo "Missing or unwritable index: $index" >&2
        exit 1
    }
    inputs+=(--rawfile "f${#files[@]}" "$index" --arg "path${#files[@]}" "$index")
    files+=("$index")
done < "$work/coordinates"
[[ $i == ${#poms[@]} ]] || { echo "ERROR: Incomplete POM coordinates." >&2; exit 1; }

# Parsing each file separately prevents empty or concatenated documents from shifting
# the association between modules and indexes. Raw markers cannot occur as bare JSON lines.
count=${#files[@]}
: > "$work/stream"
if (( count )); then
    # A leaf emits its own path. A closing event identifies the last child, so its
    # parent path represents the completed object or array. Each path must occur
    # only once per index, including escaped spellings of the same property name.
    jq -ne --stream '
        reduce inputs as $event ({};
            (if ($event | length) == 2 then $event[0] else $event[0][:-1] end) as $path
            | ([$path, input_filename] | tojson) as $key
            | if has($key) then error(input_filename + ": duplicate JSON path " + ($path | tojson))
              else .[$key] = true end)
        | true
    ' "${files[@]}" > /dev/null

    jq -ner --arg next "$version" --arg current "$current_version" --argjson count "$count" "${inputs[@]}" '
        def valid_version:
            type == "string" and test("\\A(0|[1-9][0-9]{0,9})([.](0|[1-9][0-9]{0,9})){2}\\z")
            and all(split(".")[]; tonumber <= 2147483647);
        range(0; $count) as $i
        | try (
            ($ARGS.named["f"+($i|tostring)] | fromjson)
        | if type != "array" or length == 0 then error("Expected one nonempty index") else . end
        | if (map(select(.latest == true)) | length) != 1 and length != 1
          then error("Ambiguous latest metadata baseline") else . end
        | if any(.[]; (has("latest") and (.latest | type != "boolean")))
            or (map(.["metadata-version"]) | unique | length) != length
          then error("Invalid latest flag or duplicate metadata baseline") else . end
        | (length == 1) as $single
        | map(.["metadata-version"] as $base
            | if ($base | valid_version | not)
              then error("Invalid project baseline") else . end
            | .["tested-versions"] |= (
                if type != "array" or index($base) == null or (unique | length) != length
                    or any(.[]; valid_version | not)
                    or . != sort_by(split(".") | map(tonumber))
                then error("Invalid tested-versions") else . end)
            | if $single or .latest == true then
                .["tested-versions"] |= (if index($current) == null then error("Missing current version")
                    elif index($next) then . else . + [$next] end
                    | sort_by(split(".") | map(tonumber)))
              else . end)
        | [.[]."tested-versions"[]] as $versions
        | if ($versions | unique | length) != ($versions | length)
          then error("Multiple baselines claim the same tested version") else . end
        ) catch error($ARGS.named["path"+($i|tostring)] + ": " + .)
        | ("index \($i) " + (map(.["metadata-version"]) | join(" "))), ., "end"
    ' > "$work/stream"
fi

i=0
while IFS= read -r header; do
    [[ "$header" == "index $i "* ]] || { echo "ERROR: Unexpected index record." >&2; exit 1; }
    index=${files[$i]}
    baselines=${header#"index $i "}
    i=$((i + 1))
    read -r -a versions <<< "$baselines"
    for baseline in "${versions[@]}"; do
        directory="${index%/*}/$baseline"
        if [[ -L "$directory" || -L "$directory/reachability-metadata.json" ||
                -L "$directory/native-image.properties" || ( ! -f "$directory/reachability-metadata.json" && ! -f "$directory/native-image.properties" ) ]]; then
            echo "ERROR: Missing native configuration for $directory" >&2
            exit 1
        fi
    done
    for directory in "${index%/*}"/*/; do
        [[ -d "$directory" ]] || continue
        name=${directory%/}
        name=${name##*/}
        if [[ ! "$name" =~ ^(0|[1-9][0-9]{0,9})(\.(0|[1-9][0-9]{0,9})){2}$ || " $baselines " != *" $name "* ]]; then
            echo "ERROR: Unindexed native baseline $directory" >&2
            exit 1
        fi
    done
    staged="$work/$updated_indexes"
    while IFS= read -r line && [[ "$line" != end ]]; do
        printf '%s\n' "$line"
    done > "$staged"
    [[ "$line" == end && -s "$staged" ]] || { echo "ERROR: Incomplete index: $index" >&2; exit 1; }
    if cmp -s "$index" "$staged"; then
        continue
    elif [[ $? != 1 ]]; then
        echo "ERROR: Cannot compare $index" >&2
        exit 1
    else
        indexes[$updated_indexes]="$index"
        updated_indexes=$((updated_indexes + 1))
    fi
done < "$work/stream"
[[ $i == "$count" ]] || { echo "ERROR: Incomplete index stream." >&2; exit 1; }

indexes[$updated_indexes]="$root/VERSION"
printf "%s\n" "$version" > "$work/$updated_indexes"
for ((i=0; i<=updated_indexes; i++)); do
    cp -p "${indexes[$i]}" "$work/$i.original"
done
for ((i=0; i<=updated_indexes; i++)); do
    written=$((i + 1))
    replace_file "$work/$i" "${indexes[$i]}"
done

echo "Updated native-image index.json files: ${updated_indexes}"
echo "Updated VERSION file: ${root}/VERSION"
