#!/usr/bin/env node
/*
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
 ~                                                                           ~
 ~ Copyright (c) 2015-2026 miaixz.org and other contributors.                ~
 ~                                                                           ~
 ~ Licensed under the Apache License, Version 2.0 (the "License");           ~
 ~ you may not use this file except in compliance with the License.          ~
 ~ You may obtain a copy of the License at                                   ~
 ~                                                                           ~
 ~      https://www.apache.org/licenses/LICENSE-2.0                          ~
 ~                                                                           ~
 ~ Unless required by applicable law or agreed to in writing, software       ~
 ~ distributed under the License is distributed on an "AS IS" BASIS,         ~
 ~ WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  ~
 ~ See the License for the specific language governing permissions and       ~
 ~ limitations under the License.                                            ~
 ~                                                                           ~
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
*/

/**
 * @file Audit Bus Native Image resources and check that aggregation preserves required registrations.
 *
 * Run from the repository root with Node.js, xmllint and a JDK containing jimage. The default
 * audit reads module POMs and source resources directly. It requires no Maven installation of
 * the selected modules. Omit directory names to audit all modules.
 *
 * The audit checks resource ownership, index baselines, tested versions, duplicate registrations
 * and conflicting initialization directives. It uses the active JDK image to identify platform
 * services and checks SPI registrations only in the current project baseline. Every baseline
 * is validated independently. Third-party indexes retain their own version syntax.
 * Validate Bus reflection, resource and initialization declarations before counting or comparing them.
 * Aggregate input may also contain legacy JNI and serialization rows. Foreign entries are compared
 * as opaque objects. This audit does not resolve arbitrary third-party types or replace GraalVM.
 * Each tested Bus version belongs to one baseline. The latest must cover the current numeric version.
 * Duplicate object keys are rejected before baseline selection or registration comparison.
 * Project-owned metadata rejects unknown keys. Third-party extensions remain opaque.
 * Each conditional SPI resource needs a matching constructor or an unconditional one.
 * An unconditional descriptor may expose optional providers guarded by their own conditions.
 * Compare Args, JavaArgs and ImageName across active coordinates. Experimental scopes must be balanced.
 * A generated aggregate must advertise exactly the releases tested by every participating baseline.
 * Reject opposing hosted or runtime switches within the same active metadata set.
 *
 * Use --aggregate with two resource directories to compare the original requirements with the
 * merged output. The source must contain metadata or Native Image properties. Coverage checks
 * preserve activation conditions, parameter and proxy order, member flags and initialization options.
 * Under META-INF/native-image, every baseline must be indexed and third-party resources
 * must be copied byte for byte. Only third-party indexes are exempt from project version checks.
 * Raw comparison directories may omit the Maven layout and index.
 * The artifact verifier also calls verifyCoverage directly on resources read from JARs.
 *
 * The default audit prints a JSON report. Aggregate mode is silent on success and lists missing
 * coverage on failure. Invalid inputs or failed checks set exit status 1. A passing audit still
 * requires separate native-image compilation and runtime tests to establish runtime compatibility.
 *
 * @example
 * node .github/scripts/native.cjs
 * node .github/scripts/native.cjs "$MODULE"
 * node .github/scripts/native.cjs --aggregate "$REQUIRED_DIR" "$MERGED_DIR"
 */

'use strict';

const fs = require('node:fs');
const path = require('node:path');
const cp = require('node:child_process');
const {root, info, compare, numericVersion, metadataVersion, check, exists, executable} = require('./bundle.cjs');
const utf8 = new TextDecoder('utf-8', {fatal: true, ignoreBOM: true});

/**
 * Only these member lists are sorted during comparison. Parameter and proxy order is significant.
 */
const groups = ['fields', 'methods', 'queriedMethods'];

/**
 * Sort object keys and member lists for comparison without mutating the input.
 * Preserve the order of method parameters, proxy interfaces and other ordered arrays.
 *
 * @param {*} x Metadata value to normalize.
 * @param {string} [key] Parent property identifying a member list.
 * @returns {*} Normalized metadata value.
 */
function stable(x, key) {
    if (Array.isArray(x)) {
        const a = x.map(v => stable(v));
        if (a.length < 2 || !groups.includes(key)) return a;
        return a.map(value => ({value, key: JSON.stringify(value)}))
            .sort((left, right) => compare(left.key, right.key)).map(entry => entry.value);
    }
    return x && typeof x === 'object' ? Object.fromEntries(Object.keys(x).sort().map(k => [
        k,
        stable(x[k], k)
    ])) : x;
}

/**
 * Serialize normalized metadata for duplicate detection and coverage comparisons.
 *
 * @param {*} x Metadata value to compare.
 * @returns {(string|undefined)} Stable comparison key, or undefined for an absent value.
 */
const stringify = x => JSON.stringify(stable(x));

/**
 * Compare the behavior of validated registrations independently of their explanatory text.
 * Only the top-level reason is descriptive. Preserve conditions, flags and argument order.
 *
 * @param {Object} row Validated registration from any supported metadata section.
 * @returns {string} Canonical value for duplicate detection and aggregate coverage.
 */
function registrationKey(row) {
    if (!('reason' in row)) return stringify(row);
    const {reason, ...registration} = row;
    return stringify(registration);
}

/**
 * Identify the types declared by a reflection, JNI or serialization entry.
 * Only the target, proxy interfaces or lambda declaring class determine ownership.
 *
 * @param {Object} r Metadata registration.
 * @returns {string[]} Declared types, or an empty array for an unrecognized target.
 */
function declarations(r) {
    const t = r.type ?? r.name;
    return typeof t === 'string' ? [t] : Array.isArray(t?.proxy) ? t.proxy : t?.lambda ? [t.lambda.declaringClass] : [];
}

/**
 * Compare digit runs numerically and literal suffixes in locale-independent order.
 *
 * @param {string} a Left version.
 * @param {string} b Right version.
 * @returns {number} Negative, zero or positive according to version order.
 */
function compareVersion(a, b) {
    const left = a.match(/\d+|\D+/g) || [], right = b.match(/\d+|\D+/g) || [];
    for (let i = 0; i < Math.min(left.length, right.length); i++) {
        const l = left[i], r = right[i];
        const ln = /^\d/.test(l), rn = /^\d/.test(r);
        const delta = ln !== rn ? (ln ? -1 : 1) : ln ? compare(BigInt(l), BigInt(r)) : compare(l, r);
        if (delta) return delta;
    }
    return left.length - right.length;
}

/**
 * Read Args, JavaArgs and ImageName separately after joining continuations.
 * Preserve repeatable options and reject conflicting values for scalar settings.
 * JVM arguments cannot satisfy a native flag with the same spelling.
 *
 * @param {string} source Native Image properties.
 * @param {Map<string,string>} [seen] Options in the same active configuration, across resource files.
 * @yields {string} Normalized arguments in their original order.
 */
