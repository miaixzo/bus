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
 * @file Plan independent Maven builds and assemble verified Bus release bundles.
 *
 * Run from the repository root. Module discovery reads top-level POMs with xmllint. Supply
 * module directory names as separate arguments or as a whitespace-separated list. For plan
 * and info, omitting the selection includes every module.
 *
 * The version command prints key=value lines for GitHub Actions. Build and release modes read
 * VERSION from the checkout. Tag mode reads VERSION at the named Git tag and finds the previous
 * reachable version tag for release notes. Only build mode accepts snapshots.
 *
 * The plan command prints tab-separated directory, group ID, artifact ID, packaging, role and
 * scope columns in dependency order. The --github switch writes the plan, prerequisites,
 * selected modules and full-selection flag to GITHUB_OUTPUT for the build action.
 * Install prepare entries locally before their dependents.
 * Use verify-tag to check the live reference and select create or edit for GitHub release notes.
 * Only selected entries belong in the release. The info command prints module details as JSON.
 * Use verify-parent to save the normalized release POM before reinstalling the source parent.
 *
 * During release builds, one private subprocess checks staged POMs in parallel with
 * JAR inspection. Both sides use the same dependency plan and version. The parent
 * exposes unsigned.zip only after all files and the final archive have been verified.
 *
 * The sign command checks the unsigned archive against the build digest, validates release POMs
 * and checks required dependencies outside the bundle on Maven Central. It needs a local GPG
 * signing key and MAVEN_GPG_PASSPHRASE. The merge command accepts previously signed module ZIPs.
 * With sign --publish, require an explicit HTTP 404 for every selected artifact before signing.
 * Run preflight on a signed ZIP to check signatures, checksums, contents and required dependencies.
 * When external dependency management is needed, the build and standalone CLI read Maven's
 * effective model once per source root. CI publishing uses the resulting verified build digest.
 * Local prerequisite builds do not make those dependencies available to remote consumers.
 *
 * Both assembly paths verify signatures, checksums and final ZIP contents before writing the
 * output bundle. Neither command uploads. The publishing action persists the intent before
 * invoking submit once, retains its receipt and resumes status checks through poll.
 * The bind command reconciles retained Actions intents and receipts for a version across runs.
 * A complete tag may reuse matching batches and sign only the remaining verified files.
 * Versioned receipts bind the signed ZIP to an attempt and a sorted per-file inventory.
 * Reuse the inventory for tag comparisons and repository checks. Legacy receipts require
 * the original unsigned ZIP digest and explicit Portal coordinates. The recover command
 * restores a complete receipt from the same attempt without network access. The stopped command
 * records a skipped upload for one attempt, never an ambiguous POST.
 * For a lost receipt, dispatch the original commit and module set with CENTRAL_RECOVERY
 * set to RUN_ID:DEPLOYMENT_ID. A manually associated published deployment must report
 * the exact Maven coordinates at binding and polling, even after receipt recovery.
 * Recover a rejected upload only from the exact original attempt's acceptance log and
 * a terminal FAILED result. The replacement must pass all normal preflight checks.
 * The action persists recovery evidence after repository verification succeeds.
 * It requires Actions read permission, Central status access and a fresh runner directory.
 * Only a fresh manual run of a rejected batch may replace it after repository preflight.
 * Never retry an ambiguous upload. Unpaired records without exact proof require reconciliation.
 * The confirm command checks published coordinates and repository visibility independently.
 * Status 75 requests another check while current or previous artifacts propagate.
 * For partial tags, --wait retries missing files from earlier batches for a bounded interval.
 * Successful visibility and content checks are reused only within the same confirmation.
 * Verify at most four files concurrently and stop admitting work on the first failure.
 * Other command failures write a diagnostic to stderr and exit with status 1.
 *
 * @example
 * node .github/scripts/bundle.cjs version build
 * node .github/scripts/bundle.cjs version tag "" "$TAG"
 * node .github/scripts/bundle.cjs plan "$MODULES"
 * node .github/scripts/bundle.cjs info
 * node .github/scripts/bundle.cjs verify-parent "$VERSION" "$POM" "$SOURCE_POM" "$SAVED_POM"
 * node .github/scripts/bundle.cjs sign "$ARCHIVE" "$SHA256" "$OUTPUT" "$MODULES"
 * node .github/scripts/bundle.cjs merge "$VERSION" "$BUNDLE_DIR" "$OUTPUT" "$MODULES"
 * node .github/scripts/bundle.cjs preflight "$OUTPUT" "$MODULES"
 * node .github/scripts/bundle.cjs bind "$ARCHIVE" "$SHA256" "$MODULES"
 * node .github/scripts/bundle.cjs poll "$DEPLOYMENT_ID" "$MODULES"
 * node .github/scripts/bundle.cjs confirm "$STATUS_FILE" "$MODULES"
 */

'use strict';

const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const crypto = require('node:crypto');
const {execFile, execFileSync, fork, spawn} = require('node:child_process');
const {promisify} = require('node:util');
const {setTimeout: delay} = require('node:timers/promises');
const {crc32} = require('node:zlib');

/**
 * Run independent ZIP integrity checks without blocking another archive's stream.
 */
const execFileAsync = promisify(execFile);

/**
 * Await every worker before releasing temporary inputs. Report failures in
 * submission order regardless of completion order.
 *
 * @template T
 * @param {Array<T|Promise<T>>} tasks Operations or resolved values from one batch.
 * @returns {Promise<T[]>} Resolved values in input order.
 */
async function checked(tasks) {
    const results = await Promise.allSettled(tasks);
    const failure = results.find(item => item.status === 'rejected');
    if (failure) throw failure.reason;
    return results.map(item => item.value);
}


/**
 * Repository root used to resolve module directories independently of the caller's working directory.
 */
const root = path.resolve(__dirname, '../..');

/**
 * Run a build tool synchronously from the repository root unless the caller overrides the working directory.
 *
 * @param {string} bin Executable name.
 * @param {string[]} args Arguments passed directly to the executable.
 * @param {import('node:child_process').ExecFileSyncOptions} [extra] Additional child process options.
 * @returns {(string|Buffer|null)} Captured standard output, or null when output is redirected.
 * @throws {Error} If the process fails to start or exits unsuccessfully.
 */
const run = (bin, args, extra = {}) => execFileSync(bin, args, {
    cwd: root, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, ...extra
});

/**
 * Stop the current operation when a validation condition fails.
 *
 * @param {*} ok Condition that must be truthy.
 * @param {string} message Diagnostic for the failed condition.
 * @throws {Error} If the condition is falsy.
 */
const check = (ok, message) => {
    if (!ok) throw Error(message);
};

/**
 * Strip one optional lowercase v prefix from a release tag.
 *
 * @param {string} ref Short tag name.
 * @returns {string} Version candidate for validation.
 */
const tagVersion = ref => ref.replace(/^v/, '');

/**
 * Shared Maven syntax with a single numeric baseline for Native Image indexes.
 */
const versionPattern = /^(\d+\.\d+\.\d+)(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?$/;

/**
 * Match the numeric range and canonical spelling used by Groom for project indexes.
 *
 * @param {string} value Numeric project baseline without a release qualifier.
 * @returns {boolean} Whether all three components fit in a nonnegative Java integer.
 */
function numericVersion(value) {
    return typeof value === 'string' && /^(?:0|[1-9]\d{0,9})(?:\.(?:0|[1-9]\d{0,9})){2}$/.test(value) &&
        value.split('.').every(part => Number(part) <= 2147483647);
}

/**
 * Require three numeric components. Qualifiers start with a hyphen, including local snapshots.
 *
 * @param {string} value Candidate project version.
 * @returns {boolean} Whether the version has valid syntax, including possible snapshot suffixes.
 */
const releaseVersion = value =>
    typeof value === 'string' && !/\s/.test(value) && numericVersion(value.match(versionPattern)?.[1]);

/**
 * Determine whether a version can participate in release history.
 *
 * @param {string} value Unprefixed version string.
 * @returns {boolean} Whether the version is valid for publication.
 */
const publishable = value => releaseVersion(value) && !/snapshot/i.test(value);

/**
 * Resolve and validate the project version for a build, publication or tagged release.
 * Tagged release notes use VERSION from the tag's commit. Only builds may use snapshots.
 *
 * @param {string} [mode=build] One of build, release or tag.
 * @param {string} [requested] Optional version supplied by the caller.
 * @param {string} [ref] Short Git tag name, required in tag mode.
 * @returns {string} Validated version without a tag prefix.
 * @throws {Error} If the version is invalid, disallowed by the mode or inconsistent with the supplied inputs.
 */
function resolveVersion(mode = 'build', requested = '', ref = '') {
    check(['build', 'release', 'tag'].includes(mode), 'Unknown version mode');
    const tagged = tagVersion(ref);
    check(!ref || releaseVersion(tagged), 'Invalid release tag');
    check(mode !== 'tag' || tagged, 'A release tag is required');
    const revision = mode === 'tag'
        ? run('git', ['show', 'refs/tags/' + ref + ':VERSION']).trim()
        : version;
    check(releaseVersion(revision), 'Invalid VERSION');
    check(!requested || requested === revision, 'Requested version does not match VERSION');
    check(!ref || tagged === revision, 'Tag does not match VERSION');
    check(mode === 'build' || publishable(revision), 'SNAPSHOT versions cannot be published');
    return revision;
}


/**
 * Checkout revision read from VERSION before validating CLI and tag versions.
 */
const version = fs.readFileSync(path.join(root, 'VERSION'), 'utf8').trim();

/**
 * Native indexes track the numeric baseline. Preserve qualifiers on Maven
 * coordinates and tags, including the snapshot suffix on local builds.
 */
const metadataVersion = releaseVersion(version) ? version.match(versionPattern)[1] : undefined;

/**
 * Check that an artifact path names a regular file directly.
 *
 * @param {string} name Local file path.
 * @returns {boolean} Whether the file exists and is not a symbolic link.
 */
const exists = name => fs.existsSync(name) && fs.lstatSync(name).isFile();

/**
 * Locate the first executable on PATH, resolving symlinks to the actual distribution.
 *
 * @param {string} tool Executable name without a directory.
 * @returns {string|undefined} Absolute path, or undefined if the tool is unavailable.
 */
function executable(tool) {
    for (const directory of process.env.PATH.split(path.delimiter)) {
        const file = path.join(directory, tool);
        try {
            fs.accessSync(file, fs.constants.X_OK);
            if (fs.statSync(file).isFile()) return fs.realpathSync(file);
        } catch (error) {
            if (!['ENOENT', 'ENOTDIR', 'EACCES', 'ELOOP'].includes(error.code)) throw error;
        }
    }
}

/**
 * Check that a module name or coordinate can be used as one path component.
 *
 * @param {string} name Candidate component.
 * @returns {boolean} Whether the name contains only permitted characters and no consecutive dots.
 */
const safe = name => /^[\w][\w.-]*$/.test(name) && !name.includes('..');

/**
 * Expand whitespace-separated selections while preserving order and duplicates for validation.
 *
 * @param {string[]} args Module arguments supplied to the CLI.
 * @returns {string[]} Individual module directory names.
 */
const names = args => args.flatMap(v => v.split(/\s+/)).filter(Boolean);

/**
 * Order strings or numeric version segments independently of the host locale.
 *
 * @param {(string|bigint)} a Left operand.
 * @param {(string|bigint)} b Right operand of the same type.
 * @returns {number} Negative, zero or positive according to the comparison.
 */
const compare = (a, b) => a < b ? -1 : a > b ? 1 : 0;

/**
 * Select an XML element by local name regardless of the POM namespace.
 *
 * @param {string} n Maven element name.
 * @returns {string} XPath element test.
 */
const tag = n => "*[local-name()='" + n + "']";

/**
 * Append namespace-independent child steps to a POM selector.
 *
 * @param {string} p Starting XPath expression.
 * @param {...string} tags Child element names in document hierarchy order.
 * @returns {string} XPath expression for the nested elements.
 */
const child = (p, ...tags) => [p, ...tags.map(tag)].join('/');

/**
 * Namespace-independent XPath selectors for the project and its parent declaration.
 */
const P = '/' + tag('project'), parent = child(P, 'parent');

/**
 * Direct dependency declarations used to build the local dependency graph.
 */
const direct = child(P, 'dependencies', 'dependency');

/**
 * Managed dependencies supply default versions without forcing local builds.
 */
const managedDeps = child(P, 'dependencyManagement', 'dependencies', 'dependency');

/**
 * Imported BOMs add build edges even though they appear under dependency management.
 */
const imports = managedDeps + '[' + tag('scope') + "='import']";

/**
 * Active build plugins used to determine the role of each module.
 */
const plugins = child(P, 'build', 'plugins', 'plugin');

/**
 * Managed plugins retained for consumers of a normalized parent POM.
 */
const managed = child(P, 'build', 'pluginManagement', 'plugins', 'plugin');

/**
 * Select plugin executions that include a goal and have no explicit phase of none.
 *
 * @param {string} id Plugin artifact ID.
 * @param {string} goal Maven goal name.
 * @returns {string} XPath selecting matching executions.
 */
const execution = (id, goal) => child(plugins + '[' + tag('artifactId') + "='" + id + "']",
    'executions', 'execution') + '[not(' + tag('phase') + "='none') and " + child(tag('goals'), 'goal') + "='" + goal + "']";

/**
 * Plugin identifier shared by execution discovery and extension resolution.
 */
const groomArtifact = 'groom-maven-plugin';

/**
 * Select executions of a goal in the Groom Maven plugin.
 *
 * @param {string} goal Groom goal name.
 * @returns {string} XPath selecting the executions.
 */
const groom = goal => execution(groomArtifact, goal);

/**
 * Active Shade executions used to identify modules with merged runtime inputs.
 */
const shade = execution('maven-shade-plugin', 'shade');

/**
 * Only non-optional compile and runtime dependencies need to be available to consumers.
 * Planning still installs optional and test dependencies for the local Maven build.
 */
const needed = direct + '[not(' + tag('optional') + "='true') and not(" +
    ['test', 'provided', 'system'].map(s => tag('scope') + "='" + s + "'").join(' or ') + ')]';

/**
 * Parents, imported BOMs and required direct dependencies must be visible to consumers.
 */
const requiredRefs = [parent, imports, needed].join('|');

/**
 * Resolve a project coordinate with a fallback to its parent declaration.
 *
 * @param {string} key Coordinate element name.
 * @returns {string} XPath selecting the effective declaration.
 */
const inherited = key => '(' + child(P, key) + '|' + child(parent, key) + ')[last()]';

/**
 * Evaluate a fixed-width projection across local POMs in input order. Prefix every normalized
 * value so empty elements remain distinct from the extra newline added by some xmllint versions.
 *
 * @param {string[]} inputs Absolute paths checked by the POM reader.
 * @param {string[]} expressions XPath columns to read from every document.
 * @param {boolean} [validate] Check singleton elements in the first projection for each POM.
 * @returns {string[][]} One row per input, including empty fields.
 */
function projectValues(inputs, expressions, validate = false) {
    if (validate) expressions = [duplicateField, ...expressions];
    const expr = expressions.map(e => "':',normalize-space(string(" + e + ")),'\n'").join(',');
    const result = [];
    for (let start = 0; start < inputs.length; start += 64) {
        const batch = inputs.slice(start, start + 64);
        const out = run('xmllint', ['--nonet', '--xpath', 'concat(' + expr + ')', ...batch],
            {stdio: ['ignore', 'pipe', 'pipe'], timeout: 30000});
        const fields = out.split(/\r?\n/).filter(Boolean);
        const width = expressions.length;
        check(out.endsWith('\n') && fields.length === batch.length * width && fields.every(v => v.startsWith(':')),
            'Incomplete XPath output');
        for (let i = 0; i < fields.length; i += width) {
            const row = fields.slice(i, i + width).map(v => v.slice(1));
            if (validate) {
                const duplicate = row.shift();
                check(!duplicate, 'Duplicate POM element ' + duplicate + ' in ' + batch[i / width]);
            }
            result.push(row);
        }
    }
    return result;
}

/**
 * Build the same bounded XPath projection for eager batches and individual reads.
 * Rows use one-based XPath positions and retain the order of the declared columns.
 *
 * @param {string} selector Repeated element path.
 * @param {Array<string|function(string): string>} keys Child names or computed field selectors.
 * @param {number} first First row, inclusive.
 * @param {number} last Last row, inclusive.
 * @returns {string[]} Flattened XPath columns.
 */
function rowFields(selector, keys, first, last) {
    const fields = [];
    for (let i = first; i <= last; i++) {
        const node = '(' + selector + ')[' + i + ']';
        for (const key of keys) fields.push(typeof key === 'function' ? key(node) : key ? child(node, key) : node);
    }
    return fields;
}

/**
 * Resolve inherited group and version alongside the artifact ID and packaging in a single query.
 */
const coordinateFields = [inherited('groupId'), child(P, 'artifactId'), inherited('version'), child(P, 'packaging')];

/**
 * Coordinate columns shared by parent references, dependencies and BOM imports.
 */
const referenceFields = ['groupId', 'artifactId', 'version'];

/**
 * Prefetch short dependency lists in the module header. Larger lists share
 * one additional XPath projection when first needed by the selected graph.
 */
const headerRows = 8;

/**
 * Extra coordinate columns needed to distinguish typed and classified dependencies.
 */
const edgeFields = [...referenceFields, 'type', 'classifier'];

/**
 * Absolute XPath expressions for the parent coordinates.
 */
const parentFields = referenceFields.map(key => child(parent, key));

/**
 * Columns used to compare version, scope and optionality for each dependency identity.
 */
const dependencyFields = ['groupId', 'artifactId', 'type', 'classifier', 'version', 'scope', 'optional'];

/**
 * Identify repeated singleton children before XPath string conversion can hide them.
 * Check each dependency independently, including imports and exclusions. Arbitrary
 * plugin configuration and repeatable list elements retain their original semantics.
 */
const duplicateField = 'local-name(' + [
    [P, ['modelVersion', ...referenceFields, 'packaging', 'parent', 'name', 'description', 'url', 'inceptionYear',
        'properties', 'licenses', 'developers', 'scm', 'dependencies', 'dependencyManagement', 'build', 'profiles',
        'repositories', 'pluginRepositories', 'modules', 'reporting', 'distributionManagement', 'issueManagement',
        'organization', 'ciManagement', 'contributors', 'mailingLists', 'prerequisites']],
    [parent, [...referenceFields, 'relativePath']],
    [child(P, 'licenses', 'license'), ['name', 'url', 'distribution', 'comments']],
    [child(P, 'scm'), ['connection', 'developerConnection', 'tag', 'url']],
    [child(P, 'developers', 'developer'), ['id', 'name', 'email', 'url', 'organization', 'organizationUrl', 'roles', 'timezone', 'properties']],
    [child(P, 'build'), ['extensions', 'plugins', 'pluginManagement']],
    [child(P, 'build', 'extensions', 'extension'), referenceFields],
    [child(P, 'dependencyManagement'), ['dependencies']],
    ['(' + direct + '|' + managedDeps + ')', [...dependencyFields, 'systemPath', 'exclusions']],
    [child('(' + direct + '|' + managedDeps + ')', 'exclusions', 'exclusion'), ['groupId', 'artifactId']]
].flatMap(([selector, keys]) => keys.map(key => child(selector, key) + '[2]')).join('|') + ')';


/**
 * Select project properties regardless of the POM namespace.
 */
const propertiesPath = child(P, 'properties') + '/*';

/**
 * Read each property as a local element name and its text value.
 */
const propertyFields = [node => 'local-name(' + node + ')', ''];

/**
 * Select exclusions on both direct and managed dependencies.
 */
const exclusionPath = child(direct, 'exclusions', 'exclusion') + '|' + child(managedDeps, 'exclusions', 'exclusion');

/**
 * Associate each excluded coordinate with its declaring dependency and management scope.
 */
const exclusionFields = [node => "local-name(" + node + "/../../../..)", ...dependencyFields.slice(0, 4).map(key => node => child(node + '/../..', key)),
    'groupId', 'artifactId'];

/**
 * Fill document-local caches with one projection across at most 64 files per
 * invocation. Only store values after the entire result has passed width checks.
 *
 * @param {ReturnType<typeof pom>[]} docs Readers for this projection.
 * @param {string[]} fields Ordered XPath expressions.
 */
function prefetch(docs, fields) {
    const rows = projectValues(docs.map(doc => doc.input), fields, docs.some(doc => !doc.cache.size));
    docs.forEach((doc, i) => fields.forEach((key, j) => doc.cache.set(key, rows[i][j])));
}

/**
 * Batch scalar fields and counts first, then group similarly sized row sets.
 * Power-of-two buckets avoid forcing small modules to evaluate the largest BOM's
 * projections. The reader still consumes exactly its own declared count.
 *
 * @param {ReturnType<typeof pom>[]} docs Source or normalized documents for this release.
 * @param {string[]} fields Scalar properties shared by those documents.
 * @param {Array<[string, Array<string|function(string): string>]>} tables
 *     Each pair contains a repeated-element selector and its child names or XPath builders.
 */
function prefetchTables(docs, fields, tables) {
    prefetch(docs, [...fields, ...tables.map(([selector]) => 'count(' + selector + ')')]);
    for (const [selector, keys] of tables) {
        const groups = new Map();
        for (const doc of docs) {
            const count = Number(doc.cache.get('count(' + selector + ')'));
            for (let first = 1; first <= count; first += 32) {
                const size = Math.min(count - first + 1, 32);
                const last = first + 2 ** Math.ceil(Math.log2(size)) - 1;
                if (!groups.has(last)) groups.set(last, []);
                groups.get(last).push(doc);
            }
        }
        for (const [last, batch] of groups) {
            const first = last - (last - 1) % 32;
            prefetch(batch, rowFields(selector, keys, first, last));
        }
    }
}

/**
 * Create XPath readers for a local Maven POM and reject document type declarations.
 *
 * @param {string} input Path to the POM file.
 * @returns {{input: string, cache: Map<string, string>, dependencies: Map<string, ReturnType<typeof dependencies>>,
 *     values: typeof values, rows: typeof rows, subtree: typeof subtree, coordinates?: Map<string, string>,
 *     properties?: Map<string, string>, management?: string}}
 *     A reader with document-local caches. Coordinate and plugin metadata are populated on demand.
 * @throws {Error} If the POM cannot be read or declares a document type.
 */
function pom(input) {
    input = path.resolve(input);
    const cache = new Map();
    const xml = fs.readFileSync(input);
    check(!xml.includes('<!DOCTYPE'), 'POM DTD is not supported');

    /**
     * Evaluate XPath expressions together, normalizing embedded whitespace so each result occupies one line.
     *
     * @param {string[]} expressions Expressions in the desired output order.
     * @returns {string[]} One normalized value per expression.
     */
    function values(expressions) {
        const missing = [...new Set(expressions.filter(key => !cache.has(key)))];
        if (missing.length) {
            const row = projectValues([input], missing, !cache.size)[0];
            missing.forEach((key, i) => cache.set(key, row[i]));
        }
        return expressions.map(key => cache.get(key));
    }

    /**
     * Read repeated XML elements in bounded batches to limit XPath command length.
     *
     * @param {string} selector XPath selecting the elements.
     * @param {Array<string|function(string): string>} keys Child names, an empty name for the element, or XPath builders.
     * @param {(number|string)} [count] Previously evaluated element count.
     * @returns {string[][]} Rows in document order with columns in key order.
     */
    function rows(selector, keys, count) {
        const result = [];
        count = Number(count ?? values(['count(' + selector + ')'])[0]);
        for (let first = 1; first <= count; first += 32) {
            const fields = values(rowFields(selector, keys, first, Math.min(count, first + 31)));
            for (let i = 0; i < fields.length; i += keys.length) result.push(fields.slice(i, i + keys.length));
        }
        return result;
    }

    /**
     * Preserve nested configuration, attributes and argument ordering in selected XML subtrees.
     * A missing optional section has an empty representation.
     *
     * @param {string} selector XPath selecting configuration elements.
     * @returns {string} XML without formatting-only whitespace.
     */
    function subtree(selector) {
        try {
            return run('xmllint', ['--nonet', '--noblanks', '--xpath', selector, input],
                {stdio: ['ignore', 'pipe', 'pipe'], timeout: 30000}).trim();
        } catch (error) {
            if (values(['count(' + selector + ')'])[0] === '0') return '';
            throw error;
        }
    }

    return {input, cache, values, rows, subtree, dependencies: new Map()};
}

/**
 * Inspect archived POM bytes in a private temporary directory that is removed on return.
 *
 * @param {Buffer} bytes POM contents from the archive.
 * @template T
 * @param {function(ReturnType<typeof pom>): T} inspect Read the temporary POM synchronously.
 * @returns {T} Value returned by the callback.
 */
function inspectPom(bytes, inspect) {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'release-pom-'));
    try {
        const input = path.join(dir, 'pom.xml');
        fs.writeFileSync(input, bytes, {flag: 'wx'});
        return inspect(pom(input));
    } finally {
        fs.rmSync(dir, {recursive: true, force: true});
    }
}

