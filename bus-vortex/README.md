# 🌪️ Bus Vortex: High-Performance API Gateway

<p align="center">
<strong>Distributed, Asynchronous, Scalable, and Lightweight API Gateway</strong>
</p>

-----

## 📖 Project Introduction

**Bus Vortex** is a distributed, fully asynchronous, high-performance, scalable, and lightweight API gateway built on
Spring WebFlux. Inspired by Taobao's Open Platform, it stands on the shoulders of the Spring ecosystem to provide
enterprise-grade API routing and management capabilities.

-----

## ✨ Core Features

### 🎯 Out-of-the-Box Experience

* **Zero Configuration**: Start using immediately after adding annotations to your business code
* **Automatic Parameter Validation**: Built-in support for JSR-303 internationalized parameter validation
* **Modular Design**: Independent implementation of validation and result return functionality for easy customization
* **Annotation-Driven**: Simple API definitions using annotations for easy maintenance
* **i18n Support**: Built-in internationalization for error messages
* **Digital Signature**: Parameter verification using digital signatures
* **Secure Access**: Platform access via appKey and secret mechanism

### 🛡️ Security & Reliability

* **Signature Verification**: MD5, AES, RSA encryption algorithms for secure data transmission
* **Rate Limiting**: Leaky bucket and token bucket strategies for traffic control
* **Permission Control**: RBAC-based permission verification
* **Session Management**: Support for both standalone and distributed sessions
* **Authentication**: JWT and accessToken support
* **Documentation**: Auto-generated API documentation

### 🌍 Technology Stack

- **Encryption**: MD5, AES, RSA
- **Networking**: Netty (encoding/decoding, long connections, auto-reconnect)
- **Rate Limiting**: Leaky bucket, token bucket algorithms
- **Authorization**: RBAC, validation
- **Session**: Standalone, distributed session management
- **Documentation**: Annotation-based documentation generation
- **Authentication**: JWT, accessToken
- **SDK**: Java, C#, JavaScript
- **Formats**: XML, JSON

-----

## 🚀 Feature 1: Parameter-Based Routing

### API Interface Definition

```java
public class Assets {

    private String id;             // Unique route asset ID
    private Integer type;          // Optional asset type filter, uses Type.key()
    private String app_id;         // Application identifier
    private String method;         // Logical API method name
    private Integer verb;          // HTTP verb code: 1=GET ... 9=CONNECT
    private Integer policy;        // Access policy: 0 anonymous, 1 credential, 2/3 resource permission
    private Integer sign;          // Signature verification flag
    private String version;        // API version (matches request parameter 'v')
    private String host;           // Target hostname
    private Integer port;          // Target port
    private String path;           // Downstream path prefix
    private String url;            // Target URL / endpoint
    private String description;    // API description
}
```

### Request Parameters

| Parameter | Description                                                                      |
|:----------|:---------------------------------------------------------------------------------|
| method    | API method name (e.g., xxx.xxx.xxx)                                              |
| v         | API version number, used with method (e.g., 1.1, 1.2)                            |
| app_id    | Optional application-specific route scope                                        |
| type      | Optional registry type scope. Accepts numeric `Type.key()` and legacy type names |
| format    | Return format (supports json, xml)                                               |
| sign      | If decrypt is enabled in config and request contains sign field, decrypt request |

### Public Route Resolution

- Runtime candidate chain:
    - `type:app_id:method:version:verb`
    - `type:method:version:verb`
    - `app_id:method:version:verb`
    - `method:version:verb`
- `method`, `version`, and `verb` are required runtime dimensions
- Only `type` and `app_id` are optional route scopes; absent dimensions skip their corresponding levels
- Space and tenant are not route conditions. Asset tenant fields retain their existing business meaning
- `type` always uses numeric `Type.key()` inside route keys
- `verb` always uses the numeric verb code rather than `GET` / `POST` text
- `ApiAssets.normalizeMeta()` retains its type-less, application-aware alias selection and writes the corresponding
  encoded ROUTE key from `RegistryGenerator` into metadata `key`
- Registration and lookup share the same candidate chain
- Lookup stops at the first level that has candidates; if that level resolves to multiple assets, the gateway returns
  `null`

REST retains its required-version validation; MCP, CST and slug routing retain their existing DEFAULT_VERSION fallback.
Missing final version/verb values are not wildcards.