function* options(source, seen = new Map()) {
    const values = new Map();
    let line = '';

    /**
     * Keep a single value for an option across all files in the active baseline.
     *
     * @param {string} key Scalar option identity.
     * @param {string} value Effective value including any JVM option prefix.
     */
    function scalar(key, value) {
        check(value && (!seen.has(key) || seen.get(key) === value), 'Invalid or conflicting native option ' + key);
        seen.set(key, value);
    }

    /**
     * Decode one Java Properties token after separating the raw key and value.
     * Escaped separators participate in the token, including Unicode escapes.
     *
     * @param {string} token Raw property key or value.
     * @returns {string} Characters after Java escape processing.
     */
    function decode(token) {
        return token.replace(/\\(u[\da-fA-F]{4}|[\s\S])/g, (_, code) => {
            if (code.length === 5) return String.fromCharCode(parseInt(code.slice(1), 16));
            check(code !== 'u', 'Invalid Unicode escape in native properties');
            return ({n: '\n', r: '\r', t: '\t', f: '\f'})[code] ?? code;
        });
    }

    const text = source.trimEnd();
    check((text.match(/\\+$/)?.[0].length || 0) % 2 === 0, 'Incomplete native properties continuation');
    let continued = false;
    for (const raw of source.split(/\r\n?|\n/)) {
        const part = raw.replace(/^[ \t\f]+/, '');
        if (!continued && (!part || /^[#!]/.test(part))) continue;
        line += part;
        continued = (part.match(/\\+$/)?.[0].length || 0) % 2 !== 0;
        if (continued) {
            line = line.slice(0, -1);
            continue;
        }
        let end = 0;
        while (end < line.length && !/[ \t\f:=]/.test(line[end])) {
            end += line[end] === '\\' ? 2 : 1;
        }
        const key = decode(line.slice(0, end));
        const value = decode(line.slice(end).replace(/^[ \t\f]*[:=]?[ \t\f]*/, '')).trim();
        line = '';
        check(key, 'Empty native property name');
        check(!values.has(key), 'Duplicate ' + key + ' property');
        check(value, 'Empty native ' + key + ' property');
        if (!['Args', 'JavaArgs', 'ImageName'].includes(key)) {
            check(!/^(Args|JavaArgs|ImageName)$/i.test(key) && key !== '-H' && key !== '-R' &&
                !/(?:^|[\s:=])(?:-H:|-R:|--\S)/.test(key + '=' + value),
                'Expected Args for native options: ' + key);
            scalar('property:' + key, value);
            yield 'property:' + JSON.stringify([key, value]);
        }
        values.set(key, value);
    }
    const args = values.get('Args'), image = values.get('ImageName');
    if (image) {
        check(!/\s/.test(image), 'Invalid ImageName');
        scalar('-H:Name', image);
        yield 'ImageName=' + image;
    }

    /**
     * Compare JVM options across JavaArgs and forwarded -J arguments. Keep the
     * image builder's system properties separate from properties of its JVM.
     * Repeatable compiler directives accumulate and remain individual coverage entries.
     *
     * @param {string} word One JVM argument without its forwarding prefix.
     */
    function jvm(word) {
        check(word, 'Missing forwarded JVM argument');
        if (/^-XX:(?:CompileCommand|StartFlightRecording)=/.test(word)) return;
        const key = /^(?:-Xm[sx]|-Xss|-D[^=]+|-XX:[+-]?[^=]+)/.exec(word)?.[0];
        if (key) scalar('jvm:' + key.replace(/^(-XX:)[+-]/, '$1'), word);
    }

    for (const word of values.get('JavaArgs')?.split(/\s+/) || []) {
        jvm(word);
        yield 'JavaArgs=' + word;
    }
    let unlocked = false;
    for (const word of (args || '').split(/\s+/).filter(Boolean)) {
        if (word.startsWith('-J')) jvm(word.slice(2));
        else if (/^-D[^=]/.test(word)) scalar(word.split('=', 1)[0], word);
        else if (/^-O(?:[0-9]+|[bsz])$/.test(word)) scalar('-H:Optimize', word.slice(2));
        const single = /^(-H:(?:Name|Class|Path|Optimize|CCompilerPath|NumberOfThreads)|--(?:target|libc|gc|march|parallelism))=(.*)$/.exec(word);
        if (single) scalar(single[1], single[2]);
        if (/^-H:[+-]UnlockExperimentalVMOptions$/.test(word)) {
            check(unlocked !== word.includes('+'), 'Unbalanced native option ' + word);
            unlocked = !unlocked;
        } else if (/^-[HR]:[+-]/.test(word)) {
            scalar(word.slice(0, 3) + word.slice(4), word[3]);
        }
        if (/^--(?:initialize-at-|features(?:=|$))/.test(word)) {
            const match = /^(--initialize-at-(?:build|run)-time|--features)=(.+)$/.exec(word);
            check(match, 'Invalid native option ' + word);
            for (const item of match[2].split(',')) {
                check(item && !item.includes('='), 'Invalid native option ' + word);
                const option = match[1] + '=' + item;
                if (match[1] !== '--features') {
                    scalar('init:' + item, match[1]);
                }
                yield option;
            }
        } else yield word;
    }
    check(!unlocked, 'Unclosed experimental option scope');
}

/**
 * Native class flags shared by project-owned and third-party registrations.
 */
const classFlags = new Set(['unsafeAllocated', 'serializable', 'jniAccessible', 'queryAllDeclaredMethods',
    'queryAllPublicMethods', 'queryAllDeclaredConstructors', 'queryAllPublicConstructors',
    'allDeclaredConstructors', 'allPublicConstructors', 'allDeclaredFields', 'allPublicFields',
    'allDeclaredMethods', 'allPublicMethods', 'allDeclaredClasses', 'allPublicClasses', 'allRecordComponents',
    'allPermittedSubclasses', 'allNestMembers', 'allSigners']);

/**
 * Store matchers separately so registration equality only sees the original JSON.
 */
const patterns = new WeakMap();

/**
 * Translate a Native Image resource glob into a whole-path matcher.
 * A single wildcard stays in its segment. A complete double-wildcard segment
 * can consume zero or more directories. Escaped stars and regex syntax are literal.
 *
 * @param {string} glob Resource path from the registration.
 * @param {string} location Registration location for diagnostics.
 * @returns {RegExp} Validated resource matcher.
 * @throws {Error} If the pattern contains an empty level or invalid double wildcard.
 */
function compileGlob(glob, location) {
    const parts = glob.split('/');
    const invalid = location + ': invalid resource glob ' + glob;
    let pattern = '^';
    for (const [index, part] of parts.entries()) {
        const last = index === parts.length - 1;
        check(part.length, invalid);
        if (part === '**') {
            check(parts[index - 1] !== '**', invalid);
            pattern += last ? '.*' : '(?:[^/]+/)*';
            continue;
        }
        for (let i = 0; i < part.length; i++) {
            let char = part[i];
            if (char === '*') {
                check(part[i + 1] !== '*', invalid);
                pattern += '[^/]*';
                continue;
            }
            if (char === '\\' && part[i + 1] === '*') char = part[++i];
            pattern += char.replace(/[.*+?^$(){}|[\]\\]/g, '\\$&');
        }
        if (!last) pattern += '/';
    }
    return new RegExp(pattern + '$');
}

/**
 * Validate common targets and members before either audit consumes a registration.
 * Conditions and parameters must remain ordered and must never be coerced to strings.
 *
 * @param {string} section Native Image metadata section.
 * @param {Object} row Registration being inspected.
 * @param {string} location File, section and row index for diagnostics.
 * @param {boolean} strict Enforce the supported vocabulary for project-owned metadata.
 */
function validateRow(section, row, location, strict) {
    check(record(row), location + ': expected an object');
    if ('reason' in row)
        check(typeof row.reason === 'string' || Array.isArray(row.reason) && row.reason.every(value => typeof value === 'string'),
            location + ': invalid reason');
    if ('condition' in row) {
        const condition = row.condition;
        check(record(condition) && Object.keys(condition).length === 1 &&
            (text(condition.typeReached) || text(condition.typeReachable)), location + ': invalid condition');
    }
    if (section === 'resources') {
        if (strict) for (const key of Object.keys(row))
            check(['glob', 'bundle', 'condition', 'locales', 'module', 'reason'].includes(key), location + ': unknown resource property ' + key);
        const glob = 'glob' in row, bundle = 'bundle' in row;
        check(glob !== bundle && text(glob ? row.glob : row.bundle) &&
            (!('module' in row) || text(row.module)) &&
            (!('locales' in row) || (bundle && strings(row.locales))), location + ': invalid resource');
        if (glob) patterns.set(row, compileGlob(row.glob, location));
        return;
    }
    if (section.startsWith('foreign.')) {
        const direct = section === 'foreign.directUpcalls';
        const allowed = ['reason', 'condition', 'parameterTypes', 'returnType', 'options'];
        if (direct) {
            allowed.push('class', 'method');
            check(text(row.class) && text(row.method), location + ': missing direct upcall target');
        }
        if (!direct || 'returnType' in row) check(text(row.returnType), location + ': invalid returnType');
        if (!direct || 'parameterTypes' in row) check(strings(row.parameterTypes), location + ': invalid parameterTypes');
        if (strict) for (const key of Object.keys(row))
            check(allowed.includes(key), location + ': unknown foreign property ' + key);
        if ('options' in row) {
            check(record(row.options), location + ': invalid linker options');
            for (const [key, value] of Object.entries(row.options)) {
                check(section === 'foreign.downcalls', location + ': unsupported upcall option ' + key);
                if (key === 'captureCallState') check(typeof value === 'boolean', location + ': invalid captureCallState');
                else if (key === 'critical') check(record(value) && Object.keys(value).every(option =>
                    option === 'allowHeapAccess' && typeof value[option] === 'boolean'), location + ': invalid critical option');
                else if (key === 'firstVariadicArg') check(Number.isInteger(value) && value >= 0 &&
                    value <= row.parameterTypes.length, location + ': invalid firstVariadicArg');
                else check(!strict, location + ': unknown linker option ' + key);
            }
        }
        return;
    }
    check(!('type' in row && 'name' in row), location + ': ambiguous registration target');
    const target = section === 'reflection' ? row.type : row.type ?? row.name;
    check(text(target) || (record(target) && Object.keys(target).length === 1 &&
        ((strings(target.proxy) && target.proxy.length) ||
            (record(target.lambda) && text(target.lambda.declaringClass) && strings(target.lambda.interfaces)))),
        location + ': invalid reflection target');
    for (const [key, value] of Object.entries(row)) {
        if (groups.includes(key)) {
            check(Array.isArray(value), location + ': invalid ' + key);
            const signatures = new Set();
            for (const member of value) {
                check(record(member) && text(member.name), location + ': invalid member name');
                if (strict) for (const field of Object.keys(member))
                    check(['name', 'parameterTypes', 'allowWrite', 'allowUnsafeAccess', 'jniAccessible'].includes(field),
                        location + ': unknown member property ' + field);
                if (key === 'fields') check(!('parameterTypes' in member), location + ': field has parameters');
                else if (strict || 'parameterTypes' in member) {
                    check(strings(member.parameterTypes), location + ': invalid parameterTypes');
                    check(!/[.;\[/]/.test(member.name), location + ': invalid method name');
                    if (strict) check(!('allowWrite' in member || 'allowUnsafeAccess' in member),
                        location + ': field option on method');
                }
                const signature = JSON.stringify([member.name, member.parameterTypes]);
                check(!signatures.has(signature), location + ': duplicate ' + key + ' member ' + signature);
                signatures.add(signature);
                for (const flag of ['allowWrite', 'allowUnsafeAccess', 'jniAccessible'])
                    if (flag in member) check(typeof member[flag] === 'boolean', location + ': invalid ' + flag);
            }
        } else if (classFlags.has(key)) {
            check(typeof value === 'boolean', location + ': invalid flag ' + key);
        } else if (strict && key !== 'reason' && key !== 'type' && key !== 'condition' && !(section !== 'reflection' && key === 'name')) {
            throw Error(location + ': unknown registration property ' + key);
        } else if (/^(all|queryAll|unsafeAllocated|serializable|jniAccessible)/.test(key)) {
            throw Error(location + ': unknown flag ' + key);
        }
    }
}

/**
 * Recognize a JSON object without admitting null or arrays.
 *
 * @param {*} value Parsed JSON value.
 * @returns {boolean} Whether the value can hold named members.
 */
const record = value => value !== null && typeof value === 'object' && !Array.isArray(value);

/**
 * Reject missing and blank identifiers.
 *
 * @param {*} value Candidate name.
 * @returns {boolean} Whether the value is nonblank text.
 */
const text = value => typeof value === 'string' && value.trim().length > 0;

/**
 * Check an ordered list of nonblank names, allowing a zero-argument method.
 *
 * @param {*} value Candidate list.
 * @returns {boolean} Whether each element is a valid name.
 */
const strings = value => Array.isArray(value) && value.every(text);

/**
 * Validate one document before ordinary or aggregate registration processing.
 *
 * @param {Object} doc Parsed unified metadata.
 * @param {string} file Source path for diagnostics.
 * @param {boolean} aggregate Accept legacy comparison inputs for aggregation.
 * @param {boolean} [strict=true] Reject unknown keys in Bus-owned resources.
 * @returns {Record<string, object[]>} Registration arrays keyed by section or foreign call direction.
 */
function validateDocument(doc, file, aggregate, strict = true) {
    check(record(doc), file + ': expected an object');
    const sections = {};
    for (const [section, rows] of Object.entries(doc)) {
        if (section === 'foreign') {
            check(record(rows), file + ': expected a foreign object');
            for (const [kind, calls] of Object.entries(rows)) {
                check(['downcalls', 'upcalls', 'directUpcalls'].includes(kind) && Array.isArray(calls),
                    file + ': invalid foreign call list ' + kind);
                const key = section + '.' + kind;
                calls.forEach((row, index) => validateRow(key, row, file + ':' + key + '[' + index + ']', strict));
                sections[key] = calls;
            }
            continue;
        }
        if (section === 'comment') {
            check(typeof rows === 'string', file + ': invalid comment');
            continue;
        }
        check(['reflection', 'resources'].includes(section) ||
            (aggregate && ['jni', 'serialization'].includes(section)),
            file + ': unsupported unified metadata section ' + section);
        check(Array.isArray(rows), file + ': expected an array for ' + section);
        if (aggregate && (section === 'reflection' || section === 'jni')) {
            for (const row of rows) {
                if (!record(row) || !('jniAccessibleType' in row)) continue;
                check(!('jniAccessible' in row), file + ': ambiguous JNI access flags');
                row.jniAccessible = row.jniAccessibleType;
                delete row.jniAccessibleType;
            }
        }
        rows.forEach((row, index) => validateRow(section, row, file + ':' + section + '[' + index + ']', strict));
        sections[section] = rows;
    }
    return sections;
}

/**
 * Decode a metadata document without silently losing earlier object members.
 * JSON.parse checks the entire grammar first. Walk only string boundaries and
 * object scopes in that validated input, decoding escaped keys before comparison.
 *
 * @param {Buffer|string} bytes Original JSON from disk or a JAR entry.
 * @param {string} file Origin used in diagnostics.
 * @returns {object|object[]} Decoded metadata document or version index, pending validation.
 * @throws {Error} If JSON is malformed or a key occurs twice in the same object.
 */
function parseMetadata(bytes, file) {
    const text = typeof bytes === 'string' ? bytes : utf8.decode(bytes);
    const value = JSON.parse(text);
    const scopes = [];
    for (let i = 0; i < text.length; i++) {
        if (text[i] === '{') scopes.push(new Set());
        else if (text[i] === '}') scopes.pop();
        else if (text[i] === '"') {
            const start = i;
            let escaped = false;
            while (text[++i] !== '"') {
                if (text[i] === '\\') {
                    escaped = true;
                    i++;
                }
            }
            const end = i;
            while (/\s/.test(text[i + 1])) i++;
            if (text[i + 1] !== ':') continue;
            const key = escaped ? JSON.parse(text.slice(start, end + 1)) : text.slice(start + 1, end);
            const names = scopes.at(-1);
            check(!names.has(key), file + ': duplicate JSON key ' + JSON.stringify(key));
            names.add(key);
        }
    }
    return value;
}

/**
 * Validate a metadata index and select the project baseline for this build.
 * A single entry is implicitly current. Historical entries still require a valid, sorted version list.
 *
 * @param {Object[]} rows Parsed index entries.
 * @param {boolean} own Whether the coordinates belong to the project.
 * @param {string} file Index location for diagnostics.
 * @returns {{versions:Set<string>, current?:string, row?:object}} Declared baselines and active project row.
 */
function baselines(rows, own, file) {
    check(Array.isArray(rows) && rows.length, file + ': empty index');
    const versions = new Set(), assigned = new Set();
    for (const entry of rows) {
        check(record(entry) && (!('latest' in entry) || typeof entry.latest === 'boolean'),
            file + ': invalid index entry or latest flag');
        check(!('override' in entry) || typeof entry.override === 'boolean', file + ': invalid override flag');
        if (own) check(Object.values(entry).every(value => value === null || typeof value !== 'object' ||
                (Array.isArray(value) && value.every(item => typeof item === 'string'))),
            file + ': expected scalar or string list in project index');
        if (own) {
            check(!('allowed-packages' in entry) || strings(entry['allowed-packages']), file + ': invalid allowed-packages');
            check(!('default-for' in entry) || text(entry['default-for']), file + ': invalid default-for');
        }
        const base = entry['metadata-version'], tested = entry['tested-versions'];
        check(text(base) && (own ? numericVersion(base) : /^[A-Za-z0-9][A-Za-z0-9_.+-]*$/.test(base)) && !versions.has(base),
            file + ': invalid or duplicate baseline ' + base);
        versions.add(base);
        check(strings(tested) && tested.includes(base) && new Set(tested).size === tested.length &&
            (!own || tested.every(numericVersion)), file + ': invalid tested-versions');
        if (own) for (const version of tested) {
            check(!assigned.has(version), file + ': multiple baselines for ' + version);
            assigned.add(version);
        }
        check(tested.every((item, i) => !i || compareVersion(tested[i - 1], item) <= 0),
            file + ': unsorted tested-versions');
    }
    if (!own) return {versions};
    const latest = rows.length === 1 ? rows : rows.filter(entry => entry.latest);
    check(latest.length === 1 && latest[0]['tested-versions'].includes(metadataVersion),
        file + ': missing current version ' + metadataVersion + ' or ambiguous latest baseline');
    return {versions, current: latest[0]['metadata-version'], row: latest[0]};
}

/**
 * Check the group, artifact and optional baseline depth under the Native Image root.
 *
 * @param {string[]} parts Path components relative to META-INF/native-image.
 * @returns {boolean} Whether this is an index or a resource inside one baseline.
 */
function validLayout(parts) {
    const name = parts.at(-1);
    return parts.every(Boolean) && (name === 'index.json' ? parts.length === 3 :
        parts.length === 4 && ['reachability-metadata.json', 'native-image.properties'].includes(name));
}

/**
 * Limit aggregate coverage to the current baseline of each indexed dependency.
 * Raw metadata directories supplied to the standalone comparator need no index.
 *
 * @param {Map<string,Buffer>} files Resources grouped by path.
 * @param {boolean} [own=true] Require the project version or validate all copied dependency baselines.
 * @param {Map<string,object>} [claims] Receives decoded active rows by active index path.
 * @param {boolean} [aggregate=false] Enforce Groom's single generated baseline on aggregate outputs.
 * @returns {Map<string,Buffer>} Active resources and standalone comparison inputs.
 */
function activeResources(files, own = true, claims, aggregate = false) {
    const active = new Map();
    const marker = 'META-INF/native-image/';
    for (const [file, bytes] of files) {
        const start = file.lastIndexOf(marker);
        if (start === 0 || (start > 0 && file[start - 1] === '/')) {
            const prefix = file.slice(0, start + marker.length);
            const parts = file.slice(prefix.length).split('/');
            check(validLayout(parts) && files.has(prefix + parts[0] + '/' + parts[1] + '/index.json'),
                file + ': missing index or invalid metadata layout');
        }
        if (!file.endsWith('/index.json')) continue;
        const prefix = file.slice(0, -'index.json'.length);
        const rows = parseMetadata(bytes, file);
        const {versions, current, row} = baselines(rows, own, file);
        if (aggregate) check(rows.length === 1 && row.latest === true && row.override === true,
            file + ': expected one latest aggregate baseline with override enabled');
        if (row) claims?.set(file, row);
        for (const base of versions) {
            const dir = prefix + base + '/';
            check(files.has(dir + 'reachability-metadata.json') || files.has(dir + 'native-image.properties'),
                file + ': missing native configuration for baseline ' + base);
        }
        active.set(prefix, {versions, current});
    }
    if (!active.size && own) return files;
    const selected = new Map();
    for (const [file, bytes] of files) {
        if (file.endsWith('/index.json')) continue;
        const dir = path.posix.dirname(file);
        const index = active.get(path.posix.dirname(dir) + '/');
        check(own || index, 'Unindexed third-party resource ' + file);
        if (index) {
            const base = path.posix.basename(dir);
            check(index.versions.has(base), file + ': unindexed version ' + base);
            if (base !== index.current) {
                if (file.endsWith('/reachability-metadata.json')) validateDocument(parseMetadata(bytes, file), file, own, own);
                if (file.endsWith('/native-image.properties')) Array.from(options(utf8.decode(bytes)));
                continue;
            }
        }
        selected.set(file, bytes);
    }
    return selected;
}

/**
 * Read validated registrations and compare legacy conditions using the current GraalVM spelling.
 * Keep the original section so JNI and serialization still require the matching reflection flag.
 *
 * @param {Map<string,Buffer>} files Resource paths and their contents.
 * @yields {{file: string, section: string, row: object}} Each registration with its source and section.
 * @throws {Error} If a document is malformed or contains an unsupported registration.
 */
function* registrations(files) {
    for (const [file, bytes] of files) {
        if (!file.endsWith('/reachability-metadata.json')) continue;
        const doc = validateDocument(parseMetadata(bytes, file), file, true);
        for (const [section, rows] of Object.entries(doc))
            for (const row of rows) {
                if (row.condition?.typeReachable) row.condition = {typeReached: row.condition.typeReachable};
                yield {file, section, row};
            }
    }
}

/**
 * Determine whether an aggregate registration preserves the requested member and its flags.
 * Public-only registration cannot establish the visibility of an explicitly named member.
 *
 * @param {Object} row Candidate aggregate registration.
 * @param {string} group Member list containing the requirement.
 * @param {Object} member Required field, method or constructor.
 * @returns {boolean} Whether the member is covered.
 */
function covers(row, group, member) {
    const kind = group === 'fields' ? 'Fields' : member.name === '<init>' ? 'Constructors' : 'Methods';
    const flags = Object.keys(member).filter(key => member[key] === true);
    if (row['allDeclared' + kind] === true && !flags.length) return true;
    return (row[group] || []).some(actual =>
        actual.name === member.name && stringify(actual.parameterTypes) === stringify(member.parameterTypes) &&
        flags.every(key => actual[key] === true));
}

/**
 * Compare registration and option coverage in both directions for the selected inputs.
 * Member coverage is evaluated only for the same target and activation condition.
 * Reflection registrations can cover JNI or serialization only with their respective flags.
 *
 * @param {Map<string,Buffer>} required Original dependency resources keyed by path.
 * @param {Map<string,Buffer>} merged Resources produced by the aggregate module.
 * @param {string} [owner] Maven metadata prefix including the trailing slash for an indexed Bus aggregate.
 * @returns {string[]} Duplicate, missing or unexpected registrations, member flags and options.
 */
function verifyCoverage(required, merged, owner) {
    if (owner) {
        const index = owner + 'index.json';
        check(merged.has(index), 'Missing aggregate metadata index ' + index);
        for (const file of merged.keys()) {
            if (file === index) continue;
            const parts = file.slice(owner.length).split('/');
            check(file.startsWith(owner) && parts.length === 2 && /^\d+\.\d+\.\d+$/.test(parts[0]) &&
                ['reachability-metadata.json', 'native-image.properties'].includes(parts[1]),
                'Unexpected aggregate metadata path ' + file);
        }
    }
    const inputs = new Map(), outputs = new Map();
    required = activeResources(required, true, inputs);
    merged = activeResources(merged, true, outputs, Boolean(owner));
    const packages = new Set(), selectors = new Set();
    for (const row of inputs.values()) {
        for (const name of row['allowed-packages'] || []) packages.add(name);
        if (row['default-for']) selectors.add(row['default-for']);
    }
    const patterns = [...selectors].sort();
    const selector = patterns.length > 1 ? patterns.map(value => '(?:' + value + ')').join('|') : patterns[0];
    for (const [index, row] of outputs) {
        if (owner && inputs.size) {
            /*
             * Groom retains a common baseline when every contributor selects it.
             * A mixed set uses the release version and claims the exact intersection.
             */
            const claims = [...inputs.values()];
            const base = claims[0]['metadata-version'];
            const expected = claims.every(input => input['metadata-version'] === base) ? base : metadataVersion;
            check(row['metadata-version'] === expected, index + ': unexpected aggregate baseline');
            for (const version of claims[0]['tested-versions']) {
                if (claims.every(input => input['tested-versions'].includes(version)))
                    check(row['tested-versions'].includes(version), index + ': lost shared version ' + version);
            }
        }
        for (const [source, input] of inputs) {
            for (const version of row['tested-versions']) check(input['tested-versions'].includes(version),
                index + ': unverified aggregate version ' + version + ' in ' + source);
        }
        if (inputs.size && (owner || outputs.size === 1)) {
            for (const name of packages) check(row['allowed-packages']?.includes(name),
                index + ': lost allowed package ' + name);
            for (const name of row['allowed-packages'] || []) check(packages.has(name),
                index + ': unexpected allowed package ' + name);
            check(row['default-for'] === selector, index + ': changed default-for selector');
        }
    }
    const errors = [];

    /**
     * Index each effective registration once. Convert legacy JNI and serialization rows
     * to the reflection flags emitted by Groom before comparing either direction.
     *
     * @param {Map<string,Buffer>} files Active metadata files.
     * @param {boolean} aggregate Whether duplicate registrations are forbidden.
     * @returns {{exact: Map<string,object>, types: Map<string,object[]>}} Rows and compatible type declarations.
     */
    function inventory(files, aggregate) {
        const exact = new Map(), types = new Map();
        for (let {file, section, row} of registrations(files)) {
            if (section === 'jni' || section === 'serialization') {
                const {name, ...attributes} = row;
                const flag = section === 'jni' ? 'jniAccessible' : 'serializable';
                row = {...attributes, type: row.type ?? name, [flag]: true};
                section = 'reflection';
            }
            const key = section + ':' + registrationKey(row);
            if (exact.has(key)) {
                if (aggregate) errors.push('duplicate aggregate registration in ' + exact.get(key).file + ' and ' + file + ': ' + key.slice(0, 180));
                continue;
            }
            const target = section === 'reflection' ? stringify([row.type, row.condition]) : undefined;
            exact.set(key, {file, section, row, target});
            if (target) {
                if (!types.has(target)) types.set(target, []);
                types.get(target).push(row);
            }
        }
        return {exact, types};
    }

    /**
     * Compare members across split declarations with identical activation conditions.
     * Resources and foreign calls must retain their complete normalized registration.
     *
     * @param {ReturnType<typeof inventory>} from Registrations to account for.
     * @param {ReturnType<typeof inventory>} to Registrations available for matching.
     * @param {string} issue Direction of the difference.
     * @returns {void}
     */
    function compareEntries(from, to, issue) {
        for (const [key, {section, row, target}] of from.exact) {
            if (to.exact.has(key)) continue;
            if (!target) {
                errors.push(issue + ' ' + (section === 'resources' ? 'resource' : section) + ' ' + registrationKey(row));
                continue;
            }
            const candidates = to.types.get(target);
            const name = stringify(row.type);
            if (!candidates) {
                errors.push(issue + ' registration ' + name + ' under ' + stringify(row.condition ?? {}));
                continue;
            }
            for (const group of groups) for (const member of row[group] || [])
                if (!candidates.some(c => covers(c, group, member))) errors.push(issue + ' member ' + name + '.' + member.name);
            for (const [flag, value] of Object.entries(row))
                if (value === true && !candidates.some(c => c[flag] === true)) errors.push(issue + ' flag ' + name + '.' + flag);
        }
    }

    const source = inventory(required, false), aggregate = inventory(merged, true);
    compareEntries(source, aggregate, 'lost');
    compareEntries(aggregate, source, 'unexpected');

    /**
     * Collect distinct Native Image options from all properties files in a resource set.
     *
     * Preserve both scoped and standalone uses. Repeatable JVM directives and resource
     * filters must retain their order and multiplicity within each argument channel.
     *
     * @param {Map<string,Buffer>} files Resource paths and contents.
     * @returns {{result: Set<string>, scoped: Set<string>, standalone: Set<string>, ordered: string[][]}}
     *     Distinct arguments, scoped hosted options and repeatable arguments per channel.
     */
    function flags(files) {
        const ordered = [[], [], []];
        const result = new Set(), scoped = new Set(), standalone = new Set(), seen = new Map();
        for (const [name, bytes] of files) {
            if (!name.endsWith('/native-image.properties')) continue;
            let experimental = false;
            for (const item of options(utf8.decode(bytes), seen)) {
                result.add(item);
                const jvm = /^(JavaArgs=|-J)(.+)$/.exec(item);
                if (jvm && (/^-XX:(?:CompileCommand|StartFlightRecording)=/.test(jvm[2]) ||
                    !/^(?:-Xm[sx]|-Xss|-D[^=]+|-XX:[+-]?[^=]+)/.test(jvm[2]))) {
                    ordered[jvm[1] === '-J' ? 0 : 1].push(item);
                }
                if (/^-H:(?:IncludeResources|ExcludeResources)=/.test(item)) ordered[2].push(item);
                if (item === '-H:+UnlockExperimentalVMOptions') experimental = true;
                else if (item === '-H:-UnlockExperimentalVMOptions') experimental = false;
                else if (item.startsWith('-H:')) (experimental ? scoped : standalone).add(item);
            }
        }
        return {result, scoped, standalone, ordered};
    }

    const expected = flags(required), output = flags(merged);

    for (const [i, words] of expected.ordered.entries()) {
        const entries = output.ordered[i];
        const mismatch = words.findIndex((word, index) => word !== entries[index]);
        if (mismatch >= 0) errors.push('lost or reordered repeatable native option ' + words[mismatch]);
        else if (entries.length > words.length) errors.push('unexpected repeatable native option ' + entries[words.length]);
    }
    for (const [from, to, issue] of [[expected, output, 'lost'], [output, expected, 'unexpected']]) {
        for (const item of from.scoped)
            if (!to.scoped.has(item)) errors.push(issue + ' native option scope ' + item);
        for (const item of from.standalone)
            if (!to.standalone.has(item)) errors.push(issue + ' standalone native option ' + item);
        for (const item of from.result)
            if (!to.result.has(item)) errors.push(issue + ' ' + (item.startsWith('--features') ? 'native feature' :
                item.startsWith('--initialize-') ? 'initialization' : 'native option') + ' ' + item);
    }
    return errors;
}

/**
 * Read provider names from a UTF-8 service descriptor, ignoring comments and blank lines.
 * Both the audit and the artifact verifier use the same descriptor syntax.
 *
 * @param {Buffer} bytes Contents of a META-INF/services entry.
 * @returns {string[]} Binary provider names in declaration order.
 */
function providers(bytes) {
    return bytes.toString('utf8').split(/\r?\n/).map(line => line.split('#')[0].trim()).filter(Boolean);
}

/**
 * Apply the same file, layout and index requirements to both directory readers.
 * A standalone aggregate can also contain unrelated resources outside the Native Image root.
 *
 * @param {string} file Absolute resource path.
 * @param {string} [root] Native Image root when known by the module audit.
 * @returns {boolean} Whether to read this resource as Native Image metadata.
 * @throws {Error} If the layout or resource format is unsupported.
 */
function metadataFile(file, root) {
    const name = path.basename(file);
    const marker = path.join('META-INF', 'native-image') + path.sep;
    const offset = file.lastIndexOf(path.sep + marker);
    if (!root && offset >= 0) root = file.slice(0, offset + 1 + marker.length);
    if (name !== 'native-image.properties' && !name.endsWith('.json')) return false;
    if (!root && name !== 'index.json' && name !== 'reachability-metadata.json' &&
        !name.endsWith('-config.json')) return false;
    check(['index.json', 'reachability-metadata.json', 'native-image.properties'].includes(name),
        file + ': unexpected legacy metadata file');
    if (root) {
        const parts = path.relative(root, file).split(path.sep);
        check(validLayout(parts) && exists(path.join(root, parts[0], parts[1], 'index.json')),
            file + ': missing index or invalid metadata layout');
    }
    return true;
}

/**
 * Read metadata and Native Image properties recursively, preserving absolute paths.
 *
 * @param {string} dir Directory to traverse.
 * @param {Set<string>} groups Maven group IDs whose metadata must be indexed.
 * @param {Map<string,Buffer>} [files] Accumulator shared by recursive calls.
 * @param {boolean} [opaque] Whether a third-party directory is copied byte for byte without an index.
 * @returns {Map<string,Buffer>} Collected metadata resources.
 * @throws {Error} If the directory or a selected resource cannot be read.
 */
function collect(dir, groups, files = new Map(), opaque = false) {
    check(!fs.lstatSync(dir).isSymbolicLink(), dir + ': symbolic link in native metadata');
    const owner = /\/META-INF\/native-image\/([^/]+)\/[^/]+$/.exec(path.resolve(dir).split(path.sep).join('/'));
    if (owner && !exists(path.join(dir, 'index.json'))) {
        check(!groups.has(owner[1]), dir + ': missing index for native metadata');
        opaque = true;
    }
    for (const e of fs.readdirSync(dir, {withFileTypes: true})) {
        const f = path.resolve(dir, e.name);
        check(!e.isSymbolicLink(), f + ': symbolic link in native metadata');
        if (e.isDirectory()) collect(f, groups, files, opaque);
        else if (e.isFile() && (opaque || metadataFile(f)))
            files.set(f, fs.readFileSync(f));
    }
    return files;
}

/**
 * Separate copied dependencies from registrations merged into a project baseline.
 * Keep unqualified comparison inputs under the usual project checks.
 *
 * @param {Map<string,Buffer>} files Standalone input, reduced in place to project resources.
 * @param {Set<string>} groups Project group IDs discovered from Maven.
 * @returns {Map<string,Buffer>} Third-party resources keyed by their archive paths.
 */
function copiedResources(files, groups) {
    const copied = new Map();
    for (const [file, bytes] of files) {
        const match = /\/META-INF\/native-image\/([^/]+)\/([^/]+)\/(.+)$/.exec(file);
        if (!match || groups.has(match[1])) continue;
        const name = match[0].slice(1);
        check(!copied.has(name), 'Duplicate third-party resource ' + name);
        copied.set(name, bytes);
        files.delete(file);
    }
    const indexed = new Map();
    for (const [name, bytes] of copied) {
        const owner = name.split('/').slice(0, 4).join('/');
        if (copied.has(owner + '/index.json')) indexed.set(name, bytes);
    }
    activeResources(indexed, false);
    return copied;
}

/**
 * Audit module metadata, version indexes and service provider registrations locally.
 * The JDK runtime image identifies platform services without treating every javax package as part of the JDK.
 * Project-owned indexes must cover the current version in their latest baseline.
 * The audit checks local files only and leaves remote dependency checks to release preflight.
 *
 * @param {string[]} [args] Module selectors. An empty list audits every module.
 * @returns {{status: ('PASS'|'FAIL'), components: number, metadata_files: number, indexes: number,
 *     entries: Record<string, number>, spi_descriptors: number, spi_providers: number, errors: string[]}}
 *     Local audit counts and diagnostics. The initialization count tracks properties files.
 *     SPI counts exclude platform services.
 * @throws {Error} If module discovery fails or the active JDK image cannot be inspected.
 */
function audit(args = []) {
    const projects = info(args);
    const errors = [], files = [];
    let indexes = 0;
    const count = {
        reflection: 0,
        serialization: 0,
        resources: 0,
        initialization: 0
    };

    let jdk;

    /**
     * Inspect the launcher's own runtime image once, when a service name needs classification.
     * Ask a wrapper for java.home only if the executable does not identify a complete JDK.
     *
     * @returns {Set<string>} Platform class names in the active JDK.
     */
    function platformClasses() {
        if (jdk) return jdk;
        const launcher = executable('java');
        let javaHome = launcher && path.dirname(path.dirname(launcher));
        if (!javaHome || !fs.existsSync(path.join(javaHome, 'lib/modules')) ||
            !fs.existsSync(path.join(javaHome, 'bin/jimage'))) {
            const java = cp.spawnSync('java', ['-XshowSettings:properties', '-version'], {encoding: 'utf8'});
            javaHome = /java.home\s*=\s*(.+)/.exec(java.stderr)?.[1].trim();
        }
        if (!javaHome)
            throw new Error('A JDK with jimage is required to distinguish platform types from third-party classes.');
        jdk = new Set(cp.execFileSync(path.join(javaHome, 'bin/jimage'), [
            '-J-XX:TieredStopAtLevel=1', 'list',
            path.join(javaHome, 'lib/modules')
        ], {
            encoding: 'utf8',
            maxBuffer: 20000000
        }).split('\n').map(s => s.trim()).filter(s => s.endsWith('.class')).map(s => s.slice(0, -6).replaceAll('/', '.')));
        return jdk;
    }

    const primitives = new Set([
        'boolean',
        'byte',
        'char',
        'short',
        'int',
        'long',
        'float',
        'double',
        'void'
    ]);

    /**
     * Recognize platform types without listing the JDK image for project-owned SPI contracts.
     * The java, sun and jdk namespaces retain platform ownership even when a class is absent from the image.
     *
     * @param {string} t Type name with optional array suffixes.
     * @param {function(string): boolean} owns Source ownership lookup for the declaring module.
     * @returns {boolean} Whether the type belongs to the platform.
     */
    const platform = (t, owns) => {
        const base = t.replace(/\[\]/g, '');
        return primitives.has(base) || /^(java\.|sun\.|jdk\.)/.test(base) || (!owns(base) && platformClasses().has(base));
    };

    /**
     * Index a module's native resources by Maven coordinates and metadata baseline.
     * Only unified metadata files can contain registrations. Serialization is expressed on reflection entries.
     *
     * @param {object} project State shared by all metadata directories in one module.
     * @param {string} project.directory Module directory relative to the repository root.
     * @param {string} project.group Maven group ID.
     * @param {string} project.artifact Maven artifact ID.
     * @param {string} project.nativeRoot Absolute path of the module's Native Image resources.
     * @param {function(string): boolean} project.owns Check source ownership by binary name.
     * @param {Map<string, object[]>} project.reflection Active reflection registrations by binary name.
     * @param {Array<{pattern: RegExp, condition?: object}>} project.globs Active resource matchers.
     * @param {Set<string>} project.options Options accumulated across active properties files.
     * @param {string} dir Current directory under the module's Native Image resource root.
     * @param {boolean} [active=false] Whether this directory supplies the current SPI registrations.
     */
    function walk(project, dir, active = false) {
        if (!fs.existsSync(dir))
            return;
        const {directory, nativeRoot, reflection, globs} = project;
        const seen = new Set();
        let current;
        const entries = fs.readdirSync(dir, {withFileTypes: true});
        if (path.relative(nativeRoot, dir).split(path.sep).length === 2 && !exists(path.join(dir, 'index.json')))
            errors.push(path.relative(root, dir) + ': missing metadata index');
        for (const e of entries) {
            const file = path.join(dir, e.name), relative = path.relative(root, file);
            if (e.isSymbolicLink()) {
                errors.push(relative + ': symbolic link in native metadata');
                continue;
            }
            if (!e.isFile()) continue;
            try {
                if (!metadataFile(file, nativeRoot)) continue;
            } catch (error) {
                errors.push(error.message);
                continue;
            }
            const parts = path.relative(nativeRoot, file).split(path.sep);
            const [group, artifact] = parts;
            const own = group === project.group && artifact === project.artifact;
            if (group === project.group && !own)
                errors.push(`${relative}: unexpected artifact for ${directory}`);
            if (e.name === 'native-image.properties') {
                count.initialization++;
                try {
                    Array.from(options(utf8.decode(fs.readFileSync(file)), active ? project.options : undefined));
                } catch (error) {
                    errors.push(relative + ': ' + error.message);
                }
                continue;
            }

            let doc;
            try {
                doc = parseMetadata(fs.readFileSync(file), relative);
            } catch (err) {
                errors.push(`${relative}: invalid native metadata: ${err.message}`);
                continue;
            }
            if (e.name === 'index.json') {
                indexes++;
                try {
                    const index = baselines(doc, own, relative);
                    const {versions} = index;
                    current = index.current;
                    for (const base of versions) {
                        const folder = path.join(dir, base);
                        check(fs.statSync(folder, {throwIfNoEntry: false})?.isDirectory() &&
                            ['reachability-metadata.json', 'native-image.properties'].some(name => exists(path.join(folder, name))),
                            relative + ': missing native configuration for baseline ' + base);
                    }
                    for (const entry of entries)
                        if (entry.isDirectory() && !versions.has(entry.name))
                            errors.push(relative + ': unindexed version ' + entry.name);
                } catch (error) {
                    errors.push(error.message);
                }
                continue;
            }
            try {
                doc = validateDocument(doc, relative, false, own);
            } catch (error) {
                errors.push(error.message);
                continue;
            }
            files.push(relative);
            for (const [section, rows] of Object.entries(doc)) {
                if (rows.length) count[section] = (count[section] || 0) + rows.length;
                for (const row of rows) {
                    if (active && section === 'reflection' && typeof row.type === 'string') {
                        const entries = reflection.get(row.type) || [];
                        entries.push(row);
                        reflection.set(row.type, entries);
                    }
                    if (active && section === 'resources' && typeof row.glob === 'string')
                        globs.push({pattern: patterns.get(row), condition: row.condition});
                    const key = `${section}:${registrationKey(row)}`;
                    if (seen.has(key)) errors.push('Duplicate ' + key.slice(0, 180) + ' in ' + relative);
                    seen.add(key);
                    if (section === 'reflection') {
                        const types = declarations(row);
                        if (!own && types.some(t => project.owns(t)))
                            errors.push(`${relative}: local type registered under third-party coordinates`);
                    }
                }
            }
        }
        for (const entry of entries)
            if (entry.isDirectory()) walk(project, path.join(dir, entry.name), entry.name === current);
    }

    let spiDescriptors = 0, spiProviders = 0;

    for (const project of projects) {
        const module = project.directory;
        const reflection = new Map(), globs = [];
        const javaRoot = path.join(root, module, 'src/main/java');

        /**
         * Look up the top-level source file for a type, including nested classes.
         *
         * @param {string} type Binary class name.
         * @returns {boolean} Whether the current module contains the source file.
         */
        const owns = type => fs.existsSync(path.join(javaRoot, type.split('$')[0].replaceAll('.', '/') + '.java'));
        const nativeRoot = path.join(root, module, 'src/main/resources/META-INF/native-image');
        if (fs.lstatSync(nativeRoot, {throwIfNoEntry: false})?.isSymbolicLink()) {
            errors.push(module + ': symbolic link at native metadata root');
            continue;
        }
        walk({...project, nativeRoot, reflection, globs, owns, options: new Map()}, nativeRoot);
        const dir = path.join(root, module, 'src/main/resources/META-INF/services');
        if (!fs.existsSync(dir))
            continue;
        for (const service of fs.readdirSync(dir).filter(name => !name.startsWith('.') && !platform(name, owns))) {
            spiDescriptors++;
            const resource = `META-INF/services/${service}`;
            const matches = globs.filter(glob => glob.pattern.test(resource));
            if (!matches.length)
                errors.push(`${module}: missing SPI resource ${resource}`);
            const conditions = matches.some(row => !row.condition) ? [] : matches.map(row => stringify(row.condition));
            for (const provider of providers(fs.readFileSync(path.join(dir, service)))) {
                spiProviders++;
                const entries = reflection.get(provider) || [];
                const constructors = entries.filter(row => row.allDeclaredConstructors || row.allPublicConstructors ||
                    (row.methods || []).some(method => method.name === '<init>' && method.parameterTypes?.length === 0));
                if (!constructors.length)
                    errors.push(`${module}: missing SPI constructor ${provider}`);
                else if (conditions.some(condition =>
                    !constructors.some(row => !row.condition || condition === stringify(row.condition))))
                    errors.push(`${module}: unmatched SPI condition for ${provider}`);
            }
        }
    }

    return {
        status: errors.length ? 'FAIL' : 'PASS',
        components: projects.length,
        metadata_files: files.length,
        indexes,
        entries: count,
        spi_descriptors: spiDescriptors,
        spi_providers: spiProviders,
        errors
    };
}

module.exports = {audit, verifyCoverage, canonical: stable, registrations, providers};

if (require.main === module) {
    const args = process.argv.slice(2);
    try {
        if (args[0] === '--aggregate') {
            if (args.length !== 3) throw Error('Expected two metadata directories');
            const projects = info();
            const groups = new Set(projects.map(project => project.group));
            const required = collect(args[1], groups), merged = collect(args[2], groups);
            if (!required.size) throw Error('No source metadata found');
            if ([...required.keys(), ...merged.keys()].some(file => file.includes('/META-INF/native-image/'))) {
                const expected = copiedResources(required, groups);
                const actual = copiedResources(merged, groups);
                for (const [name, bytes] of expected)
                    check(actual.get(name)?.equals(bytes), 'Missing or changed third-party resource ' + name);
                check(actual.size === expected.size, 'Unexpected third-party metadata');
            }
            /*
             * Use the same output contract as the JAR verifier for known aggregate modules.
             * Preserve the standalone comparator for unindexed resource directories.
             */
            const owners = projects.filter(project => project.kind === 'aggregate')
                .map(project => '/META-INF/native-image/' + project.group + '/' + project.artifact + '/');
            let owner;
            for (const file of merged.keys()) {
                const prefix = owners.find(value => file.includes(value));
                if (prefix) {
                    owner = file.slice(0, file.indexOf(prefix) + prefix.length);
                    break;
                }
            }
            const errors = verifyCoverage(required, merged, owner);
            if (errors.length) {
                console.log(errors.join('\n'));
                process.exitCode = 1;
            }
        } else {
            const report = audit(args);
            console.log(JSON.stringify(report, null, 2));
            if (report.errors.length) process.exitCode = 1;
        }
    } catch (e) {
        console.log(JSON.stringify({status: 'FAIL', errors: [e.message]}));
        process.exitCode = 1;
    }
}