/**
 * Look for an explicit Maven JAR configuration before falling back to plugin management.
 * The selected module, including a shaded module, owns its final main manifest.
 */
const implementationFields = [plugins, managed].map(selector => child(
    selector + '[' + tag('artifactId') + "='maven-jar-plugin']", 'configuration', 'archive', 'manifest',
    'addDefaultImplementationEntries'));

/**
 * Resolve the inherited implementation entry policy using the already indexed local parents.
 *
 * @param {ReturnType<typeof pom>} doc Selected source POM.
 * @param {Map<string, ReturnType<typeof project>>} coordinates Checkout modules indexed by Maven coordinates.
 * @returns {boolean} Whether both implementation entries are mandatory.
 */
function implementationEntries(doc, coordinates) {
    const seen = new Set();
    while (doc) {
        check(!seen.has(doc), 'Cyclic manifest configuration');
        seen.add(doc);
        const setting = doc.values(implementationFields).find(Boolean);
        if (setting) return setting === 'true';
        doc = localParent(doc, coordinates)?.doc;
    }
    return false;
}

/**
 * Shared project attributes required for both build planning and artifact checks.
 */
const projectColumns = [
    inherited('groupId'), child(P, 'artifactId'), child(P, 'packaging'), inherited('version'), child(P, 'properties', 'bus.version'),
    child(P, 'build', 'finalName'), child(groom('normalize'), 'configuration', 'pomElements', 'buildPlugins') + "='keep'",
    'boolean(' + groom('native-image') + ')', 'count(' + shade + ')', 'count(' + direct + ')',
    child(groom('normalize'), 'configuration', 'pomElements', 'dependencies') + "='remove'",
    child(P, 'build', 'resources', 'resource', 'filtering') + "='true'",
    'boolean(' + direct + '[' + tag('type') + ' or ' + tag('classifier') + '])',
    child('(' + plugins + '|' + managed + ')' + "[" + tag('artifactId') + "='maven-source-plugin']", 'configuration', 'excludeResources')
];

/**
 * Derive the module's Maven coordinates, packaging and build role from its POM.
 *
 * @param {string} directory Module directory relative to the repository root.
 * @param {boolean} planning Read dependency coordinates for scheduling instead of artifact output settings.
 * @param {ReturnType<typeof pom>} doc Reader for additional role-specific fields.
 * @param {string[]} fields Project attributes and optional planning columns.
 * @returns {{directory: string, group: string, artifact: string, packaging: string, kind: string,
 *     doc?: ReturnType<typeof pom>, resolve?: function(): string[][], output?: function(Map<string, object>): object,
 *     dropDependencies?: boolean, finalName?: string, implementation?: boolean, shade?: boolean,
 *     filtered?: boolean, excludeResources?: boolean}}
 *     Planning returns callbacks for expanding dependencies and resolving output settings on demand.
 *     Direct inspection returns the resolved file name and packaging flags.
 */
