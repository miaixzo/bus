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
    <version>8.x.x</version>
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

Applications and integration tests must use [`bus-crypto`](../bus-crypto/) for security operations. Do not call
third-party security APIs or create or register a provider directly. For example, use `Builder.sm3(...)` for SM3
and `Holder.getProvider()` to inspect the provider selected by Bus. Native Image initializes `Holder` at build time
so JCA/JCE can capture the provider. `bus-preset` supplies only reflection metadata for Bouncy Castle (BC).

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

## Caffeine local caches

The [Caffeine preset](src/main/resources/META-INF/native-image/com.github.ben-manes.caffeine/caffeine/3.3.0/reachability-metadata.json)
covers implementations selected by capacity, expiration policy and removal listener. Combining access and write
expiration with a size limit selects `SSMSAW`. A removal listener with write expiration selects `SSLMSW` with a
size limit or `SSLW` without one. The latter also looks up the no-argument constructor of `PSW`.

When upgrading, test each combination in a fresh process alongside basic reads and writes without a listener.
Exercising only the default constructor leaves the other cache factories untested.

## Redis and Hessian caches

Keep the upstream reachability metadata repository enabled. The entries below supplement it when a cache uses
Jedis or Hessian. They do not add the libraries to the application.

Jedis 8 reads `redis/clients/jedis/pom.properties` when it initializes the client identity sent to Redis.
The [Jedis preset](src/main/resources/META-INF/native-image/redis.clients/jedis/8.0.0/reachability-metadata.json)
uses `redis.clients.jedis.JedisMetaInfo` as its condition. The older condition refers to the previous package,
`redis.clients.jedis.util`, and misses this resource on Jedis 8.

The [Hessian preset](src/main/resources/META-INF/native-image/com.caucho/hessian/4.0.66/reachability-metadata.json)
registers the `type` and `url` fields of `HessianRemote` when `RemoteDeserializer` initializes.
`ContextSerializerFactory` loads `META-INF/hessian/serializers` and `META-INF/hessian/deserializers` to select
the built-in codecs. Their constructors and the members used to restore a `Locale` are registered under that condition.
The baseline is 4.0.66 because the 4.0.7 JAR lacks both mapping files. Applications must register their own
payload classes, including nested types, for reflective access.

When upgrading either library, use the packaged preset to exchange values between JVM and Native Image clients
on standalone Redis and Redis Cluster. Compare encoded bytes and decoded values in both directions. Include
`BigDecimal("17.2800")`, `File`, `Locale` and `ObjectName` because a string round trip can succeed even when codec
mappings are missing. Record only verified versions in the [Jedis index](src/main/resources/META-INF/native-image/redis.clients/jedis/index.json)
and [Hessian index](src/main/resources/META-INF/native-image/com.caucho/hessian/index.json).

## SMBJ file systems

With SMBJ 0.15.0 on the class path, the JDK discovers its NIO provider while Native Image builds the executable.
Only the SMB file system provider and its factory are initialized at build time. SMB sessions, credentials and
connections are created at run time. The preset does not add SMBJ to the class path.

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

Each `index.json` entry uses the following eight fields in order. Substitute every tested version for `$version$`
in source and Javadoc archive URLs. Use an official documentation page when no Javadoc archive is published.

| Field | Meaning |
|---|---|
| `latest` | The recommended baseline. Only one entry per coordinate is current. |
| `metadata-version` | Version directory containing the shared configuration. |
| `source-code-url` | Source archive for the selected library version. |
| `repository-url` | Source repository for the library. |
| `documentation-url` | Javadoc archive or official documentation page. |
| `description` | Purpose of this artifact. |
| `tested-versions` | Verified library versions including the baseline. |
| `allowed-packages` | Packages owned by this library. Review external optional lookups separately. |

The baseline uses the official release name. Netty retains `.Final`, and Bouncy Castle uses `1.87`. [
`Netty index`](src/main/resources/META-INF/native-image/io.netty/netty-common/index.json) · [
`Bouncy Castle index`](src/main/resources/META-INF/native-image/org.bouncycastle/bcprov-jdk18on/index.json)

## Version compatibility and overlapping registrations

The [Fastjson2 initialization settings](src/main/resources/META-INF/native-image/com.alibaba.fastjson2/fastjson2/2.0.0/native-image.properties)
target helpers used by the factory caches. Initializing the entire reader or writer package at build time can trigger
`ObjectReaderProvider` too early in 2.0.0. Preserve the factory initialization options shipped by newer JARs.
[Conditional entries](src/main/resources/META-INF/native-image/com.alibaba.fastjson2/fastjson2/2.0.0/reachability-metadata.json)
cover lookups of legacy JSON types and the dynamic class loader. Use the charset option from bus-parent when testing
2.0.0 so that GB18030 is available.

The [BC preset](src/main/resources/META-INF/native-image/org.bouncycastle/bcprov-jdk18on/1.87/reachability-metadata.json)
activates when the provider is reached. Versions 1.85 and 1.87 expose different service implementation classes.
Compare services and constructors on the same JDK and retain implementations used by older releases.
The service set can change across JDK versions. When invoking Native Image directly, retain the
`-H:+AddAllCharsets` option from [`bus-parent`](../bus-parent/pom.xml). Bus string operations such as
`Builder.sm3(String)` initialize the shared charset constants, including GBK.

Check JNI access separately from ordinary reflection in JNA. A public member flag already covers the corresponding
public members of the same type under the same condition. Check visibility, overloads and proxy interface order in
each tested version before combining registrations.

Log4j API, Core and Spring Boot supply metadata for logging resources and plugin reflection in their JARs.
The preset supplements service descriptors, optional type lookups and startup resources. Preserve the libraries'
Native Image configuration when repackaging and check plugin discovery with a real logging configuration.

## Maintain an entry

1. **Identify the library that owns the target.** Check the JAR containing the registered class or resource. For
   example, store reflection metadata for BC service implementations under `bcprov-jdk18on`. Provider selection and
   registration stay in `bus-crypto`.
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
