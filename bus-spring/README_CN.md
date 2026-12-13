# bus-spring

`bus-spring` 是 Bus 的可重用 Spring 集成层。它提供应用程序上下文拥有的Bean服务， 运行时上下文捕获和传播、Spring Boot
生命周期实用程序、注释助手和可重用的 Servlet MVC 基础设施。该模块提供可重复使用的条件机制，而不是产品功能决策；具体启用
注释、属性前缀、条件汇编和配置属性属于 `bus-starter`。

## 责任边界

```text
bus-spring                              bus-starter
-----------------------------------     -----------------------------------
Spring and Web integration mechanics    feature discovery and assembly
context capture/install/restore         bus.* configuration properties
Bean, environment, and condition APIs   feature activation decisions
Boot lifecycle and discovery            default Bean declarations
request/converter/wrapper primitives     feature-specific integration
```

`bus-spring` 通过 `META-INF/spring.factories` 注册 Spring Boot 监听器和环境处理器。
`bus-starter` 通过 `AutoConfiguration.imports` 注册功能自动配置。

## 依赖关系

```xml

<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-spring</artifactId>
    <version>${revision}</version>
</dependency>
```

应用程序通常通过 `bus-starter` 传递接收该模块。只需要复用的时候就直接添加 需要 Spring API，并且应用程序将提供激活。

## 包结构

| 封装                    | 责任                                                         |
|-------------------------|--------------------------------------------------------------|
| `org.miaixz.bus.spring` | `SpringBuilder` 和其他根级 Spring 集成 API。                 |
| `context`               | 静态上下文访问、不可变快照、词法作用域和传播策略。           |
| `context.task`          | 用于受控跨线程上下文传播的 Spring 任务装饰器。               |
| `context.spi`           | 有序的认证上下文提供者扩展点。                               |
| `context.web`           | Servlet 请求、异步和错误调度的上下文生命周期绑定。           |
| `annotation`            | 合并注释处理、占位符绑定、包装器注释和 `@RequestObject`。    |
| `aop`                   | 具有 Bean 名称排除的可重用自动代理基础结构。                 |
| `bean`                  | 聚焦 Bean 查找、注册、元数据、环境、上下文和提供者服务。     |
| `jdbc`                  | 可重用的数据源解析、池创建、动态路由、路由范围、注释和建议。 |
| `web`                   | 根 Servlet 请求访问和通用 Web 基础设施。                     |
| `web.advice`            | 可重用的 MVC 响应建议库实现。                                |
| `web.converter`         | JSON/文本转换器、类型匹配、注册和 MVC 配置器。               |
| `web.interceptor`       | 请求拦截助手。                                               |
| `web.resolver`          | 显式请求对象参数绑定和绑定选项。                             |
| `web.routing`           | 控制器路由前缀映射。                                         |
| `web.wrapper`           | 有界请求/响应正文缓存包装器和过滤器。                        |
| `boot`                  | Spring Boot 运行监听器和智能生命周期基类。                   |
| `boot.banner`           | 文本、图像和版本横幅选择和渲染。                             |
| `boot.condition`        | 可重用注解-优先 Spring Boot 激活条件。                       |
| `boot.environment`      | 早期 Spring Boot 和日志记录环境处理器。                      |
| `boot.listener`         | Spring Boot 配置监听器。                                     |
| `boot.startup`          | 启动阶段、指标、报告器和 Bean 后处理。                       |

根包由 `SpringBuilder` 和共享 Spring 集成契约组成。运行时上下文类型统一放在专用的 `context` 包下，使静态访问、 传播、SPI 和
Servlet 绑定具有清晰的架构边界。

`boot.condition` 提供 `@ConditionalOnEnabled` 和 `EnabledCondition`。该条件给出了显式启用 注解优先于相应的属性，同时将具体的注解和属性前缀留给
依赖 Starter 模块。其 `name` 成员默认为 `enabled`，`matchIfMissing` 默认为 `false`， 条件可以保护配置类型或单个 Bean 方法。

## JDBC 数据源基础设施

`org.miaixz.bus.spring.jdbc.DataSource` 是用于在服务边界选择数据源的公共 Spring 合约。 它的值必须标识已解析的数据源路由。
`DataSourceResolver`、`DataSourceDefinition` 和
`DataSourceMapping` 将兼容属性前缀的有序列表解析为一个经过验证的映射；
`DataSourceFactory` 创建配置的池； `DynamicDataSource`执行路由；每个应用程序上下文都拥有一个 独立的 `DataSourceHolder`
用于精确的嵌套路由范围；并且 `DataSourceListener` 报告初始成功， 添加、替换和删除路线。 `AspectjJdbcProxy`
在事务通知获得连接之前解释注释。这些类型独立于Mapper并且 起动机总成。 `bus-starter` 仅提供支持的前缀顺序、默认池类型和
Spring Bean。