function project(directory, planning, doc, fields) {
    const [group, artifact, pkg, revision, declared, final, keep, aggregate, shades, count, drop, filtered, typed, excludeResources] = fields;
    const packaging = pkg || 'jar';
    check(safe(group) && safe(artifact), directory + ': invalid coordinates');
    const kind = aggregate === 'true' ? 'aggregate' : packaging === 'pom' && keep === 'true' ? 'parent' : 'ordinary';
    const result = {directory, group, artifact, packaging, kind};

    /**
     * Delay role validation and edge expansion until the module is actually scheduled.
     * Discovery still indexes every coordinate to detect ambiguous local references.
     *
     * @returns {string[][]} Coordinate, version and optional type and classifier for each build edge.
     */
    function resolve() {
        check(['jar', 'pom'].includes(packaging), directory + ': unsupported packaging ' + packaging);
        check(+shades <= 1 && (aggregate !== 'true' || +shades === 1), directory + ': ambiguous or missing Shade execution');
        validateVersion({directory, revision, declared});
        if (!planning) return [];
        const edges = doc.rows(direct, typed === 'true' ? edgeFields : referenceFields, count);
        const parent = parentCoords(doc);
        if (parent[0]) edges.push(parent);
        return edges.concat(doc.rows(imports, referenceFields));
    }

    if (planning) return {
        ...result, resolve, dropDependencies: +shades === 1 && drop === 'true', doc,
        output: coordinates => ({
            ...project(directory, false, doc, fields),
            implementation: implementationEntries(doc, coordinates)
        })
    };
    resolve();
    if (excludeResources === 'true') result.excludeResources = true;
    if (filtered === 'true') {
        const resources = child(P, 'build', 'resources', 'resource') + '[' + tag('filtering') + "='true']";
        result.filtered = doc.rows(resources, ['directory']).some(([dir]) =>
            dir.replace(/^\$\{(?:project\.)?basedir\}\//, '').replace(/\/$/, '') === 'src/main/resources');
    }
    result.finalName = (final || artifact + '-' + version)
        .replaceAll('$' + '{project.artifactId}', artifact).replaceAll('$' + '{project.version}', version);
    check(safe(result.finalName), 'Invalid finalName: ' + result.finalName);
    if (+shades) result.shade = true;
    return result;
}

/**
 * Require the project revision and any declared Bus version to agree with VERSION.
 * The Maven revision placeholder is accepted until normalization.
 *
 * @param {{directory: string, revision: string, declared: string}} mod Unexpanded version declarations.
 * @throws {Error} If a declared version disagrees with the repository version.
 */
function validateVersion(mod) {
    check([mod.revision, mod.declared || version].every(v => v === version || v === '$' + '{revision}'),
        mod.directory + ': version does not match ' + version);
}

/**
 * Validate module names identically for fresh and already indexed projects.
 *
 * @param {string[]} args Module selectors.
 * @param {string[]} available Discovered project directories.
 * @returns {Set<string>} Unique directories included in the request.
 */
function selection(args, available) {
    const requested = names(args);
    check(!args.length || requested.length, 'Empty module selection');
    const selected = new Set(args.length ? requested : available);
    check(!args.length || requested.length === selected.size, 'Duplicate module selection');
    for (const directory of selected) check(available.includes(directory), 'Unknown module: ' + directory);
    return selected;
}

/**
 * Discover immediate child modules and validate the requested selection.
 * Planning reads all local POMs so unselected prerequisites can be resolved.
 *
 * @param {string[]} args Requested module arguments. An empty array selects all available modules.
 * @param {boolean} planning Whether to collect dependency information for scheduling.
 * @returns {{selected: Set<string>, projects: ReturnType<typeof project>[],
 *     coordinates: Map<string, ReturnType<typeof project>>}}
 *     Selected directories, discovered projects and the corresponding coordinate index.
 * @throws {Error} If the selection contains an unknown or duplicate module or there are no projects.
 */
function discover(args, planning) {
    resolveVersion();
    const available = fs.readdirSync(root, {withFileTypes: true})
        .filter(e => e.isDirectory() && !e.name.startsWith('.') && exists(path.join(root, e.name, 'pom.xml')))
        .map(e => e.name).sort(compare);
    const selected = selection(args, available);
    const directories = available.filter(name => planning || selected.has(name));
    check(directories.length, 'No modules found');
    const inputs = directories.map(name => {
        check(safe(name), 'Invalid module directory: ' + name);
        return path.join(root, name, 'pom.xml');
    });
    const readers = inputs.map(pom);
    const columns = [...projectColumns];
    if (planning) {
        /*
         * Cache common direct references in the header scan. Keeping the parent
         * and imports separate avoids repeating the complete XPath union per field.
         */
        columns.push(...implementationFields, ...parentFields, 'count(' + managedDeps + ')', 'count(' + imports + ')',
            ...rowFields(direct, referenceFields, 1, headerRows));
    }
    const rows = projectValues(inputs, columns, true);
    if (planning) readers.forEach((doc, i) => columns.forEach((key, j) => doc.cache.set(key, rows[i][j])));
    const projects = directories.map((name, i) => project(name, planning, readers[i], rows[i]));
    const coordinates = new Map(projects.map(m => [m.group + ':' + m.artifact, m]));
    check(coordinates.size === projects.length, 'Duplicate project coordinates');
    return {selected, projects, coordinates};
}

/**
 * Read the build outputs and Shade configuration of selected modules.
 *
 * @param {string[]} [args] Module selectors. An empty list selects all modules.
 * @param {{coordinates: Map<string, ReturnType<typeof project>>}} [model] Existing coordinate index for this command.
 * @returns {ReturnType<typeof project>[]} Module descriptions in directory order.
 */
function info(args = [], model) {
    if (!model) return discover(args, false).projects;
    const projects = [...model.coordinates.values()];
    const selected = selection(args, projects.map(mod => mod.directory));
    return projects.filter(mod => selected.has(mod.directory)).map(mod => mod.output(model.coordinates));
}

/**
 * Resolve only parents supplied by this checkout at the requested revision.
 *
 * @param {ReturnType<typeof pom>} doc Child descriptor.
 * @param {Map<string, ReturnType<typeof project>>} coordinates Local project index.
 * @returns {ReturnType<typeof project>|undefined} Matching parent or undefined for an external parent.
 */
function localParent(doc, coordinates) {
    const [group, id, v] = parentCoords(doc);
    if (v === version || v === '$' + '{revision}') return coordinates.get(group + ':' + id);
}

/**
 * Resolve project expressions against checkout properties, including inherited values.
 * Literal references avoid loading the properties table. Do not use release POM properties
 * to decide which dependencies the original project was supposed to declare.
 *
 * @param {ReturnType<typeof project>} mod Module owning the expression.
 * @param {Map<string, ReturnType<typeof project>>} coordinates Local project index.
 * @returns {Map<string,string>} Effective property values for coordinate resolution.
 */
function coordinateProperties(mod, coordinates) {
    const chain = new Set();
    for (let m = mod; m; m = localParent(sourcePom(m), coordinates)) {
        check(!chain.has(m), 'Cyclic module dependencies');
        chain.add(m);
    }
    const result = new Map();
    for (const m of [...chain].reverse())
        for (const [key, value] of projectProperties(sourcePom(m))) result.set(key, value);
    for (const [key, value] of [['groupId', mod.group], ['artifactId', mod.artifact], ['version', version]]) {
        result.set('project.' + key, value);
        result.set('pom.' + key, value);
    }
    for (const [i, value] of parentCoords(sourcePom(mod)).entries()) {
        result.set('project.parent.' + referenceFields[i], value);
        result.set('parent.' + referenceFields[i], value);
    }
    result.set('revision', version);
    return result;
}

/**
 * Include literal checkout groups and references whose group requires interpolation.
 *
 * @param {Iterable<ReturnType<typeof project>>} projects All projects discovered in the checkout.
 * @returns {string} XPath predicate shared by planning and publication.
 */
function localGroups(projects) {
    const groups = [...new Set([...projects].map(m => m.group))];
    return '[' + groups.map(group => tag('groupId') + "='" + group + "'").join(' or ') +
        " or contains(" + tag('groupId') + ",'$')]";
}

/**
 * Expand local prerequisites and emit a stable dependency order.
 * Only explicitly selected modules enter the release. Implicit prerequisites are marked for preparation.
 *
 * @param {string[]} [args] Module selectors. An empty list selects every module.
 * @param {ReturnType<typeof discover>} [model] Discovery result for the same selection.
 * @returns {Array<{directory: string, group: string, artifact: string, packaging: string, kind: string,
 *     scope: ('prepare'|'selected')}>} Steps in dependency order. Prepare steps install prerequisites locally.
 *     Only selected steps contribute files to the release.
 * @throws {Error} If local coordinates collide, versions disagree or dependencies form a cycle.
 */
function plan(args = [], {selected, projects, coordinates} = discover(args, true)) {
    const pending = new Map(), result = [], management = new Map();
    const directCount = 'count(' + direct + ')';
    let overflow = projects.map(m => m.doc).filter(doc => +doc.cache.get(directCount) > headerRows);
    const local = managedDeps + localGroups(projects);
    const hasImports = projects.some(m => +m.doc.values(['count(' + imports + ')'])[0] > 0);
    const properties = new Map();

    /**
     * Load inherited properties once when an edge uses a Maven expression.
     *
     * @param {ReturnType<typeof project>} mod Declaring project.
     * @param {string} value Coordinate or version expression.
     * @returns {string} Resolved reference field.
     */
    function expand(mod, value) {
        if (!value.includes('$')) return value;
        if (value === '${revision}' || value === '${project.version}') return version;
        if (!properties.has(mod)) properties.set(mod, coordinateProperties(mod, coordinates));
        return interpolate(value, properties.get(mod), mod.directory);
    }

    /**
     * Look up inherited local versions without resolving third-party BOMs.
     *
     * @param {ReturnType<typeof project>} mod Source project.
     * @returns {Map<string,string>} Managed local versions by group, artifact, type and classifier.
     */
    function managedVersions(mod) {
        if (management.has(mod)) {
            check(management.get(mod), 'Cyclic module dependencies');
            return management.get(mod);
        }
        management.set(mod, null);
        const parent = localParent(mod.doc, coordinates);
        const versions = new Map(parent && managedVersions(parent));
        if (+mod.doc.values(['count(' + managedDeps + ')'])[0]) {
            for (const [group, id, revision] of mod.doc.rows(imports, referenceFields)) {
                const bom = coordinates.get(expand(mod, group + ':' + id));
                if (!bom || expand(mod, revision) !== version) continue;
                for (const [key, value] of managedVersions(bom))
                    if (!versions.has(key)) versions.set(key, expand(bom, value));
            }
            /*
             * Current-version defaults are implicit unless they override an inherited
             * pin or take precedence over a later BOM import.
             */
            const selector = versions.size || hasImports ? local : local + "[not(" + tag('version') + "='${project.version}')]";
            for (const [g, a, v, t, c] of mod.doc.rows(selector, edgeFields)) {
                versions.set(expand(mod, dependencyKey(g, a, t, c)), v);
            }
        }
        management.set(mod, versions);
        return versions;
    }

    /**
     * Add a module and its transitive local dependencies to the pending graph exactly once.
     *
     * @param {ReturnType<typeof project>} m Module to schedule.
     */
    function include(m) {
        if (!m || pending.has(m)) return;
        if (overflow.length > 1 && +m.doc.cache.get(directCount) > headerRows) {
            const last = Math.min(headerRows + 32, Math.max(...overflow.map(doc => +doc.cache.get(directCount))));
            prefetch(overflow, rowFields(direct, referenceFields, headerRows + 1, last));
            overflow = [];
        }
        const dependencies = [];
        for (const [g, a, v, t, c] of m.resolve()) {
            const key = expand(m, g + ':' + a);
            const target = coordinates.get(key);
            if (!target) continue;
            const ref = v || managedVersions(m).get(expand(m, dependencyKey(g, a, t, c)));
            if (!ref || expand(m, ref) === version) dependencies.push(target);
        }
        pending.set(m, dependencies);
        dependencies.forEach(include);
    }

    projects.filter(m => selected.has(m.directory)).forEach(include);
    while (pending.size) {
        const ready = projects.filter(m => pending.has(m) && !pending.get(m).some(dep => pending.has(dep)));
        check(ready.length, 'Cyclic module dependencies');
        for (const m of ready) {
            pending.delete(m);
            const {directory, group, artifact, packaging, kind} = m;
            result.push({
                directory,
                group,
                artifact,
                packaging,
                kind,
                scope: selected.has(directory) ? 'selected' : 'prepare'
            });
        }
    }
    return result;
}

/**
 * Update all requested digests in one bounded-memory pass over an artifact.
 *
 * @param {string} file Path to the artifact.
 * @param {string[]} algorithms Digest algorithm names.
 * @returns {Object.<string,string>} Hexadecimal digests keyed by algorithm.
 */
function checksums(file, algorithms) {
    const digests = algorithms.map(algorithm => crypto.createHash(algorithm));
    const buffer = Buffer.allocUnsafe(Math.max(1, Math.min(256 * 1024, fs.statSync(file).size)));
    const fd = fs.openSync(file, 'r');
    try {
        let length;
        while ((length = fs.readSync(fd, buffer)) > 0) {
            const part = buffer.subarray(0, length);
            for (const digest of digests) digest.update(part);
        }
        return Object.fromEntries(algorithms.map((name, i) => [name, digests[i].digest('hex')]));
    } finally {
        fs.closeSync(fd);
    }
}

/**
 * Compute the SHA-256 digest of an artifact without loading the full file into memory.
 *
 * @param {string} file Path to the artifact.
 * @returns {string} Hexadecimal digest.
 */
const fileDigest = file => checksums(file, ['sha256']).sha256;

/**
 * Compute a SHA-256 digest for content already in memory.
 *
 * @param {Buffer} bytes File or archive entry contents.
 * @returns {string} Hexadecimal digest.
 */
const hash = bytes => crypto.hash('sha256', bytes);

/**
 * Child process environment with stable archive listings and inherited release credentials removed.
 */
const environment = {...process.env, LC_ALL: 'C', UNZIP: '', UNZIPOPT: '', ZIPINFO: '', ZIPINFOOPT: ''};
delete environment.GH_TOKEN;
delete environment.MAVEN_GPG_PASSPHRASE;
delete environment.MAVEN_CENTRAL_TOKEN_USERNAME;
delete environment.MAVEN_CENTRAL_TOKEN_PASSWORD;

/**
 * Read only the standard, single-disk ZIP directory. ZIP64, comments, legacy
 * encodings and extended names use the tool-based reader. Decompression, local
 * header validation and the independent stream CRC check remain mandatory.
 *
 * @param {string} file Absolute path to an archive.
 * @returns {?Array<{name: string, size: number, crc: number}>} Raw records, or null to request portable listing.
 */
function directoryEntries(file) {
    const fd = fs.openSync(file, 'r');
    try {
        const length = fs.fstatSync(fd).size;
        const end = Buffer.alloc(22);
        if (length < 22 || fs.readSync(fd, end, 0, 22, length - 22) !== 22 ||
            end.readUInt32LE() !== 0x06054b50 || end.readUInt32LE(4) || end.readUInt16LE(20)) return null;
        const count = end.readUInt16LE(10), size = end.readUInt32LE(12), start = end.readUInt32LE(16);
        if (!count || count === 65535 || end.readUInt16LE(8) !== count ||
            size > 64 * 1024 * 1024 || start + size !== length - 22) return null;
        const bytes = Buffer.allocUnsafe(size);
        if (fs.readSync(fd, bytes, 0, size, start) !== size) return null;
        const entries = [];
        let at = 0;
        while (at < size) {
            if (at + 46 > size || bytes.readUInt32LE(at) !== 0x02014b50) return null;
            const stop = at + 46 + bytes.readUInt16LE(at + 28), extra = stop + bytes.readUInt16LE(at + 30);
            if (extra > size || bytes.readUInt16LE(at + 34) || bytes.readUInt32LE(at + 42) >= start) return null;
            for (let field = stop; field < extra;) {
                if (field + 4 > extra || [1, 0x7075].includes(bytes.readUInt16LE(field))) return null;
                field += 4 + bytes.readUInt16LE(field + 2);
                if (field > extra) return null;
            }
            const name = bytes.toString('latin1', at + 46, stop);
            if (/[^\x20-\x7e]/.test(name)) return null;
            check((bytes.readUInt16LE(at + 40) & 0xf000) !== 0xa000, 'Symbolic link in ' + file);
            entries.push({name, size: bytes.readUInt32LE(at + 24), crc: bytes.readUInt32LE(at + 16)});
            at = extra + bytes.readUInt16LE(at + 32);
        }
        return at === size && entries.length === count ? entries : null;
    } finally {
        fs.closeSync(fd);
    }
}

/**
 * Cross-check ZIP entry names, modes, lengths and checksums before extracting any data.
 *
 * @param {string} file ZIP or JAR path.
 * @returns {Promise<Array<{name: string, size: number, crc: number}>>} Raw records in central directory order.
 * @throws {Error} If the two listings disagree or a symbolic link is present.
 */
async function listedEntries(file) {
    /**
     * Read a ZIP directory listing using the fixed archive tool environment.
     *
     * @param {string[]} opt Listing options for unzip.
     * @returns {Promise<string>} Raw listing for the current archive.
     */
    const listing = async opt => (await execFileAsync('unzip', [...opt, file],
        {env: environment, maxBuffer: 64 * 1024 * 1024})).stdout;
    const [modes, verbose] = await Promise.all([listing(['-Z', '-l']), listing(['-v'])]);
    check(!/^l[rwx-]/m.test(modes), 'Symbolic link in ' + file);
    const records = verbose.split('\n').map(line =>
        /^\s*(\d+)\s+\S+\s+\d+\s+-?\d+%\s+\S+\s+\S+\s+([\da-f]{8})(\s+)/i.exec(line)).filter(Boolean);
    /*
     * Use the mode listing only when both tools agree on each complete name, including
     * leading spaces. Fall back to the names-only format for other Info-ZIP layouts.
     */
    const listed = modes.split('\n');
    const names = listed.length === records.length + 4 && records.every((row, i) => {
        const name = row.input.slice(row[0].length);
        const mode = listed[i + 2];
        return row[3] === '  ' && name && mode.endsWith(name) && /\d\d:\d\d $/.test(mode.slice(0, -name.length));
    }) ? records.map(row => row.input.slice(row[0].length)) : (await listing(['-Z1'])).replace(/\n$/, '').split('\n');
    check(names.length === records.length, 'Inconsistent ZIP inventory: ' + file);
    return names.map((name, i) => ({name, size: Number(records[i][1]), crc: parseInt(records[i][2], 16)}));
}

/**
 * Apply the same path, size and uniqueness checks to both directory readers.
 *
 * @param {string} file Archive to inspect.
 * @returns {Promise<Array<{name: string, dir: boolean, size: number, crc: number}>>}
 *     Unique validated paths with directory flags, uncompressed sizes and CRC-32 values in archive order.
 */
async function inventory(file) {
    const entries = directoryEntries(file) ?? await listedEntries(file);
    const seen = new Set();
    return entries.map(({name, size, crc}) => {
        const dir = name.endsWith('/');
        const key = dir ? name.slice(0, -1) : name;
        check(!/^[a-z]:/i.test(name) && !/[\\\x00-\x1f\x7f]/.test(name) &&
            key.split('/').every(v => v && v !== '.' && v !== '..'), 'Invalid ZIP entry ' + name);
        check(!seen.has(key), 'duplicate ZIP entry ' + name);
        seen.add(key);
        check(Number.isSafeInteger(size) && (!dir || size === 0), 'Invalid ZIP length: ' + name);
        return {name, dir, size, crc};
    });
}

/**
 * Stream archive entries in directory order and validate every length and CRC.
 * The consumer receives the name, SHA-256 digest, retained contents or null, and uncompressed byte count.
 *
 * @param {string} file ZIP or JAR path.
 * @param {function(string, string, (Buffer|null), number): void} accept
 *     Receive the name, SHA-256, retained bytes or null, and full uncompressed size of each file.
 * @param {function(string): (boolean|number)} [retain] Select all bytes, a prefix length or no bytes by file name.
 *        Length, CRC and digest checks always cover the entire entry.
 * @param {string} [prefix] Extract only matching files during staging while testing the entire ZIP.
 * @returns {Promise<void>} Resolves after the entire archive has been consumed and validated.
 * @throws {Error} If an entry fails validation or the archive stream ends prematurely.
 */
async function readArchive(file, accept, retain = () => false, prefix) {
    file = path.resolve(file);
    const all = await inventory(file);
    const records = prefix ? all.filter(item => !item.dir && item.name.startsWith(prefix)) : all;
    const integrity = execFileAsync('unzip', ['-tqq', file], {env: environment, maxBuffer: 64 * 1024 * 1024})
        .then(() => null, error => error);
    if (!records.length || prefix && records.some(item => /[*?\[\]]/.test(item.name))) {
        const invalid = await integrity;
        if (invalid) throw invalid;
        if (!records.length) return;
        return readArchive(file, (name, digest, data, size) => {
            if (name.startsWith(prefix)) accept(name, digest, data, size);
        }, retain);
    }
    const child = spawn('bsdtar', ['-xOf', file, ...(prefix ? records.map(item => item.name) : [])], {
        env: environment,
        stdio: ['ignore', 'pipe', 'inherit']
    });
    const done = new Promise(resolve => {
        child.once('error', resolve);
        child.once('close', resolve);
    });
    let index = 0, offset = 0, crc = 0, chunks = [], digest, limit, complete;

    /**
     * Validate and deliver each complete entry, including any consecutive zero-length entries.
     */
    function finish() {
        while (index < records.length && records[index].size === offset) {
            const item = records[index++];
            check(item.crc === crc, 'CRC mismatch: ' + item.name);
            if (!item.dir) {
                const keep = limit ?? retain(item.name);
                accept(item.name, complete ?? (digest ? digest.digest('hex') : hash(Buffer.alloc(0))),
                    !keep ? null : chunks.length === 1 && keep !== true ? chunks[0] : Buffer.concat(chunks), item.size);
            }
            limit = undefined;
            offset = 0;
            crc = 0;
            chunks = [];
            digest = complete = null;
        }
    }

    try {
        finish();
        for await (const block of child.stdout) {
            let at = 0;
            while (at < block.length) {
                const item = records[index];
                check(item, 'Unexpected data after ZIP entries: ' + file);
                const part = block.subarray(at, at + item.size - offset);
                crc = crc32(part, crc);
                if (!offset && part.length === item.size) complete = hash(part);
                else {
                    digest ??= crypto.createHash('sha256');
                    digest.update(part);
                }
                limit ??= retain(item.name);
                if (limit === true) chunks.push(part);
                else if (offset < limit) chunks.push(part.subarray(0, limit - offset));
                offset += part.length;
                at += part.length;
                finish();
            }
        }
        check(await done === 0 && index === records.length, 'Invalid or truncated ZIP: ' + file);
    } finally {
        if (child.exitCode === null) child.kill();
        await done;
        const invalid = await integrity;
        if (invalid) throw invalid;
    }
}

/**
 * Read the project coordinates, allowing the group and version to come from the parent.
 *
 * @param {ReturnType<typeof pom>} doc POM reader.
 * @returns {string[]} Group ID, artifact ID and version in that order.
 */
const coords = doc => doc.values([inherited('groupId'), child(P, 'artifactId'), inherited('version')]);

/**
 * Build the versioned Maven repository path before adding a classifier or file extension.
 *
 * @param {string} group Maven group ID.
 * @param {string} id Artifact ID.
 * @param {string} v Release version.
 * @returns {string} Relative archive path prefix.
 */
const prefixOf = (group, id, v) => [group.replaceAll('.', '/'), id, v, id + '-' + v].join('/');

/**
 * Read the coordinates declared in the POM's parent element.
 *
 * @param {ReturnType<typeof pom>} doc POM reader.
 * @returns {string[]} Parent group ID, artifact ID and version.
 */
const parentCoords = doc => doc.values(parentFields);

/**
 * Compare active or managed plugin behavior across Maven model serialization. Groom may omit the
 * default plugin group and reorder configuration relative to executions. Preserve execution
 * order, goals, inherited flags, dependency declarations and the owner of each configuration.
 *
 * @param {ReturnType<typeof pom>} doc POM reader.
 * @param {string} [selector] Managed plugins by default, or active plugins for local parent checks.
 * @returns {string} Normalized plugin model including structured configuration.
 */
function pluginModel(doc, selector = managed) {
    if (doc.values(['count(' + selector + ')'])[0] === '0') return '';
    const models = doc.pluginModels ??= new Map();
    if (models.has(selector)) return models.get(selector);
    const executions = child(selector, 'executions', 'execution');
    const plugins = doc.rows(selector, ['groupId', 'artifactId', 'version', 'inherited', 'extensions',
        node => 'count(' + child(node, 'executions', 'execution') + ')',
        node => 'count(' + child(node, 'configuration') + ')',
        node => 'count(' + child(node, 'dependencies') + ')']);
    for (const plugin of plugins) plugin[0] ||= 'org.apache.maven.plugins';
    const bindings = doc.rows(executions, ['id', 'phase', 'inherited',
        node => 'count(' + child(node, 'goals') + ')', node => 'count(' + child(node, 'configuration') + ')']);
    const sections = [child(selector, 'configuration'), child(selector, 'dependencies'),
        child(executions, 'goals'), child(executions, 'configuration')];
    const counts = doc.values(sections.map(selector => 'count(' + selector + ')'));
    const model = JSON.stringify([plugins, bindings,
        ...sections.map((selector, i) => +counts[i] ? doc.subtree(selector) : '')])
        .replaceAll('$' + '{revision}', version).replaceAll('$' + '{project.version}', version);
    models.set(selector, model);
    return model;
}

/**
 * Read the Maven packaging type with its default value.
 *
 * @param {ReturnType<typeof pom>} doc POM reader.
 * @returns {string} Declared packaging or jar when omitted.
 */
const packaging = doc => doc.values([child(P, 'packaging')])[0] || 'jar';

/**
 * Preserve the validated release POM before the source parent is reinstalled for local builds.
 *
 * @param {string} v Expected release version.
 * @param {string} bundle Normalized POM or module ZIP containing that POM.
 * @param {string} source Original parent POM path.
 * @param {string} output Destination for the validated release POM.
 * @returns {Promise<void>} Resolves once the release POM has been written.
 * @throws {Error} If the POM is missing, contains unresolved revision placeholders or violates parent constraints.
 */
async function verifyParent(v, bundle, source, output) {
    resolveVersion('release', v);
    const original = pom(source);
    const [group, id] = coords(original);
    const entry = prefixOf(group, id, v) + '.pom';
    let bytes;
    if (bundle.endsWith('.pom')) bytes = fs.readFileSync(bundle);
    else await readArchive(bundle, (name, _, content) => {
        if (name.endsWith('.pom')) {
            check(name === entry, 'Unexpected POM: ' + name);
            bytes = content;
        }
    }, name => name === entry);
    check(bytes && !/\$\{(revision|sha1|changelist)\}/.test(bytes.toString('utf8')),
        'Missing or unresolved bundled parent POM');
    inspectPom(bytes, doc => validateParent(doc, original, group, id, v));
    fs.writeFileSync(output, bytes);
    console.log('parent bundle POM verification passed');
}

/**
 * Verify that normalization removed active build plugins and retained managed plugin coordinates.
 *
 * @param {ReturnType<typeof pom>} doc Normalized release POM reader.
 * @param {ReturnType<typeof pom>} original Source parent POM reader.
 * @param {string} group Expected group ID.
 * @param {string} id Expected artifact ID.
 * @param {string} v Expected release version.
 * @throws {Error} If coordinates, packaging, ancestry or plugin declarations violate the release contract.
 */
function validateParent(doc, original, group, id, v) {
    check(doc.values([child(P, 'modelVersion')])[0] === '4.0.0', 'Expected Maven modelVersion 4.0.0');
    const normalized = {
        coordinates: coords(doc), packaging: packaging(doc), parent: parentCoords(doc),
        active: Number(doc.values(['count(' + plugins + ')'])[0]), managed: pluginModel(doc)
    };
    const parent = parentCoords(original).map(s => s === '$' + '{revision}' ? v : s);
    check(normalized.coordinates.join(':') === [group, id, v].join(':') && normalized.packaging === 'pom' &&
        normalized.parent.join(':') === parent.join(':'), 'Unexpected parent coordinates or packaging');

    /**
     * Count active build plugins separately from entries in plugin management.
     *
     * @param {ReturnType<typeof pom>} doc POM reader.
     * @returns {number} Number of plugins directly under the build element.
     */
    const active = doc => Number(doc.values(['count(' + plugins + ')'])[0]);
    check(active(original) > 0 && normalized.active === 0, 'Invalid parent build plugins');
    check(pluginModel(original) === normalized.managed, 'Managed plugins changed');
}

/**
 * List the required unsigned files for a module according to its Maven packaging.
 *
 * @param {{group: string, artifact: string, packaging: string, revision?: string}} mod
 *     Maven coordinates and packaging, optionally pinned to a different revision.
 * @returns {string[]} Repository-relative POM and applicable JAR paths.
 */
function artifacts(mod) {
    const prefix = prefixOf(mod.group, mod.artifact, mod.revision || version);
    const suffixes = mod.packaging === 'pom' ? ['.pom'] : ['.pom', '.jar', '-sources.jar', '-javadoc.jar'];
    return suffixes.map(suffix => prefix + suffix);
}

/**
 * Create a ZIP and verify every entry against the expected digests before accepting the archive.
 * Normalize only the private staging copies. Stable entry order, permissions and the earliest
 * ZIP timestamp keep the receipt digest reproducible when the same artifacts are repackaged.
 *
 * @param {string} tree Root directory of the staged files.
 * @param {string} archive New ZIP path.
 * @param {Map<string,string>} expected Expected paths and SHA-256 digests. Matching entries are removed during
 *      verification.
 * @returns {Promise<void>} Resolves after all expected entries have been matched.
 */
async function writeArchive(tree, archive, expected) {
    check(!fs.existsSync(archive), 'Release archive already exists');
    const epoch = Date.UTC(1980, 0, 1) / 1000;
    const names = [];
    for (const entry of fs.readdirSync(tree, {recursive: true, withFileTypes: true})) {
        if (entry.isDirectory()) continue;
        const file = path.join(entry.parentPath, entry.name);
        const name = path.relative(tree, file);
        check(entry.isFile() && expected.has(name), 'Unexpected staged release file ' + name);
        fs.chmodSync(file, 0o644);
        fs.utimesSync(file, epoch, epoch);
        names.push(name);
    }
    check(names.length === expected.size, 'Incomplete release staging tree');
    run('zip', ['-q', '-0', '-X', '-D', archive, '-@'], {
        cwd: tree, env: {...process.env, TZ: 'UTC'}, input: names.sort(compare).join('\n') + '\n'
    });
    await readArchive(archive, (name, digest) => {
        check(expected.get(name) === digest, 'Unexpected or changed bundle entry ' + name);
        expected.delete(name);
    });
    check(!expected.size, 'Incomplete release archive');
}

/**
 * Materialize the release inputs into a private directory. POMs are copied
 * before starting validation. JARs are copied only after all checks pass.
 *
 * @param {ReturnType<typeof info>} projects Selected build outputs.
 * @param {string} work Directory containing any preserved parent POMs.
 * @param {string} tree Private repository tree.
 * @returns {Map<string,string>} Repository paths mapped to source files.
 */
function stagePoms(projects, work, tree) {
    const inputs = new Map();
    for (const mod of projects) {
        const target = path.join(root, mod.directory, 'target');
        const prefix = prefixOf(mod.group, mod.artifact, version);
        for (const name of artifacts(mod)) {
            const suffix = name.slice(prefix.length);
            const file = suffix === '.pom'
                ? (mod.kind === 'parent' ? path.join(work, mod.directory + '.pom') : path.join(target, path.basename(name)))
                : path.join(target, mod.finalName + suffix);
            inputs.set(name, file);
            if (suffix !== '.pom') continue;
            const destination = path.join(tree, name);
            fs.mkdirSync(path.dirname(destination), {recursive: true});
            fs.copyFileSync(file, destination, fs.constants.COPYFILE_EXCL);
        }
    }
    return inputs;
}

/**
 * Execute POM validation in a single private Node process. Its input contains
 * only module descriptors, never XPath readers or cached Maven models. The
 * parent waits for process exit even when the artifact verifier fails first.
 *
 * @param {ReturnType<typeof releaseIndex>} release Selected coordinates and dependencies.
 * @param {string|null} tree Staged repository tree, or null for an install-only verification.
 * @param {AbortSignal} signal Cancellation shared with the artifact verifier.
 * @returns {Promise<void>} Resolves only on explicitly acknowledged success.
 */
function checkPoms(release, tree, signal) {
    const env = verificationEnv(tree ? path.dirname(tree) : os.tmpdir());
    const child = fork(__filename, ['--check-poms'], {
        env, execArgv: [], detached: process.platform !== 'win32', stdio: ['ignore', 'ignore', 'inherit', 'ipc']
    });
    return new Promise((resolve, reject) => {
        let reply, failure;

        /**
         * Stop the worker and its Maven or XML subprocess on POSIX systems.
         * An already exited worker can still have a pending close event.
         */
        function stop() {
            if (!child.pid || child.exitCode !== null || child.signalCode !== null) return;
            try {
                if (process.platform === 'win32') child.kill();
                else process.kill(-child.pid, 'SIGTERM');
            } catch (error) {
                if (error.code !== 'ESRCH') failure = error;
            }
        }

        signal.addEventListener('abort', stop, {once: true});
        child.once('message', message => {
            reply = message;
        });
        child.once('error', error => {
            failure = error;
        });
        child.once('close', (code, reason) => {
            signal.removeEventListener('abort', stop);
            if (signal.aborted) reject(signal.reason);
            else if (failure) reject(failure);
            else if (code === 0 && reply?.ok === true) resolve();
            else reject(Error(reply?.error || 'POM verification did not complete (exit: ' + (reason || code) + ')'));
        });
        const modules = [...release.coordinates.values()].map(({doc, resolve, output, ...mod}) => mod);
        child.send({version, tree, targets: release.targets, modules, installed: release.installed}, error => {
            if (error) {
                failure = error;
                stop();
            }
        });
    });
}

/**
 * Build a release tree with the same module discovery result used to check
 * installed artifacts. The worker and the artifact verifier must both finish
 * before any archive is produced. Compare the staged POMs against the SHA-256
 * values collected independently by the artifact verifier and verify all entries
 * again inside the ZIP before making it visible to the caller.
 *
 * @param {ReturnType<typeof info>} projects Selected modules with their build output names.
 * @param {string} work Working directory for the archive and preserved parent POMs.
 * @param {Map<string,string>} payload Verified file paths and their SHA-256 digests.
 * @param {ReturnType<typeof releaseIndex>} [release] Shared release plan for the build command.
 * @param {function(AbortSignal): Promise<void>} [verify] Collect installed artifact digests while checking POMs.
 * @returns {Promise<string>} SHA-256 digest of the completed unsigned ZIP.
 */
async function pack(projects, work, payload, release = releasePlan(projects.map(mod => mod.directory)), verify) {
    const archive = path.join(work, 'unsigned.zip');
    check(!fs.existsSync(archive), 'Release archive already exists');
    const temp = fs.mkdtempSync(path.join(work, 'unsigned-'));
    const tree = path.join(temp, 'tree'), staged = path.join(temp, 'unsigned.zip');
    const controller = new AbortController();
    const signals = ['SIGINT', 'SIGTERM', 'SIGHUP'];

    /**
     * Cancel both checks and let the owner remove the private staging directory.
     *
     * @param {string} signal Signal raised by the caller.
     * @returns {void} Cancellation is signaled through the shared controller.
     */
    const interrupt = signal => controller.abort(Error('Release interrupted by ' + signal));
    for (const signal of signals) process.on(signal, interrupt);
    try {
        const inputs = stagePoms(projects, work, tree);
        const expected = new Map();
        for (const [name, file] of inputs)
            if (name.endsWith('.pom')) expected.set(name, fileDigest(path.join(tree, name)));
        if (verify) {
            const {signal} = controller;
            const tasks = [checkPoms(release, tree, signal), Promise.resolve().then(() => verify(signal))];
            try {
                await Promise.all(tasks);
                signal.throwIfAborted();
            } catch (error) {
                controller.abort(error);
                await Promise.allSettled(tasks);
                throw error;
            }
        } else {
            validatePoms(release, tree);
        }
        for (const [name, file] of inputs) {
            const digest = payload.get(file);
            check(digest, 'Missing verified digest for ' + name);
            if (name.endsWith('.pom')) check(expected.get(name) === digest, 'Changed release POM ' + name);
            else fs.copyFileSync(file, path.join(tree, name), fs.constants.COPYFILE_EXCL);
            expected.set(name, digest);
        }
        await writeArchive(tree, staged, expected);
        controller.signal.throwIfAborted();
        const digest = fileDigest(staged);
        fs.linkSync(staged, archive);
        return digest;
    } finally {
        for (const signal of signals) process.off(signal, interrupt);
        fs.rmSync(temp, {recursive: true, force: true});
    }
}

/**
 * Generate all four checksum formats for new releases. Legacy signed bundles must include
 * MD5 and SHA-1 and are also checked against any supplied SHA-256 and SHA-512 digests.
 */
const hashes = ['md5', 'sha1', 'sha256', 'sha512'];

/**
 * Resolve the release targets and index all local coordinates for dependency validation.
 *
 * @param {string[]} args Module arguments passed to the release command.
 * @param {Map<string, ReturnType<typeof project>>} [coordinates] Local projects indexed by coordinate.
 * @returns {ReturnType<typeof releaseIndex>} Targets and file owners indexed for this release.
 */
function releasePlan(args, coordinates) {
    resolveVersion('release');
    const projects = coordinates && [...coordinates.values()];
    const model = projects ? {projects, coordinates, selected: selection(args, projects.map(m => m.directory))} :
        discover(args, true);
    const modules = plan(args, model);
    const targets = modules.filter(m => m.scope === 'selected');
    return releaseIndex(targets, model.coordinates);
}

/**
 * Index module paths and local references identically for assembly and the
 * isolated POM verifier. No module discovery or dependency sorting occurs here.
 *
 * @param {ReturnType<typeof plan>} targets Selected modules in dependency order.
 * @param {Map<string, ReturnType<typeof project>>} coordinates All local coordinates.
 * @returns {{targets: ReturnType<typeof plan>, coordinates: Map<string, ReturnType<typeof project>>,
 *     selected: Set<string>, files: Map<string, ReturnType<typeof project>>, localRefs: string,
 *     models: Map<object, ReturnType<typeof sourceModel>>, effective: Map<object, Map<string, string>>,
 *     verifiedBuild: boolean, installed?: {repository: string, directories: string[]}}}
 *     File owners and selected modules share one coordinate index with unpublished local prerequisites.
 *     Source models and effective versions are cached for this command only.
 */
function releaseIndex(targets, coordinates) {
    const selected = new Set(targets.map(mod => mod.directory));
    const local = localGroups(coordinates.values());
    const localRefs = direct + local + '|' + managedDeps + local;
    const files = new Map(targets.flatMap(mod => artifacts(mod).map(name =>
        [name, coordinates.get(mod.group + ':' + mod.artifact)])));
    return {
        targets,
        coordinates,
        selected,
        files,
        localRefs,
        models: new Map(),
        effective: new Map(),
        verifiedBuild: false
    };
}

/**
 * Maven manages versions separately for each type and classifier.
 *
 * @param {string} group Maven group ID.
 * @param {string} id Artifact ID.
 * @param {string} [type] Dependency type, defaulting to jar.
 * @param {string} [classifier] Optional attached artifact classifier.
 * @returns {string} Identity shared by build planning and publication checks.
 */
const dependencyKey = (group, id, type, classifier) => [group, id, type || 'jar', classifier || ''].join(':');

/**
 * Read Maven dependency identities and version expressions in one XPath batch.
 * Apply Maven defaults before comparing contracts, retaining type and classifier
 * as part of the identity even if two artifacts share the same group and name.
 *
 * @param {ReturnType<typeof pom>} doc Source or publication POM.
 * @param {string} selector Direct or managed dependencies.
 * @returns {{contracts:string[],versions:Map<string,string>}} Normalized contracts and declared versions.
 */
function dependencies(doc, selector) {
    if (doc.dependencies.has(selector)) return doc.dependencies.get(selector);
    const versions = new Map(), contracts = [], imports = [];
    for (const [g, a, t, c, v, s, o] of doc.rows(selector, dependencyFields)) {
        const raw = dependencyKey(g, a, t, c);
        const key = doc.coordinates ? interpolate(raw, doc.coordinates, raw) : raw;
        check(!versions.has(key), 'Duplicate dependency ' + key);
        versions.set(key, v);
        const contract = [key, s || 'compile', o || 'false'].join(':');
        if (selector === managedDeps && s === 'import') imports.push(contract);
        else contracts.push(contract);
    }
    /*
     * Direct dependency order breaks ties in Maven mediation. Imported BOMs have their
     * own precedence order. Ordinary management entries are keyed by coordinate.
     */
    if (selector === managedDeps) {
        contracts.sort(compare);
        contracts.push(...imports);
    }
    const result = {versions, contracts};
    doc.dependencies.set(selector, result);
    return result;
}

/**
 * Read project properties by their namespace-independent names.
 *
 * @param {ReturnType<typeof pom>} doc Source or publication POM.
 * @returns {Map<string,string>} Property expressions before interpolation.
 */
function projectProperties(doc) {
    if (!doc.properties) {
        const rows = doc.rows(propertiesPath, propertyFields);
        doc.properties = new Map(rows);
        check(doc.properties.size === rows.length, 'Duplicate POM properties');
    }
    return doc.properties;
}

/**
 * Retain explicit exclusions even when Groom adds exclusions inherited from a BOM.
 *
 * @param {ReturnType<typeof pom>} doc POM reader.
 * @returns {Set<string>} Exclusions keyed by the owning dependency.
 */
function exclusions(doc) {
    return new Set(doc.rows(exclusionPath, exclusionFields)
        .map(([owner, g, a, t, c, x, y]) => {
            const raw = [owner, dependencyKey(g, a, t, c), x, y].join(':');
            return doc.coordinates ? interpolate(raw, doc.coordinates, raw) : raw;
        }));
}

/**
 * Open each selected source or inherited parent once in the verifier process.
 *
 * @param {ReturnType<typeof project>} mod Local Maven module.
 * @returns {ReturnType<typeof pom>} Reader shared by the source model and release checks.
 */
function sourcePom(mod) {
    return mod.doc ??= pom(path.join(root, mod.directory, 'pom.xml'));
}

/**
 * Resolve managed versions from the source parent chain, never from a submitted POM.
 * Cache each parent for this invocation. Only dependencies supplied by a third-party
 * parent require Maven's effective model. Build the model from the checkout in a
 * private directory without running any build phases or passing signing credentials.
 *
 * @param {ReturnType<typeof project>} mod Source module.
 * @param {ReturnType<typeof releaseIndex>} release Module and parent index.
 * @returns {{properties: Map<string, string>, versions: Map<string, string>,
 *     managedExclusions: Map<string, string[]>, top: ReturnType<typeof project>}}
 *     Expanded properties, managed versions and exclusions, and the top local parent.
 */
function sourceModel(mod, release) {
    if (release.models.has(mod)) return release.models.get(mod);
    const doc = sourcePom(mod);
    const local = localParent(doc, release.coordinates);
    const inherited = local && sourceModel(local, release);
    const properties = coordinateProperties(mod, release.coordinates);
    doc.coordinates = properties;
    const versions = new Map(inherited?.versions);
    for (const [key, value] of dependencies(doc, managedDeps).versions) versions.set(key, value);
    const managedExclusions = new Map(inherited?.managedExclusions);
    for (const item of exclusions(doc)) {
        if (!item.startsWith('dependencyManagement:')) continue;
        const [, g, a, t, c, x, y] = item.split(':');
        const key = dependencyKey(g, a, t, c);
        managedExclusions.set(key, [...(managedExclusions.get(key) || []), [x, y].join(':')]);
    }
    const result = {properties, versions, managedExclusions, top: inherited?.top || mod};
    release.models.set(mod, result);
    return result;
}

/**
 * Isolate verification tools from signing credentials. Short Maven queries use the
 * first compilation tier unless the caller or project already selects a JVM policy.
 * Keep the build, signing and deployment environments unchanged.
 *
 * @param {string} temp Private temporary directory for this operation.
 * @returns {NodeJS.ProcessEnv} Environment for a child process that never signs or publishes.
 */
function verificationEnv(temp) {
    const env = {...process.env, GNUPGHOME: temp, TMPDIR: temp, TMP: temp, TEMP: temp};
    delete env.GH_TOKEN;
    delete env.MAVEN_GPG_PASSPHRASE;
    delete env.MAVEN_CENTRAL_TOKEN_USERNAME;
    delete env.MAVEN_CENTRAL_TOKEN_PASSWORD;
    const config = path.join(root, '.mvn', 'jvm.config');
    const options = [env.MAVEN_OPTS, env.JAVA_TOOL_OPTIONS, env.JDK_JAVA_OPTIONS, env._JAVA_OPTIONS,
        fs.existsSync(config) ? fs.readFileSync(config, 'utf8') : ''];
    const policy = /-XX:(?:[+-]?(?:TieredCompilation|UseCompiler)|TieredStopAtLevel=|CICompilerCount=)|-X(?:int|comp|mixed)\b/;
    if (!options.some(value => value && policy.test(value)))
        env.MAVEN_OPTS = (env.MAVEN_OPTS ? env.MAVEN_OPTS + ' ' : '') + '-XX:TieredStopAtLevel=1';
    return env;
}

/**
 * Resolve an external parent or import once per root, without loading a submitted POM.
 *
 * @param {ReturnType<typeof project>} top Local root of the parent chain.
 * @param {ReturnType<typeof releaseIndex>} release Current verification context.
 * @returns {Map<string,string>} Effective versions inherited from Maven.
 */
function inheritedVersions(top, release) {
    if (release.effective.has(top)) return release.effective.get(top);
    const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'effective-'));
    try {
        const output = path.join(temp, 'effective.xml');
        const env = verificationEnv(temp);
        const options = process.env.MAVEN_REPO_LOCAL ? ['-Dmaven.repo.local=' + process.env.MAVEN_REPO_LOCAL] : [];
        run('mvn', ['-B', '-ntp', '-N', '-f', path.join(root, top.directory, 'pom.xml'), ...options,
            '-Drevision=' + version, 'org.apache.maven.plugins:maven-help-plugin:3.5.2:effective-pom',
            '-Doutput=' + output], {env, timeout: 180000, stdio: ['ignore', 'pipe', 'pipe']});
        /*
         * Filter the external BOM once. Re-evaluating every row by position in a
         * large effective model would make XPath work grow quadratically.
         */
        const requested = new Set();
        for (const mod of new Set(release.files.values())) {
            if (mod.dropDependencies) continue;
            const model = sourceModel(mod, release);
            if (model.top !== top) continue;
            for (const [key, declared] of dependencies(mod.doc, direct).versions) {
                if (declared || model.versions.has(key)) continue;
                const [group, artifact] = key.split(':');
                check(safe(group) && safe(artifact), 'Invalid dependency coordinates ' + key);
                requested.add(group + ':' + artifact);
            }
        }
        const selector = managedDeps + "[contains('|" + [...requested].join('|') +
            "|',concat('|'," + tag('groupId') + ",':'," + tag('artifactId') + ",'|'))]";
        const subset = path.join(temp, 'dependencies.xml');
        fs.writeFileSync(subset, '<dependencies>' + pom(output).subtree(selector) + '</dependencies>');
        const versions = dependencies(pom(subset), '/*/' + tag('dependency')).versions;
        release.effective.set(top, versions);
        return versions;
    } finally {
        fs.rmSync(temp, {recursive: true, force: true});
    }
}

