# bus-spring

`bus-spring` is the reusable Spring integration layer for Bus. It provides application-context-owned Bean services,
runtime context capture and propagation, Spring Boot lifecycle utilities, annotation helpers, and reusable Spring MVC
and WebFlux infrastructure. The module supplies reusable condition mechanics, not product-feature decisions; concrete enable
annotations, property prefixes, conditional assembly, and configuration properties belong to `bus-starter`.

## Responsibility boundary

```text
bus-spring                              bus-starter
-----------------------------------     -----------------------------------
Spring and Web integration mechanics    feature discovery and assembly
context capture/install/restore         bus.* configuration properties
Bean, environment, and condition APIs   feature activation decisions
Boot lifecycle and discovery            default Bean declarations
request/converter/wrapper primitives     feature-specific integration
```

`bus-spring` registers its Spring Boot listeners and environment processors through `META-INF/spring.factories`.
`bus-starter` registers feature auto-configurations through `AutoConfiguration.imports`.

## Dependency

```xml

<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-spring</artifactId>
    <version>${revision}</version>
</dependency>
```

Applications normally receive this module transitively through `bus-starter`. Add it directly when only the reusable
Spring APIs are required and activation will be provided by the application.

## Package structure

| Package                 | Responsibility                                                                                       |
|-------------------------|------------------------------------------------------------------------------------------------------|
| `org.miaixz.bus.spring` | `SpringBuilder` and other root Spring integration APIs.                                              |
| `context`               | Static context access, immutable snapshots, lexical scopes, and propagation policies.                |
| `context.task`          | Spring task decoration for bounded cross-thread context propagation.                                 |
| `context.spi`           | Ordered authenticated-context provider extension point.                                              |
| `context.web`           | Servlet request, async, and error-dispatch context lifecycle binding.                                |
| `annotation`            | Merged annotation handling, placeholder binding, wrapper annotations, and `@RequestObject`.          |
| `aop`                   | Reusable auto-proxy infrastructure with Bean-name exclusions.                                        |
| `bean`                  | Focused Bean lookup, registration, metadata, environment, context, and provider services.            |
| `jdbc`                  | Reusable datasource resolution, pool creation, dynamic routing, route scope, annotation, and advice. |
| `web`                   | Servlet request access and WebFlux request snapshots.                                                |
| `web.advice`            | MVC request body enrichment and response wrapping.                                                   |
| `web.binding`           | Shared MVC and WebFlux binding rules, validation, type matching and limits.                          |
| `web.configurer`        | Registration of MVC and WebFlux extensions and blocking execution settings.                          |
| `web.converter`         | HTTP message conversion, JSON type rules and reactive JSON decoding.                                 |
| `web.handler`           | MVC and WebFlux controller return value handling.                                                    |
| `web.interceptor`       | MVC request lifecycle interception.                                                                  |
| `web.resolver`          | Controller argument resolution for request objects and authenticated subjects.                       |
| `web.routing`           | Controller route prefixes and route-specific HTTP error handling.                                    |
| `web.wrapper`           | Bounded request/response body caching wrappers and filter.                                           |
| `boot`                  | Spring Boot run listener and smart lifecycle base class.                                             |
| `boot.banner`           | Text, image, and version banner selection and rendering.                                             |
| `boot.condition`        | Reusable annotation-first Spring Boot activation condition.                                          |
| `boot.environment`      | Early Spring Boot and logging environment processors.                                                |
| `boot.listener`         | Spring Boot configuration listeners.                                                                 |
| `boot.startup`          | Startup stages, metrics, reporters, and Bean post-processing.                                        |

The root package intentionally remains populated by `SpringBuilder` and the shared Spring integration contracts. Runtime
context types live below the dedicated `context` package so static access, propagation, SPI, and Servlet binding have
explicit architectural boundaries.

`boot.condition` provides `@ConditionalOnEnabled` and `EnabledCondition`. The condition gives an explicit enable
annotation priority over the corresponding property, while leaving concrete annotations and property prefixes to the
consuming Starter module. Its `name` member defaults to `enabled`, `matchIfMissing` defaults to `false`, and the
condition can guard either a configuration type or an individual Bean method.

## JDBC datasource infrastructure

`org.miaixz.bus.spring.jdbc.DataSource` is the public Spring contract for selecting a datasource at a service boundary.
Its value must identify a resolved datasource route. `DataSourceResolver`, `DataSourceDefinition`, and
`DataSourceMapping` resolve an ordered list of compatible property prefixes into one validated mapping;
`DataSourceFactory` creates the configured pools; `DynamicDataSource` performs routing; each application context owns an
independent `DataSourceHolder` for exact nested route scopes; and `DataSourceListener` reports successful initial,
added, replaced, and removed routes. `AspectjJdbcProxy`
interprets the annotation before transaction advice obtains a connection. These types are independent of Mapper and
Starter assembly. `bus-starter` supplies only the supported prefix order, default pool type, and Spring Beans.

