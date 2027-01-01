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
 * @file Verify the artifacts installed by a Bus build and prepare an unsigned release archive.
 *
 * Run verification from the repository root after a clean Maven install for the revision in VERSION.
 * The selected modules' target directories and local repository must come from the same build.
 * Omit module names to check every module. For a partial build, pass only the selected directories.
 * Use --prerequisites "MODULES" before --release to verify dependencies in the same process.
 * Use --prepare for standalone checks of release prerequisites. Their parent POM must match the unmodified
 * source used by Maven and they must never enter the unsigned ZIP.
 *
 * The verifier compares installed POMs and JARs with build outputs, checks packaged sources and
 * class files against Maven compiler input and output inventories and SPI descriptors against packaged
 * provider sets. Generated and nested types are checked through the compiler output inventory.
 * Check extra source roots and parse generated sources, atypical names and possible companion types
 * with the JDK parser. Compiler exclusions are resolved only for missing source inputs.
 * Ordinary resources must match the processed output. Unfiltered source resources are also
 * compared to the checkout, and shaded inputs must agree on shared resource contents.
 * Groom validates the counted project inventory in a single JVM using the extension selected
 * by .mvn/extensions.xml. It checks compiler inventories, JPMS descriptors, SPI providers,
 * exported packages, POM coordinates, embedded descriptors and the implementation manifest.
 * All builds use Maven 3's model reader and validator in that same process. For Maven wrappers
 * whose launchers live outside the installation, set MAVEN_HOME to the distribution root.
 * Maven descriptors, when present, must match their containing module. Verify source resources
 * before checking Shade merges. Check public API documentation against both the doclet inventory
 * and the public classes in exported packages. Preview bytecode is never a release input.
 * The verifier enforces the bytecode target in COMPILER_RELEASE (default 21). For shaded JARs
 * it checks the actual runtime inputs and delegates merged metadata coverage to native.cjs.
 * Maven may add JPMS package and version information while packaging the descriptor. Versioned
 * classes require a Multi-Release manifest and must fit their version directory. Release builds
 * require the generated Javadoc pages, including an index and coverage of module sources when present.
 * Compare all generated pages and static assets with their archive digests. Use at most eight
 * concurrent file reads per module and inspect no more than two modules at a time.
 * Class entries must identify themselves by their binary names, including versioned entries.
 * The main JAR's implementation title and version must identify its owning Maven
 * project even when Shade merges other modules. Attachments have separate manifests.
 * Every sources JAR must contain the project's own Java files. A shaded source
 * descriptor belongs only to the aggregate, never to one of its dependencies.
 * These checks cannot establish whether stale class files reflect the latest Java source.
 *
 * MAVEN_REPO_LOCAL selects the repository. Otherwise Maven reports its active repository.
 * Resolve each selected Shade execution once while checking installed prerequisites.
 * Check prerequisite files first and verify both sets of JVM tasks before packaging. All Maven processes
 * finish before verification returns. Dependency resolution may contact configured
 * repositories. The script does not compile modules, run a native executable or publish artifacts.
 *
 * --check-tools only inspects PATH by default. On the Ubuntu runner --install-missing explicitly
 * permits installing missing XML and archive tools with apt before the final tool check.
 * Use --repository to print the repository path. Groom reads aggregate Native Image inputs directly
 * from resolved runtime archives during the Maven build. For --release,
 * provide an existing work directory with any preserved release parent POM. A successful check
 * writes unsigned.zip there and includes its SHA-256 digest in the JSON report. The
 * POM verifier checks the dependency contract for selected modules and local prerequisites
 * together. Central publication rules apply only to the release selection.
 *
 * Verification writes one JSON report to stdout. Check the exit status before using the report
 * or archive. Validation errors and failed commands exit with status 1.
 *
 * @example
 * node .github/scripts/artifact.cjs --check-tools build
 * node .github/scripts/artifact.cjs
 * node .github/scripts/artifact.cjs --repository "$MODULE"
 * node .github/scripts/artifact.cjs --release "$RELEASE_DIR" "$MODULES"
 */

'use strict';

const fs = require('node:fs');
const path = require('node:path');
const cp = require('node:child_process');
const {promisify} = require('node:util');
const os = require('node:os');
const {
    groomCoordinates,
    executable,
    root,
    version,
    info,
    readArchive,
    check,
    checked,
    hash,
    run,
    compare,
    exists,
    pack,
    releasePlan,
    discover,
    releaseIndex,
    checkPoms,
    fileDigest,
    prefixOf,
    verificationEnv
} = require('./bundle.cjs');
const {verifyCoverage, providers} = require('./native.cjs');

/**
 * Archive path prefix for Native Image metadata and configuration files.
 */
const native = 'META-INF/native-image/';

/**
 * Archive path prefix for service provider descriptors.
 */
const services = 'META-INF/services/';

/**
 * Resolve a shared Maven coordinate path within the platform-specific local repository.
 *
 * @param {string} repo Maven repository root.
 * @param {string} group Maven group ID.
 * @param {string} id Artifact ID.
 * @param {string} revision Resolved version.
 * @returns {string} Native path without classifier or extension.
 */
function installed(repo, group, id, revision) {
    return path.join(repo, prefixOf(group, id, revision));
}

/**
 * Walk regular files in deterministic order, using archive separators for relative paths.
 *
 * @param {string} dir Directory to scan.
 * @param {string} [base] Relative prefix accumulated during traversal.
 * @yields {string} Relative file path.
 */
function* files(dir, base = '') {
    if (!fs.existsSync(dir)) return;
    for (const e of fs.readdirSync(dir, {withFileTypes: true}).sort((a, b) => compare(a.name, b.name))) {
        if (e.isDirectory()) yield* files(path.join(dir, e.name), base + e.name + '/');
        else if (e.isFile()) yield base + e.name;
    }
}

/**
 * Classify an archive entry by path for the ordinary resource checks.
 * Exclude class files, SPI descriptors, Native Image and Maven metadata,
 * the main manifest and any file named .DS_Store.
 *
 * @param {string} name Archive-relative path with forward slashes.
 * @returns {boolean} True for an ordinary resource, false for an excluded entry.
 */
function resource(name) {
    return !name.endsWith('.class') && !name.startsWith(services) && !name.startsWith(native) &&
        !name.startsWith('META-INF/maven/') && name !== 'META-INF/MANIFEST.MF' &&
        path.posix.basename(name) !== '.DS_Store';
}