## 运行时上下文模型

运行时状态保存在类加载器本地、线程隔离的栈中。`ContextBuilder` 是静态只读门面；它不查找 Spring Bean、
不持有应用上下文、不解析传输对象、不执行身份认证，也不进行 I/O。

| 类型                   | 职责                                                            |
|------------------------|-----------------------------------------------------------------|
| `ContextState`         | 不可变的分离快照，包含请求 ID、防御性授权副本和已解析凭证。     |
| `ContextBuilder`       | 静态只读访问请求 ID、授权、租户、凭证、Token 和 API Key。       |
| `ContextScope`         | 线程所有的 `AutoCloseable` 防护，严格按 LIFO 顺序且仅恢复一次。 |
| `ContextTransfer`      | 显式执行捕获、模式过滤、安装和任务包装。                        |
| `ContextTransfer.Mode` | 决定凭证、身份、请求关联信息或空状态能否跨越执行边界。          |
| `ContextTaskDecorator` | Spring `TaskDecorator`，仅在单次任务执行期间安装捕获的快照。    |
| `ContextProvider`      | 对已标准化初始上下文进行认证的有序 SPI。                        |

`ContextState` 从不保留 `HttpServletRequest`、缓存主体、多部分数据或线程本地容器。代币和 API 密钥凭证在 Servlet
边界解析一次，并仅保留为不可变凭证值 编辑诊断。这使得快照适合有界异步传播。

### 捕获并安装

```java
ContextState state = ContextBuilder.capture();

try (ContextScope ignored = ContextTransfer.install(state)) {
    operation.run();
}
```

关闭作用域会恢复工作线程之前的状态，包括操作抛出时的状态。

### 执行器传播

```java
Runnable decorated = ContextTransfer.wrap(() -> service.process(command));
executor.execute(decorated);
```

`ContextTaskDecorator` 在装饰时捕获、在执行前安装并在执行后恢复。`bus-starter` 由 `GeniusStarter` 注册该装饰器， 并在
Spring Boot 任务类存在时由 `TaskConfiguration` 将其组合到 Boot 管理的执行器中。可通过
`bus.context.task.enabled=false` 禁用自动执行器集成。

### 上下文访问

```java
String requestId = ContextBuilder.getRequestId();
String tenantId = ContextBuilder.getTenantId();
String token = ContextBuilder.getToken();
String apiKey = ContextBuilder.getApiKey();
Http.Auth.Credential credential = ContextBuilder.getCredential();
```

可空的 `getXxx()` 方法在缺少匹配上下文时返回 `null`。严格访问方法统一使用 Bus 现有异常体系：
`requireAuthorize()` 和 `requireApiKey()` 抛出 `AuthorizedException`，`requireToken()` 抛出 `TokenException`。

令牌和 API 密钥值独立存储。当两者都存在时，`getCredential()` 更喜欢令牌，而
`getToken()`和`getApiKey()`继续曝光各自的数值。分辨率如下 `Http.Auth`：标头， 参数、可用的缓存 JSON 正文和
cookie。原始请求主体永远不会被上下文解析消耗。

在拥有当前线程状态的集成边界处使用 `clear()`。它删除了请求 ID、授权、 当前线程拥有的令牌和 API 密钥状态。

## Spring Bean 服务

`SpringBuilder` 是一个提供六项重点服务的便利外观：

| 服务                  | 责任                                             |
|-----------------------|--------------------------------------------------|
| `SpringContext`       | 持有所属 `ApplicationContext` 并发布事件。       |
| `BeanProvider`        | 按名称、类或 `TypeReference` 读取 Bean。         |
| `BeanRegistry`        | 注册和删除 Bean 定义和单例。                     |
| `BeanMetadata`        | 解析 Bean 类型和配置源来源，没有实例化副作用。   |
| `EnvironmentResolver` | 解析属性、配置文件、应用程序名称、模式和占位符。 |
| `ProviderRegistry`    | 发现有序Bus提供程序并将其缓存在所属上下文中。    |

### 查找

```java
OrderService service = springBuilder.getBean(OrderService.class);
Map<String, Validator> validators = springBuilder.getBeansOfType(Validator.class);
String[] names = springBuilder.getBeanNamesForType(Validator.class);
```

### 环境

```java
String applicationName = springBuilder.getApplicationName();
String profile = springBuilder.getActiveProfile();
String endpoint = springBuilder.replacePlaceholders("${service.endpoint}");

if(springBuilder.

isProdMode()){
        // production-specific application behavior
        }
```

### 注册

```java
springBuilder.registerBeanDefinition("orderValidator",OrderValidator .class);
springBuilder.

registerSingleton("clock",Clock .class, Clock.systemUTC());
```