/**
 * Resolve nested property references while rejecting cycles and unresolved placeholders.
 *
 * @param {string} expected Version expression from a source POM.
 * @param {Map<string,string>} properties Properties inherited by the source project.
 * @param {string} key Property or dependency key for diagnostics.
 * @returns {string} Expanded value.
 */
function interpolate(expected, properties, key) {
    const seen = new Set();
    while (expected?.includes('$' + '{')) {
        check(!seen.has(expected) && seen.size < 32, 'Cyclic version property for ' + key);
        seen.add(expected);
        expected = expected.replace(/\$\{([^}]+)\}/g, (_, name) => {
            check(properties.has(name), 'Unknown version property ' + name);
            return properties.get(name);
        });
    }
    return expected;
}

/**
 * Compare direct dependency versions with the checkout, including managed optional
 * dependencies. The isolated publishing job reuses the build's verified archive
 * digest for inherited external versions and never starts Maven with the release key.
 *
 * @param {Map<string,string>} original Source dependency versions.
 * @param {Map<string,string>} published Normalized dependency versions.
 * @param {ReturnType<typeof project>} mod Source module.
 * @param {ReturnType<typeof releaseIndex>} release Verification context.
 */
function validateVersions(original, published, mod, release) {
    const {properties, versions, top} = sourceModel(mod, release);
    for (const [key, value] of published) {
        check(value && !value.includes('$' + '{'), 'Missing or unresolved version for ' + key);
        let expected = original.get(key) || versions.get(key);
        if (!expected) {
            if (release.verifiedBuild) continue;
            expected = inheritedVersions(top, release).get(key);
        }
        expected = interpolate(expected, properties, key);
        check(expected === value, 'Unexpected dependency version for ' + key + ' expected ' + expected + ', got ' + value);
    }
}

/**
 * Groom selects a different normalization execution for JARs and POM projects.
 * Read all removal directives together. A partial child execution may inherit the mode
 * from its parent while overriding just one element.
 */
const directives = child(groom('normalize'), 'configuration', 'pomElements') + '/*';

/**
 * Read the element name, requested action and enclosing Groom mode together.
 */
const directiveFields = [...propertyFields, node => child(node + '/../..', 'groomMode')];

/**
 * Translate a Groom policy key to the Maven element it controls.
 *
 * @param {string} key Element name from a checked source POM.
 * @returns {string} XPath testing whether the element survived normalization.
 */
function retainedElement(key) {
    check(/^[\w.-]+$/.test(key), 'Invalid normalization element ' + key);
    const selector = key === 'compileScope' ? '(' + direct + '|' + managedDeps + ')[' + tag('scope') + "='compile']" :
        key === 'buildPlugins' ? plugins : key === 'pluginManagement' ? child(P, 'build', key) : child(P, key);
    return 'boolean(' + selector + ')';
}

/**
 * License declarations checked for publication, including metadata inherited from a local parent.
 */
const licenses = child(P, 'licenses', 'license');

/**
 * Developer records in the project metadata published to Central.
 */
const developers = child(P, 'developers', 'developer');

/**
 * Developer fields and role counts used to check the published POM.
 */
const developerFields = ['id', 'name', 'email', 'url', 'organization', 'organizationUrl', 'timezone',
    node => 'count(' + child(node, 'roles', 'role') + ')'];

/**
 * Read developer records and ordered role names in the same XPath batch.
 */
const developerTables = [[developers, developerFields], [child(developers, 'roles', 'role'), ['']]];

/**
 * Maven build extensions whose coordinates must survive POM normalization.
 */
const buildExtensions = child(P, 'build', 'extensions', 'extension');

/**
 * Parent lookup path used to check how consumers resolve the published parent.
 */
const relativePath = child(parent, 'relativePath');

/**
 * Preserve module order and the remaining build tree after the dedicated plugin and
 * extension checks. Child counts distinguish nested resources and filters with equal text.
 */
const buildSettings = child(P, 'build') +
    "/*[not(local-name()='plugins' or local-name()='pluginManagement' or local-name()='extensions')]";

/**
 * Compare module and build subtrees in document order, including Maven merge attributes.
 */
const structure = [child(P, 'modules'), buildSettings].map(selector =>
    [selector + '/descendant-or-self::*', [node => 'local-name(' + node + ')', node => 'count(' + node + '/*)',
        node => node + '/text()', node => node + '/@combine.self', node => node + '/@combine.children']]);

/**
 * Publication metadata and structural checks evaluated together for each Central POM.
 */
const centralFields = [
    child(P, 'name'), child(P, 'description'), child(P, 'url'),
    child(P, 'licenses', 'license') + '[' + tag('url') + '[normalize-space()]]/' + tag('name'),
    child(P, 'developers', 'developer', 'name'), child(P, 'scm', 'connection'), child(P, 'scm', 'url'),
    'count(' + parent + ')', 'count(' + managedDeps + ')', 'count(' + managed + ')',
    'count(' + child(P, 'profiles', 'profile') + ')', 'count(' + plugins + ')', child(P, 'scm', 'developerConnection'),
    'count(' + relativePath + ')', relativePath
];

/**
 * Check the consumer-facing model after normalization. Never infer inheritance
 * from an arbitrary parent supplied by the release archive.
 *
 * @param {ReturnType<typeof pom>} doc Staged publication descriptor.
 * @param {ReturnType<typeof project>} mod Source module with its expected normalization policy.
 * @param {ReturnType<typeof releaseIndex>} release Source coordinate index.
 * @param {boolean} local Whether the POM is checked only for local consumption.
 * @param {Map<string,string>} expectedProperties Source model including applicable Maven extensions.
 */
function validatePublication(doc, mod, release, local, expectedProperties) {
    const values = doc.values(centralFields);
    const [group, id, revision] = parentCoords(mod.doc);
    const ancestors = [];
    const seen = new Set([mod]);
    const policy = new Map();
    const mode = mod.packaging === 'pom' ? 'resolveCiFriendliesOnly' : 'oss';
    for (let current = mod; current;) {
        const source = sourcePom(current);
        for (const [key, value, execution] of source.rows(directives, directiveFields)) {
            if ((!execution || mode === execution) && !policy.has(key)) policy.set(key, value);
        }
        current = localParent(source, release.coordinates);
        if (current) {
            check(!seen.has(current), 'Cyclic parent chain for ' + mod.directory);
            seen.add(current);
            ancestors.push(current);
        }
    }
    const retained = group && policy.get('parent') !== 'remove';
    const expected = retained ? [group, id, revision === '$' + '{revision}' ? version : revision] : ['', '', ''];
    check(+values[7] === (retained ? 1 : 0) && parentCoords(doc).join(':') === expected.join(':'),
        'Changed POM parent for ' + mod.directory);
    const sources = [mod, ...ancestors].map(sourcePom);
    const metadata = sources.map(source => source.values(centralFields));
    const declaredFields = metadata[0];
    /*
     * An empty relativePath disables local lookup. Omitting the element
     * activates Maven's default, so compare both presence and content.
     */
    check(values[13] === (retained ? declaredFields[13] : '0') &&
        values[14] === (retained ? declaredFields[14] : ''), 'Changed parent relativePath');
    for (const [i, [selector, fields]] of structure.entries()) {
        const key = i ? 'build' : 'modules';
        const before = policy.get(key) === 'remove' ? [] : mod.doc.rows(selector, fields);
        const after = doc.rows(selector, fields);
        check(before.length === after.length && before.every((row, n) => row.every((value, column) =>
            value === after[n][column] || (column === 2 &&
                interpolate(value, expectedProperties, key) === after[n][column]))), 'Changed POM ' + key + ' structure');
    }
    const originalExtensions = policy.get('build') === 'remove' ? [] : mod.doc.rows(buildExtensions, referenceFields);
    const actualExtensions = doc.rows(buildExtensions, referenceFields);
    check(actualExtensions.length === originalExtensions.length && originalExtensions.every((row, i) =>
        row.every((value, j) => value === actualExtensions[i][j] ||
            interpolate(value, expectedProperties, referenceFields[j]) === actualExtensions[i][j])),
        'Changed build extensions');
    if (mod.packaging !== 'pom' && policy.get('parent') === 'remove')
        check(+values[8] === 0, 'Unexpected dependency management for ' + mod.directory);
    /*
     * Groom can resolve expressions while retaining properties. Compare the
     * complete key set against the source before trusting any published values.
     * An extra key can override management inherited from an external parent.
     */
    const properties = projectProperties(doc);
    if (policy.get('properties') === 'remove') {
        check(!properties.size, 'Unexpected POM properties');
    } else {
        const original = projectProperties(mod.doc);
        check(properties.size === original.size, 'Changed POM property set');
        for (const [key, expression] of original) {
            const value = properties.get(key);
            check(value !== undefined && (expression === value ||
                interpolate(expression, expectedProperties, key) === value),
                'Changed POM property ' + key);
        }
    }
    check(+values[10] === 0, 'Unexpected POM profiles');
    if (local && mod.kind === 'parent' && policy.get('buildPlugins') === 'keep') {
        check(pluginModel(doc, plugins) === pluginModel(mod.doc, plugins),
            'Changed local parent build plugins');
    } else check(+values[11] === 0, 'Unexpected POM build plugins');
    const names = ['name', 'description', 'url', 'license', 'developer', 'SCM connection', 'SCM URL'];
    for (let i = 0; i < 3; i++) {
        const original = declaredFields[i];
        if (original) check(values[i] === original || values[i] === interpolate(original, expectedProperties, names[i]),
            'Changed project ' + names[i]);
    }
    const developerCount = 'count(' + developers + ')';
    const developerSource = sources.find(source => +source.values([developerCount])[0]);
    if (developerSource && (!retained || developerSource === mod.doc || +doc.values([developerCount])[0])) {
        for (const [selector, fields] of developerTables)
            check(JSON.stringify(doc.rows(selector, fields)) === JSON.stringify(developerSource.rows(selector, fields)),
                'Changed project developers');
    }
    const removed = [...policy.keys()].filter(key => policy.get(key) === 'remove' &&
        (!local || ['repositories', 'pluginRepositories', 'distributionManagement'].includes(key)));
    doc.values(removed.map(retainedElement)).forEach((present, i) =>
        check(present === 'false', 'Unexpected release element ' + removed[i]));
    if (local) return;
    const original = sources.map(source => source.rows(licenses, ['name', 'url'])).find(rows => rows.length);
    const declared = doc.rows(licenses, ['name', 'url']);
    const effective = declared.length || !retained ? declared : original;
    check(original && JSON.stringify(effective) === JSON.stringify(original), 'Changed release licenses');
    for (const [name, url] of effective)
        check(name && !url.includes('${') && ['https:', 'http:'].includes(new URL(url).protocol), 'Invalid license URL');
    for (const i of [5, 6, 12]) {
        const expected = metadata.find(fields => fields[i])?.[i] || '';
        const actual = values[i] || (retained && !metadata[0][i] ? expected : '');
        check(actual === expected, 'Changed SCM information');
        if (!actual && i === 12) continue;
        const location = i === 6 ? actual : actual.replace(/^scm:(?:[\w.-]+:)?/, '');
        check((i === 6 || actual.startsWith('scm:')) && !actual.includes('${') &&
            /^(?:[\w+.-]+:\/\/[^/\s]+\/|[^@\s]+@[^:\s]+:)\S+$/.test(location), 'Invalid SCM location');
    }
    for (const [i, name] of names.entries()) {
        let value = values[i];
        if (!value && retained && i > 0) {
            value = metadata.slice(1).find(fields => fields[i])?.[i];
        }
        check(value && !value.includes('$' + '{'), 'Missing or unresolved ' + name + ' for ' + mod.directory);
        if (i === 2) {
            const url = new URL(value);
            check(['http:', 'https:'].includes(url.protocol) && url.hostname, 'Invalid project URL for ' + mod.directory);
        }
    }
}