Breaking interface change: existing get overloads drop the space argument. The former four-argument space overload
merges into the three-argument overload; the four-argument string overload now means appId/method/version/verb. Old
callers must remove their space argument.

`verbCode` mapping:

- `1 -> GET`
- `2 -> POST`
- `3 -> HEAD`
- `4 -> PUT`
- `5 -> PATCH`
- `6 -> DELETE`
- `7 -> OPTIONS`
- `8 -> TRACE`
- `9 -> CONNECT`

You can override the built-in route-key strategy by providing a Spring `Keying<Keying.RegistrySpec>` bean. The default
implementation is `RegistryGenerator`, and both bus-cortex and bus-vortex now consume the same
`Keying<Keying.RegistrySpec>` rules.

### Configuration File

```yaml
bus:
  vortex:
    port: 8765                # Gateway port
    path: /router/rest        # Gateway path
    condition: false          # Disable custom MVC condition bridge by default
    limit:
      enabled: true           # Enable rate limiting
    performance:
      max-connections: 5000
      pending-acquire-timeout-seconds: 45
      pending-acquire-max-count: 0  # 0 uses max-connections
      sanitize-null-like-parameters: true
```

### Integration Steps

#### 1. Add `@EnableVortex` Annotation to Spring Boot Main Class

```java

@EnableVortex
@SpringBootApplication
public class TunnelApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(TunnelApplication.class);
        app.run(args);
    }
}
```

#### 2. AssetsRegistry Is Auto-Configured

```java
// No custom registry bean is required for the default setup.
// bus-starter/vortex creates AssetsRegistry automatically.
```

#### 3. Optionally Override the Route-Key Strategy

```java

@Bean
public Keying<Keying.RegistrySpec> registryKeying() {
    return RegistryGenerator.INSTANCE;
}
```

#### 4. Implement an `AuthorizeProvider` Bean for Authentication

Register a single `org.miaixz.bus.auth.guard.access.AuthorizeProvider` bean. Override `token` and `apiKey` as needed, returning `CompletionStage<Outcome<AccessGrant>>`. Unimplemented credential types are denied by default.

#### 5. Configure in `application.yml`

Vortex uses one `GuardEvaluator` for service admission, user authorization and outbound issuance. With both service directions off, policy 1 still requires a valid credential and policies 2 and 3 require permission for the selected target. Anonymous routes discard client-supplied identity. A required signature with verification disabled returns 503. Replace the entire flat configuration when adopting these groups.

```yaml
bus:
  auth:
    enabled: true
    guard:
      service:
        inbound:
          enabled: false
        outbound:
          enabled: false
      access:
        bearer:
          enabled: true
        api-key:
          enabled: true
        signing:
          enabled: true
```


### Extensibility

Implement `WebFilter` to extend gateway functionality, such as rate limiting, logging, blacklisting, circuit breaking
(not yet implemented), etc.

```java

@Component
@Order(123)
public class CustomFilter implements WebFilter {
    // TODO: Implement filter logic
}
```

-----

## 🚀 Feature 2: Version-Based Routing

### @ApiVersion

Automatically merges a version-prefixed path to RequestMappingInfo. **Recommendation**: Configure major versions at
class level, minor versions can be configured at method level (will override class-level major version).

### @ClientVersion

Routes to different handler methods based on `cv` and `terminal` parameters in request headers (extends
`getCustomCondition` method in `RequestMappingHandlerMapping`).

### @VersionMapping

Combines `RequestMapping` functionality with configurations for both `@ApiVersion` and `@ClientVersion`.

### Business Scenarios

- **ApiVersion**: Replaces version-defined paths that require redefining classes or writing conditional logic in code
  for API upgrades
- **ClientVersion**: Elegantly avoids writing extensive version logic when dealing with interfaces already in use by
  clients

### Example Usage