Mutation API 旨在用于拥有 Bean 生命周期的基础设施。业务代码应该优先选择构造函数 注射。当只需要一项职责时，直接使用聚焦服务；当有多个时使用
`SpringBuilder`
真正需要一起提供服务。

## 注解工具

- `AnnotationWrapper` 和 `WrapperAnnotation` 支持合并或包装注释访问。
- 使用 `AnnotationWrapper.of(annotation).withBinder(resolver::replacePlaceholders).wrap(annotation)` 通过 `EnvironmentResolver` 解析注解占位符。未指定绑定器时，字符串属性保留原值。
- `@RequestObject` 显式选择控制器方法参数到Bus请求对象绑定中。

`@RequestObject` 是故意明确的。解析器不会自动声明每个复杂的 MVC 参数。

## Servlet 上下文绑定

`ContextBindingFilter` 为请求建立运行时状态并为所有支持的调度路径恢复它， 包括正常、异步和错误调度。 `RequestContext`
提供对请求值的结构化访问：

- 标头和授权数据；
- 查询和表单参数；
- 饼干；
- 路径变量；
- 多部分值；
- 缓存的 JSON 正文字段。

通过 `bus-starter`，`WebConfiguration` 始终为 Servlet 集成提供一个可替换的 `RequestContext` Bean 并默认注册过滤器。显式禁用上下文绑定：

```yaml
bus:
  context:
    web:
      enabled: false
```

过滤器是可重复使用的基础设施；特定于功能的请求建议保留在相关的入门包中。

## 请求对象绑定

解析器包包含：

| 类型                            | 责任                                 |
|---------------------------------|--------------------------------------|
| `RequestObjectArgumentResolver` | 根据请求值构建显式选择的控制器参数。 |
| `AutoBindingTypeMatcher`        | 确定哪些类型可以参与绑定。           |
| `RequestBindingOptions`         | 不可变的绑定行为和限制。             |
| `BindingDefaults`               | 共享安全默认值。                     |
| `RequestWebMvcConfigurer`       | 将解析器安装到 MVC 中。              |

框架类型和简单标量参数被排除。租户身份必须来自经过身份验证的运行时上下文 并且不能被请求输入覆盖。

## HTTP 消息转换

转换器包提供：

- `JsonMessageValueConverter` 通过 Bus JSON Provider 读写 JSON。
- `TextMessageValueConverter` 以 UTF-8 读写字符串。
- `JsonTypeMatcher` 筛选可反序列化的 JSON 目标类型。
- `MessageValueConverter` 统一 HTTP 消息体读写和排序接口。
- `MessageWebMvcConfigurer` 注册转换器并安装 MVC 返回值处理器。
- `MessageReturnValueHandler` 写出显式指定的 HTTP 状态码、响应头和响应体字节。

Bus Starter 默认在 Servlet MVC 中安装返回值处理器。Wrapper 的转换器配置控制 JSON、文本及应用自定义转换器的注册。
应用可以通过 `Supplier<? extends MessageValueConverter<?>>` Bean 提供 MVC 转换器。

## Body 缓存

`CachedBodyRequestWrapper` 和 `CachedBodyResponseWrapper` 公开可重复的有界体。 `CachedBodyFilter`适用 他们使用
`BodyCacheOptions`。

安全规则：

- 请求和响应缓存大小是有限的；
- 多部分缓存是可选的；
- 仅包装支持的 HTTP 方法；
- 响应诊断缓存独立于响应传送；
- 包装器是请求范围的，并且永远不会输入 `ContextState`；
- 启用后，请求正文缓存在上下文绑定之前运行，因此可以在不消耗资源的情况下解析 JSON 凭据 原始 Servlet 流。

即使启用了聚合包装器支持，Starter 默认情况下也会禁用正文缓存。

## Response Advice 与路由

- `MessageResponseBodyAdvice` 提供可重用的 MVC 响应处理。
- `RoutePrefixHandlerMapping` 将配置的前缀应用于选定的控制器路由。
- `RoutePrefixOptions` 表示与 Starter 属性激活无关的路由前缀机制。
- `SentinelRequestHandler` 提供可重用的请求拦截集成。

这些包不决定应用程序是否启用响应包装、路由前缀或可选的 第三方功能。

## Spring Boot 生命周期

引导包包含应用程序启动之前和期间执行的基础结构：

- `SpringApplicationRunListener` 将Bus启动阶段与 Spring Boot 集成；
- `SpringSmartLifecycle`提供可重用的生命周期基础；
- 环境处理器准备日志记录和 Spring Boot 配置；
- 配置监听器观察 Spring Boot 配置阶段；
- 横幅实现呈现文本、图像和版本信息；
- 启动指标捕获稳定的顶级应用程序阶段；
- `SpringStartupPublisher` 通过Bus等可选集成发布完整的 Spring 启动摘要 指标提供者。