/**
 * Validate a complete set of staged release POMs before packaging or signing.
 * Load only selected sources and their local ancestors. Non-selected parents
 * are resolved lazily when a partial release inherits their version properties.
 *
 * @param {ReturnType<typeof releaseIndex>} release Shared coordinates, source models and dependency versions.
 * @param {string|null} tree Private staging root, omitted for local installations.
 * @returns {Set<ReturnType<typeof project>>} Required modules omitted from the release.
 */
function validatePoms(release, tree) {
    const entries = [];
    for (const [name, mod] of release.files) {
        if (!name.endsWith('.pom')) continue;
        const file = path.join(tree, name);
        check(exists(file), 'Missing release file ' + name);
        entries.push([pom(file), mod]);
    }
    const installed = new Set(release.installed?.directories);
    if (installed.size) {
        for (const mod of release.coordinates.values()) {
            if (!installed.has(mod.directory)) continue;
            const name = prefixOf(mod.group, mod.artifact, version) + '.pom';
            check(!release.files.has(name), 'Overlapping local and publication POM ' + name);
            const file = path.join(release.installed.repository, name);
            check(exists(file), 'Missing installed POM ' + name);
            entries.push([pom(file), mod]);
            release.files.set(name, mod);
        }
    }
    const common = [[direct, dependencyFields], [managedDeps, dependencyFields],
        [propertiesPath, propertyFields], [exclusionPath, exclusionFields], [licenses, ['name', 'url']],
        [buildExtensions, referenceFields], ...developerTables, ...structure];
    const sources = new Set(entries.map(([, mod]) => sourcePom(mod)));
    const uncached = [...sources].filter(doc => !doc.cache.has(parentFields[0]));
    if (uncached.length) prefetch(uncached, parentFields);
    for (const source of sources) {
        const parent = localParent(source, release.coordinates);
        if (parent) sources.add(sourcePom(parent));
    }
    prefetchTables([...sources], [...parentFields, ...centralFields], [...common, [directives, directiveFields]]);
    const removed = new Set();
    for (const source of sources)
        for (const [key, value] of source.rows(directives, directiveFields))
            if (value === 'remove') removed.add(retainedElement(key));
    prefetchTables(entries.map(([doc]) => doc), [...coordinateFields, ...parentFields, ...centralFields, child(P, 'modelVersion'), ...removed],
        [...common, [requiredRefs, edgeFields], [release.localRefs, referenceFields]]);
    const external = new Set();
    for (const [doc, mod] of entries) {
        try {
            validatePom(doc, mod, release, external, installed.has(mod.directory));
        } catch (error) {
            throw Error(mod.directory + ': ' + error.message);
        }
    }
    return external;
}

/**
 * Read extension coordinates from the same checkout used by Maven.
 *
 * @returns {string[][]} Group, artifact and version of each configured extension.
 */
function extensions() {
    const file = path.join(root, '.mvn', 'extensions.xml');
    return exists(file) ? pom(file).rows('/*[local-name()="extensions"]/*[local-name()="extension"]',
        ['groupId', 'artifactId', 'version']) : [];
}

/**
 * Resolve the verifier and Shade goal from the extension loaded by the build.
 *
 * @returns {string[]} Configured group, artifact and version.
 */
function groomCoordinates() {
    const matches = extensions().filter(([g, a]) => g === 'org.miaixz.maven' && a === groomArtifact);
    check(matches.length === 1 && /^[\w][\w.-]*$/.test(matches[0][2]), 'Expected one versioned Groom extension');
    return matches[0];
}

/**
 * Resolve managed plugin versions against each model independently. An extension may supply
 * its own version property during Maven startup. Use only the matching checkout extension,
 * never a property supplied by the staged POM, as the reference for that value.
 *
 * @param {ReturnType<typeof pom>} source Original module descriptor.
 * @param {Map<string,string>} properties Source properties including inherited versions.
 * @param {Map<string,string>} resolved Properties retained in the consumer model.
 * @returns {Map<string,string>} Source properties including versions supplied by matching extensions.
 */
function validatePluginVersions(source, properties, resolved) {
    const plugins = source.rows(managed, ['groupId', 'artifactId', 'version']);
    if (!plugins.length) return properties;
    const expected = new Map(properties);
    for (const [group, id, version] of extensions()) {
        const name = id.replace(/-maven-plugin$/, '') + '.version';
        if (!expected.has(name) && plugins.some(([g, a]) => g === group && a === id))
            expected.set(name, version);
    }
    for (const [group, id, expression] of plugins) {
        if (!expression) continue;
        const key = (group || 'org.apache.maven.plugins') + ':' + id;
        check(interpolate(expression, expected, key) === interpolate(expression, resolved, key),
            'Changed managed plugin version for ' + key);
    }
    return expected;
}

/**
 * Check a release POM against its module and verify versions of references to local modules.
 * Only required dependencies outside the bundle are queued for remote checks.
 *
 * @param {ReturnType<typeof pom>} doc Release POM reader.
 * @param {ReturnType<typeof project>} mod Expected module description.
 * @param {ReturnType<typeof releaseIndex>} release Module selection and coordinate indexes.
 * @param {Set<ReturnType<typeof project>>} external Accumulator for required dependencies outside the release.
 * @param {boolean} local Whether to allow the original build plugins in the installed parent.
 * @throws {Error} If the final POM is inconsistent with the release plan.
 */
function validatePom(doc, mod, release, external, local) {
    if (!local && mod.kind === 'parent') {
        validateParent(doc, mod.doc, mod.group, mod.artifact, version);
    } else {
        const [group, artifact, revision, pkg, model] = doc.values([...coordinateFields, child(P, 'modelVersion')]);
        check(model === '4.0.0', 'Expected Maven modelVersion 4.0.0');
        check(group === mod.group && artifact === mod.artifact && revision === version &&
            (pkg || 'jar') === mod.packaging, 'Unexpected release POM for ' + mod.directory);
    }
    const source = mod.doc;
    const model = sourceModel(mod, release);
    doc.coordinates = new Map(model.properties);
    for (const key of projectProperties(source).keys()) doc.coordinates.delete(key);
    if (!parentCoords(doc)[0]) {
        for (const key of doc.coordinates.keys())
            if (key !== 'revision' && !/^(project|pom)\.(groupId|artifactId|version)$/.test(key))
                doc.coordinates.delete(key);
    }
    for (const [key, value] of projectProperties(doc)) doc.coordinates.set(key, value);
    const reference = mod.packaging === 'pom' ?
        validatePluginVersions(source, model.properties, doc.coordinates) : model.properties;
    validatePublication(doc, mod, release, local, reference);
    const expected = mod.dropDependencies ? {contracts: []} : dependencies(source, direct);
    const published = dependencies(doc, direct);
    check(JSON.stringify(expected.contracts) === JSON.stringify(published.contracts),
        'Changed direct dependencies for ' + mod.directory);
    if (expected.contracts.length) validateVersions(expected.versions, published.versions, mod, release);
    const required = mod.dropDependencies ? new Set() : exclusions(source);
    if (mod.packaging !== 'pom' && expected.contracts.length) {
        const {managedExclusions} = model;
        for (const key of expected.versions.keys()) {
            const prefix = 'project:' + key + ':';
            if ([...required].some(item => item.startsWith(prefix))) continue;
            for (const item of managedExclusions.get(key) || []) required.add(prefix + item);
        }
    }
    const retained = exclusions(doc);
    for (const entry of required) check(retained.has(entry), 'Missing exclusion ' + entry);
    for (const entry of retained) check(required.has(entry), 'Unexpected exclusion ' + entry);
    if (mod.packaging !== 'pom') check(!pluginModel(doc), 'Unexpected managed plugins');
    if (mod.packaging === 'pom') {
        check(pluginModel(source) === pluginModel(doc), 'Changed managed plugins');
        const {properties} = model;
        const original = dependencies(source, managedDeps);
        const normalized = dependencies(doc, managedDeps);
        const resolved = doc.coordinates;
        for (const [key, value] of original.versions)
            check(interpolate(value, properties, key) === interpolate(normalized.versions.get(key), resolved, key),
                'Changed managed version for ' + key);
        check(JSON.stringify(original.contracts) === JSON.stringify(normalized.contracts),
            'Changed managed dependencies for ' + mod.directory);
    }
    for (const [selector, required] of [[requiredRefs, true], [release.localRefs, false]]) {
        for (const [g, a, v, t, c] of doc.rows(selector, required ? edgeFields : referenceFields)) {
            const key = interpolate(g + ':' + a, doc.coordinates, mod.directory);
            const dependency = release.coordinates.get(key);
            if (!dependency) continue;
            const revision = interpolate(v, doc.coordinates, key);
            check(safe(revision), 'Invalid release dependency ' + key + ':' + v);
            if (!required) continue;
            const type = t && interpolate(t, doc.coordinates, key);
            const classifier = c && interpolate(c, doc.coordinates, key);
            check((!type || type === 'jar' || type === 'pom') && (!classifier ||
                (dependency.packaging === 'jar' && type !== 'pom' && ['sources', 'javadoc'].includes(classifier))),
                'Unsupported release dependency ' + dependencyKey(g, a, type, classifier));
            if (revision !== version || !release.selected.has(dependency.directory))
                external.add({...dependency, revision, classifier});
        }
    }
}


/**
 * Maven Central repository used for independent file visibility and content checks.
 */
const repositoryUrl = 'https://repo.maven.apache.org/maven2/';

/**
 * Temporary HTTP failures eligible for a bounded read retry. Uploads are never replayed.
 */
const transientStatus = new Set([408, 429, 500, 502, 503, 504]);

/**
 * Temporary transport errors reported by Node.js and the built-in HTTP client.
 * Certificate, protocol and unclassified errors must fail without a propagation delay.
 */
const transientCodes = new Set(['EAI_AGAIN', 'ECONNRESET', 'ECONNREFUSED', 'EPIPE', 'ETIMEDOUT', 'ENETUNREACH',
    'EHOSTUNREACH', 'UND_ERR_CONNECT_TIMEOUT', 'UND_ERR_HEADERS_TIMEOUT', 'UND_ERR_BODY_TIMEOUT', 'UND_ERR_SOCKET']);

/**
 * Recognize temporary failures of read-only requests, including wrapped fetch errors.
 *
 * @param {Error} error Failure from a request or response stream.
 * @returns {boolean} Whether retrying this read is appropriate.
 */
function transientRead(error) {
    const cause = error.cause ?? error;
    if (cause instanceof AggregateError) return cause.errors.length > 0 && cause.errors.every(transientRead);
    return error.name === 'TimeoutError' || error.name === 'AbortError' || transientCodes.has(cause.code);
}

/**
 * Select just the published files needed to consume one Maven dependency.
 *
 * @param {{group: string, artifact: string, packaging: string, revision?: string, classifier?: string}} mod
 *     Dependency coordinates with an optional version override and requested attachment.
 * @returns {string[]} POM, binary and any explicitly requested attachment.
 */
function dependencyFiles(mod) {
    return artifacts(mod).filter((name, index) => index < 2 ||
        (mod.classifier && name.endsWith('-' + mod.classifier + '.jar')));
}

/**
 * Verify omitted prerequisites and check for previously published release coordinates.
 * Batch HEAD calls in a single curl process per group and limit parallel transfers to four.
 * Match each response by URL and fail closed on ambiguous preflight results.
 *
 * @param {Set<ReturnType<typeof project>>} external Required project dependencies excluded from this release.
 * @param {ReturnType<typeof plan>} [targets] Modules that must be absent before a new Central submission.
 * @param {ReturnType<typeof inventoryMap>} [history] Authenticated previous file sizes and hashes.
 * @returns {Promise<void>} Resolves once all remote checks succeed.
 */
async function checkExternal(external, targets = [], history = new Map()) {
    const pending = new Map();
    const covered = new Set(names([process.env.CENTRAL_PRIOR_MODULES || '']));
    const publishedFiles = new Set();
    const delayed = new Set();
    for (const mod of external) {
        for (const name of dependencyFiles(mod)) {
            if (mod.revision === version && covered.has(mod.directory)) {
                check(history.has(name), 'Missing historical dependency digest for ' + name + '. Rebuild the full release tag.');
                publishedFiles.add(name);
            }
            if (history.has(name)) {
                check(publishedFiles.has(name), 'Dependency deployment is not published: ' + name);
                delayed.add(name);
            } else pending.set(name, '200');
        }
    }
    for (const mod of targets)
        for (const name of artifacts(mod)) pending.set(name, '404');
    const files = [...pending.keys()];
    const base = repositoryUrl;
    for (let first = 0; first < files.length;) {
        const batch = files.slice(first, first + 64);
        const remaining = new Set(batch);
        const {stdout} = await execFileAsync('curl', ['--disable', '--silent', '--show-error', '--head',
            '--parallel', '--parallel-max', '4', '--retry', '2', '--connect-timeout', '10', '--max-time', '30',
            '--write-out', '%{http_code} %{url_effective}\\n',
            ...batch.flatMap(name => ['--output', '/dev/null', base + name])]);
        for (const line of stdout.trimEnd().split(/\r?\n/)) {
            const [status, url] = line.split(' ');
            const name = url?.slice(base.length);
            check(url === base + name && remaining.delete(name), 'Unexpected or duplicate repository response: ' + line);
            const expected = pending.get(name);
            if (expected === '404' && status === '200')
                throw Error('Already published without matching submission evidence: ' + url + '. Reconcile with Central before retrying.');
            if (status === '404' && expected === '200' && publishedFiles.has(name)) delayed.add(name);
            else check(status === expected, 'HTTP ' + status + ' for ' + url + ', expected ' + expected);
        }
        check(!remaining.size, 'Incomplete repository response');
        first += batch.length;
    }
    /*
     * Central can report publication before the repository serves the files.
     * Only retry missing prerequisites of confirmed batches, never uploads.
     */
    const visible = new Set(), deadline = Date.now() + 60000;
    for (const pause of [0, 5000, 10000, 15000]) {
        if (!delayed.size) return;
        if (pause) await delay(pause);
        const missing = [...delayed].filter(name => pause || history.has(name));
        for (let i = 0; i < missing.length; i += 4) {
            check(Date.now() < deadline, 'Timed out waiting for published dependencies');
            await Promise.all(missing.slice(i, i + 4).map(async name => {
                try {
                    await verifyRemote(name, history.get(name), visible, deadline);
                    delayed.delete(name);
                } catch (error) {
                    if (!error.missing) throw error;
                }
            }));
        }
    }
    check(!delayed.size, 'Published dependencies unavailable: ' + [...delayed].join(', '));
}

/**
 * Signature and checksum companions allowed beside each primary release file.
 */
const sidecars = ['.asc', ...hashes.map(h => '.' + h)];

/**
 * Expand an artifact list to include its permitted signatures and checksum files.
 *
 * @param {Iterable<string>} files Required repository-relative artifact paths.
 * @returns {Set<string>} Complete allowlist for extraction.
 */
function allowedFiles(files) {
    return new Set([...files].flatMap(file => [file, ...sidecars.map(ext => file + ext)]));
}

/**
 * Verify a finished signed bundle, including all companion files and external dependencies.
 * Reuse the merge verifier without writing a replacement archive.
 *
 * @param {string} bundle Path to the release ZIP.
 * @param {...string} args Module selectors for the expected release contents.
 * @returns {Promise<void>} Resolves after local and remote dependency checks succeed.
 */
async function preflight(bundle, ...args) {
    return assemble(bundle, null, args);
}

/**
 * Create a detached ASCII-armored signature using the passphrase supplied through standard input.
 *
 * @param {string} file Artifact path to sign.
 * @returns {Promise<Record<string, string>>} Digests of the exact input supplied for signing.
 * @throws {Error} If the passphrase is missing or GPG fails.
 */
async function signFile(file) {
    const digests = checksums(file, hashes);
    const input = process.env.MAVEN_GPG_PASSPHRASE;
    check(input, 'Missing signing passphrase');
    const task = execFileAsync('gpg', ['--batch', '--pinentry-mode', 'loopback', '--passphrase-fd', '0',
        '--armor', '--detach-sign', '--output', file + '.asc', file], {env: environment, timeout: 120000});
    const inputSent = new Promise((resolve, reject) => {
        task.child.stdin.once('error', reject);
        task.child.stdin.end(input + '\n', resolve);
    });
    await checked([task, inputSent]);
    for (const alg of hashes) fs.writeFileSync(file + '.' + alg, digests[alg], {flag: 'wx'});
    return digests;
}

/**
 * Verify the detached signature and all supplied checksums, requiring MD5 and SHA-1 sidecars.
 *
 * @param {string} file Artifact path without a sidecar suffix.
 * @param {Record<string, string>} [digests] Original signing input digests, or fresh digests for pre-signed bundles.
 * @returns {Promise<string>} SHA-256 digest for the final archive comparison.
 * @throws {Error} If a required file is missing or a signature or checksum is invalid.
 */
async function verifyFile(file, digests = checksums(file, hashes)) {
    for (const suffix of ['', '.asc', '.md5', '.sha1']) check(exists(file + suffix), 'Missing file ' + file + suffix);
    try {
        await execFileAsync('gpg', ['--batch', '--no-auto-key-retrieve', '--verify', file + '.asc', file],
            {timeout: 120000, env: environment});
    } catch {
        throw Error('Invalid GPG signature for ' + file);
    }
    for (const alg of hashes) {
        const checksum = file + '.' + alg;
        if (exists(checksum))
            check(digests[alg] === fs.readFileSync(checksum, 'utf8').trim(),
                'Invalid ' + alg + ' checksum for ' + file);
    }
    return digests.sha256;
}

/**
 * Build one verified release ZIP from an unsigned archive or independently signed module bundles.
 * Supplying a digest selects the signing path and requires a matching build archive before extraction.
 *
 * @param {string} input Unsigned ZIP path or directory containing signed module ZIPs.
 * @param {?string} output Destination for the verified release ZIP, or null for read-only preflight.
 * @param {string[]} args Selected module arguments.
 * @param {string} [digest] Expected SHA-256 digest of the unsigned build archive.
 * @param {boolean} [publish=false] Require unpublished targets for a new Central deployment.
 * @returns {Promise<void>} Resolves after the verified archive has been moved to its destination.
 */
async function assemble(input, output, args, digest, publish = false) {
    const preflightOnly = output === null;
    check((preflightOnly && !args.length) || names(args).length, 'Empty release selection');
    const release = releasePlan(args);
    const signing = digest !== undefined;
    const inventory = [];
    release.verifiedBuild = signing && publish;
    if (signing) check(/^[a-f0-9]{64}$/.test(digest) && fileDigest(input) === digest, 'Unsigned archive digest mismatch');
    const directory = preflightOnly ? os.tmpdir() : path.dirname(path.resolve(output));
    fs.mkdirSync(directory, {recursive: true});
    const tmp = fs.mkdtempSync(path.join(directory, '.merge-'));
    const tree = path.join(tmp, 'tree'), dest = path.join(tmp, 'release.zip');
    try {
        /**
         * Materialize approved entries in the private release tree and reject collisions.
         *
         * @param {string} archive Input ZIP path.
         * @param {(Map<string, ReturnType<typeof project>>|Set<string>)} allowed
         *     Required unsigned files or permitted signed entries.
         * @returns {Promise<void>} Resolves when extraction and archive validation complete.
         */
        async function extract(archive, allowed) {
            await readArchive(archive, (name, checksum, bytes) => {
                if (signing) inventory.push([name, bytes.length, checksum]);
                check(allowed.has(name), 'Unexpected entry ' + name);
                const file = path.join(tree, name);
                fs.mkdirSync(path.dirname(file), {recursive: true});
                fs.writeFileSync(file, bytes, {flag: 'wx'});
            }, name => allowed.has(name));
        }

        if (signing) await extract(input, release.files);
        else if (preflightOnly) await extract(input, allowedFiles(release.files.keys()));
        else for (const mod of release.targets)
                await extract(path.join(input, mod.directory + '.zip'), allowedFiles(artifacts(mod)));

        for (const name of release.files.keys())
            check(exists(path.join(tree, name)), 'Missing release file ' + name);
        const external = validatePoms(release, tree);
        if (signing) {
            const history = publish && process.env.GITHUB_ACTIONS === 'true' ? catalog(release).files : undefined;
            await checkExternal(external, publish ? release.targets : [], history);
        }
        const expected = new Map();
        let size = 0;

        /**
         * Verify detached signatures in bounded batches. Finish all signing in each batch
         * before starting parallel readers of the same GPG keyring.
         *
         * @param {string} name Relative publication path.
         * @param {Record<string, string>} [digests] Checksums recorded before signing.
         * @returns {Promise<void>} Verified artifact and sidecars recorded.
         */
        async function verifyEntry(name, digests) {
            const file = path.join(tree, name);
            const verified = await verifyFile(file, digests);
            for (const suffix of ['', ...sidecars]) {
                if (!exists(file + suffix)) continue;
                size += fs.statSync(file + suffix).size;
                expected.set(name + suffix, suffix ? fileDigest(file + suffix) : verified);
            }
        }

        const namesToVerify = [...release.files.keys()];
        for (let i = 0; i < namesToVerify.length; i += 4) {
            const batch = namesToVerify.slice(i, i + 4);
            const digests = signing ? await checked(batch.map(name => signFile(path.join(tree, name)))) : [];
            await checked(batch.map((name, j) => verifyEntry(name, digests[j])));
        }
        if (preflightOnly) return checkExternal(external);
        const count = expected.size;
        await writeArchive(tree, dest, expected);
        fs.linkSync(dest, output);
        if (signing && publish && process.env.GITHUB_ACTIONS === 'true') {
            const file = path.join(process.env.RUNNER_TEMP, 'central-records', 'intent');
            const modules = release.targets.map(mod => mod.directory).join(' ');
            check(fs.readFileSync(file, 'utf8') === intentText(modules, digest), 'Signing intent changed');
            const signed = fileDigest(output);
            inventory.sort((a, b) => compare(a[0], b[0]));
            inventoryMap(inventory, release.targets);
            const intent = intentText(modules, digest, signed, inventory);
            check(Buffer.byteLength(intent) <= 48000, 'Central intent exceeds the evidence limit');
            fs.writeFileSync(file, intent);
            fs.appendFileSync(process.env.GITHUB_OUTPUT, 'signed=' + signed + '\nintent=' + hash(Buffer.from(intent)) + '\n');
        }
        console.log('**Maven Central bundle** ' + path.basename(output) +
            '\n\n- Modules: ' + release.targets.length + '\n- Files: ' + count + '\n- Total size of bundled files: ' + size +
            ' bytes\n- ZIP size: ' + fs.statSync(output).size + ' bytes');
    } finally {
        fs.rmSync(tmp, {recursive: true, force: true});
    }
}