```java

@RequestMapping("/t")
@RestController
@ApiVersion("5")
public class TController {
    // Request path: /4/t/get
    @RequestMapping(value = "/get")
    public String get1() {
        return "Old API";
    }

    // Request path: /5.1/t/get
    @RequestMapping(value = "/get", params = "data=tree")
    @ApiVersion("5.1")
    // Method's @ApiVersion takes precedence over class-level, convenient for minor version upgrades
    public String get2() {
        return "New data";
    }

    // All three request paths are /c,
    // Routes to different methods based on client type in header
    // (can be modified to use URL parameters by changing TerminalVersionExpression)
    @GetMapping("/c")
    @ClientVersion(expression = {"1>6.0.0"})
    public String cvcheck1() {
        return "Type 1 client, version 6.0.0+";
    }

    @GetMapping("/c")
    @ClientVersion({@TerminalVersion(terminals = 2, op = VersionOperator.GT, version = "6.0.0")})
    public String cvcheck2() {
        return "Type 2 client, version > 6.0.0";
    }

    @GetMapping("/c")
    @ClientVersion({@TerminalVersion(terminals = 2, op = VersionOperator.LTE, version = "6.0.0")})
    public String cvcheck3() {
        return "Type 2 client, version <= 6.0.0";
    }
}
```

### Using @VersionMapping

```java

@RestController
@VersionMapping(value = "/t", apiVersion = "5")
public class TController {

    @VersionMapping(value = "a", terminalVersion = @TerminalVersion(terminals = 1, op = VersionOperator.EQ, version = "3.0"))
    public String t() {
        return "5";
    }
}
```

-----

## 📋 Quick Start

### Maven Dependency

```xml

<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-starter</artifactId>
    <version>x.x.x</version>
</dependency>
```

### Enable Gateway

```java

@EnableVortex
@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
```

### Configure Application Properties

```yaml
bus:
  vortex:
    port: 8765
    path: /router/rest
    performance:
      max-connections: 5000
      pending-acquire-timeout-seconds: 45
      pending-acquire-max-count: 0
      sanitize-null-like-parameters: true
```

### Null-like Parameter Sanitization

When `bus.vortex.performance.sanitize-null-like-parameters=true`, the gateway removes Java `null`, `"null"`, and
`"undefined"` consistently at request ingestion, context enrichment, and outbound forwarding.

`Context#getParameters()` preserves the familiar `Map` usage style, but the returned map is a controlled `Parameter`
instance, so `put` / `putAll` / `remove` still pass through the shared sanitization rules. Query parameters remain
read-only.

```java
context.getParameters().

put("status",status);
context.

getParameters().

putAll(payload);
context.

putQueryParameter("lang","en");
```

-----

## 💡 Use Cases

- **Microservices Gateway**: Unified entry point for microservices architecture
- **API Version Management**: Smooth API upgrades with version-based routing
- **Traffic Control**: Rate limiting and traffic shaping for high-concurrency scenarios
- **Security Enhancement**: Signature verification, encryption, and access control
- **Multi-Tenant Routing**: Route requests based on tenant-specific parameters

-----

## 🔧 Configuration Reference

### Core Configuration

| Property                                               | Type    | Default      | Description                                                                         |
|:-------------------------------------------------------|:--------|:-------------|:------------------------------------------------------------------------------------|
| bus.vortex.port                                        | int     | 8765         | Gateway server port                                                                 |
| bus.vortex.path | String | Unset | Gateway route prefix. An unset value or `/` listens on all paths. |
| bus.vortex.condition                                   | boolean | false        | Enable custom Spring MVC condition bridge                                           |
| bus.vortex.limit.enabled                               | boolean | true         | Enable rate limiting                                                                |
| bus.vortex.performance.max-connections                 | int     | 5000         | Maximum outbound HTTP connection pool size                                          |
| bus.vortex.performance.pending-acquire-timeout-seconds | int     | 5            | Maximum time to wait for a pooled outbound connection                               |
| bus.vortex.performance.pending-acquire-max-count | int | 5000 | Outbound connection queue limit. A value of `0` uses `max-connections`. |
| bus.vortex.performance.sanitize-null-like-parameters   | boolean | true         | Remove `null` / `"null"` / `"undefined"` parameters before routing                  |

### Routing and extension contracts

