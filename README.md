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

### ✨ Project Description

Bus (Enterprise Application/Service Bus) is a lightweight Java framework for enterprise applications and services.
It provides standardized service components and distributed middleware that you can adopt individually and combine
as needed.

Welcome! Life is too short to write the same code twice. If Bus helps you out, give us a star!

Bus brings large language models (LLMs), the Model Context Protocol (MCP), and prompt management into enterprise
service governance. With support for model integration, service orchestration, request routing, and observability,
teams can bring AI into their existing business workflows.

From core frameworks to distributed microservices, from traditional enterprise applications to AI-powered ones,
Bus focuses on developer productivity, software quality, and long-term value. Our goal is to simplify development,
make services smarter, and keep systems easy to maintain.

### ✨ Version Selection

Bus primarily has versions 3.x, 5.x, 6.x, and 8.x, as detailed below:

| Java    | Maven                                                                       | Main Features                                                                |
|---------|-----------------------------------------------------------------------------|------------------------------------------------------------------------------|
| Java 8  | [bus-all:5.x](https://central.sonatype.com/artifact/org.aoju/bus-all/5.9.9) | Compiled with java 8                                                         |
| Java 17 | [bus-all:6.x](https://central.sonatype.com/artifact/org.aoju/bus-all/6.6.1) | Compiled with java 17, uses Jakarta EE, compatible with java 11, 17          |
| Java 21 | [bus-all:8.x](https://central.sonatype.com/artifact/org.miaixz/bus-all)     | Compiled with java 21 by JDK 25, uses Jakarta EE, compatible with java 21-25 |

### ✨ Component Information

| Status | Module                         | Description                                                                                                                      |
|--------|--------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| [√]    | [bus-all](bus-all)             | Microservice full aggregation module, containing all business components and common functionalities                              |
| [√]    | [bus-auth](bus-auth)           | Unified authentication center, supporting OIDC/OAuth2/SAML protocols, integrated with 15+ mainstream third-party login platforms |
| [√]    | [bus-base](bus-base)           | Basic architecture layer, providing entity/service/controller base classes and common business interfaces                        |
| [√]    | [bus-bom](bus-bom)             | Dependency management module, unified version control, supporting on-demand component loading                                    |
| [√]    | [bus-cache](bus-cache)         | Distributed caching service, supporting Redis/Memcached/Hessian multi-level caching solutions                                    |
| [√]    | [bus-core](bus-core)           | Core utility library, containing 20+ common utility classes for concurrency/reflection/date/collections                          |
| [√]    | [bus-cortex](bus-cortex)       | Unified registry and configuration center for API/MCP/Prompt entries, with health probing and space isolation                    |
| [√]    | [bus-crypto](bus-crypto)       | Encryption/decryption component, supporting AES/DES/SM4/MD5 algorithms and national cipher suites                                |
| [√]    | [bus-errors](bus-errors)       | Shared error classification, public HTTP responses and diagnostics                                                               |
| [√]    | [bus-extra](bus-extra)         | Extended functionality package, integrating peripheral services like FTP/QR code/MQ/file processing                              |
| [√]    | [bus-gitlab](bus-gitlab)       | Deep GitLab integration, providing full lifecycle management for CI/CD/repositories/issues                                       |
| [√]    | [bus-health](bus-health)       | Health monitoring center, real-time collection of JVM/OS/container/middleware monitoring metrics                                 |
| [√]    | [bus-fabric](bus-fabric)       | Unified HTTP client and TCP/UDP/WebSocket communication framework                                                                |
| [√]    | [bus-image](bus-image)         | Image processing engine, supporting format conversion/thumbnail generation/OCR recognition                                       |
| [√]    | [bus-limiter](bus-limiter)     | High-performance rate limiting component, supporting token bucket/sliding window/distributed rate limiting strategies            |
| [√]    | [bus-logger](bus-logger)       | Log enhancement module, supporting dynamic log levels/trace ID/sensitive data filtering                                          |
| [√]    | [bus-mapper](bus-mapper)       | MyBatis enhancement tool, providing code generation/multi-tenancy/logical deletion extensions                                    |
| [√]    | [bus-metrics](bus-metrics)     | Production-grade metrics framework, supporting cardinality guard/EWMA rates/SLO tracking/LLM observability                       |
| [√]    | [bus-notify](bus-notify)       | Multi-channel notification center, supporting push methods like email/SMS/DingTalk/WeChat Work                                   |
| [√]    | [bus-office](bus-office)       | Office document processing engine, implementing Excel/Word/PPT operations based on POI                                           |
| [√]    | [bus-opencv](bus-opencv)       | Computer vision library, wrapping OpenCV to provide image recognition/face detection/video analysis capabilities                 |
| [√]    | [bus-parent](bus-parent)       | Parent POM, unified management of dependency versions/build configurations/coding standards                                      |
| [√]    | [bus-pay](bus-pay)             | Payment aggregation service, integrating 20+ payment channels including WeChat Pay/Alipay/UnionPay                               |
| [√]    | [bus-preset](bus-preset)       | Third-party GraalVM reachability metadata and initialization settings, without third-party runtime dependencies                  |
| [√]    | [bus-proxy](bus-proxy)         | Dynamic proxy tool, simplifying JDK/CGLIB proxy implementation                                                                   |
| [√]    | [bus-sensitive](bus-sensitive) | Sensitive data masking, providing annotation-based/rule-based data obfuscation solutions                                         |
| [√]    | [bus-setting](bus-setting)     | Configuration management tool, supporting multi-environment configuration/dynamic refresh/encrypted storage                      |
| [√]    | [bus-shade](bus-shade)         | Executable JAR protection: encrypts Spring Boot archives and launches them through custom loaders (executable JAR only, WAR is not supported yet) |
| [√]    | [bus-spring](bus-spring)       | Shared Spring and Spring Boot integration infrastructure                                                                         |
| [√]    | [bus-starter](bus-starter)     | SpringBoot starter, auto-assembly of core components and configurations                                                          |
| [√]    | [bus-storage](bus-storage)     | Object storage service, supporting storage solutions like Alibaba Cloud OSS/Tencent Cloud COS/MinIO                              |
| [√]    | [bus-tempus](bus-tempus)       | Distributed task scheduling, supporting CRON expressions and cluster task coordination                                           |
| [×]    | [bus-tracer](bus-tracer)       | Distributed tracing, integrating Zipkin/Pinpoint for full-link monitoring (in development)                                       |
| [√]    | [bus-validate](bus-validate)   | Parameter validation framework, extending JSR-303 annotations to support custom validation rules                                 |
| [√]    | [bus-vortex](bus-vortex)       | Reactive gateway, high-performance API gateway built on WebFlux                                                                  |

### ✨ Function Overview

1. Java basic utility classes that encapsulate JDK methods for files, streams, encryption/decryption, transcoding,
   regular expressions, threading, XML, etc., forming various utility classes; Combined with SpringBoot, it encapsulates
   commonly used tools for on-demand loading, such as mybatis, xss, i18n, sensitive, validate, and other frameworks.

2. For detailed instructions and usage, please refer to the README in each module.

3. Spring Boot 4.1 migration notes are available
   in [docs/Spring-Boot-4.1-Migration.md](docs/Spring-Boot-4.1-Migration.md).

### ✨ Installation & Usage

#### Maven

```xml
<dependency>
    <groupId>org.miaixz</groupId>
    <artifactId>bus-all</artifactId>
    <version>8.x.x</version>
</dependency>
```

Or use a single component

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

Click any of the following links to download `bus-*-x.x.x.jar`:

- [Maven Central Repository](https://central.sonatype.com/search?q=org.miaixz)

> Note
> The Bus project supports Java 17+. Some modules have not been tested on the Android platform, and we cannot guarantee
> that all utility classes or methods will work.

### ✨ Feedback & Suggestions

All kinds of contributions (enhancements, new features, documentation & code improvements, issues & bugs reporting) are
welcome.

We welcome various forms of contributions, including but not limited to optimizations, feature additions,
documentation & code improvements, and reporting of issues and BUGs.

### ✨ Design Philosophy

Source code is always the best tutorial. For those who are good at reading source code and debugging, mastering it is
effortless. Source code is the most intuitive display of the author's design philosophy, which is also the charm of open
source.
"Talk is cheap, Show me the code."
Open source makes discussions about technical problems more practical. After reading the source code, you will have your
own conclusion about it. In the author's view, Bus genuinely reduces the development learning threshold while ensuring
high performance and high availability of services. If readers have doubts about the design of certain parts in the
source code, you are welcome to communicate with the author.

### ✨ Project Status

![Alt](https://repobeats.axiom.co/api/embed/52a2707cd51eecee830f6d596187122ba3ca8810.svg "Repobeats analytics image")