module.exports = {
    numericVersion,
    groomCoordinates,
    verificationEnv,
    checkPoms,
    releaseIndex,
    metadataVersion,
    executable,
    prefixOf,
    pack,
    releasePlan,
    fileDigest,
    info,
    plan,
    discover,
    readArchive,
    hash,
    check,
    checked,
    root,
    version,
    run,
    exists,
    compare
};

/**
 * Retry transient transport and service failures on read-only operations.
 * Uploads never use this helper. A fresh timeout covers each attempt and
 * redirected artifact downloads receive no repository credentials.
 *
 * @param {string} url GitHub Actions or Central status endpoint.
 * @param {string} authorization Authorization value for the original host.
 * @param {boolean} [download] Follow a signed storage redirect and read binary data.
 * @param {string} [method] Read method required by the endpoint.
 * @param {boolean} [allowMissing] Return null only for an absent release when selecting create or edit.
 * @returns {Promise<Object|Buffer|null>} Complete response body or a confirmed absence.
 */
async function readStatus(url, authorization, download = false, method = 'GET', allowMissing = false) {
    for (let attempt = 0; ; attempt++) {
        const signal = AbortSignal.timeout(30000);
        let response;
        try {
            response = await fetch(url, {method, signal, redirect: 'manual', headers: {Authorization: authorization}});
            if (download && response.status === 302) {
                const location = response.headers.get('location');
                await response.body?.cancel();
                check(location && new URL(location).protocol === 'https:', 'Invalid artifact redirect');
                response = await fetch(location, {signal, redirect: 'manual'});
            }
            if (response.status === 200)
                return download ? Buffer.from(await response.arrayBuffer()) : await response.json();
            await response.body?.cancel();
            if (allowMissing && response.status === 404) return null;
            check(attempt < 2 && transientStatus.has(response.status),
                'Cannot verify ' + url + ' (HTTP ' + response.status + ')');
        } catch (error) {
            if (!transientRead(error) || attempt >= 2)
                throw Error('Cannot verify ' + url + ' (' + (response?.status || error.cause?.code || error.name) + ')');
        }
        await delay(1000 * (attempt + 1));
    }
}

/**
 * Read a GitHub Actions resource with the publish job's read-only token.
 * Artifact downloads redirect to short-lived storage URLs. Never forward the token there.
 *
 * @param {string} resource Repository-relative Actions API path.
 * @param {boolean} [download] Return a binary artifact instead of JSON.
 * @returns {Promise<Object|Buffer>} Successful response body.
 */
async function actions(resource, download = false) {
    const {GITHUB_API_URL, GITHUB_REPOSITORY} = process.env;
    check(actionsToken && GITHUB_REPOSITORY && GITHUB_API_URL, 'Missing Actions read credentials');
    const url = GITHUB_API_URL + '/repos/' + GITHUB_REPOSITORY + '/actions/' + resource;
    return readStatus(url, 'Bearer ' + actionsToken, download);
}

/**
 * Enumerate a single record type for a release, including records from other workflow runs.
 * Reject partial or shifting pages instead of treating missing evidence as permission to upload.
 *
 * @param {string} name Exact workflow artifact name.
 * @returns {Promise<Map<number,Object>>} Artifact descriptors indexed by originating run.
 */
async function records(name) {
    const result = new Map();
    let count;
    for (let page = 1; ; page++) {
        const {
            total_count,
            artifacts
        } = await actions('artifacts?name=' + encodeURIComponent(name) + '&per_page=100&page=' + page);
        count ??= total_count;
        check(Number.isSafeInteger(count) && count >= 0 && count === total_count &&
            Array.isArray(artifacts) && artifacts.length === Math.min(100, count - result.size), 'Incomplete submission history');
        for (const item of artifacts) {
            const origin = item.workflow_run;
            check(!item.expired, 'Expired submission evidence for ' + name + ' in run ' + origin?.id +
                '. Stop and reconcile the deployment and repository files with Central before retrying.');
            check(item.name === name && Number.isSafeInteger(item.id) &&
                Number.isSafeInteger(origin?.id) && !result.has(origin.id) &&
                String(origin.repository_id) === process.env.GITHUB_REPOSITORY_ID &&
                origin.repository_id === origin.head_repository_id, 'Unverifiable submission record: ' + name);
            result.set(origin.id, item);
        }
        if (result.size === count) return result;
    }
}

/**
 * Read one small text record without extracting files from the Actions ZIP.
 *
 * @param {Object} item GitHub artifact metadata.
 * @param {string} field Expected single file in the ZIP.
 * @returns {Promise<string>} Authenticated record contents.
 */
async function recordText(item, field) {
    check(item.size_in_bytes > 0 && item.size_in_bytes <= 65536, 'Invalid submission record size');
    const bytes = await actions('artifacts/' + item.id + '/zip', true);
    check(bytes.length === item.size_in_bytes && item.digest === 'sha256:' + hash(bytes), 'Changed submission record');
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'submission-'));
    try {
        const file = path.join(dir, 'record.zip');
        fs.writeFileSync(file, bytes);
        const entries = await inventory(file);
        const [entry] = entries;
        check(entries.length === 1 && entry.name === field && entry.size > 0 && entry.size <= 65536,
            'Unexpected submission archive');
        const {stdout} = await execFileAsync('unzip', ['-p', file, field],
            {env: environment, encoding: 'buffer', maxBuffer: 65536});
        check(stdout.length === entry.size && crc32(stdout) === entry.crc, 'Damaged submission record');
        return stdout.toString('utf8');
    } finally {
        fs.rmSync(dir, {recursive: true, force: true});
    }
}

/**
 * GitHub token for reading repository and workflow evidence through the Actions API.
 */
const actionsToken = process.env.GH_TOKEN;

/**
 * Central Publisher endpoint for submission and deployment status requests.
 */
const publisher = 'https://central.sonatype.com/api/v1/publisher';

/**
 * Deployment identifier format accepted in Central responses and recovery records.
 */
const deploymentId = /^[a-f\d]{8}(-[a-f\d]{4}){3}-[a-f\d]{12}$/i;

/**
 * Portal states that require further polling before publication can be confirmed.
 */
const pendingStates = new Set(['PENDING', 'VALIDATING', 'VALIDATED', 'PUBLISHING']);

/**
 * Consume the publisher credentials once before starting any XML or archive tools.
 *
 * @returns {string} Authorization header value for the current publisher command.
 */
function authorization() {
    const {MAVEN_CENTRAL_TOKEN_USERNAME: user, MAVEN_CENTRAL_TOKEN_PASSWORD: password} = process.env;
    delete process.env.MAVEN_CENTRAL_TOKEN_USERNAME;
    delete process.env.MAVEN_CENTRAL_TOKEN_PASSWORD;
    check(user && password, 'Missing Central credentials');
    return 'Bearer ' + Buffer.from(user + ':' + password).toString('base64');
}

/**
 * Split a verified tag archive along the boundaries of previous submissions.
 * Compare verified entries in memory. Rebuild ZIPs only for legacy digests and the
 * complement selected for signing. No files from the checkout are substituted.
 *
 * @param {string} archive Complete unsigned build from this workflow.
 * @param {ReturnType<typeof releaseIndex>} release Current tag selection.
 * @param {Array<{targets: ReturnType<typeof plan>, modules: string, checksum: string,
 *     files?: ReturnType<typeof inventoryMap>}>} batches
 *     Disjoint submissions intersecting this build.
 * @param {ReturnType<typeof plan>} missing Modules that have not been submitted.
 * @param {string} directory Fresh runner directory for this attempt.
 * @param {Array<[string, number, string]>} prior Destination for entries authenticated by legacy ZIP digests.
 * @returns {Promise<string>} New archive path, or the input when fully covered.
 */
async function splitArchive(archive, release, batches, missing, directory, prior) {
    const temp = fs.mkdtempSync(path.join(directory, 'batches-'));
    const output = path.join(directory, 'remaining.zip');
    try {
        const owners = new Map();
        const whole = batches.length === 1 && !missing.length &&
            batches[0].modules === release.targets.map(mod => mod.directory).join(' ');
        const legacy = [];
        const groups = missing.length ? [...batches, {targets: missing}] : batches;
        const parts = groups.map(({targets, checksum, files}, index) => {
            const part = {tree: path.join(temp, String(index)), checksum, files, expected: new Map()};
            for (const target of targets)
                for (const name of artifacts(target)) owners.set(name, part);
            return part;
        });
        await readArchive(archive, (name, digest, bytes, size) => {
            const part = owners.get(name);
            check(part && !part.expected.has(name), 'Unexpected batch entry ' + name);
            if (part.files) {
                const entry = part.files.get(name);
                check(entry && entry.digest === digest && entry.size === size, 'Changed batch file ' + name);
            } else if (part.checksum) {
                legacy.push([name, size, digest]);
            }
            if (!part.files && !whole) {
                const file = path.join(part.tree, name);
                fs.mkdirSync(path.dirname(file), {recursive: true});
                fs.writeFileSync(file, bytes, {flag: 'wx'});
            }
            part.expected.set(name, digest);
        }, name => !whole && owners.has(name) && !owners.get(name).files);
        for (const name of release.files.keys())
            check(owners.get(name)?.expected.has(name), 'Missing batch entry ' + name);
        for (const {tree, checksum, expected, files} of parts) {
            if (files || whole) continue;
            const file = checksum ? tree + '.zip' : output;
            await writeArchive(tree, file, expected);
            if (checksum) check(fileDigest(file) === checksum, 'Changed build for an earlier Central batch');
        }
        /*
         * A single complete ZIP was checked by the caller. For partial batches the reconstructed
         * ZIP must match its original checksum before any entry can authorize a repository check.
         */
        prior.push(...legacy);
        return missing.length ? output : archive;
    } finally {
        fs.rmSync(temp, {recursive: true, force: true});
    }
}


/**
 * Lowercase hexadecimal representation required for recorded SHA-256 digests.
 */
const sha256 = /^[a-f0-9]{64}$/;

/**
 * Decode a canonical per-file inventory. Paths must be unique, sorted and tied
 * to exactly the artifacts of the recorded modules, including classifiers.
 *
 * @param {Array<[string, number, string]>} rows Repository path, byte count and SHA-256 triples.
 * @param {ReturnType<typeof plan>} targets Modules in the recorded batch.
 * @returns {Map<string, {size: number, digest: string}>} Byte count and SHA-256 by repository path.
 */
function inventoryMap(rows, targets) {
    const expected = targets.flatMap(artifacts).sort(compare);
    check(Array.isArray(rows) && rows.length === expected.length, 'Incomplete batch inventory');
    const files = new Map();
    for (const [i, row] of rows.entries()) {
        check(Array.isArray(row) && row.length === 3 && row[0] === expected[i] &&
            Number.isSafeInteger(row[1]) && row[1] > 0 && typeof row[2] === 'string' && sha256.test(row[2]),
            'Invalid batch inventory for ' + expected[i]);
        files.set(row[0], {size: row[1], digest: row[2]});
    }
    return files;
}

/**
 * Bind evidence to the originating attempt. A provisional intent has no
 * signed digest. Only the signing step can supply the final file inventory.
 *
 * @param {string} modules Canonically ordered module directories.
 * @param {string} checksum SHA-256 of the unsigned archive.
 * @param {string} [signed] SHA-256 of the signed archive.
 * @param {Array<[string, number, string]>} [files] Sorted inventory of primary files.
 * @returns {string} Versioned, newline-terminated evidence.
 */
function intentText(modules, checksum, signed, files) {
    const {GITHUB_RUN_ID: origin, GITHUB_RUN_ATTEMPT: attempt, GITHUB_SHA: sha} = process.env;
    check(/^[1-9]\d*$/.test(origin) && /^[1-9]\d*$/.test(attempt) && /^[a-f0-9]{40}$/.test(sha) &&
        modules && !/[\r\n]/.test(modules) && sha256.test(checksum) &&
        (signed === undefined || sha256.test(signed) && Array.isArray(files)), 'Invalid Central submission identity');
    return JSON.stringify({
        format: 2,
        origin,
        attempt,
        sha,
        revision: version,
        modules,
        checksum,
        signed,
        files
    }) + '\n';
}

/**
 * Read both legacy line records and current submission evidence. Legacy
 * records can resume a deployment but cannot authorize replacing an intent.
 *
 * @param {string} text Authenticated intent bytes as UTF-8.
 * @param {Object} run Originating workflow metadata.
 * @returns {{origin: string, sha: string, revision: string, modules: string, checksum: string,
 *     format?: number, attempt?: string, signed?: string, files?: Array<[string, number, string]>}}
 *     Validated intent. Legacy records lack the attempt and per-file inventory.
 */
function parseIntent(text, run) {
    let data;
    if (text.startsWith('{')) {
        data = JSON.parse(text);
        check(data.format === 2 && typeof data.attempt === 'string' && /^[1-9]\d*$/.test(data.attempt) &&
            Number.isSafeInteger(+data.attempt) && +data.attempt <= run.run_attempt &&
            typeof data.signed === 'string' && sha256.test(data.signed) && Array.isArray(data.files),
            'Incomplete signed intent or invalid originating attempt');
    } else {
        const [origin, sha, revision, modules, checksum, ...tail] = text.split('\n');
        check(tail.pop() === '' && (!tail.length || tail.length === 1 && sha256.test(tail[0])),
            'Invalid legacy submission evidence');
        data = {origin, sha, revision, modules, checksum};
    }
    check(data.origin === String(run.id) && data.sha === run.head_sha && data.revision === version &&
        typeof data.modules === 'string' && data.modules && typeof data.checksum === 'string' && sha256.test(data.checksum), 'Invalid Central submission evidence');
    return data;
}

/**
 * Resolve a live tag before an upload or release. Follow annotated tags to
 * their commit and reject changed, missing or cyclic references.
 *
 * @param {string} tag Validated tag name.
 * @param {string} commit Commit bound to the build or release notes.
 * @returns {Promise<void>} Resolves only for the expected commit.
 */
async function verifyTag(tag, commit) {
    const {GITHUB_API_URL, GITHUB_REPOSITORY} = process.env;
    check(actionsToken && GITHUB_API_URL && GITHUB_REPOSITORY && tag && /^[a-f0-9]{40}$/.test(commit),
        'Missing tag verification context');
    const base = GITHUB_API_URL + '/repos/' + GITHUB_REPOSITORY + '/git/';
    const auth = 'Bearer ' + actionsToken;
    const ref = await readStatus(base + 'ref/tags/' + encodeURIComponent(tag), auth);
    check(ref.ref === 'refs/tags/' + tag, 'Unexpected release reference');
    let target = ref.object;
    const seen = new Set();
    while (target?.type === 'tag') {
        check(/^[a-f0-9]{40}$/.test(target.sha) && !seen.has(target.sha), 'Invalid annotated release tag');
        seen.add(target.sha);
        target = (await readStatus(base + 'tags/' + target.sha, auth)).object;
    }
    check(target?.type === 'commit' && target.sha === commit, 'The release tag changed after the build');
}

/**
 * Submit the signed ZIP only after the action has persisted this run's intent.
 * A lost response is ambiguous. Only status reads can be retried automatically.
 *
 * @param {string} file Signed bundle from this run.
 * @returns {Promise<void>} Writes the accepted ID before attempting local persistence.
 */
async function submit(file) {
    delete process.env.GH_TOKEN;
    const {RUNNER_TEMP, GITHUB_REPOSITORY, GITHUB_ACTIONS, MODULES, SHA256, SIGNED_SHA256, RESUME} = process.env;
    const directory = path.join(RUNNER_TEMP, 'central-records');
    const {INTENT_SHA256: digest, INTENT_ARCHIVE: archive} = process.env;
    const receipt = path.join(directory, 'receipt'), reservation = path.join(directory, 'reservation');
    check(!fs.existsSync(receipt) && !fs.existsSync(reservation), 'Submission already attempted. Check the existing deployment.');
    check(!fs.existsSync(path.join(directory, 'stopped')), 'Submission already stopped for this attempt');
    let intent, name, input;
    try {
        intent = fs.readFileSync(path.join(directory, 'intent'), 'utf8');
        const {files} = JSON.parse(intent);
        check(GITHUB_ACTIONS === 'true' && GITHUB_REPOSITORY && RESUME === 'false' && exists(file) &&
            SIGNED_SHA256 && sha256.test(archive) && hash(Buffer.from(intent)) === digest &&
            intent === intentText(MODULES, SHA256, SIGNED_SHA256, files) &&
            fileDigest(file) === SIGNED_SHA256, 'Expected signed bundle and matching workflow intent');
        inventoryMap(files, releasePlan([MODULES]).targets);
        name = encodeURIComponent(path.basename(GITHUB_REPOSITORY) + '-' + resolveVersion('release'));
        input = 'Authorization: ' + authorization() + '\n';
        if (process.env.GITHUB_REF_TYPE === 'tag') {
            const tag = process.env.GITHUB_REF_NAME;
            check(tag, 'Missing tag verification context');
            resolveVersion('release', version, tag);
            await verifyTag(tag, process.env.GITHUB_SHA);
        }
    } catch (error) {
        if (!fs.existsSync(receipt) && !fs.existsSync(reservation)) stopped(digest);
        throw error;
    }
    /*
     * Reserve the attempt before curl starts. An exclusive reservation
     * blocks a second POST even if the first response is lost or malformed.
     */
    try {
        fs.writeFileSync(reservation, '', {flag: 'wx'});
    } catch (error) {
        if (error.code === 'EEXIST') throw Error('Submission already attempted. Check the existing deployment.');
        throw error;
    }
    let id;
    try {
        id = run('curl', ['--disable', '--fail-with-body', '--silent', '--show-error', '--connect-timeout', '15',
            '--max-time', '600', '--header', '@-', '--form', 'bundle=@' + file + ';type=application/octet-stream',
            publisher + '/upload?publishingType=AUTOMATIC&name=' + name], {env: environment, input}).trim();
    } catch {
        throw Error('Central upload outcome unknown. Reconcile with Central before starting another run.');
    }
    check(deploymentId.test(id), 'Invalid deployment ID. Reconcile with Central before retrying.');
    /*
     * Expose the complete receipt in one operation. Keep the reservation even if
     * output delivery fails so the runner cannot submit this attempt twice.
     */
    console.error('Central accepted deployment ' + id);
    console.log(id);
    fs.writeFileSync(reservation, JSON.stringify({format: 2, deployment: id, archive, digest, intent}), {flush: true});
    fs.linkSync(reservation, receipt);
}

/**
 * Read an authenticated deployment, retrying only transient status requests.
 * Reject malformed documents, mismatched IDs and unknown states before deciding
 * whether to resume, wait for publication or replace a rejected deployment.
 *
 * @param {string} id Deployment ID from the retained receipt.
 * @param {string} token Publisher authorization value.
 * @returns {Promise<{deploymentId: string, deploymentState: string, purls?: string[]}>}
 *     Portal response checked against the requested ID and recognized deployment states.
 */
async function deployment(id, token) {
    check(deploymentId.test(id), 'Invalid Central deployment ID');
    const status = await readStatus(publisher + '/status?id=' + id, token, false, 'POST');
    check(status?.deploymentId === id && (pendingStates.has(status.deploymentState) ||
        ['PUBLISHED', 'FAILED'].includes(status.deploymentState)), 'Invalid status for deployment ' + id);
    return status;
}

/**
 * A re-created full tag can outlive both Actions records. Only a unique, published
 * Portal batch with the exact release name and coordinates can be reused. Rebuild
 * the expected inventory from the verified ZIP for independent repository checks.
 * An incomplete or ambiguous match must never authorize a replacement upload.
 */