## Runtime context model

Runtime state is held in a classloader-local, thread-confined stack. `ContextBuilder` is a static, read-only facade; it
does not resolve Spring Beans, retain an application context, parse transport objects, authenticate users, or perform
I/O.

| Type                   | Responsibility                                                                                               |
|------------------------|--------------------------------------------------------------------------------------------------------------|
| `ContextState`         | Immutable detached snapshot containing request ID, a defensive authorization copy, and resolved credentials. |
| `ContextBuilder`       | Static read-only access to request ID, authorization, tenant, credential, token, and API key values.         |
| `ContextScope`         | Thread-owned `AutoCloseable` guard that restores the previous state exactly once and in LIFO order.          |
| `ContextTransfer`      | Explicit capture, mode filtering, installation, and task wrapping operations.                                |
| `ContextTransfer.Mode` | Selects whether credentials, identity, request correlation, or no values may cross an execution boundary.    |
| `ContextTaskDecorator` | Spring `TaskDecorator` that installs a captured snapshot only for one executor task.                         |
| `ContextProvider`      | Ordered SPI that authenticates an already normalized initial context.                                        |

`ContextState` never retains `HttpServletRequest`, cached bodies, multipart data, or a thread-local container. Token and
API-key credentials are resolved once at the Servlet boundary and retained only as immutable credential values with
redacted diagnostics. This makes the snapshot suitable for bounded asynchronous propagation.

### Capture and install

```java
ContextState state = ContextBuilder.capture();

try (ContextScope ignored = ContextTransfer.install(state)) {
    operation.run();
}
```

Closing the scope restores the worker thread's previous state, including when the operation throws.

### Executor propagation

```java
Runnable decorated = ContextTransfer.wrap(() -> service.process(command));
executor.execute(decorated);
```

`ContextTaskDecorator` captures at decoration time, installs before execution, and restores afterward. With
`bus-starter`, `GeniusStarter` registers the decorator and `TaskConfiguration` composes it into Boot-managed executors
when Spring Boot task classes are present. Automatic executor integration can be disabled with
`bus.context.task.enabled=false`.

### Context access

```java
String requestId = ContextBuilder.getRequestId();
String tenantId = ContextBuilder.getTenantId();
String token = ContextBuilder.getToken();
String apiKey = ContextBuilder.getApiKey();
Http.Auth.Credential credential = ContextBuilder.getCredential();
```

Nullable `getXxx()` methods return `null` outside a matching context. Strict accessors use the existing Bus exception
hierarchy: `requireAuthorize()` and `requireApiKey()` throw `AuthorizedException`, while `requireToken()` throws
`TokenException`.

Token and API-key values are stored independently. `getCredential()` prefers the token when both are present, while
`getToken()` and `getApiKey()` continue to expose their respective values. Resolution follows `Http.Auth`: headers,
parameters, an available cached JSON body, and cookies. Raw request bodies are never consumed by context resolution.

Use `clear()` at an integration boundary that owns the current thread state. It removes the request ID, authorization,
token, and API-key state owned by the current thread.

## Spring Bean services

`SpringBuilder` is a convenience facade over six focused services:

| Service               | Responsibility                                                                          |
|-----------------------|-----------------------------------------------------------------------------------------|
| `SpringContext`       | Holds the owning `ApplicationContext` and publishes events.                             |
| `BeanProvider`        | Reads Beans by name, class, or `TypeReference`.                                         |
| `BeanRegistry`        | Registers and removes Bean definitions and singletons.                                  |
| `BeanMetadata`        | Resolves Bean types and configuration-source origin without instantiation side effects. |
| `EnvironmentResolver` | Resolves properties, profiles, application name, modes, and placeholders.               |
| `ProviderRegistry`    | Discovers ordered Bus providers and caches them within the owning context.              |

### Lookup

```java
OrderService service = springBuilder.getBean(OrderService.class);
Map<String, Validator> validators = springBuilder.getBeansOfType(Validator.class);
String[] names = springBuilder.getBeanNamesForType(Validator.class);
```

### Environment

```java
String applicationName = springBuilder.getApplicationName();
String profile = springBuilder.getActiveProfile();
String endpoint = springBuilder.replacePlaceholders("${service.endpoint}");

if(springBuilder.

isProdMode()){
        // production-specific application behavior
        }
```

### Registration

```java
springBuilder.registerBeanDefinition("orderValidator",OrderValidator .class);
springBuilder.

registerSingleton("clock",Clock .class, Clock.systemUTC());
```

