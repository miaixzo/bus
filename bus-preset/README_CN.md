# Bus Preset

[English](README.md)

Bus Preset 集中打包 Bus 所用第三方库的 GraalVM Native Image 配置，包括反射、代理、JNI、资源的可达性元数据，以及类初始化设置。

| Maven 坐标              | Java 模块    | 运行时依赖 |
|-------------------------|--------------|------------|
| `org.miaixz:bus-preset` | `bus.preset` | 无         |

## 在应用中使用

需要这些配置的 Bus 集成模块已经依赖 `bus-preset`，`bus-all` 也内嵌了同一套资源。使用这些组件的应用会随依赖获得配置。

如果需要直接引入预设 JAR，先导入 [`bus-bom`](../bus-bom/pom.xml)，再声明以下依赖。未使用 BOM 时，请将依赖版本设为应用所用的
Bus 版本。

```xml
<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-preset</artifactId>
    <version>8.x.x</version>
</dependency>
```

构建原生镜像时，请在 Native Build Tools 中启用上游可达性元数据仓库。Bus Preset 补充 Bus
集成所需的注册。应用自己的配置要通过实际构建和运行原生可执行文件来验证。[GraalVM 可达性元数据](https://www.graalvm.org/latest/reference-manual/native-image/metadata/)

## 配置放在哪里

| 配置内容                                                       | 维护位置                                     |
|----------------------------------------------------------------|----------------------------------------------|
| 第三方反射、代理、JNI、资源和初始化的补充配置（BC 初始化除外） | `bus-preset` 中对应第三方库的 Maven 坐标目录 |
| Bus 自有类型和方法、SPI、自动配置清单，以及组件使用的 JDK 注册 | 使用这些配置的 Bus 组件                      |
| 应用类型、枚举和包含应用接口的组合代理                         | 应用本身                                     |

Bus 方法的签名即使包含第三方参数类型，也随声明该方法的组件维护。通用 `Object` 和 `Enum` 反射注册位于 [
`bus-core`](../bus-core/)，Office 所需的 AWT、字体和 ImageIO 配置位于 [`bus-office`](../bus-office/)。[
`bus-opencv`](../bus-opencv/) 将自己的 JNI 绑定和本机库资源作为独立产物发布。

应用和集成测试的安全操作必须通过 [`bus-crypto`](../bus-crypto/) 完成。禁止直接调用第三方安全组件或自行创建、注册 Provider。
例如，使用 `Builder.sm3(...)` 计算 SM3 摘要，通过 `Holder.getProvider()` 核对 Bus 选用的 Provider。
Native Image 在构建期初始化 `Holder`，供 JCA/JCE 捕获 Provider。`bus-preset` 仅提供 Bouncy Castle（BC）的反射元数据。

## Web 应用和可选依赖

应用自行选择 Web 服务器。容器专用的兼容处理由使用方构建或上游元数据仓库维护。Servlet API 定义标准接口。
启用 Vortex 网关时，其监听器和 gRPC 传输使用 Reactor Netty。之前通过 `bus-vortex` 间接获得 Servlet API 的应用，
如需 Servlet，请直接声明所需依赖。

Spring 的 `BeanUtils.findEditorByConvention` 会尝试加载以 `Editor` 结尾的类。类不存在是预期结果之一。
Native 严格模式下，这类查找只需要登记 `type`。登记随目标类型的所属库维护。
`java.net.InetAddressEditor` 由 `spring-beans` 按约定查找，归入该组件。Bus 枚举的登记保留在定义枚举的组件中。

`typeReached` 限制登记生效的时机。先验证启动早期和实际使用可选库的路径，再移除可选库复验。
分别验证独立 MVC、独立 WebFlux 和混合依赖，使用引入和未引入 Bus 的应用对照普通与严格 Native 构建。
只有全部受支持的组合移除补充项后均可通过，才清理该登记。若支持关闭上游元数据仓库，还需覆盖这一场景。

## Caffeine 本地缓存

[Caffeine 预设](src/main/resources/META-INF/native-image/com.github.ben-manes.caffeine/caffeine/3.3.0/reachability-metadata.json)
补充缓存工厂按容量、过期策略和移除监听器动态选择的实现。访问过期和写入过期同时开启时需要
`SSMSAW`。开启移除监听器和写入过期时，按是否限制容量分别使用 `SSLMSW` 或 `SSLW`。
后者还会按名称查找 `PSW` 的无参构造器。

升级时，分别在新进程中测试上述组合和无监听器的基本读写。只测试默认构造方式无法发现其他工厂缺少登记的问题。

## Redis 与 Hessian 缓存

构建时请启用上游可达性元数据仓库。以下配置按需补充 Jedis 和 Hessian 的登记，不会向应用引入这两个依赖。

Jedis 8 在初始化发送给 Redis 的客户端标识时读取 `redis/clients/jedis/pom.properties`。
[Jedis 预设](src/main/resources/META-INF/native-image/redis.clients/jedis/8.0.0/reachability-metadata.json)
使用 `redis.clients.jedis.JedisMetaInfo` 作为触发条件。旧条件引用了原来的 `redis.clients.jedis.util` 包，
在 Jedis 8 中无法触发资源登记。

[Hessian 预设](src/main/resources/META-INF/native-image/com.caucho/hessian/4.0.66/reachability-metadata.json)
在 `RemoteDeserializer` 初始化时开放 `HessianRemote` 的 `type` 和 `url` 字段。
`ContextSerializerFactory` 通过 `META-INF/hessian/serializers` 和 `META-INF/hessian/deserializers`
选择内置编解码器。预设按此条件登记映射资源、编解码器构造器和还原 `Locale` 所需的成员。
由于 4.0.7 的 JAR 缺少这两份映射文件，此处以 4.0.66 为基线。应用仍需为业务对象及其嵌套类型登记反射访问。

升级任一依赖时，请使用打包后的预设，在 Redis 单机和集群上让 JVM 与 Native 客户端双向读写，
同时比较序列化字节和反序列化结果。映射缺失时字符串仍可能正常读写，因此请覆盖 `BigDecimal("17.2800")`、
`File`、`Locale` 和 `ObjectName`。仅将验证通过的版本写入
[Jedis 索引](src/main/resources/META-INF/native-image/redis.clients/jedis/index.json) 和
[Hessian 索引](src/main/resources/META-INF/native-image/com.caucho/hessian/index.json)。

## SMBJ 文件系统

应用引入 SMBJ 0.15.0 后，JDK 在 Native Image 构建期间就会发现其 NIO 文件系统提供者。此配置仅提前初始化
SMB 文件系统提供者及其工厂。SMB 会话、凭据和连接仍在运行时创建。预设不会额外引入 SMBJ 依赖。

## 查找某个库的配置

打开 [`src/main/resources/META-INF/native-image`](src/main/resources/META-INF/native-image/)，按依赖的 Maven groupId 和
artifactId 查找。以 Netty 的包级初始化配置为例，目录如下。

```text
META-INF/native-image/
└── io.netty/
    └── netty-common/
        ├── index.json
        └── 4.2.0.Final/
            └── native-image.properties
```

每个 `index.json` 的条目按以下顺序记录八个字段。源码和 Javadoc 归档地址中的 `$version$`
按每个已测版本替换。未发布 Javadoc 归档时使用官方文档页面。

| 字段 | 含义 |
|---|---|
| `latest` | 当前推荐的基线，每个坐标仅一项为 true |
| `metadata-version` | 存放共享配置的版本目录名 |
| `source-code-url` | 对应版本的源码归档地址 |
| `repository-url` | 维护该依赖的源码仓库 |
| `documentation-url` | Javadoc 归档地址或官方文档 |
| `description` | 该制品的职责 |
| `tested-versions` | 已验证的依赖版本，包含基线 |
| `allowed-packages` | 该库负责的包范围，外部可选类型应单独复核 |

基线沿用官方发布名称。Netty 保留 `.Final` 后缀，Bouncy Castle 使用
`1.87`。[Netty 索引](src/main/resources/META-INF/native-image/io.netty/netty-common/index.json) · [Bouncy Castle 索引](src/main/resources/META-INF/native-image/org.bouncycastle/bcprov-jdk18on/index.json)

## 版本兼容与重复登记

[Fastjson2 初始化配置](src/main/resources/META-INF/native-image/com.alibaba.fastjson2/fastjson2/2.0.0/native-image.properties)
只提前初始化工厂缓存所需的辅助类。对整个 reader 或 writer 包指定构建期初始化，会在 2.0.0 中提前触发
`ObjectReaderProvider`。较新版本的 JAR 自带工厂初始化参数，打包时须保留。
[条件登记](src/main/resources/META-INF/native-image/com.alibaba.fastjson2/fastjson2/2.0.0/reachability-metadata.json)
覆盖旧版 JSON 类型探测和动态加载器查找。测试 2.0.0 时沿用 bus-parent 的字符集选项，确保可用 GB18030。

[BC 预设](src/main/resources/META-INF/native-image/org.bouncycastle/bcprov-jdk18on/1.87/reachability-metadata.json)
随 Provider 的可达性生效。1.85 和 1.87 的服务实现类集合不同。核对同一 JDK 下各版本的服务和构造器，
保留旧版仍使用的实现。服务集合会随 JDK 改变，不能固定服务数量。
直接调用 Native Image 时须保留 [`bus-parent`](../bus-parent/pom.xml) 的 `-H:+AddAllCharsets` 参数。
`Builder.sm3(String)` 等字符串操作会初始化 Bus 的公共字符集常量，其中包括 GBK。

JNA 的 JNI 访问与普通反射分别核对。对同一类型、同一触发条件下的公开成员，若已有对应的公开成员标志，
无需再次逐项登记。合并前须在每个已测版本上核对实际可见性、重载及代理接口顺序。

Log4j API、Core 和 Spring Boot 的 JAR 已包含部分日志资源及插件反射配置。预设只补充未覆盖的服务描述文件、
可选类型查找和启动配置。重新打包时保留第三方 JAR 中的 Native Image 配置，并用实际日志配置验证插件发现。

## 新增或更新配置

1. **确认实际归属。** 找到包含目标类或资源的 JAR。例如，BC 服务实现类的反射元数据放在 `bcprov-jdk18on` 目录下。
   Provider 的选择与注册由 `bus-crypto` 负责。
2. **只补 Bus 所需的差异。** 先核对上游元数据，再补充必要注册。保留可达条件，以及方法参数和代理接口的顺序。
3. **使用正式发布的基线。** 通过 Maven Central 的 `maven-metadata.xml` 和版本 POM 核实该版本线的首个正式版本。版本目录和
   `metadata-version` 使用同一个官方名称。
4. **记录已验证的版本。** `tested-versions` 必须包含基线并按版本升序排列，补丁版本验证通过后再加入。每个有配置的版本目录都要在对应
   artifact 的 `index.json` 中声明。

POI full 和 lite 共有的 schema 注册放在 `poi-ooxml-lite`，`poi-ooxml-full` 补充其独有类型。`bus-image` 和 `bus-office`
可独立使用，因此各自保留 ImageIO 读写 SPI 注册。

索引记录已经验证的组合。Native Image 会独立加载类路径上的配置文件，索引无法屏蔽旧配置。
同一查找只保留所需的补充项，并核对打包结果中是否残留过期文件。

## 本地检查

使用 Node.js 22 和 bsdtar（Ubuntu 的 libarchive-tools）在仓库根目录运行以下命令，无需安装 npm 包。

| 命令                                | 检查内容                                                                                                    |
|-------------------------------------|-------------------------------------------------------------------------------------------------------------|
| `node .github/scripts/native.cjs`   | 检查元数据归属、重复项、版本索引、初始化参数和 SPI 注册。 |
| `node .github/scripts/artifact.cjs` | 在 `clean install` 后检查安装的制品、字节码、源码及 Native 资源，聚合模块还会检查实际依赖的注册项是否完整。 |

两个命令均可追加模块目录名，省略时检查全部模块。可先运行 `node .github/scripts/artifact.cjs --check-tools` 检查所需工具。
CI 只校验选中的模块，任一检查失败都会阻止后续发布。[构建动作](../.github/actions/build-project/action.yml) · [Maven Central 发布流程](../.github/workflows/maven-central.yml)