async function publishedTag(token, plan, archive, prior) {
    const name = path.basename(process.env.GITHUB_REPOSITORY) + '-' + version;
    const page = await readStatus(publisher + '/deployments?deploymentName=' + encodeURIComponent(name), token);
    check(Array.isArray(page?.deployments) && page.page === 0 && page.deployments.length === page.totalResultCount,
        'Incomplete Central deployment history for ' + name);
    const matches = page.deployments.filter(item => item.deploymentName === name && item.deploymentState !== 'FAILED');
    if (!matches.length) return false;
    check(matches.length === 1, 'Ambiguous Central deployments for ' + name);
    const id = matches[0].deploymentId;
    const status = await deployment(id, token);
    check(status.deploymentName === name, 'Unexpected Central deployment name');
    published(status, plan.targets, undefined, true);
    await readArchive(archive, (file, digest, bytes, size) => prior.push([file, size, digest]));
    inventoryMap(prior.sort((a, b) => compare(a[0], b[0])), plan.targets);
    console.error('::notice::Found a published Central deployment without Actions records. Verifying every file against the tag build.');
    return id;
}

/**
 * Check each batch against its own Portal inventory before counting any of its modules.
 *
 * @param {Awaited<ReturnType<typeof deployment>>} status Portal deployment details.
 * @param {ReturnType<typeof plan>} targets Expected modules in this batch.
 * @param {ReturnType<typeof inventoryMap>} [files] Bound hashes for independent repository verification.
 * @param {boolean} [recovered] A manually supplied deployment ID requires independent Portal coordinates.
 */
function published({deploymentState, purls}, targets, files, recovered = false) {
    check(deploymentState === 'PUBLISHED', 'Deployment is not published');
    if (purls === undefined) {
        check(!recovered, 'Recovery requires published Maven coordinates from Central');
        check(files && targets.flatMap(artifacts).every(name => files.has(name)),
            'Missing published coordinates and verifiable file inventory');
        console.error('::warning::Central omitted package URLs. Verifying publication against the recorded file inventory.');
        return;
    }
    verifyCoordinates(purls, targets);
}

/**
 * Central can list a module both with and without its Maven packaging qualifier.
 * Accept only the exact type declared by that module and reject duplicate URLs.
 *
 * @param {string[]} purls Package URLs returned by the Portal.
 * @param {ReturnType<typeof plan>} targets Original modules belonging to this deployment.
 */
function verifyCoordinates(purls, targets) {
    const mismatch = 'Published Maven coordinates do not match the selected release';
    check(Array.isArray(purls), mismatch);
    const remaining = new Set(purls);
    check(remaining.size === purls.length, mismatch + ' (duplicate package URL)');
    let qualified = 0;
    for (const {group, artifact, packaging} of targets) {
        const id = 'pkg:maven/' + group + '/' + artifact + '@' + version;
        const typed = remaining.delete(id + '?type=' + packaging);
        if (typed) qualified++;
        check(remaining.delete(id) || typed, mismatch + ' (missing ' + id + ')');
    }
    check(remaining.size === 0, mismatch + ' (unexpected package URLs: ' + remaining.size + ')');
    if (qualified) console.error('::warning::Matched ' + qualified + ' type-qualified Central package URLs to Maven packaging.');
}

/**
 * Resolve one intent and receipt from the same run. Validate the originating
 * workflow and both digests before sending its deployment ID to Central.
 *
 * @param {Object} item Retained intent metadata.
 * @param {Object} receipt Corresponding deployment receipt metadata.
 * @param {Object} current Current workflow run.
 * @param {string} token Publisher authorization value.
 * @param {Object} [recoveryRun] Original workflow run already verified during receipt recovery.
 * @returns {Promise<ReturnType<typeof parseIntent> & {status: Awaited<ReturnType<typeof deployment>>,
 *     recovered: boolean, acceptance?: Object}>}
 *     Batch identity, Portal status, recovery origin and verified rejection evidence when available.
 */
async function submission(item, receipt, current, token, recoveryRun) {
    const {id, head_sha} = item.workflow_run;
    const [originRun, proof] = await Promise.all([
        recoveryRun ?? (id === current.id ? current : actions('runs/' + id)), receipt.proof ?? receipt.record ?? recordText(receipt, 'receipt')
    ]);
    check(originRun.id === id && originRun.workflow_id === current.workflow_id &&
        originRun.head_sha === head_sha,
        'Unverifiable workflow or commit for this version');
    let reference, text, acceptance, rejected = false;
    if (proof.startsWith('{')) {
        const evidence = JSON.parse(proof);
        check(item.size_in_bytes > 0 && item.size_in_bytes <= 65536 && evidence.format === 2 &&
            item.digest === 'sha256:' + evidence.archive &&
            sha256.test(evidence.archive) && evidence.intent.startsWith('{') &&
            hash(Buffer.from(evidence.intent)) === evidence.digest, 'Changed intent or receipt');
        rejected = evidence.rejected === true;
        if (rejected) {
            check(recoveryRun && !receipt.proof, 'Unexpected rejection record');
            acceptance = evidence.acceptance;
        }
        reference = evidence.deployment;
        text = evidence.intent;
    } else {
        check(proof.endsWith('\n'), 'Invalid legacy receipt');
        reference = proof.slice(0, -1);
        text = await recordText(item, 'intent');
        check(!text.startsWith('{'), 'Versioned intent requires a matching receipt');
    }
    check(rejected || receipt.workflow_run.head_sha === head_sha, 'Different commit for a recovered receipt');
    const data = parseIntent(text, originRun);
    const status = await deployment(reference, token);
    if (recoveryRun) {
        if (rejected) {
            check(status.deploymentState === 'FAILED', 'Recovered rejection changed state');
            if (acceptance !== undefined || receipt.workflow_run.head_sha !== head_sha)
                await verifyRejection(originRun, data.attempt, reference, acceptance, receipt.workflow_run);
        } else if (receipt.proof && status.deploymentState === 'FAILED')
            acceptance = await verifyRejection(originRun, data.attempt, reference);
        else check(status.deploymentState === 'PUBLISHED', 'Recovery requires a confirmed terminal deployment');
    }
    return {...data, status, acceptance, recovered: Boolean(recoveryRun)};
}

/**
 * Record a skipped POST for this attempt only. A later attempt cannot use
 * its own failure marker to clear a previous upload of unknown outcome.
 *
 * @param {string} [expected] Signing step digest if the local intent is no longer readable.
 * @returns {void} Writes the proof to the runner's existing record directory.
 */
function stopped(expected) {
    const {GITHUB_RUN_ID: origin, GITHUB_SHA: sha, GITHUB_RUN_ATTEMPT: attempt, RUNNER_TEMP} = process.env;
    const directory = path.join(RUNNER_TEMP, 'central-records');
    fs.mkdirSync(directory, {recursive: true});
    const intent = path.join(directory, 'intent');
    check(!fs.existsSync(path.join(directory, 'reservation')) && !fs.existsSync(path.join(directory, 'receipt')),
        'Cannot prove a skipped upload after reservation');
    const digest = sha256.test(expected) ? expected : exists(intent) ? fileDigest(intent) : null;
    fs.writeFileSync(path.join(directory, 'stopped'), JSON.stringify({
        origin,
        sha,
        attempt,
        version,
        digest
    }), {flag: 'wx'});
}

/**
 * Verify one skipped attempt against its run, revision and any retained intent.
 *
 * @param {Object} run Originating workflow run.
 * @param {string} attempt Attempt recorded at signing.
 * @param {string} [digest] Required digest when replacing an orphan intent.
 * @returns {Promise<boolean>} Whether the exact attempt provably skipped submission.
 */
async function skipped(run, attempt, digest) {
    const item = (await records('central-not-submitted-' + run.id + '-' + attempt)).get(run.id);
    if (!item || item.workflow_run.head_sha !== run.head_sha) return false;
    const proof = JSON.parse(await recordText(item, 'stopped'));
    return proof.origin === String(run.id) && proof.attempt === String(attempt) && proof.sha === run.head_sha &&
        proof.version === version && (!digest || proof.digest === digest);
}

/**
 * Locate the publishing job and composite step of one completed workflow attempt.
 * Refuse incomplete pages, duplicate labels and changes to the original commit.
 *
 * @param {Object} run Originating workflow run.
 * @param {string} attempt Attempt number bound to the recorded intent.
 * @returns {Promise<Object>} Job and matching composite steps.
 */
async function publishingJob(run, attempt) {
    const {CENTRAL_JOB, CENTRAL_STEP} = process.env;
    check(CENTRAL_JOB && CENTRAL_STEP, 'Missing workflow recovery labels');
    const history = await actions('runs/' + run.id + '/attempts/' + attempt + '/jobs?per_page=100');
    const jobs = history.jobs.filter(job => job.name === CENTRAL_JOB);
    const job = jobs[0];
    check(history.total_count === history.jobs.length && jobs.length === 1 && job.head_sha === run.head_sha &&
        job.status === 'completed', 'Inconclusive submission history for attempt ' + attempt);
    return {job, steps: (job.steps || []).filter(step => step.name === CENTRAL_STEP)};
}

/**
 * Bind a lost receipt to an independent acceptance record from the original job.
 * Neither a manually supplied ID nor an unrelated failed deployment can clear an intent.
 *
 * @param {Object} run Verified original run.
 * @param {string} attempt Signed intent attempt.
 * @param {string} id Deployment ID whose terminal failure the Portal confirmed.
 * @param {Object} [saved] Acceptance retained inside the verified recovery artifact.
 * @param {Object} [source] Workflow run that wrote that artifact.
 * @returns {Promise<Object>} Original publishing job and deployment bound to the manual recovery run.
 */
async function verifyRejection(run, attempt, id, saved, source) {
    const {job, steps} = await publishingJob(run, attempt);
    check(Number.isSafeInteger(job.id) && job.run_id === run.id && String(job.run_attempt) === attempt &&
        steps.length === 1 && steps[0].conclusion && steps[0].conclusion !== 'skipped',
        'Unverified original publishing job');
    /*
     * The recovery artifact is checked against GitHub's digest, the original intent
     * and the manual workflow before reaching this point. Recheck the original job
     * independently, but require its raw log only when obtaining the first proof.
     */
    if (saved !== undefined) {
        check(saved?.job === job.id && saved.origin === run.id && saved.attempt === attempt &&
            saved.sha === run.head_sha && saved.deployment === id && saved.recovery === source.id &&
            saved.commit === source.head_sha && saved.workflow === run.workflow_id,
            'Mismatched retained Central acceptance');
        return saved;
    }
    const log = await actions('jobs/' + job.id + '/logs', true);
    const accepted = [...log.toString('utf8').matchAll(
        /^(?:\d{4}-\d\d-\d\dT[\d:.]+Z )?Central accepted deployment (\S+)\r?$/gm)];
    check(accepted.length === 1 && accepted[0][1] === id,
        'No unique acceptance record for the rejected deployment. Reconcile with Central.');
    return {
        job: job.id, origin: run.id, attempt, sha: run.head_sha, deployment: id, workflow: run.workflow_id,
        recovery: Number(process.env.GITHUB_RUN_ID), commit: process.env.GITHUB_SHA
    };
}

/**
 * Reconcile unmatched intents without granting permission to repeat an upload.
 * Manual recovery binds a terminal deployment to its original signed intent.
 * Preserve rejections separately from receipts verified against published files.
 * Unrelated modules may proceed when an authenticated batch is disjoint.
 *
 * @param {Map<number, object>} intents Retained intents indexed by run.
 * @param {Map<number, object>} receipts Retained responses indexed by run.
 * @param {Object} current Current workflow run.
 * @param {ReturnType<typeof releaseIndex>} plan Modules selected for the current build.
 * @param {string} digest Verified unsigned ZIP digest.
 * @returns {Promise<Object>} Skipped batch, optional new receipt and authenticated recovery origins.
 */
async function reconcile(intents, receipts, current, plan, digest) {
    for (const id of receipts.keys()) check(intents.has(id), 'Central receipt has no matching intent');
    const recovery = process.env.CENTRAL_RECOVERY;
    const [origin, reference] = recovery?.split(':') || [];
    if (recovery) check(process.env.GITHUB_EVENT_NAME === 'workflow_dispatch' &&
        /^[1-9]\d*$/.test(origin) && deploymentId.test(reference) && recovery === origin + ':' + reference,
        'Expected manual recovery with RUN_ID:DEPLOYMENT_ID');
    const recoveredRuns = new Map();
    let replace, restored;
    for (const [id, item] of intents) {
        if (receipts.has(id)) continue;
        const run = id === current.id ? current : await actions('runs/' + id);
        const text = await recordText(item, 'intent');
        const data = parseIntent(text, run);
        check(run.id === id && run.workflow_id === current.workflow_id && run.head_sha === item.workflow_run.head_sha &&
            data.attempt && (id !== current.id || Number(data.attempt) < Number(process.env.GITHUB_RUN_ATTEMPT)),
            'Unverifiable Central submission');
        const checksum = hash(Buffer.from(text));
        if (await skipped(run, data.attempt, checksum)) {
            if (id === current.id) replace = data;
            intents.delete(id);
            continue;
        }
        const batch = releasePlan([data.modules], plan.coordinates);
        check(batch.targets.map(m => m.directory).join(' ') === data.modules, 'Invalid recorded module order');
        inventoryMap(data.files, batch.targets);
        const previous = await records('central-' + version + '-recovery-' + id);
        check(previous.size <= 1, 'Ambiguous recovery evidence');
        /*
         * A corrected build may reconcile an older rejection. Keep the original intent
         * intact until the Portal state and the originating job's acceptance are verified.
         */
        if (!previous.size && origin !== data.origin)
            check(data.sha === current.head_sha, 'Different commit for an unconfirmed submission');
        if (origin === data.origin) {
            check(data.modules === plan.targets.map(m => m.directory).join(' '),
                'Recovery requires the original module selection');
            restored = {origin, reference};
        }
        if (previous.size) {
            const [receipt] = previous.values();
            const source = await actions('runs/' + receipt.workflow_run.id);
            check(source.id === receipt.workflow_run.id && source.workflow_id === current.workflow_id &&
                source.head_sha === receipt.workflow_run.head_sha && source.event === 'workflow_dispatch',
                'Unverifiable recovery source');
            const proof = await recordText(receipt, 'receipt');
            check(JSON.parse(proof).intent === text, 'Recovery intent differs from the recorded submission');
            receipts.set(id, {...receipt, record: proof});
        } else if (origin === data.origin) {
            restored.proof = JSON.stringify({
                format: 2, deployment: reference, archive: item.digest.slice(7),
                digest: checksum, intent: text
            });
            receipts.set(id, {workflow_run: item.workflow_run, proof: restored.proof});
        } else {
            check(id !== current.id && batch.targets.every(m => !plan.selected.has(m.directory)),
                'Unconfirmed Central submission in run ' + id + '. Reconcile the deployment before retrying.');
            intents.delete(id);
            continue;
        }
        recoveredRuns.set(id, run);
    }
    check(!recovery || restored, 'No matching unconfirmed submission for recovery');
    return {replace, restored, recoveredRuns};
}

/**
 * Bind the unsigned build to a previous Central submission or prepare one new intent.
 * Only a complete tag may span earlier batches. Validate their exact contents
 * before signing the remaining modules or resuming a fully covered release.
 * Rejected receipts do not count towards coverage or authorize automatic uploads.
 *
 * @param {string} archive Verified workflow ZIP.
 * @param {string} digest Build job's expected SHA-256.
 * @param {string} selection Modules in canonical build order.
 * @returns {Promise<void>} Resolves after the local handoff and step outputs are ready.
 */
async function bind(archive, digest, selection) {
    const {GITHUB_RUN_ID, GITHUB_SHA, GITHUB_OUTPUT, GITHUB_RUN_ATTEMPT, RUNNER_TEMP} = process.env;
    check(/^[1-9]\d*$/.test(GITHUB_RUN_ID) && /^[1-9]\d*$/.test(GITHUB_RUN_ATTEMPT), 'Invalid workflow attempt');
    const token = authorization();
    delete process.env.GH_TOKEN;
    const plan = releasePlan([selection]);
    check(plan.targets.map(m => m.directory).join(' ') === selection && /^[a-f0-9]{64}$/.test(digest),
        'Invalid build selection or digest');
    check(exists(archive) && fileDigest(archive) === digest, 'Unsigned archive digest mismatch');
    const [current, intents, receipts] = await Promise.all([actions('runs/' + GITHUB_RUN_ID),
        records('central-' + version + '-intent'), records('central-' + version + '-receipt')]);
    check(String(current.id) === GITHUB_RUN_ID && String(current.run_attempt) === GITHUB_RUN_ATTEMPT &&
        current.head_sha === GITHUB_SHA && Number.isSafeInteger(current.workflow_id), 'Unexpected workflow revision or attempt');
    const {replace, restored, recoveredRuns} = await reconcile(intents, receipts, current, plan, digest);
    const directory = path.join(RUNNER_TEMP, 'central-records');
    fs.mkdirSync(directory, {recursive: true});
    const known = new Map([...plan.coordinates.values()].map(m => [m.directory, m]));
    const submitted = new Set(), covered = new Set(), pending = [], failures = [], deployments = new Set();
    const fullTag = process.env.GITHUB_REF_TYPE === 'tag' && plan.selected.size === known.size;
    const overlaps = [], prior = [], indexed = [];
    let resume = false, resumedRecovery = false;
    const entries = [...intents.values()];
    /*
     * Process four batches at a time, preserving API order for conflict checks.
     * Never write a handoff until every historical record has passed verification.
     */
    for (let first = 0; first < entries.length; first += 4) {
        const batches = await Promise.all(entries.slice(first, first + 4).map(item => {
            const id = item.workflow_run.id;
            return submission(item, receipts.get(id), current, token, recoveredRuns.get(id));
        }));
        for (const {origin, sha, modules, checksum, status, acceptance, recovered, files: rows} of batches) {
            const id = status.deploymentId;
            check(!deployments.has(id), 'Duplicate Central deployment receipt');
            deployments.add(id);
            const batch = modules.split(' ');
            check(new Set(batch).size === batch.length && batch.every(name => known.has(name)),
                'Duplicate or unknown module in the retained deployment');
            const targets = batch.map(name => known.get(name));
            const files = rows && inventoryMap(rows, targets);
            const overlap = batch.some(name => plan.selected.has(name));
            if (status.deploymentState === 'FAILED') {
                check(origin !== GITHUB_RUN_ID, 'Central rejected ' + id + '. Start a new manual run for the same batch.');
                if (status.purls !== undefined) verifyCoordinates(status.purls, targets);
                if (recovered && restored?.origin === origin) {
                    check(restored.reference === id, 'Recovery ID differs from the retained rejection');
                    restored.rejected = true;
                    restored.acceptance = acceptance;
                }
                if (overlap) failures.push(batch);
                continue;
            }
            check(sha === GITHUB_SHA, 'Different commit for this version. Reconcile previous submissions.');
            if (recovered && restored?.origin === origin)
                check(checksum === digest, 'Recovery requires the original modules and build digest');
            for (const name of batch) {
                check(!submitted.has(name), 'Duplicate submission module ' + name);
                submitted.add(name);
            }
            if (files || overlap) indexed.push(...batch);
            if (files) prior.push(...rows);
            if (status.deploymentState === 'PUBLISHED') {
                published(status, targets, files, recovered);
                for (const name of batch) covered.add(name);
            }
            check(origin !== GITHUB_RUN_ID || overlap, 'Existing run has a different selection');
            if (overlap) {
                check(batch.every(name => plan.selected.has(name)), 'Incomplete Central batch');
                overlaps.push({origin, id, targets, modules, checksum, files, recovered});
            }
            if (pendingStates.has(status.deploymentState)) pending.push({id, targets, files});
        }
    }
    if (fullTag && !entries.length && !replace) {
        resume = await publishedTag(token, plan, archive, prior);
        if (resume) {
            resumedRecovery = true;
            for (const name of plan.selected) {
                submitted.add(name);
                covered.add(name);
                indexed.push(name);
            }
        }
    }
    const missing = plan.targets.filter(mod => !submitted.has(mod.directory));
    if (overlaps.length) {
        if (overlaps.length === 1 && overlaps[0].modules === selection) {
            check(overlaps[0].checksum === digest, 'Changed build for the existing deployment');
            await splitArchive(archive, plan, overlaps, [], directory, prior);
        } else {
            check(fullTag, 'Overlapping Central submission. Select a disjoint or identical batch.');
            archive = await splitArchive(archive, plan, overlaps, missing, directory, prior);
            if (missing.length) digest = fileDigest(archive);
        }
        if (missing.length) {
            selection = missing.map(mod => mod.directory).join(' ');
        } else {
            const previous = overlaps.find(item => item.origin === GITHUB_RUN_ID) || overlaps[0];
            resume = previous.id;
            resumedRecovery = previous.recovered;
            selection = previous.modules;
            digest = previous.checksum;
        }
    }
    if (restored && !restored.rejected) check(resume === restored.reference, 'Recovery cannot authorize a new submission');
    if (restored?.proof) {
        fs.mkdirSync(path.join(directory, 'restored'));
        const proof = JSON.parse(restored.proof);
        if (restored.rejected) {
            check(restored.acceptance, 'Missing verified Central acceptance');
            proof.rejected = true;
            proof.acceptance = restored.acceptance;
        }
        fs.writeFileSync(path.join(directory, 'restored', 'receipt'), JSON.stringify(proof), {flag: 'wx'});
        fs.appendFileSync(GITHUB_OUTPUT, (restored.rejected ? 'rejected=' : 'restored=') + restored.origin + '\n');
    }
    if (!resume) {
        check(!receipts.has(current.id), 'A different batch already has a receipt in this run');
        if (replace) check(replace.modules === selection && replace.checksum === digest,
            'Changed batch for the skipped submission');
    }
    const retry = new Set(missing.map(mod => mod.directory));
    const rejected = failures.filter(batch => batch.some(name => retry.has(name)));
    if (rejected.length) {
        check(process.env.GITHUB_EVENT_NAME === 'workflow_dispatch' && rejected.every(batch =>
            batch.length === retry.size && new Set(batch).size === batch.length &&
            batch.every(name => retry.has(name))),
            'Retry a rejected deployment in a new manual run selecting exactly the rejected modules.');
    }
    /*
     * Independent partial releases need not wait for unrelated batches. A final
     * tag can only proceed once every earlier batch has passed its Portal check.
     */
    if (finalTag(known.values(), plan.selected, submitted)) {
        const deadline = Date.now() + 1800000;
        const currentIndex = pending.findIndex(batch => batch.id === resume);
        if (currentIndex >= 0) pending.splice(currentIndex, 1);
        for (let first = 0; first < pending.length; first += 4)
            await Promise.all(pending.slice(first, first + 4).map(async ({id, targets, files}) => {
                published(await waitForPublication(id, token, deadline), targets, files);
            }));
        for (const {targets} of pending)
            for (const target of targets) covered.add(target.directory);
    }
    /*
     * A skipped submit step proves no upload ran. For earlier failures the
     * workflow attempt must show a skipped publish job or a skipped composite.
     * Missing or truncated history never authorizes another POST.
     */
    for (let attempt = 1; !resume && attempt < Number(GITHUB_RUN_ATTEMPT); attempt++) {
        if (String(attempt) === replace?.attempt || await skipped(current, String(attempt))) continue;
        const {job, steps} = await publishingJob(current, String(attempt));
        check(job.conclusion === 'skipped' || (steps.length === 1 && steps[0].conclusion === 'skipped'),
            'Inconclusive submission history for attempt ' + attempt + '. Check Central before retrying.');
    }
    const modules = [...covered].join(' ');
    const evidence = JSON.stringify({
        format: 2, selection, resume, recovered: resumedRecovery, covered: modules, indexed,
        files: prior.sort((a, b) => compare(a[0], b[0]))
    });
    const catalog = '2:' + prior.length + ':' + hash(Buffer.from(evidence));
    fs.writeFileSync(path.join(directory, 'prior'), evidence, {flag: 'wx'});
    if (resume) fs.writeFileSync(path.join(directory, 'receipt'), resume + '\n', {flag: 'wx'});
    else fs.writeFileSync(path.join(directory, 'intent'),
        intentText(selection, digest), {flag: 'wx'});
    const outputs = resume ? ['deployment-id=' + resume] : ['archive=' + archive, 'sha256=' + digest];
    fs.appendFileSync(GITHUB_OUTPUT, ['resume=' + Boolean(resume), 'replace=' + Boolean(replace), 'covered=' + modules, 'catalog=' + catalog,
        'modules=' + selection, ...outputs, ''].join('\n'));
}

