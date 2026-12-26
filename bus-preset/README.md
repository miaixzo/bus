# Bus Preset

[简体中文](README_CN.md)

Bus Preset packages GraalVM Native Image configuration for the third-party libraries used by Bus. It supplies
reachability metadata for reflection, proxies, JNI and resources, along with class initialization settings.

| Maven coordinate        | Java module  | Runtime dependencies |
|-------------------------|--------------|----------------------|
| `org.miaixz:bus-preset` | `bus.preset` | None                 |

## Use in an application

Bus integration modules that need these settings already depend on `bus-preset`. The `bus-all` JAR embeds the same
resources. Applications using either entry point receive the configuration with their Bus dependencies.

To add the preset JAR directly, import [`bus-bom`](../bus-bom/pom.xml) and declare this dependency. Without the BOM, set
its version to the Bus version used by your application.

```xml
<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-preset</artifactId>
</dependency>
```

Keep the upstream reachability metadata repository enabled in Native Build Tools. Bus Preset supplies the additional
registrations needed by Bus integrations. Build and run your application's native executable to verify its own
configuration. [GraalVM Reachability Metadata](https://www.graalvm.org/latest/reference-manual/native-image/metadata/)

## Where configuration belongs

| Configuration                                                                                                              | Owner                                                     |
|----------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------|
| Supplemental third-party reflection, proxies, JNI, resource declarations and initialization settings (except BC bootstrap) | `bus-preset`, under the owning library's Maven coordinate |
| Bus types and methods, Bus SPI files, auto-configuration lists and JDK registrations used by Bus                           | The Bus component that uses them                          |
| Application types, enums and proxy combinations involving application interfaces                                           | The application                                           |

A Bus method registration stays with its declaring component even when its signature contains third-party parameter
types. Shared `Object` and `Enum` reflection registrations live in [`bus-core`](../bus-core/). Office-specific AWT, font
and ImageIO configuration lives in [`bus-office`](../bus-office/). [`bus-opencv`](../bus-opencv/) ships its own JNI
bindings and native library resources as an independent artifact.

Bouncy Castle provider registration and initialization belong to `bus-crypto`. Its existing `Holder` initializes at
build time so JCA/JCE can capture the provider. `bus-preset` retains only passive BC reflection metadata and does not
force BC into applications that omit it.

## Web applications and optional libraries

Applications select the web server. Keep server-specific workarounds in the consuming build or the upstream metadata
repository. The Servlet API describes a standard contract. Vortex uses Reactor Netty for its listener and gRPC transport
when that integration is active. Applications that previously obtained the Servlet API through `bus-vortex` should
declare their Servlet dependency directly if they need it.

Spring's `BeanUtils.findEditorByConvention` probes a class name ending in `Editor`. A missing class is an expected
result. In a strict native image the lookup itself needs a reflection entry containing only `type`. Keep these
entries with the library defining the target type. The `java.net.InetAddressEditor` probe belongs to `spring-beans`,
which performs the convention lookup. Bus enums remain with the component that declares them.

A `typeReached` condition limits when a registration is available. Verify both early initialization and the path
that uses the optional library, then repeat without that library. Use separate MVC and WebFlux classpaths in addition
to a mixed application. Compare normal and strict Native Image runs with and without Bus before attributing an error
to a preset. Remove an entry once all supported combinations work without it, including builds without upstream
metadata when those are supported.

## Find a library's configuration

Open [`src/main/resources/META-INF/native-image`](src/main/resources/META-INF/native-image/) and follow the library's
Maven group and artifact IDs. For example, Netty's package initialization settings use this layout.

```text
META-INF/native-image/
└── io.netty/
    └── netty-common/
        ├── index.json
        └── 4.2.0.Final/
            └── native-image.properties
```

| Index field        | Meaning                                                       | Netty example                 |
|--------------------|---------------------------------------------------------------|-------------------------------|
| `metadata-version` | Directory containing configuration shared by the release line | `4.2.0.Final`                 |
| `tested-versions`  | Library versions validated against that configuration         | `4.2.0.Final`, `4.2.17.Final` |

The baseline uses the official release name. Netty retains `.Final`, and Bouncy Castle uses `1.87`. [
`Netty index`](src/main/resources/META-INF/native-image/io.netty/netty-common/index.json) · [
`Bouncy Castle index`](src/main/resources/META-INF/native-image/org.bouncycastle/bcprov-jdk18on/index.json)

## Maintain an entry

1. **Identify the library that owns the target.** Check the JAR containing the registered class or resource. For
   example, Bouncy Castle provider registrations belong to `bcprov-jdk18on`, which the managed `bcpkix-jdk18on`
   dependency brings in transitively.
2. **Keep the supplement small.** Compare with upstream metadata and add only the registrations Bus needs. Preserve
   reachability conditions and the order of method parameters and proxy interfaces.
3. **Use a published baseline.** Verify the first stable release for the version line using Maven Central's
   `maven-metadata.xml` and version POM. Use the exact release name for the directory and its `metadata-version` entry.
4. **Record verified versions.** Include the baseline in `tested-versions` and keep the list in ascending order. Add a
   patch version after validating it. Each nonempty version directory needs a corresponding entry in the artifact's
   `index.json`.

POI schema registrations shared by the full and lite artifacts live in `poi-ooxml-lite`. `poi-ooxml-full` adds only its
extra types. The `bus-image` and `bus-office` ImageIO reader and writer SPI entries are intentionally separate because
each component can run independently.

The index records tested combinations. Native Image discovers configuration resources on the classpath independently
of this index. Use one applicable supplement per lookup and check the packaged resources for stale versions.

## Run the checks

Run these commands from the repository root with Node.js 22 and bsdtar (libarchive-tools on Ubuntu). No npm install is required.

| Command                             | Checks                                                                                                                                              |
|-------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------|
| `node .github/scripts/native.cjs`   | Checks ownership, duplicates, version indexes, initialization options and SPI registrations. |
| `node .github/scripts/artifact.cjs` | After `clean install`, compares installed artifacts, bytecode, sources and Native resources. For aggregates it checks coverage of resolved inputs. |

Append module directory names to either command to select modules. Omit them to check all modules.
Run `node .github/scripts/artifact.cjs --check-tools` to check prerequisites.
CI checks the selected modules and blocks publication if a check fails. [Build action](../.github/actions/build-project/action.yml) · [Maven Central workflow](../.github/workflows/maven-central.yml)