Spring Boot 从 `bus-spring/src/main/resources/META-INF/spring.factories` 发现启动组件。

### 日志命名空间桥接

`LoggingEnvironmentPostProcessor` 将每个 `bus.logging.*` 属性映射到 Spring Boot 的本机 `logging.*` 命名空间 加载配置数据后。
Spring Boot 仍然拥有日志记录模型，因此支持的任何属性
`logging.*` 可以用 `bus.logging.*` 前缀编写。当两个名字都出现时，`bus.logging.*` 获胜。

例子：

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

`bus.logging.pattern.defaults` 默认为 `true`。启用后，Bus会贡献低优先级的内置控制台和文件 记录模式。将其设置为 `false`
将模式留给 Spring Boot。显式的
`bus.logging.pattern.console`、`bus.logging.pattern.file` 或相应的 `logging.pattern.*` 属性始终采用 优先。

在启动期间暴露为：

```properties
logging.level.root=INFO
logging.level.org.miaixz=DEBUG
logging.file.name=app.log
logging.pattern.console=%d %-5level %logger - %msg%n
```

## 通过 Starter 激活

可重复使用的基础设施由三个 Starter 配置组装而成：

| 配置                | 默认                    | 禁用开关                                   |
|---------------------|-------------------------|--------------------------------------------|
| `GeniusStarter`     | 启用                    | 无                                         |
| `TaskConfiguration` | 任务类存在时启用        | `bus.context.task.enabled=false`           |
| `WebConfiguration`  | 为 Servlet 应用程序启用 | `bus.context.web.enabled=false` 仅禁用绑定 |

缓存、映射器、敏感、存储或 Vortex 等产品功能是独立的，并由各自的控制
`bus.<feature>.enabled` 属性。

## 扩展指导

- 实现`ContextProvider`贡献授权状态；使用 Spring 排序来实现确定性优先级。
- 实现Bus `Provider` 并让 `ProviderRegistry` 在所属上下文中解析它。
- 重用 Starter 配置中的转换器、解析器、建议、路由或包装器原语，而不是添加 此处激活元数据。
- 请勿引入静态 `ApplicationContext` 支架。
- 不要在此模块中放置功能属性或第三方客户端生命周期。

## JPMS 与 Native Image

该模块导出可重用的公共包。不导出引导实现包；他们的开放范围很窄 用于框架访问的 Spring Boot 和 Spring Core。可选的
Spring、Servlet 和持久性依赖项保持静态 模块要求。

可访问性元数据包含精确的动态访问的构造函数和成员，按 A-Z 排序。博大`allDeclared*`
禁止 `allPublic*` 反射授予。

## 验证边界

Bus包含且不运行任何测试。上下文、Bean 服务、Web、模块路径、生命周期、元数据、AOT 和本机映像 测试保存在兄弟 Abarth
存储库中。Bus构建必须明确跳过测试。

## 事务与数据库异常边界

事务声明元数据由 Bus Core 提供：`org.miaixz.bus.core.lang.annotation.Transactional`、`Transactional.Propagation` 和 `Transactional.Isolation`，以及 `org.miaixz.bus.core.lang.annotation.AfterCommit`。`org.miaixz.bus.spring.jdbc` 提供不可变的 `Transactions` 操作、`TransactionScope` 和 `AfterCommitListenerProcessor`。Starter 将它们连接到现有事务管理器与标准代理机制，不另外创建事务管理器。声明式事务沿用方法、类和继承查找规则，并支持回滚及不回滚的异常类型。

`transactions.propagation(Propagation.REQUIRES_NEW).isolation(Isolation.READ_COMMITTED)` 返回独立的配置实例。`execute` 在提交或回滚完成后返回；回调收到的 scope 只能在当前线程和回调生命周期中使用。保存点通过 `try (var point = scope.savepoint())` 创建，`point.rollback()` 恢复该保存点，离开代码块时释放。声明式事务可通过 `Transactions.current()` 获取当前 scope。`@AfterCommit` 只在发布事件的事务成功提交后执行。Starter 在 `JdbcConfiguration` 中装配监听方法发现与适配，使用 Spring 原有事务事件同步，并登记 AOT 调用提示。注解本身不依赖 Spring。

Mapper Starter 在默认 SqlSessionTemplate 和显式工厂创建的标准 Mapper 会话边界统一转换异常：唯一键冲突为 `DuplicateException`，瞬时数据库失败为通用 `RetryableException`，其他数据库或事务错误为 `MapperException`。保留原始原因，不自动重试业务操作。宿主提供的会话子类和自定义异常转换器仍由宿主负责。数据操作继续通过 Mapper，事务 API 不提供执行 SQL 的旁路。