Mutation APIs are intended for infrastructure that owns the Bean lifecycle. Business code should prefer constructor
injection. Use the focused service directly when only one responsibility is needed; use `SpringBuilder` when several
services are genuinely required together.

## Annotation utilities

- `AnnotationWrapper` and `WrapperAnnotation` support merged or wrapped annotation access.
- `AnnotationWrapper.of(annotation).withBinder(resolver::replacePlaceholders).wrap(annotation)` resolves placeholders
  through an `EnvironmentResolver`. Without a binder, string attributes retain their original values.
- `@RequestObject` marks request objects. Automatic binding also handles eligible parameters without explicit binding annotations.

## Request contexts

MVC and WebFlux share `ContextBuilder`. The starter selects a request reader for the active application type.

```java
String id = ContextBuilder.getParameter("id");
List<String> tags = ContextBuilder.getParameterValues("tag");
String tenant = ContextBuilder.getTenantId();
```

During dispatch, the facade exposes headers, query and form values, cookies, path variables, text parts and cached
JSON. Read identity from the verified execution context. Detached task snapshots exclude the HTTP view.
`bus.context.web.parameters` controls only the selected scalar fields. To disable request binding, use the following setting.

```yaml
bus:
  context:
    web:
      enabled: false
```

The filter is reusable infrastructure; feature-specific request advice remains in the relevant Starter package.

## Request-object binding

| Package | Responsibility |
|---|---|
| `web.binding` | `AutoBindingTypeMatcher` selects eligible types. `RequestBinding` shares binding and validation rules. `RequestBindingOptions` defines limits. |
| `web.resolver` | `RequestObjectArgumentResolver` and `ReactiveRequestResolver` resolve MVC and WebFlux request objects. `AuthMethodResolver` reads the authenticated subject from the context. |
| `web.configurer` | `RequestWebMvcConfigurer` and `RequestWebFluxConfigurer` register the corresponding web extensions. |

Spring handles framework types, simple scalar arguments and explicitly annotated bindings.
Request input cannot override authenticated identity.

## HTTP message conversion

- In `web.converter`, `MessageValueConverter` defines ordered MVC conversion. `JsonMessageValueConverter` and
  `TextMessageValueConverter` handle JSON and text. `ReactiveJsonReader` decodes JSON in WebFlux.
  `JsonTypeMatcher` and `BindingDefaults` define JSON type matching rules and defaults.
- `web.configurer.MessageWebMvcConfigurer` registers MVC converters and installs the return value handler.
- In `web.handler`, `MessageReturnValueHandler` and `ReactiveMessageHandler` process MVC and WebFlux messages,
  preserving explicit HTTP status codes, headers and response bodies.

Bus Starter installs the return-value handler in Servlet MVC by default. Wrapper converter configuration controls JSON,
text and application-contributed converter registration. Applications can contribute MVC converters through
`Supplier<? extends MessageValueConverter<?>>` beans.

## Body caching

`CachedBodyRequestWrapper` and `CachedBodyResponseWrapper` expose repeatable bounded bodies. `CachedBodyFilter` applies
them using `BodyCacheOptions`.

Safety rules:

- request and response cache sizes are bounded;
- multipart caching is opt-in;
- only supported HTTP methods are wrapped;
- response diagnostic caching is independent from response delivery;
- wrappers are request-scoped and never enter `ContextState`;
- when enabled, request body caching runs before context binding so JSON credentials can be resolved without consuming
  the raw Servlet stream.

Starter keeps body caching disabled by default even when aggregate wrapper support is enabled.

## Response advice and routing

- `MessageResponseBodyAdvice` supplies reusable MVC response processing.
- `RoutePrefixHandlerMapping` applies configured prefixes to selected controller routes.
- `RoutePrefixOptions` represents route-prefix mechanics independent of Starter property activation.
- `SentinelRequestHandler` provides reusable request interception integration.

These packages do not decide whether the application enables response wrapping, route prefixes, or an optional
third-party feature.

## Spring Boot lifecycle

The Boot packages contain infrastructure executed before and during application startup:

- `SpringApplicationRunListener` integrates Bus startup stages with Spring Boot;
- `SpringSmartLifecycle` provides a reusable lifecycle base;
- environment processors prepare logging and Spring Boot configuration;
- configuration listeners observe Spring Boot configuration phases;
- banner implementations render text, image, and version information;
- startup metrics capture stable top-level application stages;
- `SpringStartupPublisher` publishes completed Spring startup summaries through optional integrations such as the Bus
  metrics Provider.

Spring Boot discovers the lifecycle hooks in `bus-spring/src/main/resources/META-INF/spring.factories`.

### Logging namespace bridge

