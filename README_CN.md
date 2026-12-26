<p align="center">
  <a href="https://www.miaixz.org"><img src="LOGO.svg" alt="Bus" width="150"></a>
</p>
<p align="center">
  <a target="_blank" href="https://search.maven.org/search?q=org.miaixz">
    <img src="https://img.shields.io/badge/maven--central-v8.8.x-blue.svg?label=Maven%20Central" />
  </a>
  <a target="_blank" href="https://jdk.java.net/">
    <img src="https://img.shields.io/badge/Java-25+-green.svg">
  </a>
  <a target="_blank" href="https://spring.io/projects/spring-boot">
    <img src="https://img.shields.io/badge/Spring Boot-4.2.0-brightgreen.svg">
  </a>
  <a target="_blank" href="https://www.postgresql.org">
    <img src="https://img.shields.io/badge/postgresql-17.x-blue.svg">
  </a>
  <a target="_blank" href="http://dubbo.apache.org">
    <img src="https://img.shields.io/badge/dubbo-3.3.x-yellow.svg">
  </a>
  <a target="_blank" href="http://poi.apache.org">
    <img src="https://img.shields.io/badge/poi-6.0.x-blue.svg">
  </a>
</p>

<p align="center">
    <a target="_blank" href="README.md">EN</a> ｜ <a target="_blank" href="README_CN.md">CN</a>
</p>

---

### ✨ 项目介绍

Bus（企业级应用/服务总线）是一套基于 Java 的轻量级企业应用与服务框架，提供标准化的服务套件与分布式中间件，支持按需引入、灵活组合。

欢迎大家来这里踩踩，生命有限，少写重复代码！给颗星鼓励一下呗～

面向 AI 时代，Bus 将大语言模型（LLM）、模型上下文协议（MCP）、提示词（Prompt）管理与服务治理相结合，为企业应用提供模型接入、服务编排、请求路由与运行观测等基础能力，让 AI 更自然地融入现有业务体系。

从基础框架到分布式微服务，从传统企业应用到 AI 智能应用，Bus 始终关注软件开发的效率、质量与长期价值。让开发更简单，让服务更智能，让系统更易于维护。

### ✨ 版本选择

Bus主要版本 3.x、5.x、6.x、8.x，具体如下：