- Use `Family.of(protocol)` for protocol codes and `Family.resolve(path)` for fixed paths. The listener identifies gRPC. Slug matches published paths. CST has its own chain and shares REST assets and routing.
- The starter collects routers by `Router.family()`. Each numbered family requires exactly one router at startup. Adapters returning `null` are ignored. Declare the concrete router type when replacing a built-in implementation so the matching default can back off.
- Declare strategy membership with `Strategy.supports(Family)`. Implement `AuthorizeProvider` for application authorization. Policy 1 requires credentials. Policies 2 and 3 also require resource permission. Applications that enforce signed licenses must verify them explicitly in the provider. SDC uses service identity.
- `Context.getQuery()` exposes the first value. Use `getQueryValues()` for ordered repeated values during authorization and forwarding, and `forEachParameter` for form writers. Relay caller credentials only to approved recipients. LLM defaults to provider credentials. MQ uses the broker's configured forwarding mode.
- `bus.vortex.limit.enabled` defaults to true and controls resource quotas, including MCP and LLM. Admission limits remain active when quotas are disabled. Quotas use the registry's `Keying` implementation.
- Registries, LLM clients and MQ producers use the Bus `CaffeineCache` implementation of `CacheX`. Registry membership changes explicitly. LLM clients have size and write-time limits. Evicted MQ producers close after their last in-flight send finishes.
- `AssetsRegistry.refresh()` publishes routes after successful initialization. Live updates and deletions take effect immediately and take precedence over the snapshot. Failure and cancellation preserve live routes. Asynchronous loaders must write to the target supplied by `init(Registry<Assets> target)`. Cache eviction cannot remove a published route.
- Listeners in one process share a performance profile. The last listener releases shared clients on shutdown. Each request entering `AdmissionFilter` counts once. Write errors, cancellations and non-OK gRPC statuses count as failures.
- Protocol implementation packages remain exported. Prefer `Router`, `Strategy`, `AuthorizeProvider` and `Keying` for extensions. The old `RestRouter.routeLocal` callback has been removed. Preserve loopback and caller restrictions when migrating callbacks that relied on them.

### Gateway error responses

`bus-errors` handles local failures and upstream HTTP errors. Enable `bus.errors.routing` to select empty native
HTTP responses for matching verified statuses. The `vortex` target selects the gateway port, and `/` includes
`/router/rest` and the other gateway paths.

```yaml
bus:
  errors:
    routing:
      enabled: true
      targets: [vortex]
      path-prefixes: [/]
      statuses: [404, 405, 415, 429]
```

| Status | When the REST route returns it |
|---|---|
| `400` | REST request validation fails before lookup, for example when the required `timestamp` is missing or invalid. |
| `404` | Lookup cannot confirm a visible route for the request's route coordinates. |
| `405` | The gateway confirms a visible route for another method. An otherwise valid `GET` request to a public route registered for `POST` receives `Allow: POST`. Protected or signed routes do not contribute methods to `Allow`. |
| `415` | The REST upstream returns `415`, and the gateway uses the verified status and approved headers. Local REST routing has no universal media-type rule. |
| `429` | The configured limiter rejects the request, or the upstream returns this status. |
| `503` | The admission filter can return an empty `503` with `Retry-After: 1`, independently of the routing status list. An upstream `503` uses its approved status and available retry hint. |

Unmatched failures use the applicable protocol or legacy response. Public error mapping also applies when routing
selection is disabled. MCP JSON-RPC errors and recognized SSE error frames are normalized even if the HTTP status
is `200`. For all properties and defaults, see the [Starter configuration](../bus-starter/README.md#shared-http-error-responses).

-----

## 🔄 Version Compatibility

| Bus Vortex Version | Spring Boot Version | JDK Version |
|:-------------------|:--------------------|:------------|
| 8.x                | 3.x+                | 17+         |
| 7.x                | 2.x+                | 11+         |

-----

## 📊 Performance Characteristics

- **Asynchronous Non-Blocking**: Built on WebFlux for high concurrency
- **Low Latency**: Minimal routing overhead
- **High Throughput**: Efficient request handling
- **Scalable**: Horizontal scaling support

-----

## 🛠️ Advanced Topics

### Custom Filters

Implement `WebFilter` for custom request/response processing:

```java

@Component
@Order(1)
public class LoggingFilter implements WebFilter {
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        // Custom logic
        return chain.filter(exchange);
    }
}
```

### Dynamic Routing

Register and update routes dynamically using `Registry` implementation.

### Load Balancing

Integrate with service discovery for automatic load balancing.

-----

## ❓ FAQ

### Q: How to add custom encryption algorithms?

A: Implement the encryption interface and configure it in the application properties.

### Q: How to handle high concurrency?

A: Enable rate limiting and configure thread pools appropriately.

### Q: Can multiple versions coexist?

A: Yes, use `@ApiVersion` and `@ClientVersion` for version-specific routing.

-----

## 🤝 Contributing

Contributions are welcome! Please feel free to submit a Pull Request.