`LoggingEnvironmentPostProcessor` maps every `bus.logging.*` property to Spring Boot's native `logging.*` namespace
after config data has been loaded. Spring Boot still owns the logging model, so any property supported by
`logging.*` can be written with the `bus.logging.*` prefix. When both names are present, `bus.logging.*` wins.

Example:

```yaml
bus:
  logging:
    pattern:
      defaults: true
      console: "%d %-5level %logger - %msg%n"
    level:
      root: INFO
      org.miaixz: DEBUG
    file:
      name: app.log
```

`bus.logging.pattern.defaults` defaults to `true`. When enabled, Bus contributes low-priority built-in console and file
logging patterns. Set it to `false` to leave the patterns to Spring Boot. Explicit
`bus.logging.pattern.console`, `bus.logging.pattern.file`, or corresponding `logging.pattern.*` properties always take
precedence.

is exposed during startup as:

```properties
logging.level.root=INFO
logging.level.org.miaixz=DEBUG
logging.file.name=app.log
logging.pattern.console=%d %-5level %logger - %msg%n
```

## Activation through Starter

The reusable infrastructure is assembled by three Starter configurations:

| Configuration       | Default                          | Disable switch                                        |
|---------------------|----------------------------------|-------------------------------------------------------|
| `GeniusStarter`     | enabled                          | none                                                  |
| `TaskConfiguration` | enabled when task classes exist  | `bus.context.task.enabled=false`                      |
| `WebConfiguration`  | enabled for Servlet applications | `bus.context.web.enabled=false` disables binding only |

Product features such as cache, mapper, sensitive, storage, or Vortex are separate and remain controlled by their own
`bus.<feature>.enabled` properties.

## Extension guidance

- MVC and WebFlux use `ContextResolver.source(decision)`. Remove the old `Ingress` attribute and two-argument calls.
- With inbound service checks off and no required rules, `UPSTREAM` accepts identity from gateway and direct requests without caller configuration. A direct caller can assert any complete identity. Missing identity is anonymous, incomplete user or tenant IDs return 401, and duplicate, aliased or malformed fields return 400.
- Active service checks with `identity-source` accept delegation only from that verified direct caller. Without a delegation source, `LOCAL` can invoke ordered `ContextProvider` beans. Delegation never repeats a session lookup. Setting `bus.auth.enabled=false` in grouped configuration disables identity binding.
- Implement a Bus `Provider` and let `ProviderRegistry` resolve it within the owning context.
- Reuse converter, resolver, advice, routing, or wrapper primitives from a Starter configuration rather than adding
  activation metadata here.
- Do not introduce a static `ApplicationContext` holder.
- Do not place feature properties or third-party client lifecycles in this module.

## JPMS and Native Image

The module exports reusable public packages. Boot implementation packages are not exported; they are opened narrowly to
Spring Boot and Spring Core for framework access. Optional Spring, Servlet, and persistence dependencies remain static
module requirements.

Reachability metadata contains exact dynamically accessed constructors and members, sorted A–Z. Broad `allDeclared*`
and `allPublic*` reflection grants are prohibited.

## Verification boundary

Bus contains and runs no tests. Context, Bean service, Web, module-path, lifecycle, metadata, AOT, and Native Image
tests are maintained in the sibling Abarth repository. Bus builds must skip tests explicitly.

## Transactions and persistence failures

Bus Core owns the implementation-independent declarations: `org.miaixz.bus.core.lang.annotation.Transactional`, its nested `Propagation` and `Isolation` enums, and `org.miaixz.bus.core.lang.annotation.AfterCommit`. `org.miaixz.bus.spring.jdbc` exposes immutable `Transactions` operations, `TransactionScope`, and `AfterCommitListenerProcessor`. Starter connects these APIs to the existing transaction manager and standard proxy infrastructure. Method, class, and inherited declarations retain their rollback rules. Configured operation variants do not mutate the shared bean.

Callbacks return after commit or rollback and receive a thread-confined scope. A savepoint is created with `try (var point = scope.savepoint())`, recovered with `point.rollback()`, and released when closed. Declaratively advised operations may obtain their scope with `Transactions.current()`. `@AfterCommit` ignores events published outside a transaction or in a rolled-back transaction. Starter assembles listener discovery and adaptation in `JdbcConfiguration`, using Spring transaction event synchronization and registering AOT invocation hints. The annotation itself has no Spring dependency.

Mapper Starter translates unique conflicts to `DuplicateException`, transient persistence failures to the general-purpose `RetryableException`, and other database or transaction failures to `MapperException`. The original cause is retained; the business owner decides whether to retry. Default sessions and standard mapper sessions created from explicit factories use this translation. Host session subclasses and custom translators retain their own contracts. Database operations continue to use Mapper; transaction APIs do not execute SQL.