| Java    | Maven                                                                       | 主要特点                                                                     |
|---------|-----------------------------------------------------------------------------|------------------------------------------------------------------------------|
| Java 8  | [bus-all:5.x](https://central.sonatype.com/artifact/org.aoju/bus-all/5.9.9) | Compiled with java 8                                                         |
| Java 17 | [bus-all:6.x](https://central.sonatype.com/artifact/org.aoju/bus-all/6.6.1) | Compiled with java 17, uses Jakarta EE, compatible with java 11, 17          |
| Java 21 | [bus-all:8.x](https://central.sonatype.com/artifact/org.miaixz/bus-all)     | Compiled with java 21 by JDK 25, uses Jakarta EE, compatible with java 21-25 |

### ✨ 组件信息

| 完成 | 模块                           | 描述信息                                                                  |
|------|--------------------------------|---------------------------------------------------------------------------|
| [√]  | [bus-all](bus-all)             | 微服务全量聚合模块，包含所有业务组件及通用功能                            |
| [√]  | [bus-auth](bus-auth)           | 统一认证中心，支持OIDC/OAuth2/SAML等协议，集成国内外15+主流第三方登录平台 |
| [√]  | [bus-base](bus-base)           | 基础架构层，提供实体/服务/控制器基类及通用业务接口                        |
| [√]  | [bus-bom](bus-bom)             | 依赖管理模块，统一版本控制，支持按需加载组件                              |
| [√]  | [bus-cache](bus-cache)         | 分布式缓存服务，支持Redis/Memcached/Hessian等多级缓存方案                 |
| [√]  | [bus-core](bus-core)           | 核心工具库，包含并发/反射/日期/集合等20+常用工具类                        |
| [√]  | [bus-cortex](bus-cortex)       | 统一注册与配置中心，支持API/MCP/Prompt注册、健康探测及空间隔离            |
| [√]  | [bus-crypto](bus-crypto)       | 加密解密组件，支持AES/DES/SM4/MD5等算法及国密套件                         |
| [√]  | [bus-errors](bus-errors)       | 公共错误分类、HTTP 错误响应及诊断等                                 |
| [√]  | [bus-extra](bus-extra)         | 扩展功能包，集成FTP/二维码/MQ/文件处理等外围服务                          |
| [√]  | [bus-gitlab](bus-gitlab)       | GitLab深度集成，提供CI/CD/仓库/问题等全生命周期管理                       |
| [√]  | [bus-health](bus-health)       | 健康监控中心，实时采集JVM/OS/容器/中间件监控指标                          |
| [√]  | [bus-fabric](bus-fabric)       | 统一 HTTP 客户端与 TCP/UDP/WebSocket 通信框架                             |
| [√]  | [bus-image](bus-image)         | 图像处理引擎，支持格式转换/缩略图生成/OCR识别等功能                       |
| [√]  | [bus-limiter](bus-limiter)     | 高性能限流组件，支持令牌桶/滑动窗口/分布式限流策略                        |
| [√]  | [bus-logger](bus-logger)       | 日志增强模块，支持动态日志级别/链路追踪ID/敏感数据过滤                    |
| [√]  | [bus-mapper](bus-mapper)       | MyBatis增强工具，提供代码生成/多租户/逻辑删除等扩展功能                   |
| [√]  | [bus-metrics](bus-metrics)     | 生产级指标框架，支持基数守卫/EWMA速率/SLO追踪/LLM可观测性                 |
| [√]  | [bus-notify](bus-notify)       | 多通道通知中心，支持邮件/短信/钉钉/企业微信等推送方式                     |
| [√]  | [bus-office](bus-office)       | Office文档处理引擎，基于POI实现Excel/Word/PPT操作                         |
| [√]  | [bus-opencv](bus-opencv)       | 计算机视觉库，封装OpenCV提供图像识别/人脸检测/视频分析能力                |
| [√]  | [bus-parent](bus-parent)       | 父级POM，统一管理依赖版本/构建配置/编码规范                               |
| [√]  | [bus-pay](bus-pay)             | 支付聚合服务，集成微信/支付宝/银联等20+支付渠道                           |
| [√]  | [bus-preset](bus-preset)       | 第三方 GraalVM 可达性元数据与原生初始化配置，不包含第三方运行库 |
| [√]  | [bus-proxy](bus-proxy)         | 动态代理工具，简化JDK/CGLIB代理实现                                       |
| [√]  | [bus-sensitive](bus-sensitive) | 敏感数据脱敏，提供注解式/规则式数据遮蔽方案                               |
| [√]  | [bus-setting](bus-setting)     | 配置管理工具，支持多环境配置/动态刷新/加密存储                            |
| [√]  | [bus-shade](bus-shade)         | 可执行 JAR 安全加固：加密 Spring Boot 归档并通过自定义加载器启动（仅支持可执行 JAR，暂不支持 WAR） |
| [√]  | [bus-spring](bus-spring)       | Spring 与 Spring Boot 通用集成基础设施                                    |
| [√]  | [bus-starter](bus-starter)     | SpringBoot启动器，自动装配核心组件及配置                                  |
| [√]  | [bus-storage](bus-storage)     | 对象存储服务，支持阿里云OSS/腾讯云COS/MinIO等存储方案                     |
| [√]  | [bus-tempus](bus-tempus)       | 分布式任务调度，支持CRON表达式及集群任务协调                              |
| [×]  | [bus-tracer](bus-tracer)       | 分布式链路追踪，集成Zipkin/Pinpoint实现全链路监控（开发中）               |
| [√]  | [bus-validate](bus-validate)   | 参数校验框架，扩展JSR-303注解支持自定义校验规则                           |
| [√]  | [bus-vortex](bus-vortex)       | 响应式网关，基于WebFlux构建高性能API网关                                  |

### ✨ 功能概述

1. Java基础工具类，对文件、流、加密解密、转码、正则、线程、XML等JDK方法进行封装，组成各种工具类；
   以及结合springboot封装常用工具按需加载例如mybatis、xss、i18n、sensitive、validate等框架

2. 详细说明以及使用姿势请参考每个模块下README介绍

3. Spring Boot 4.1 迁移说明见 [docs/Spring-Boot-4.1-Migration.md](docs/Spring-Boot-4.1-Migration.md)。

### ✨ 安装使用

#### Maven

```xml
<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-all</artifactId>
    <version>8.x.x</version>
</dependency>
```

或者单独使用某个组件

```xml
<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-xxx</artifactId>
    <version>8.x.x</version>
</dependency>
```

#### Gradle

```groovy
implementation 'org.miaixz:bus-all:x.x.x'
```

#### Download

点击以下任一链接，下载`bus-*-x.x.x.jar`即可：

- [Maven中央库](https://central.sonatype.com/search?q=org.miaixz)

> 注意
> Bus项目支持Java 17+，对Android平台部分模块没有测试，不能保证所有工具类或工具方法可用。

### ✨ 意见建议

All kinds of contributions (enhancements, new features, documentation & code improvements, issues & bugs reporting) are
welcome.

欢迎各种形式的贡献，包括但不限于优化，添加功能，文档 & 代码的改进，问题和 BUG 的报告。

### ✨ 设计理念

源码永远是最好的教程，善于读源码和DEBUG朋友掌握完全是轻而易举的事。源码是作者设计理念最直观的展现，这也是开源的魅力所在。
"Talk is cheap, Show me the code."
，开源让技术难题的探讨变得更加务实，在您看完源码后心中对它都会有一个定论。在作者看来，Bus切切实实降低了开发学习门槛，也保障了服务的高性能、高可用。如果读者朋友对源码中某些部分的设计存在疑虑，也欢迎与作者保持沟通。

### ✨ 项目状态

![Alt](https://repobeats.axiom.co/api/embed/52a2707cd51eecee830f6d596187122ba3ca8810.svg "Repobeats analytics image")