/**
 * Wait for a definitive Portal result within the caller's publication deadline.
 *
 * @param {string} id Deployment ID under verification.
 * @param {string} token Publisher authorization value.
 * @param {number} deadline Absolute deadline in milliseconds.
 * @returns {ReturnType<typeof deployment>} Portal response once the deployment is published.
 */
async function waitForPublication(id, token, deadline) {
    while (Date.now() < deadline) {
        const status = await deployment(id, token);
        if (status.deploymentState === 'PUBLISHED') return status;
        if (status.deploymentState === 'FAILED') {
            console.error(JSON.stringify(status.errors || {}));
            throw Error('Maven Central rejected deployment ' + id + '. Retry the same batch in a new manual run.');
        }
        await delay(5000);
    }
    throw Error('Timed out waiting for Maven Central deployment ' + id);
}

/**
 * Bind local submission evidence to the uploaded intent and this exact runner attempt.
 *
 * @param {Object} record Decoded deployment receipt or complete reservation.
 * @param {string} selection Ordered module directories.
 * @returns {ReturnType<typeof parseIntent>} Validated signed intent.
 */
function receiptIntent(record, selection) {
    check(record.format === 2 && deploymentId.test(record.deployment) &&
        record.digest === process.env.INTENT_SHA256 && record.archive === process.env.INTENT_ARCHIVE &&
        sha256.test(record.archive) && typeof record.intent === 'string' &&
        record.digest === hash(Buffer.from(record.intent)), 'Changed deployment receipt');
    const intent = parseIntent(record.intent, {
        id: process.env.GITHUB_RUN_ID, head_sha: process.env.GITHUB_SHA,
        run_attempt: Number(process.env.GITHUB_RUN_ATTEMPT)
    });
    check(intent.attempt === process.env.GITHUB_RUN_ATTEMPT && intent.modules === selection,
        'Deployment receipt belongs to a different batch');
    return intent;
}

/**
 * Restore a fully written reservation when the runner could not expose its receipt.
 * Never upload again, overwrite a receipt or treat an empty reservation as proof of success.
 *
 * @param {string} id Deployment ID received from the original upload command.
 * @returns {string} Deployment ID retained for the next polling attempt.
 */
function recover(id) {
    const {RUNNER_TEMP, MODULES, SHA256, SIGNED_SHA256} = process.env;
    const directory = path.join(RUNNER_TEMP, 'central-records');
    const reservation = path.join(directory, 'reservation'), receipt = path.join(directory, 'receipt');
    check(exists(reservation) && !fs.existsSync(receipt), 'Expected an uncommitted Central reservation');
    const record = JSON.parse(fs.readFileSync(reservation, 'utf8'));
    check(record.deployment === id, 'Reservation does not match the accepted deployment');
    const intent = receiptIntent(record, MODULES);
    check(intent.checksum === SHA256 && intent.signed === SIGNED_SHA256 &&
        record.intent === fs.readFileSync(path.join(directory, 'intent'), 'utf8'), 'Changed signed submission');
    inventoryMap(intent.files, releasePlan([MODULES]).targets);
    fs.renameSync(reservation, receipt);
    return record.deployment;
}

/**
 * Authenticate the handoff from bind before trusting any historical or current file.
 * Even an empty legacy inventory needs an explicit format, entry count and digest.
 * A fresh submission must also match the signing and intent upload step outputs.
 *
 * @param {ReturnType<typeof releaseIndex>} release Release plan for this confirmation.
 * @param {string} [id] Deployment being polled. Omit only during pre-signing validation.
 * @returns {{files: ReturnType<typeof inventoryMap>, recovered: boolean}} Inventory and ID provenance.
 */
function catalog(release, id) {
    const directory = path.join(process.env.RUNNER_TEMP, 'central-records');
    const evidence = fs.readFileSync(path.join(directory, 'prior'));
    const data = JSON.parse(evidence.toString('utf8'));
    const selection = release.targets.map(mod => mod.directory).join(' ');
    check(data.format === 2 && typeof data.recovered === 'boolean' && (!data.recovered || data.resume === id) &&
        data.selection === selection && data.covered === process.env.CENTRAL_PRIOR_MODULES &&
        process.env.CENTRAL_CATALOG === '2:' + data.files.length + ':' + hash(evidence), 'Changed publication catalog');
    const known = new Map([...release.coordinates.values()].map(mod => [mod.directory, mod]));
    check(new Set(data.indexed).size === data.indexed.length && data.indexed.every(name => known.has(name)),
        'Invalid historical module selection');
    const files = inventoryMap(data.files, data.indexed.map(name => known.get(name)));
    if (id === undefined) {
        check(data.resume === false, 'Cannot sign an existing submission');
        return {files, recovered: false};
    }
    const proof = fs.readFileSync(path.join(directory, 'receipt'), 'utf8');
    if (data.resume === false) {
        const record = JSON.parse(proof);
        check(record.deployment === id, 'Unexpected deployment ID');
        const intent = receiptIntent(record, selection);
        for (const [name, entry] of inventoryMap(intent.files, release.targets)) {
            check(!files.has(name), 'Duplicate publication evidence for ' + name);
            files.set(name, entry);
        }
    } else check(data.resume === id && proof === id + '\n', 'Unexpected resumed deployment');
    return {files, recovered: data.recovered};
}

/**
 * Check repository evidence independently of the Portal status. A repository
 * without a SHA-256 sidecar or a reliable matching size must serve the exact
 * artifact bytes. An ambiguous HEAD response must never qualify a later retry.
 * Retry transient reads within the caller's propagation window.
 *
 * @param {string} name Approved repository-relative filename.
 * @param {{size: number, digest: string}} [expected] Bound SHA-256 and byte count for a versioned record.
 * @param {Set<string>} visible Files whose HEAD check already succeeded.
 * @param {number} deadline Absolute propagation deadline.
 * @returns {Promise<void>} Resolves after verifying the published content.
 */
async function verifyRemote(name, expected, visible, deadline) {
    const url = repositoryUrl + name;
    const options = {
        redirect: 'manual',
        signal: AbortSignal.timeout(Math.max(1, Math.min(60000, deadline - Date.now())))
    };
    try {
        if (!visible.has(name)) {
            const response = await fetch(url, {...options, method: 'HEAD'});
            await response.body?.cancel();
            if (response.status !== 200) throw repositoryError(response.status, name);
            const length = response.headers.get('content-length');
            const encoding = response.headers.get('content-encoding');
            if (!expected || ((!encoding || encoding.toLowerCase() === 'identity') && length === String(expected.size)))
                visible.add(name);
        }
        if (!expected) return;
        const checksum = await fetch(url + '.sha256', options);
        if (checksum.status === 200) {
            check((await checksum.text()).trim().toLowerCase() === expected.digest, 'Repository digest mismatch: ' + name);
            if (visible.has(name)) return;
        } else {
            await checksum.body?.cancel();
            if (checksum.status !== 404) throw repositoryError(checksum.status, name);
        }
        const response = await fetch(url, options);
        if (response.status !== 200) {
            await response.body?.cancel();
            throw repositoryError(response.status, name);
        }
        const digest = crypto.createHash('sha256');
        let size = 0;
        for await (const bytes of response.body) {
            size += bytes.length;
            check(size <= expected.size, 'Repository size mismatch: ' + name);
            digest.update(bytes);
        }
        check(size === expected.size && digest.digest('hex') === expected.digest, 'Repository content mismatch: ' + name);
        visible.add(name);
    } catch (error) {
        if (transientRead(error)) error.missing = true;
        throw error;
    }
}

/**
 * Classify a repository read failure without treating a rejected request as propagation.
 *
 * @param {number} status Repository response code.
 * @param {string} name Repository-relative artifact name.
 * @returns {Error} Failure with a retry flag for transient or missing files.
 */
function repositoryError(status, name) {
    const error = Error('Repository HTTP ' + status + ' for ' + name);
    error.missing = status === 404 || transientStatus.has(status);
    return error;
}

/**
 * A final tag must account for every omitted module in the same version.
 *
 * @param {Iterable<ReturnType<typeof project>>} modules Complete coordinate index.
 * @param {Set<string>} selected Current batch.
 * @param {Set<string>} covered Modules submitted by earlier batches.
 * @returns {boolean} Whether every coordinate belongs to this publication.
 */
function finalTag(modules, selected, covered) {
    return process.env.GITHUB_REF_TYPE === 'tag' &&
        [...modules].every(mod => selected.has(mod.directory) || covered.has(mod.directory));
}

/**
 * Include only direct, required dependencies with authenticated historical files
 * in a partial poll. A complete tag already inspects the entire project.
 *
 * @param {ReturnType<typeof releaseIndex>} release Current deployment selection.
 * @param {ReturnType<typeof inventoryMap>} inventory File evidence retained from previous deployments.
 * @param {Set<string>} covered Previously published module directories.
 * @returns {Set<string>} Required historical files for this deployment.
 */
function priorDependencies(release, inventory, covered) {
    const result = new Set();
    if (!inventory.size || ![...covered].some(name => !release.selected.has(name))) return result;
    for (const target of release.targets) {
        const mod = release.coordinates.get(target.group + ':' + target.artifact);
        const {properties, versions} = sourceModel(mod, release);
        const refs = mod.dropDependencies ? [] : mod.doc.rows(needed, edgeFields);
        if (mod.packaging === 'pom') refs.push(parentCoords(mod.doc), ...mod.doc.rows(imports, referenceFields));
        for (const [g, a, v, t, c] of refs) {
            const key = interpolate(g + ':' + a, properties, mod.directory);
            const dep = release.coordinates.get(key);
            if (!dep || release.selected.has(dep.directory) || !covered.has(dep.directory)) continue;
            const ref = v || versions.get(interpolate(dependencyKey(g, a, t, c), properties, key));
            if (ref && interpolate(ref, properties, key) !== version) continue;
            for (const name of dependencyFiles({...dep, classifier: interpolate(c, properties, key)}))
                if (inventory.has(name)) result.add(name);
        }
    }
    return result;
}

/**
 * Check current and earlier tagged batches against the same visibility deadline.
 * Return false only for an intentionally partial publication. Missing files throw
 * a retryable repository error even when they belong to an earlier deployment.
 *
 * @param {ReturnType<typeof releaseIndex>} release Selected release and complete coordinate index.
 * @param {Set<string>} visible Files already observed during this confirmation.
 * @param {ReturnType<typeof inventoryMap>} unverified Inventory entries awaiting repository verification.
 * @param {number} deadline Shared deadline for all confirmation reads.
 * @param {boolean} strict Require authenticated file evidence for every live workflow confirmation.
 * @returns {Promise<boolean>} Whether the entire version is ready to announce.
 */
async function confirmDeployment(release, visible, unverified, deadline, strict) {
    const remaining = [...release.coordinates.values()].filter(m => !release.selected.has(m.directory));
    const covered = new Set(names([process.env.CENTRAL_PRIOR_MODULES || '']));
    const complete = !remaining.length || finalTag(remaining, release.selected, covered);
    const targets = complete ? [...release.targets, ...remaining] : release.targets;
    const files = targets.flatMap(artifacts);
    if (!complete) files.push(...priorDependencies(release, unverified, covered));
    const pending = files.filter(name => !visible.has(name) || unverified.has(name));
    if (strict) for (const name of pending)
        check(unverified.has(name), 'Missing publication digest for ' + name + '. Rebuild the full release tag.');
    let next = 0, failure;

    /**
     * Keep at most four transfers in flight, regardless of whether a sidecar is available.
     * Drain active requests before a retry and give permanent failures precedence.
     *
     * @returns {Promise<void>} Resolves after the queue is drained or a read fails.
     */
    async function verify() {
        while (!failure && next < pending.length) {
            const name = pending[next++];
            try {
                check(Date.now() < deadline, 'Repository verification timed out');
                await verifyRemote(name, unverified.get(name), visible, deadline);
                unverified.delete(name);
            } catch (error) {
                if (!failure || failure.missing) failure = error;
            }
        }
    }

    await Promise.all(Array.from({length: Math.min(4, pending.length)}, verify));
    if (failure) throw failure;
    return complete;
}

/**
 * Confirm a retained status file offline from the Portal or poll a live deployment.
 * Successful HEAD responses are reused only within this invocation. A standalone
 * check uses exit code 75 for propagation delays, preserving the CLI contract.
 *
 * @param {string} input Status file path or live deployment ID.
 * @param {string} selection Selected modules.
 * @param {boolean} live Poll the Portal and wait for all expected coordinates.
 * @param {boolean} wait Retry standalone visibility checks for a bounded interval.
 * @returns {Promise<void>} Writes completion flags only after the checks pass.
 */
async function confirm(input, selection, live, wait) {
    const deadline = Date.now() + 1800000;
    const status = live ? await waitForPublication(input, authorization(), deadline) :
        JSON.parse(fs.readFileSync(input, 'utf8'));
    const release = releasePlan([selection]);
    const strict = live && process.env.GITHUB_ACTIONS === 'true';
    const {files: unverified, recovered} = strict ?
        catalog(release, input) : {files: new Map(), recovered: false};
    published(status, release.targets, unverified, recovered);
    const visible = new Set();
    const pauses = wait ? [5000, 10000, 15000] : [];
    for (; ;) {
        try {
            const complete = await confirmDeployment(release, visible, unverified, deadline, strict);
            if (live) console.log('published=true');
            console.log('available=true\ncomplete=' + complete);
            return;
        } catch (error) {
            if (!error.missing) throw error;
            console.error(error.message);
            if (live) {
                check(Date.now() + 15000 < deadline, 'Repository propagation timed out for deployment ' + input);
                await delay(15000);
            } else if (pauses.length) await delay(pauses.shift());
            else {
                process.exitCode = 75;
                return;
            }
        }
    }
}

/**
 * Dispatch the requested bundle command and write its result to standard output.
 *
 * @param {string[]} argv Command name followed by its arguments.
 * @returns {Promise<void>} Resolves when the selected operation completes.
 */
async function main([cmd, ...args]) {
    switch (cmd) {
        case 'bind':
            check(args.length === 3, 'Expected bind ARCHIVE SHA256 MODULES');
            resolveVersion('release', process.env.RELEASE_VERSION);
            return bind(...args);
        case 'stopped':
            return stopped();
        case 'recover':
            check(args.length === 1 && deploymentId.test(args[0]), 'Expected recover DEPLOYMENT_ID');
            return console.log(recover(args[0]));
        case 'submit':
            check(args.length === 1, 'Expected submit SIGNED_BUNDLE');
            return submit(args[0]);
        case 'poll':
            check(args.length === 2, 'Expected poll DEPLOYMENT_ID MODULES');
            return confirm(args[0], args[1], true, false);
        case 'confirm':
            check(args.length === 2 || (args.length === 3 && args[2] === '--wait'),
                'Expected confirm STATUS MODULES [--wait]');
            return confirm(args[0], args[1], false, args[2] === '--wait');
        case 'verify-tag': {
            const [tag, commit] = args;
            check(args.length === 2 && publishable(tagVersion(tag)), 'Expected verify-tag TAG COMMIT');
            const {GITHUB_API_URL, GITHUB_REPOSITORY} = process.env;
            check(actionsToken && GITHUB_API_URL && GITHUB_REPOSITORY, 'Missing release verification context');
            const endpoint = GITHUB_API_URL + '/repos/' + GITHUB_REPOSITORY + '/releases/tags/' + encodeURIComponent(tag);
            const release = await readStatus(endpoint, 'Bearer ' + actionsToken, false, 'GET', true);
            check(release === null || release.tag_name === tag, 'Unexpected GitHub release');
            await verifyTag(tag, commit);
            console.log(release === null ? 'create' : 'edit');
            return;
        }
        case 'version': {
            const revision = resolveVersion(...args);
            console.log('version=' + revision);
            console.log('is-prerelease=' + revision.includes('-'));
            if (args[0] === 'tag') {
                const ref = 'refs/tags/' + args[2];
                const candidates = new Map();
                const tags = run('git', ['for-each-ref', '--sort=-version:refname',
                    '--format=%(objectname) %(*objectname) %(refname:strip=2)', 'refs/tags']);
                for (const line of tags.trimEnd().split(/\r?\n/)) {
                    const [object, peeled, tag] = line.split(' ');
                    const commit = peeled || object;
                    if (tag && tagVersion(tag) !== revision && publishable(tagVersion(tag)) && !candidates.has(commit))
                        candidates.set(commit, tag);
                }
                const previous = run('git', ['rev-list', '--topo-order', '--skip=1', ref])
                    .split(/\r?\n/).map(commit => candidates.get(commit)).find(Boolean);
                console.log('previous=' + (previous || ''));
            }
            return;
        }
        case 'plan': {
            const github = args[0] === '--github';
            if (github) args.shift();
            const model = discover(args, true);
            const steps = plan(args, model);
            const table = steps.map(({directory, group, artifact, packaging, kind, scope}) =>
                [directory, group, artifact, packaging, kind, scope].join('\t')).join('\n');
            if (github) {
                const selected = [], prerequisites = [];
                for (const step of steps)
                    (step.scope === 'selected' ? selected : prerequisites).push(step.directory);
                fs.appendFileSync(process.env.GITHUB_OUTPUT, [
                    'complete=' + (selected.length === model.projects.length),
                    'modules=' + selected.join(' '), 'prerequisites=' + prerequisites.join(' '),
                    'plan<<END_PLAN', table, 'END_PLAN', ''
                ].join('\n'));
            }
            return console.log(table);
        }
        case 'info':
            return console.log(JSON.stringify(info(args), null, 2));
        case 'verify-parent':
            return verifyParent(...args);
        case 'merge':
            check(args[0] === version, 'Invalid release version');
            resolveVersion('release', args[0]);
            return assemble(args[1], args[2], args.slice(3));
        case 'sign': {
            const publish = args[0] === '--publish';
            if (publish) args.shift();
            check(args.length >= 4, 'Expected sign [--publish] ARCHIVE SHA256 OUTPUT MODULES');
            return assemble(args[0], args[2], args.slice(3), args[1], publish);
        }
        case 'preflight':
            return preflight(...args);
        default:
            throw Error('Expected version, verify-tag, plan, info, verify-parent, sign, merge, preflight, bind, stopped, submit, recover, poll or confirm');
    }
}

/*
 * Handle one private fork request. The CLI never accepts serialized module data
 * from standard input. Rebuild only the process-local readers and caches.
 */
if (require.main === module && process.send && process.argv[2] === '--check-poms') {
    process.once('message', ({version: revision, tree, targets, modules, installed}) => {
        try {
            check(revision === version, 'Version changed during release preparation');
            const coordinates = new Map();
            for (const mod of modules) {
                coordinates.set(mod.group + ':' + mod.artifact, mod);
            }
            const release = releaseIndex(targets, coordinates);
            release.installed = installed;
            validatePoms(release, tree);
            process.send({ok: true});
        } catch (error) {
            process.exitCode = 1;
            process.send({error: error.message});
        }
    });
} else if (require.main === module) {
    main(process.argv.slice(2)).catch(error => {
        console.error('::error::' + error.message);
        process.exitCode = 1;
    });
}