/**
 * Walk the JVM class file tables before discarding the entry. Check the constant pool,
 * interface list, members and length-delimited attributes against the exact entry size.
 * This checks structural boundaries without loading application classes or executing code.
 *
 * @param {Buffer} bytes Complete class file from the verified archive stream.
 * @param {string} name Archive entry for diagnostics.
 * @param {Set<string>} publicTypes Receives public, non-synthetic class file paths.
 * @returns {number} Class file major version for a non-preview JVM.
 * @throws {Error} If a table is truncated, uses an invalid tag or leaves trailing data.
 */
function classVersion(bytes, name, publicTypes) {
    const invalid = 'Invalid class structure: ' + name;
    check(bytes.length >= 24 && bytes.readUInt32BE(0) === 0xcafebabe, invalid);
    const major = bytes.readUInt16BE(6), minor = bytes.readUInt16BE(4);
    check(major < 56 || minor === 0, 'Invalid or preview class version ' + major + '.' + minor + ': ' + name);
    let offset = 10;
    const count = bytes.readUInt16BE(8);
    check(count > 1 && count <= bytes.length, invalid);
    const pool = new Int32Array(count);
    for (let i = 1; i < count; i++) {
        switch (bytes[offset++]) {
            case 1:
                pool[i] = offset;
                offset += 2 + bytes.readUInt16BE(offset);
                break;
            case 3:
            case 4:
            case 9:
            case 10:
            case 11:
            case 12:
            case 17:
            case 18:
                offset += 4;
                break;
            case 5:
            case 6:
                check(++i < count, invalid);
                offset += 8;
                break;
            case 7:
                pool[i] = -bytes.readUInt16BE(offset);
                offset += 2;
                break;
            case 8:
            case 16:
            case 19:
            case 20:
                offset += 2;
                break;
            case 15:
                offset += 3;
                break;
            default:
                throw Error(invalid);
        }
    }
    const self = pool[bytes.readUInt16BE(offset + 2)];
    const utf = pool[-self];
    check(self < 0 && utf > 0, invalid);
    const expected = name.replace(/^META-INF\/versions\/\d+\//, '').slice(0, -6);
    const end = utf + 2 + bytes.readUInt16BE(utf);
    check(end <= bytes.length, invalid);
    const encoded = bytes.subarray(utf + 2, end);
    if (/^[\x01-\x7f]+$/.test(expected)) {
        check(encoded.toString('latin1') === expected, 'Mismatched class name: ' + name);
    } else {
        /*
         * JVM modified UTF-8 encodes supplementary characters as two surrogate code units.
         */
        const units = [];
        for (let i = 0; i < expected.length; i++) {
            const code = expected.charCodeAt(i);
            if (code < 128) units.push(code);
            else if (code < 2048) units.push(192 | code >> 6, 128 | code & 63);
            else units.push(224 | code >> 12, 128 | code >> 6 & 63, 128 | code & 63);
        }
        check(encoded.equals(Buffer.from(units)), 'Mismatched class name: ' + name);
    }
    if ((bytes.readUInt16BE(offset) & 0x1001) === 1) publicTypes.add(name);
    offset += 8 + 2 * bytes.readUInt16BE(offset + 6);

    /**
     * Advance past one attributes table using the JVM's unsigned four-byte lengths.
     */
    function attributes() {
        const size = bytes.readUInt16BE(offset);
        offset += 2;
        for (let i = 0; i < size; i++) offset += 6 + bytes.readUInt32BE(offset + 2);
    }

    for (let table = 0; table < 2; table++) {
        const size = bytes.readUInt16BE(offset);
        offset += 2;
        for (let i = 0; i < size; i++) {
            offset += 6;
            attributes();
        }
    }
    attributes();
    check(offset === bytes.length, invalid);
    return major;
}

/**
 * Cache validated archive inventories by SHA-256 for one verification run.
 * Discard each class after its structure is checked. Keep Native Image resources
 * and service descriptors for later comparisons.
 *
 * @returns {function(string, string=): ReturnType<typeof inspect>} Read a JAR by path and optional SHA-256.
 *     Readers share a pending scan when the same bytes occur in multiple modules.
 */
function archiveReader() {
    const cache = new Map();
    return async (file, sha256 = fileDigest(file)) => {
        if (!cache.has(sha256)) cache.set(sha256, inspect(file, sha256));
        return cache.get(sha256);
    };

    /**
     * Inspect each distinct archive once, including concurrent requests for the same bytes.
     *
     * @param {string} file Path to the archive.
     * @param {string} sha256 Digest computed from the actual file.
     * @returns {Promise<{entries: Map<string, string>, metadata: Map<string, Buffer>, classes: Map<string, number>,
     *     publicTypes: Set<string>, pages: Set<string>, multiRelease: boolean, sha256: string,
     *     services: Map<string, Buffer>}>} Entry hashes, Native Image and SPI bytes, class versions,
     *     public types, HTML pages, manifest flag and whole-archive digest.
     */
    async function inspect(file, sha256) {
        const entries = new Map(), metadata = new Map(), classes = new Map(), pages = new Set(),
            publicTypes = new Set();
        const descriptors = new Map();
        const manifest = 'META-INF/MANIFEST.MF';
        let multiRelease = false;
        await readArchive(file, (name, digest, data) => {
            entries.set(name, digest);
            if (name.startsWith(services)) descriptors.set(name, data);
            if (name.startsWith(native)) metadata.set(name, data);
            if (name.endsWith('.class')) classes.set(name, classVersion(data, name, publicTypes));
            if (name === manifest)
                multiRelease = /^Multi-Release:[ \t]*true[ \t]*\r?$/im.test(data.toString().split(/\r?\n\r?\n/)[0]);
            if (name.endsWith('.html') && /<html(?:\s|>)/i.test(data.toString())) pages.add(name);
        }, name => name === manifest || name.startsWith(native) || name.startsWith(services) ||
            (name.endsWith('.class') ? true : name.endsWith('.html') ? 1024 : false));
        return {entries, metadata, classes, publicTypes, pages, multiRelease, sha256, services: descriptors};
    }
}

/**
 * Resolve the effective runtime selection again through Groom without trusting a cached build list.
 *
 * @param {{directory: string}} project Module whose POM declares the Shade execution.
 * @param {string} repository Active Maven repository root.
 * @param {AbortSignal} [signal] Cancel the Maven process when verification stops.
 * @returns {Promise<Array<{jar: string, sources: string, artifactId: string, owned: string}>>}
 *     The archive pair, artifact ID and Native Image resource prefix for each dependency.
 * @throws {Error} If Maven fails, no JAR matches, or a dependency has invalid coordinates.
 */
async function inputs(project, repository, signal) {
    signal?.throwIfAborted();
    const work = fs.mkdtempSync(path.join(os.tmpdir(), 'shade-'));
    const output = path.join(work, 'coordinates');
    let dependencies;
    try {
        const task = promisify(cp.execFile)('mvn', ['-B', '-ntp', '-f', project.directory + '/pom.xml',
            '-Drevision=' + version, '-Dmaven.repo.local=' + repository,
            groomCoordinates().join(':') + ':shade-inputs', '-Dgroom.shade.verify=true', '-Dgroom.shade.output=' + output], {
            cwd: root, env: verificationEnv(work), signal, timeout: 300000, maxBuffer: 16 * 1024 * 1024
        });
        /*
         * An abort can reject execFile before the process closes its output file.
         * Wait for close before removing the private inventory.
         */
        const closed = new Promise(resolve => task.child.once('close', resolve));
        const {stdout, stderr} = await task.catch(error => {
            if (error.stdout) process.stderr.write(error.stdout);
            throw error;
        }).finally(() => closed);
        process.stderr.write(stdout + stderr);
        const [count, ...lines] = fs.readFileSync(output, 'utf8').trimEnd().split(/\r?\n/);
        dependencies = new Set(lines);
        check(lines.length && count === 'verified:' + lines.length && dependencies.size === lines.length,
            'Unverified, incomplete or duplicate Shade inputs for ' + project.directory);
    } finally {
        fs.rmSync(work, {recursive: true, force: true});
    }
    return [...dependencies].map(line => {
        const fields = line.split(':');
        check(fields.length === 4, 'Invalid Shade input');
        const [groupId, artifactId, version, classifier] = fields;
        check([groupId, artifactId, version, classifier || '_'].every(v =>
            v && /^[A-Za-z0-9_+.~-]+$/.test(v) && !v.includes('..') && v !== '.'), 'Invalid dependency coordinates');
        const prefix = installed(repository, groupId, artifactId, version);
        return {
            jar: prefix + (classifier ? '-' + classifier : '') + '.jar',
            sources: prefix + '-sources.jar', artifactId, owned: native + groupId + '/' + artifactId + '/'
        };
    });
}

/**
 * Use the supplied local repository or ask Maven for the active session's repository directory.
 *
 * @param {{directory: string}} project Module whose POM establishes the Maven session.
 * @returns {string} Absolute path to the local repository.
 */
function repository(project) {
    if (process.env.MAVEN_REPO_LOCAL) return path.resolve(process.env.MAVEN_REPO_LOCAL);
    const work = fs.mkdtempSync(path.join(os.tmpdir(), 'maven-repo-'));
    try {
        const output = path.join(work, 'local-repository');
        run('mvn', ['-B', '-ntp', '-f', project.directory + '/pom.xml', '-Drevision=' + version,
            'org.apache.maven.plugins:maven-help-plugin:3.5.2:evaluate',
            '-Dexpression=session.localRepository.basedir', '-Doutput=' + output], {
            env: verificationEnv(work),
            stdio: ['ignore', 2, 2]
        });
        const location = fs.readFileSync(output, 'utf8').trim();
        check(path.isAbsolute(location), 'Invalid Maven repository path');
        return location;
    } finally {
        fs.rmSync(work, {recursive: true, force: true});
    }
}

/**
 * Read generated documentation and assets while the attached archives are being inspected. Each reader takes
 * one entry from the shared iterator and retains only its digest. Reserve map entries in
 * traversal order so diagnostics are independent of I/O completion order.
 *
 * @param {string} target Maven output directory.
 * @returns {Promise<{pages: Map<string, string>, types: Set<string>, index: string, listing: string}>}
 *     File digests, matching declaration headings, type search index and all-classes listing from the same doclet run.
 */
async function javadoc(target) {
    const generated = path.join(target, 'reports/apidocs');
    check(exists(path.join(generated, 'index.html')), 'missing generated Javadoc index');
    const pending = files(generated), pages = new Map(), types = new Set();
    let index, listing;

    /**
     * Claim the next file only after completing the previous read.
     *
     * @returns {Promise<void>} Resolves when all pages have been claimed.
     */
    async function consume() {
        for (const name of pending) {
            pages.set(name, null);
            const bytes = await fs.promises.readFile(path.join(generated, name));
            if (name.endsWith('.html')) {
                const html = bytes.toString('utf8').replace(/<!--[\s\S]*?-->/g, '').trim();
                const body = /<body(?:\s[^>]*)?>/i.exec(html);
                const end = /<\/body>\s*<\/html>$/i.exec(html);
                check(/^(?:<!doctype\s+html[^>]*>\s*)?<html(?:\s[^>]*)?>/i.test(html) &&
                    body && end && html.slice(body.index + body[0].length, end.index).trim(),
                    'Invalid or truncated Javadoc page ' + name);
                const heading = /<h1\b[^>]*>([\s\S]*?)<\/h1>/i.exec(html);
                if (heading) {
                    const title = heading[1].replace(/<[^>]*>/g, '').split('&lt;', 1)[0].trim();
                    const type = path.posix.basename(name, '.html');
                    if (title === type || title.endsWith(' ' + type)) {
                        const signature = /<div\s+class=["']type-signature["'][^>]*>((?:(?!<\/div>)[\s\S])*?)<\/div>/i.exec(html);
                        const declaration = signature &&
                            /<span\s+class=["']element-name(?:\s+[^"']*)?["'][^>]*>\s*([^<&\s]+)/i.exec(signature[1]);
                        if (declaration?.[1] === type) types.add(name);
                    }
                }
            }
            pages.set(name, hash(bytes));
            if (name === 'type-search-index.js') index = bytes.toString('utf8');
            if (name === 'allclasses-index.html') listing = bytes.toString('utf8');
        }
    }

    await checked(Array.from({length: 8}, consume));
    check(index, 'Missing Javadoc type inventory');
    check(listing, 'Missing Javadoc class listing');
    return {pages, types, index, listing};
}

/**
 * Match the standard doclet's type inventory against verified HTML pages.
 * Read the index as data, preserving the doclet's visibility and exclusion policy.
 * Modular JARs may omit the module prefix in the type inventory.
 *
 * @param {Awaited<ReturnType<typeof javadoc>>} generated Doclet type index and class listing.
 * @param {Set<string>} pages Valid HTML pages from the archive.
 * @returns {Set<string>} Verified type pages relative to the module root.
 */
function verifyTypePages(generated, pages) {
    const {index: source, listing} = generated;
    for (const [, href] of listing.matchAll(/<a\s+href="([^":?#]+\.html)"\s+title="[^"]*"/g)) {
        const page = decodeURIComponent(href);
        check(pages.has(page) && generated.types.has(page), 'Missing or mismatched listed Javadoc page ' + page);
    }
    const index = JSON.parse(source.slice(source.indexOf('['), source.lastIndexOf(']') + 1));
    check(Array.isArray(index), 'Invalid Javadoc type inventory');
    const declarations = new Set();
    for (const page of generated.types) {
        if (!pages.has(page)) continue;
        declarations.add(page);
        declarations.add(page.slice(page.indexOf('/') + 1));
    }
    const documented = new Set();
    for (const row of index) {
        if (row.p === undefined && row.u === 'allclasses-index.html') continue;
        check(typeof row.p === 'string' && typeof row.l === 'string' && row.l, 'Invalid Javadoc type');
        const name = (row.p === '<Unnamed>' ? '' : row.p.replaceAll('.', '/') + '/') + row.l + '.html';
        check(declarations.has(row.m ? row.m + '/' + name : name), 'Missing or mismatched Javadoc type page ' + name);
        documented.add(name);
    }
    return documented;
}

/**
 * Resolve the Maven model reader from the build tool installation, without
 * loading project extensions, running plugins or resolving remote artifacts.
 *
 * @returns {string} Class path containing Maven's model reader and XML parser.
 */
function modelPath() {
    const mvn = executable('mvn');
    const homes = [mvn && path.dirname(path.dirname(mvn)),
        process.env.MAVEN_HOME, process.env.M2_HOME].filter(Boolean);
    for (const home of homes) {
        const lib = path.join(home, 'lib');
        if (!fs.existsSync(lib)) continue;
        if (fs.readdirSync(lib).some(name => /^maven-model-builder-3\..*\.jar$/.test(name)))
            return path.join(lib, '*');
    }
    throw Error('Cannot locate Maven 3 model reader. Check the Maven installation or MAVEN_HOME.');
}

/**
 * Submit a counted XML inventory to the installed Groom extension without starting a second build.
 * Maven supplies its own model libraries. Require a matching completion receipt before packaging.
 *
 * @param {function(function(object): void): Promise<void>} inspect
 *     Scan archives and submit one complete inventory per module.
 * @param {number} count Expected project count from the build plan.
 * @param {string} repo Active Maven repository.
 * @param {AbortSignal} signal Cancellation from the caller.
 * @returns {Promise<void>} Resolves after Groom checks every project.
 */
async function verifyArtifacts(inspect, count, repo, signal) {
    check(count > 0, 'Empty verification inventory');
    const jar = installed(repo, ...groomCoordinates()) + '.jar';
    check(exists(jar), 'Missing Groom extension ' + jar);
    const work = fs.mkdtempSync(path.join(os.tmpdir(), 'groom-'));
    try {
        const task = promisify(cp.execFile)('java', ['-XX:TieredStopAtLevel=1',
                '-cp', jar + path.delimiter + modelPath(), 'org.miaixz.maven.groom.verify.ArtifactVerifier', '-', version],
            {cwd: root, env: verificationEnv(work), signal, timeout: 300000, maxBuffer: 16 * 1024 * 1024});
        const input = task.child.stdin;
        let failed;
        input.on('error', error => {
            failed = error;
        });
        const outcome = task.catch(error => ({error}));
        const closed = new Promise(resolve => task.child.once('close', resolve));

        /**
         * Preserve literal paths in XML attributes and counted line inventories.
         *
         * @param {string} value Single path, coordinate or flag.
         * @returns {string} Escaped XML value.
         */
        function escape(value) {
            check(!/[\x00-\x1f]/.test(value), 'Invalid inventory value');
            return String(value).replaceAll('&', '&amp;').replaceAll('"', '&quot;')
                .replaceAll('<', '&lt;').replaceAll('>', '&gt;');
        }

        /**
         * Stream one module at a time so Groom can work while the next archive is read.
         *
         * @param {object} inventory One module, including compiler evidence only for JAR projects.
         * @param {string} inventory.identity Group, artifact and packaging joined with colons.
         * @param {string} inventory.root Module directory containing the source POM.
         * @param {string} inventory.installed Installed POM path.
         * @param {string} [inventory.publication] Normalized parent POM preserved before reinstallation.
         * @param {boolean} inventory.docs Whether a Javadoc archive was inspected.
         * @param {boolean} inventory.implementation Whether the main manifest must identify the project.
         * @param {string} [inventory.binary] Main JAR path.
         * @param {string[]} [inventory.sources] Local Java source paths before shading.
         * @param {Set<string>} [inventory.ambiguous] Sources requiring a declaration check.
         * @param {string[]} [inventory.classes] Compiled output paths before shading.
         * @param {string[]} [inventory.missing] Missing type pages to check against module exports.
         * @param {Set<string>} [inventory.providers] Provider classes to resolve from compiler dependencies.
         */
        function submit(inventory) {
            if (failed) throw failed;
            const xml = ['<module'];
            for (const key of ['root', 'identity', 'installed', 'publication', 'binary', 'docs', 'implementation'])
                if (inventory[key] !== undefined) xml.push(' ' + key + '="' + escape(inventory[key]) + '"');
            xml.push('>');
            for (const key of ['sources', 'ambiguous', 'classes', 'missing', 'providers']) {
                const paths = Array.from(inventory[key] ?? [], escape);
                xml.push('<' + key + ' count="' + paths.length + '">', paths.join('\n'), '</' + key + '>');
            }
            input.write(xml.join('') + '</module>');
        }

        try {
            input.write('<verification format="1" revision="' + escape(version) + '" count="' + count + '">');
            await inspect(submit);
            input.end('</verification>');
            const {stdout, error} = await outcome;
            if (error || failed) throw error || failed;
            check(stdout.trim() === 'Groom verified ' + count + ' modules', 'Incomplete Groom verification');
        } catch (error) {
            input.destroy();
            if (task.child.exitCode === null) task.child.kill();
            const result = await outcome;
            throw failed && result.error ? result.error : error;
        } finally {
            await closed;
        }
    } finally {
        fs.rmSync(work, {recursive: true, force: true});
    }
}

/**
 * Compare installed artifacts with build outputs, sources, bytecode and Native Image resources.
 * Release verification also requires Javadoc archives and creates an unsigned ZIP only after every check passes.
 *
 * @param {string[]} [args] Selected module arguments. An empty list selects all modules.
 * @param {string} [releaseDir] Working directory containing any preserved release parent POM.
 * @param {boolean} [prepare=false] Check local release prerequisites without packaging them.
 * @param {ReturnType<typeof archiveReader>} [archive] Reader shared by all scopes in this run.
 * @param {string} [prerequisites] Installed modules to check separately before inspecting the selection.
 * @param {object} [parent] Share the caller's cancellation and JVM checks when inspecting prerequisites.
 * @param {AbortController} parent.controller Stop both queues on dependency resolution failure.
 * @param {function(object): void} parent.send Submit verification tasks to the shared JVM.
 * @param {ReturnType<typeof info>} parent.projects Prerequisite models resolved in the outer verification.
 * @returns {Promise<{status: ('PASS'|'FAIL'), version: string, errors: string[], artifacts: number,
 *     compiler_release: number, max_class_major: number, compiled_classes_verified: number,
 *     source_files_verified: number, component_native_files_verified: number, aggregated_classes_verified: number,
 *     aggregated_source_files_verified: number, artifact_details: Array<{module: string, sha256: string,
 *     classes: number, bytes: number}>, aggregates: Array<{module: string, inputs: number, metadata: number}>,
 *     sha256?: string}>} Counts and diagnostics for this selection, excluding separately verified prerequisites.
 *     Only successful release packaging adds the unsigned ZIP digest.
 */
async function verify(args = [], releaseDir, prepare = false, archive = archiveReader(), prerequisites, parent) {
    const release = process.env.COMPILER_RELEASE || '21';
    const result = {
        status: 'PASS',
        version,
        artifacts: 0,
        compiler_release: Number(release),
        max_class_major: 0,
        compiled_classes_verified: 0,
        aggregated_classes_verified: 0,
        source_files_verified: 0,
        aggregated_source_files_verified: 0,
        component_native_files_verified: 0,
        aggregates: [],
        errors: [],
        artifact_details: []
    };
    const payload = new Map();
    const controller = parent?.controller ?? new AbortController();
    let send = parent?.send;
    let prepared;
    const shadeInputs = new Map();
    const suffixes = ['.jar', '-sources.jar', '-javadoc.jar'];
    let settled;
    let repo;
    let module = 'selected modules';

    /**
     * Check one module's archives concurrently. Wait for every reader to close and
     * report the first failure in input order before moving on to another module.
     *
     * @param {string[]} files Binary, source and optional documentation archives.
     * @param {Map<string,string>} [digests] Digests already computed for these exact build outputs.
     * @returns {Promise<Array<Awaited<ReturnType<typeof archive>>>>}
     *     Binary, source and optional Javadoc inventories in input order.
     */
    async function inspectArchives(files, digests) {
        return checked(files.map(file => archive(file, digests?.get(file))));
    }

    /**
     * Check shaded classes, sources and third-party resources against the selected runtime JARs.
     * Dependency-owned metadata is checked for equivalent coverage in the merged registrations.
     *
     * @param {Awaited<ReturnType<typeof inputs>>} selected Runtime inputs resolved concurrently with the archive reads.
     * @param {{directory: string, group: string, artifact: string, kind: string}} project Aggregate coordinates.
     * @param {{entries: Map<string, string>, metadata: Map<string, Buffer>}} main Binary hashes and metadata.
     * @param {{entries: Map<string, string>}} sources Source archive hashes by path.
     * @param {Set<string>} binaries Names contributed by the module and its dependencies.
     * @param {Set<string>} java Sources allowed in the shaded source archive.
     * @param {object} context Shared state for the current shaded module.
     * @param {Map<string, Set<string>>} context.descriptors Expected providers by SPI descriptor.
     * @param {Set<string>} context.resources Allowed processed resources.
     * @param {Set<string>} context.local Native Image paths declared by the current module.
     * @param {Set<string>} context.sourceExtras Entries still awaiting a matching dependency.
     * @param {function(string): number} context.fail Record a module error and return the error count.
     * @param {function(object, string, string, string): void} context.match Check an entry digest by category.
     * @returns {Promise<void>} Resolves after recording aggregate counts and mismatches.
     */
    async function aggregate(selected, project, main, sources, binaries, java, context) {
        const {descriptors, resources, local, sourceExtras, fail, match} = context;
        const own = native + project.group + '/' + project.artifact + '/';
        const copied = new Set(), required = new Map(), merged = new Map();
        for (const name of local) {
            if (name.startsWith(own)) {
                const input = path.join(root, project.directory, 'src/main/resources', name);
                required.set(input, fs.readFileSync(input));
            } else copied.add(name);
        }
        let metadata = 0;
        for (let i = 0; i < selected.length; i += 3) {
            const batch = selected.slice(i, i + 3);
            const archives = await inspectArchives(batch.flatMap(dep => [dep.jar, dep.sources]));
            for (const [j, dep] of batch.entries()) {
                const jar = archives[2 * j], source = archives[2 * j + 1];
                const managed = dep.owned.startsWith(native + project.group + '/');
                if (managed && [...jar.metadata.keys()].some(name => name.startsWith(dep.owned)))
                    check(jar.metadata.has(dep.owned + 'index.json'), 'Missing native index for ' + dep.jar);
                for (const [name, data] of jar.services) {
                    if (!descriptors.has(name)) descriptors.set(name, new Set());
                    for (const provider of providers(data)) descriptors.get(name).add(provider);
                }
                for (const [name, digest] of source.entries) {
                    if (sources.entries.get(name) === digest) {
                        sourceExtras.delete(name);
                    }
                    if (name.startsWith(services)) match(sources, name, main.entries.get(name), 'merged SPI resource');
                    else if (!(managed && name.startsWith(dep.owned)) && !name.endsWith('.java') &&
                        (resource(name) || name.startsWith(native)))
                        match(sources, name, digest, 'shaded source resource');
                    if (name.endsWith('.java') && path.posix.basename(name) !== 'module-info.java') {
                        java.add(name);
                        match(sources, name, digest, 'source');
                        result.aggregated_source_files_verified++;
                    }
                }
                for (const [name, digest] of jar.entries) {
                    if (managed && name.startsWith(dep.owned)) required.set(dep.jar + '/' + name, jar.metadata.get(name));
                    else if (name.startsWith(native)) {
                        copied.add(name);
                        match(main, name, digest, 'native resource');
                    } else if (name.endsWith('.class') && path.posix.basename(name) !== 'module-info.class') {
                        binaries.add(name);
                        match(main, name, digest, 'class');
                        result.aggregated_classes_verified++;
                    } else if (resource(name)) {
                        resources.add(name);
                        match(main, name, digest, 'shaded resource');
                    }
                }
            }
        }
        for (const [name, data] of main.metadata) {
            if (name.startsWith(own)) {
                merged.set(name, data);
                match(sources, name, main.entries.get(name), 'merged Native Image resource');
                if (name.endsWith('/reachability-metadata.json')) metadata++;
            } else if (!copied.has(name)) fail('unexpected native metadata ' + name);
        }
        verifyCoverage(required, merged, project.kind === 'aggregate' ? own : undefined).forEach(fail);
        result.aggregates.push({module: project.directory, inputs: selected.length, metadata});
    }

    /**
     * Check one module's installed POM and any attached artifacts.
     * For a release parent, compare its local installation with the source POM. Package only the
     * normalized POM preserved before the second installation.
     *
     * @param {object} project Selected module with its resolved build settings.
     * @param {string} project.directory Directory containing the source POM.
     * @param {string} project.group Maven group ID.
     * @param {string} project.artifact Maven artifact ID.
     * @param {string} project.packaging Packaging that determines which attachments to check.
     * @param {string} project.kind Build role used to select parent and aggregate checks.
     * @param {string} project.finalName Build output name without classifier or extension.
     * @param {boolean} [project.shade] Whether to inspect the runtime inputs of a shaded JAR.
     * @param {boolean} [project.implementation] Whether the main manifest must identify the project.
     * @param {boolean} [project.excludeResources] Whether the source archive omits project resources.
     * @param {boolean} [project.filtered] Whether Maven filters the default project resources.
     * @returns {Promise<void>} Resolves after the module and any shaded inputs have been checked.
     */
    async function component(project) {
        const {directory: module, group, artifact, finalName, packaging, shade} = project;
        /**
         * Record a validation failure against the module currently being checked.
         *
         * @param {string} message Description of the mismatch.
         * @returns {number} Number of recorded failures.
         */
        const fail = message => result.errors.push(module + ': ' + message);

        /**
         * Compare an expected file digest with the corresponding entry in a validated archive.
         *
         * @param {{entries: Map<string, string>}} actual SHA-256 digests indexed by archive path.
         * @param {string} name Expected path within the archive.
         * @param {string} expected Expected SHA-256 digest.
         * @param {string} kind File category used in diagnostics.
         */
        function match(actual, name, expected, kind) {
            if (actual.entries.get(name) !== expected) fail('missing or changed ' + kind + ' ' + name);
        }

        const target = path.join(root, module, 'target'), prefix = installed(repo, group, artifact, version);
        const normalized = path.join(target, artifact + '-' + version + '.pom');
        const parent = (releaseDir || prepare) && project.kind === 'parent';
        const published = parent && releaseDir ? path.join(releaseDir, module + '.pom') : normalized;
        const installedPom = prefix + '.pom';
        if (!exists(installedPom)) return fail('missing installed POM');
        const pom = fs.readFileSync(installedPom);
        if (parent) {
            if (!pom.equals(fs.readFileSync(path.join(root, module, 'pom.xml')))) fail('installed parent differs from source');
        } else {
            if (/\$\{(revision|sha1|changelist)\}/.test(pom.toString())) fail('unresolved installed POM');
            if ((releaseDir || exists(normalized)) && !pom.equals(fs.readFileSync(normalized)))
                fail('installed POM differs from the normalized build output');
        }
        const identity = group + ':' + artifact + ':' + packaging;
        const inventory = {
            identity,
            root: path.join(root, module),
            installed: installedPom,
            docs: false,
            implementation: false
        };
        if (releaseDir) {
            payload.set(published, fileDigest(published));
            if (parent) inventory.publication = published;
        }
        if (packaging === 'pom') return send(inventory);
        const file = path.join(target, finalName);
        inventory.binary = file + '.jar';
        inventory.implementation = Boolean(project.implementation);
        const archives = [];
        for (const suffix of suffixes) {
            if (suffix === '-javadoc.jar' && !releaseDir && !exists(file + suffix)) continue;
            const digest = fileDigest(file + suffix);
            if (!exists(prefix + suffix) || digest !== fileDigest(prefix + suffix))
                fail('installed artifact differs: ' + suffix);
            payload.set(file + suffix, digest);
            archives.push(file + suffix);
        }
        const [[main, sources, docs], selected, generated] = await checked([
            inspectArchives(archives, payload), shadeInputs.get(project),
            payload.has(file + '-javadoc.jar') ? javadoc(target) : undefined
        ]);
        const descriptor = 'META-INF/maven/' + group + '/' + artifact + '/';
        for (const archive of [main, sources, docs]) {
            if (!archive) continue;
            for (const name of archive.entries.keys()) {
                if (!name.startsWith('META-INF/maven/')) continue;
                if (!/^META-INF\/maven\/[^/]+\/[^/]+\/pom\.(properties|xml)$/.test(name)) {
                    fail('unexpected Maven metadata ' + name);
                    continue;
                }
                if ((!shade || archive === docs) && !name.startsWith(descriptor)) fail('unexpected Maven descriptor ' + name);
            }
        }
        let documented;
        if (docs) {
            inventory.docs = true;
            if (!docs.pages.has('index.html')) fail('missing Javadoc HTML index');
            documented = verifyTypePages(generated, docs.pages);
            if (docs.classes.size) fail('unexpected bytecode in Javadoc archive');
            for (const [name, digest] of generated.pages) match(docs, name, digest, 'Javadoc');
            for (const name of docs.entries.keys())
                if (!generated.pages.has(name) && name !== 'META-INF/MANIFEST.MF' &&
                    (name.endsWith('.html') || !name.startsWith('META-INF/maven/')))
                    fail('unexpected Javadoc file ' + name);
        }
        if (!main.entries.size || !sources.entries.size) fail('empty archive');
        const sourceDir = path.join(root, module, 'src/main/java'), classDir = path.join(target, 'classes');
        const java = new Set(), binaries = new Set(), pages = new Set(), multiple = new Set();
        for (const name of files(sourceDir)) {
            if (!name.endsWith('.java')) continue;
            java.add(name);
            if (!name.endsWith('module-info.java') && !name.endsWith('package-info.java'))
                pages.add(name.slice(0, -5) + '.html');
            const bytes = fs.readFileSync(path.join(sourceDir, name));
            const source = bytes.toString('utf8');
            /**
             * This conservative filter may include comments and nested types. Only javac decides
             * which declarations require top-level outputs. Unicode escapes can spell keywords.
             */
            const types = /\b(?:class|interface|record|enum)(?=[\s/])/g;
            if (source.includes('\\u') || (types.test(source) && types.test(source))) multiple.add(name);
            match(sources, name, hash(bytes), 'source');
            result.source_files_verified++;
        }
        /*
         * Cross-check public top-level source types independently of the doclet.
         * Leave package exports to the JDK descriptor reader and nested types to the index.
         */
        if (docs) {
            const missing = [...pages].filter(page => !documented.has(page) &&
                main.publicTypes.has(page.slice(0, -5) + '.class'));
            inventory.missing = missing;
        }
        if (docs && pages.size && ![...docs.pages].some(name =>
            pages.has(name) || pages.has(name.slice(name.indexOf('/') + 1))))
            fail('no Javadoc page for module sources');
        let classes = 0;
        const resources = new Set();
        for (const name of files(classDir)) {
            if (resource(name)) {
                resources.add(name);
                match(main, name, fileDigest(path.join(classDir, name)), 'processed resource');
            }
            if (!name.endsWith('.class')) continue;
            binaries.add(name);
            if (path.posix.basename(name) === 'module-info.class') {
                if (!main.classes.has(name)) fail('missing packaged module descriptor ' + name);
                continue;
            }
            const bytes = fs.readFileSync(path.join(classDir, name));
            if (bytes.length < 8 || bytes.readUInt32BE(0) !== 0xcafebabe) fail('Invalid class header: ' + name);
            match(main, name, hash(bytes), 'class');
            classes++;
        }
        if (pages.size && !classes) fail('no compiled classes for module sources');
        if (sources.classes.size) fail('unexpected bytecode in source archive');
        Object.assign(inventory, {
            sources: [...java],
            ambiguous: multiple,
            classes: [...binaries],
            providers: new Set()
        });
        if (exists(path.join(sourceDir, 'module-info.java')) && !binaries.has('module-info.class'))
            fail('missing compiled module descriptor');
        const descriptors = new Map();
        const serviceRoot = path.join(root, module, 'src/main/resources', services);
        for (const name of files(serviceRoot)) {
            if (name.startsWith('.')) continue;
            const data = fs.readFileSync(path.join(serviceRoot, name));
            descriptors.set(services + name, new Set(providers(data)));
            if (!shade) match(main, services + name, hash(data), 'SPI descriptor');
        }
        const sourceResources = path.join(root, module, 'src/main/resources'), local = new Set();
        for (const name of files(sourceResources)) {
            if (path.posix.basename(name) === '.DS_Store') continue;
            const digest = fileDigest(path.join(sourceResources, name));
            if (!shade && !project.excludeResources) match(sources, name, digest, 'source resource');
            if (name.startsWith(native)) {
                local.add(name);
                if (!shade || !name.startsWith(native + project.group + '/' + project.artifact + '/'))
                    match(main, name, digest, 'native resource');
            }
            if (!resource(name)) continue;
            const output = path.join(classDir, name);
            if (!resources.has(name) || !exists(output)) fail('missing processed resource ' + name);
            else if (!project.filtered && main.entries.get(name) !== digest)
                fail('changed unfiltered resource ' + name);
        }
        /*
         * A source archive may contain original resources or generated metadata.
         * Shaded resources must match at least one verified dependency by path and digest.
         */
        const sourceExtras = new Set();
        for (const [name, digest] of sources.entries) {
            if (name.endsWith('.java') || name === 'META-INF/MANIFEST.MF' ||
                name === descriptor + 'pom.xml' || name === descriptor + 'pom.properties') continue;
            if (!shade && !project.excludeResources && path.posix.basename(name) !== '.DS_Store' &&
                exists(path.join(sourceResources, name))) continue;
            if (shade && (name.startsWith(native) || name.startsWith(services)) && main.entries.get(name) === digest)
                continue;
            if (![sourceResources, sourceDir].some(dir => {
                const input = path.join(dir, name);
                return exists(input) && fileDigest(input) === digest;
            })) sourceExtras.add(name);
        }
        if (shade) await aggregate(selected, project, main, sources, binaries, java, {
            descriptors,
            resources,
            local,
            sourceExtras,
            fail,
            match
        });
        for (const name of sourceExtras) fail('unexpected or changed source resource ' + name);
        for (const name of main.entries.keys())
            if (resource(name) && !resources.has(name)) fail('unexpected resource ' + name);
        for (const [name, expected] of descriptors) {
            const data = main.services.get(name);
            if (!data) {
                fail('missing SPI descriptor ' + name);
                continue;
            }
            const actual = new Set(providers(data));
            if (actual.size !== expected.size || [...expected].some(value => !actual.has(value)))
                fail('changed SPI providers ' + name);
            for (const provider of actual) {
                const entry = provider.replaceAll('.', '/') + '.class';
                if (main.classes.has(entry)) continue;
                if (exists(path.join(sourceDir, entry.split('$')[0].replace(/\.class$/, '') + '.java')))
                    fail('missing SPI provider ' + provider);
                else inventory.providers.add(entry);
            }
        }
        for (const name of main.services.keys())
            if (!descriptors.has(name)) fail('unexpected SPI descriptor ' + name);
        for (const name of sources.entries.keys())
            if (name.endsWith('.java') && !java.has(name))
                fail('unexpected source ' + name);
        for (const [name, major] of main.classes) {
            const layer = /^META-INF\/versions\/([1-9]\d*)\/.+/.exec(name);
            if (!binaries.has(name)) fail('unexpected class ' + name);
            if (name.startsWith('META-INF/versions/') && (!main.multiRelease || !layer || +layer[1] < 9))
                fail('invalid multi-release class ' + name);
            const targetRelease = layer ? +layer[1] : Number(release);
            if (major < 45) fail('Invalid class header: ' + name);
            if (major > 44 + targetRelease) fail('class exceeds Java ' + targetRelease + ' bytecode: ' + name);
            result.max_class_major = Math.max(result.max_class_major, major);
        }
        if (!shade) for (const name of main.metadata.keys())
            if (!local.has(name)) fail('unexpected native metadata ' + name);
        result.component_native_files_verified += local.size;
        result.compiled_classes_verified += classes;
        result.artifact_details.push({module, sha256: main.sha256, classes, bytes: fs.statSync(file + '.jar').size});
        result.artifacts++;
        send(inventory);
    }

    /**
     * Inspect the largest archive sets first so both readers stay busy. File sizes
     * only determine scheduling. The original project list retains its build and
     * publication order, and each reader still validates every required file.
     * Always finish archive readers before propagating a failure to the release worker.
     *
     * @param {ReturnType<typeof info>} projects Selected build outputs.
     * @param {AbortSignal} [signal] Stop between modules when release validation fails.
     * @returns {Promise<void>} Resolves after inspecting outputs and, in the outer scope, running all JVM checks.
     */
    async function inspectProjects(projects, signal) {
        signal?.addEventListener('abort', () => controller.abort(signal.reason), {once: true});
        const queue = projects.map(project => {
            let size = 0;
            if (project.packaging === 'jar') {
                const file = path.join(root, project.directory, 'target', project.finalName);
                for (const suffix of suffixes)
                    size += fs.statSync(file + suffix, {throwIfNoEntry: false})?.size ?? 0;
            }
            return {project, size};
        }).sort((a, b) => b.size - a.size);
        let next = 0;

        /**
         * Refill each slot independently so a large archive cannot stall the other reader.
         *
         * @returns {Promise<void>} Resolves when the shared queue is empty.
         */
        async function inspect() {
            while (next < queue.length) {
                controller.signal.throwIfAborted();
                const {project} = queue[next++];
                try {
                    await component(project);
                } catch (error) {
                    next = queue.length;
                    throw Error(project.directory + ': ' + error.message);
                }
            }
        }

        if (parent) await checked([inspect(), inspect()]);
        else await verifyArtifacts(async submit => {
            send = submit;
            if (prepared.length) {
                const report = await verify([prerequisites], undefined, Boolean(releaseDir), archive, undefined,
                    {controller, send, projects: prepared});
                if (report.errors.length) throw Error(report.errors.join('\n'));
            }
            await checked([inspect(), inspect()]);
            controller.signal.throwIfAborted();
            check(!result.errors.length, 'Invalid build outputs');
            module = 'Groom artifact verification';
        }, projects.length + prepared.length, repo, controller.signal);
        for (const list of [result.artifact_details, result.aggregates])
            list.sort((a, b) => compare(a.module, b.module));
    }

    try {
        check(/^[1-9]\d*$/.test(release) && Number.isSafeInteger(+release), 'Invalid compiler release');
        const model = releaseDir ? releasePlan(args) : parent ? null : discover(args, true);
        const projects = model ? [...model.coordinates.values()]
            .filter(mod => model.selected.has(mod.directory)).map(mod => mod.output(model.coordinates)) : parent.projects;
        repo = repository(projects[0]);
        const plan = parent ? null : releaseDir ? model : releaseIndex([], model.coordinates);
        if (plan) {
            prepared = prerequisites ? info([prerequisites], model) : [];
            for (const mod of prepared)
                check(!model.selected.has(mod.directory), 'Overlapping prerequisite ' + mod.directory);
            const local = releaseDir ? prepared : projects.concat(prepared);
            const directories = local.filter(p => !((releaseDir || prepare) && p.kind === 'parent'))
                .map(p => p.directory);
            plan.installed = {repository: repo, directories};
        }
        /*
         * Schedule one Maven process at a time. Observe rejections immediately, even if
         * a prerequisite fails before the corresponding component can await its tree.
         */
        let pending = Promise.resolve();
        for (const project of projects) {
            if (!project.shade || project.packaging !== 'jar') continue;
            pending = pending.then(() => inputs(project, repo, controller.signal));
            pending.catch(error => controller.abort(error));
            shadeInputs.set(project, pending);
        }
        settled = Promise.allSettled(shadeInputs.values());
        if (releaseDir) {
            module = 'release bundle';
            result.sha256 = await pack(projects, releaseDir, payload, plan, async signal => {
                await inspectProjects(projects, signal);
                module = 'release bundle';
                check(!result.errors.length, 'Invalid build outputs');
            });
        } else if (parent || !plan.installed.directories.length) {
            await inspectProjects(projects);
        } else {
            await checked([checkPoms(plan, null, controller.signal), inspectProjects(projects)]);
        }
    } catch (error) {
        controller.abort(error);
        result.errors.push(module + ': Verification stopped: ' + error.message);
    } finally {
        await settled;
    }
    if (result.errors.length) result.status = 'FAIL';
    else if (prerequisites) console.error('Verified prerequisites: ' + prerequisites);
    return result;
}

/**
 * Dispatch tool checks, repository lookup or artifact verification.
 * Verification writes a JSON report and sets a nonzero exit code on failure.
 *
 * @param {string[]} args Command-line arguments without the Node executable or script path.
 * @returns {Promise<void>} Resolves when the selected operation completes.
 */
async function main(args) {
    if (args[0] === '--check-tools') {
        check(typeof require('node:zlib').crc32 === 'function', 'Node.js with zlib.crc32 required');
        const mode = args[1] || 'all';
        check(['build', 'release', 'publish', 'all'].includes(mode), 'Invalid tool mode');
        const tools = ['xmllint', 'unzip', 'bsdtar'];
        if (mode !== 'publish') tools.push('java', 'jimage', 'mvn');
        if (mode !== 'build') tools.push('zip');
        if (mode === 'publish' || mode === 'all') tools.push('gpg', 'curl');
        if (args[2] === '--install-missing') {
            const packages = [['xmllint', 'libxml2-utils'], ['bsdtar', 'libarchive-tools']]
                .filter(([tool]) => !executable(tool)).map(([, pkg]) => pkg);
            if (packages.length) {
                run('sudo', ['apt-get', 'update'], {stdio: 'inherit'});
                run('sudo', ['apt-get', 'install', '-y', ...packages], {stdio: 'inherit'});
            }
        }
        for (const tool of tools) check(executable(tool), 'Missing validation tool: ' + tool);
    } else if (args[0] === '--repository') {
        check(args.length === 2, 'Expected --repository MODULE');
        console.log(repository(info([args[1]])[0]));
    } else {
        let prerequisites;
        if (args[0] === '--prerequisites') {
            args.shift();
            prerequisites = args.shift();
            check(prerequisites?.trim() && args.length, 'Expected prerequisites and selected modules');
        }
        let releaseDir;
        if (args[0] === '--release') {
            args.shift();
            releaseDir = path.resolve(args.shift());
        }
        const prepare = !releaseDir && args[0] === '--prepare';
        if (prepare) {
            args.shift();
            check(args.length > 0, 'Missing prerequisite modules');
        }
        const report = await verify(args, releaseDir, prepare, archiveReader(), prerequisites);
        console.log(JSON.stringify(report, null, 2));
        if (report.errors.length) process.exitCode = 1;
    }
}

module.exports = {verify, inputs};
if (require.main === module) main(process.argv.slice(2)).catch(error => {
    console.error(error.message);
    process.exitCode = 1;
});
