# my-health-plugin
*Author: Erlis Gjergji, <erlisgjergji0711@gmail.com>*

A Grails 8 plugin that watches **other services** for any Grails application that adds it as a dependency.

The host application lists the services to watch in its YAML configuration (a name and a URL for each, usually that service's `/actuator/health`). The plugin calls each URL over HTTP and reports every answer as its own component inside the host's own `/actuator/health`.

```
Monitor / load balancer / dashboard
        │  GET /actuator/health
        ▼
Host app (has my-health-plugin)
        │  plugin calls each URL in healthcheck.services
        ├──▶ orders       http://orders:8081/actuator/health
        └──▶ users        http://users:8082/actuator/health
```

If any watched service is DOWN, the host's overall status becomes DOWN and the HTTP code becomes 503 (Spring's "worst status wins" aggregation).

> The plugin does **not** check the host's own database. Each watched service checks its own database (Spring Boot's built-in `db` check) and reports DOWN itself if it fails, so a database problem reaches you indirectly.

---

## Contents

1. [Compatibility](#compatibility)
2. [Quick start](#quick-start)
3. [Configuration reference](#configuration-reference)
4. [What the host app must provide](#what-the-host-app-must-provide)
5. [Response format](#response-format)
6. [How statuses are decided](#how-statuses-are-decided)
7. [Timeouts and caching](#timeouts-and-caching)
8. [Liveness vs readiness](#liveness-vs-readiness)
9. [Security](#security)
10. [How it works inside](#how-it-works-inside)
11. [Developing the plugin](#developing-the-plugin)
12. [Publishing](#publishing)
13. [Versioning and changelog](#versioning-and-changelog)
14. [Troubleshooting](#troubleshooting)
15. [Known limitations](#known-limitations)

---

## Compatibility

| Item | Version |
|---|---|
| Grails | 8.0.0 and newer (`grailsVersion = "8.0.0 > *"`) |
| Spring Boot | 4.1.1 |
| Java | 21 |
| Groovy | 5.1.3 |
| Spring Boot Actuator | required in the host (`spring-boot-starter-actuator`) |

> **Spring Boot 4 note:** the health classes moved packages. The plugin uses `org.springframework.boot.health.contributor.HealthIndicator`, not the Boot 2/3 package `org.springframework.boot.actuate.health`. Examples from older tutorials will not compile unchanged.

---

## Quick start

### 1. Publish the plugin to your local Maven cache

From the plugin project:

```bash
./gradlew publishToMavenLocal
```

This copies the plugin into `~/.m2/repository/my/health/my-health-plugin/0.1.0/`.

### 2. Add the dependency to the host app

In the host's `build.gradle`:

```groovy
repositories {
    mavenLocal()      // look in ~/.m2 first
    mavenCentral()
}

dependencies {
    implementation "my.health:my-health-plugin:0.1.0"
    implementation "org.springframework.boot:spring-boot-starter-actuator"   // if not already present
}
```

### 3. List the services to watch

In the host's `grails-app/conf/application.yml`:

```yaml
healthcheck:
  timeout-ms: 2000
  services:
    - name: orders
      url: http://localhost:8081/actuator/health
    - name: users
      url: http://localhost:8082/actuator/health

management:
  endpoints:
    web:
      exposure:
        include: "health"
  endpoint:
    health:
      show-details: always      # needed to see the components
```

### 4. Run and check

```bash
./gradlew bootRun
curl -i http://localhost:8080/actuator/health
```

You should see one component per watched service, named after the `name` you wrote.

### What if I configure nothing?

The host still starts. With no `healthcheck` settings, or an empty `services` list, the plugin registers no service components and `/actuator/health` looks as it did before.

---

## Configuration reference

All settings live under the prefix `healthcheck`. YAML keys use kebab-case (`timeout-ms`), and Spring maps them to the camelCase fields (`timeoutMs`).

| Property | Type | Default | Meaning |
|---|---|---|---|
| `healthcheck.enabled` | boolean | `true` | Main on/off switch. When `false`, the plugin registers nothing. |
| `healthcheck.timeout-ms` | int | `2000` | Longest wait, in milliseconds, for each watched service before it is reported DOWN. Applied to both connecting and waiting for the response. |
| `healthcheck.services` | list | empty | The services to watch. Empty by default, so no outside calls happen until you opt in. |
| `healthcheck.services[].name` | string | none | Becomes the component id in the JSON. Required. |
| `healthcheck.services[].url` | string | none | The URL to call, usually the service's `/actuator/health`. Required. |

Entries with a blank `name` or `url` are skipped with a warning in the log, so a typo does not stop the host from starting.

Defaults live in the plugin's settings class (`MyHealthPluginProperties`). The plugin does not ship a `plugin.yml`. A host overrides any value in its own `application.yml`, and the host's value wins.

### Naming rules for services

- Use a unique `name` per service. Registering the same name twice is a configuration error.
- Keep names simple (letters, digits, hyphens). The name becomes a JSON key and a URL path segment (`/actuator/health/<name>`).

---

## What the host app must provide

The plugin only adds checks. The host application provides the endpoint and decides who can see it.

| Requirement | Why |
|---|---|
| `spring-boot-starter-actuator` on the classpath | Provides `/actuator/health` and the health registry the plugin registers into. |
| `health` exposed over HTTP | It is exposed by default, but state it explicitly if you limit exposure. |
| `management.endpoint.health.show-details: always` (or `when-authorized`) | Without it, the response contains only the overall status and no components. |
| The health URL reachable **without a login** | A load balancer or dashboard cannot log in. With Spring Security, add a `permitAll` rule for the health path only. |
| **Every watched service** must also have its health URL reachable without a login | Otherwise the plugin receives a redirect to a login page and reports the service DOWN. |
| For readiness grouping: group configuration in the host (see below) | The plugin cannot reliably ship it for you, because service names come from the host's own list. |

---

## Response format

The plugin adds components to Spring's standard health structure:

```json
{
  "status": "UP | DOWN | OUT_OF_SERVICE | UNKNOWN",
  "components": {
    "<service name>": {
      "status": "UP | DOWN",
      "details": { }
    }
  }
}
```

### Healthy example

```
HTTP/1.1 200
```
```json
{
  "status": "UP",
  "components": {
    "orders": {
      "status": "UP",
      "details": { "service": "orders", "statusCode": 200, "responseTimeMs": 42 }
    },
    "users": {
      "status": "UP",
      "details": { "service": "users", "statusCode": 200, "responseTimeMs": 38 }
    }
  }
}
```

### One service down

```
HTTP/1.1 503
```
```json
{
  "status": "DOWN",
  "components": {
    "orders": {
      "status": "UP",
      "details": { "service": "orders", "statusCode": 200, "responseTimeMs": 41 }
    },
    "users": {
      "status": "DOWN",
      "details": { "service": "users", "error": "HttpTimeoutException", "responseTimeMs": 2003 }
    }
  }
}
```

### Detail keys

| Key | Present when | Meaning |
|---|---|---|
| `service` | always | The service's name from the host's configuration. |
| `statusCode` | the service answered | The HTTP status code returned. Absent when there was no answer. |
| `responseTimeMs` | always | How long the check took, in milliseconds. On a timeout it is close to the configured timeout. |
| `error` | the check failed without an answer | The **type** of the error, for example `ConnectException` or `HttpTimeoutException`. Never the message. |

The `components` and `details` objects can be missing entirely, because the host decides who sees details. A reader (such as a dashboard) must work with the top-level `status` alone, and must read the HTTP code as well as the body.

> **Stability promise:** the top-level shape, the component ids (your service names), the four standard status values and the detail keys above will not change except in a new major version.

---

## How statuses are decided

For each watched service the plugin sends an HTTP GET and decides from the **status code only**. The response body is discarded and never parsed.

| What happens | Component status |
|---|---|
| Any 2xx response | UP |
| 503 (the service reports DOWN or OUT_OF_SERVICE) | DOWN |
| Any other non-2xx code (3xx, 4xx, 5xx) | DOWN |
| Connection refused, host unknown, timeout, or any other exception | DOWN |

Consequences you should know about:

- **A service reporting `UNKNOWN` answers HTTP 200 by default, so it appears as UP.**
- **A service reporting `OUT_OF_SERVICE` answers HTTP 503 by default, so it appears as DOWN**, the same as a crashed service. The plugin cannot tell them apart without reading the body.
- **Redirects are not followed.** A 3xx answer, such as a redirect to a login page, is reported DOWN.
- These codes are Spring Boot's defaults. A watched service can remap them with `management.endpoint.health.status.http-mapping.*`, and the plugin only sees the code the service actually returns.

> `healthcheck.accept-any-2xx` exists for services that are not Spring apps but expose some status URL. Because the current decision rule already treats every 2xx as UP, check in your code whether this flag changes anything before documenting it as active.

---

## Timeouts and caching

### Timeouts

Each watched service gets its own time limit, `healthcheck.timeout-ms` (default 2000 ms). It is applied to the HTTP client's connection attempt and to the request. A slow or hung service turns DOWN after about that time, so one bad service cannot hang the whole health answer.

Actuator runs the checks one after another. If several services are down and time out, the host's response time can approach the **sum** of their timeouts. Keep the timeout small, and keep any caller's own timeout (a load balancer, a dashboard) larger than that sum.

### Caching

Health endpoints are called often, sometimes by several systems at once. Without caching, every call to the host triggers a real call to every watched service.

The recommended setting is Spring Boot's own health cache, set in the **host**:

```yaml
management:
  endpoint:
    health:
      cache:
        time-to-live: 10s
```

- It is on by default, so a host that sets nothing has caching with a 10s limit by default.
- An answer can be up to the TTL old. After a service recovers, the host may keep showing DOWN until the TTL ends.
- Boot caches DOWN results as well as UP ones.

> [!WARNING]
> If the if the host wants no caching, it will be needed to write the code above in the settings and leave the `time-to-live` field empty.

---

## Liveness vs readiness

Kubernetes and similar systems ask two different questions:

| Probe | Question | If it fails |
|---|---|---|
| Liveness `/actuator/health/liveness` | Is this process alive and not stuck? | The instance is **restarted** |
| Readiness `/actuator/health/readiness` | Can it serve traffic now? | Traffic **stops**, no restart |

**Watched services must never be part of liveness.** If a dependency fails and liveness checks it, every instance restarts, and restarting does not fix the dependency (a cascading failure). The plugin therefore does not add anything to the liveness group, and with probes enabled liveness keeps answering 200 while a watched service is down.

To make a down service turn **readiness** to 503, name your service components in the readiness group, in the host's `application.yml`:

```yaml
management:
  endpoint:
    health:
      probes:
        enabled: true
      group:
        readiness:
          include: "readinessState,orders,users"
```

The names in `include` must match the `name` values in `healthcheck.services`.

> **Warning:** if a group names a component that does not exist, Spring Boot 4 can refuse to start (see `management.endpoint.health.validate-group-membership`). That can happen if you disable the plugin or remove a service from the list but leave its name in the group. Keep the two lists in sync, and check what happens with an empty list in your setup.

You can verify it:

```bash
# with one watched service stopped
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/actuator/health/readiness   # expect 503
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8080/actuator/health/liveness    # expect 200
```

---

## Security

Health output can be read by anyone who can reach the URL.

- **No secrets in responses.** Failures report the error **type** only (for example `ConnectException`). The full error, which can contain host names and ports, belongs in the server log, not the response.
- **Do not put credentials in watched URLs.** Do not write `http://user:password@host/...` in `healthcheck.services`. The URL is never included in the response details, but treat the configuration file as sensitive.
- **The host decides who sees details.** `management.endpoint.health.show-details` is `never`, `when-authorized` or `always`. With `never`, callers see only the overall status.
- **Only `health` (and maybe `info`) should be public.** Endpoints such as `env`, `beans`, `configprops` and `heapdump` expose the inside of the application. Never make them public. If you enable `configprops` or `beans` for debugging, do it locally only.
- **Spring Security:** allow the health path without a login, and nothing else under `/actuator`. For example, with the Grails Spring Security plugin, add a `permitAll` entry for `/actuator/health` (and the group paths you use) to `staticRules`.

---

## How it works inside

```
my-health-plugin/
  src/main/groovy/my/health/plugin/
    MyHealthPluginGrailsPlugin.groovy     plugin descriptor
    MyHealthPluginProperties.groovy       the settings (healthcheck.*)
    ServiceHealthRegistrar.groovy         creates one component per service
    ServiceHealthIndicator.groovy         checks one service
  src/test/groovy/my/health/plugin/
    ServiceHealthIndicatorSpec.groovy     Spock unit tests
```

Names above are the ones used during development. Adjust them if your files are named differently.

**Startup order**

1. The host starts. Its `Environment`, including `application.yml`, is loaded.
2. Grails calls the plugin descriptor's `beanRegistrar()`.
   - If `healthcheck.enabled` is `false`, it registers nothing.
   - Otherwise it registers the settings bean (`myHealthPluginProperties`) and the helper bean (`myHealthPluginServiceRegistrar`).
3. Spring creates the settings bean. Because it is annotated with `@ConfigurationProperties(prefix = 'healthcheck')`, the host's values are bound into it. The host's value beats the field defaults.
4. Spring creates the helper bean, injecting the settings bean and Boot's `HealthContributorRegistry` through its constructor.
5. In its `afterPropertiesSet()`, the helper registers one `ServiceHealthIndicator` per entry in `services`, using the entry's `name` as the component id.
6. On each health request, Actuator calls every indicator. Each indicator sends one HTTP GET with the configured timeout and returns UP or DOWN.

**Design choices worth knowing**

- **Why not scan with `@Component`:** a Grails app does not component-scan `src/main/groovy` on its own, so annotations alone create no beans. The plugin registers its beans explicitly in `beanRegistrar()`. (`doWithSpring` is the older, deprecated way in Grails 8 and is not used.)
- **Why the list is read after binding:** the list is only filled when Spring creates the settings bean, which is after `beanRegistrar()` ran. So a separate helper bean, not the registrar, creates the per-service checks.
- **Why the HTTP client is passed in:** the indicator receives its HTTP client through its constructor, so tests can replace it with a mock and force UP, DOWN, timeout and refused-connection cases without any network.
- **Why no database check:** the plugin never looks for the host's `DataSource`. In Grails the `dataSource` bean is registered after Spring Boot has evaluated its conditions, so `@ConditionalOnBean(DataSource)` fails even in apps that have a database. Avoiding the question removes the problem.
- **Why only `plugin` and not `web-plugin`:** the plugin adds beans and logic only. The host's Actuator provides the HTTP endpoint.

---

## Developing the plugin

### Build and test

```bash
./gradlew test                       # Spock unit tests
./gradlew publishToMavenLocal        # publish to ~/.m2
```

The unit tests mock the HTTP client (`HttpClient`) and check, for each case:

- 200 gives UP, and 503 gives DOWN
- a table of status codes (2xx gives UP, 3xx/4xx/5xx gives DOWN)
- connection refused, timeout and an unexpected runtime error give DOWN
- the `error` detail holds only the exception type, with nothing from the message

The test classpath needs Actuator (`testImplementation "org.springframework.boot:spring-boot-starter-actuator"`) and, for mocking the abstract `HttpClient` class, ByteBuddy and Objenesis (Spock uses them for class mocks).

The plugin's own `grails-app/conf/application.yml` is used only while developing the plugin and is **not** packaged into the JAR. Hosts never see it.

### Plugin build dependencies

The plugin compiles against Actuator but does not force it onto hosts:

```groovy
compileOnly "org.springframework.boot:spring-boot-starter-actuator"
testImplementation "org.springframework.boot:spring-boot-starter-actuator"
```

Every host brings Actuator itself at runtime.

### Manual testing

Set up two apps and one Postgres (one Postgres can hold many databases):

| App | Port | Role |
|---|---|---|
| A service with a database | 8081 | the watched service |
| A host app with this plugin | 8080 | needs no database |

In the host's `application.yml`, point `healthcheck.services` at the watched service (`http://localhost:8081/actuator/health`), and set `show-details: always`.

| Do this | Expect |
|---|---|
| Everything running | host shows the service UP, HTTP 200 |
| Stop the watched service | its component DOWN quickly, host HTTP 503 |
| Stop its database | the service answers 503 (after its own connection timeout, about 30 s for HikariCP's default), the host shows it DOWN and returns 503 |
| Point a URL at a port where nothing runs | DOWN, with no hang |
| Point a URL at a deliberately slow server | DOWN after about `timeout-ms` |
| Set `healthcheck.enabled: false` | no service components, normal start |
| Remove the `healthcheck` block | defaults apply, normal start, no service components |

To count real calls to a watched service (for checking caching), add a temporary log line just before the HTTP call, loop `curl` once per second and count the lines. Remove the line afterwards, since a log entry on every health check would flood a real host's log.

### Debugging

Run the host locally with extra endpoints (never publicly):

```yaml
management:
  endpoints:
    web:
      exposure:
        include: "health,beans,conditions,configprops"
```

- `beans`: is `myHealthPluginProperties` registered? Which indicators exist?
- `conditions`: which auto-configurations ran, and why not?
- `configprops`: what values did Spring bind for `healthcheck`?

Add `debug: true` at the top level of `application.yml` to print the conditions report at startup. Read the first error in a stack trace slowly. Boot's startup errors usually say exactly what is wrong.

---

## Publishing

Coordinates: `my.health:my-health-plugin:<version>`.

| Route | When |
|---|---|
| `./gradlew publishToMavenLocal` then `mavenLocal()` in the host | Development and the current release flow |
| Gradle multi-project build or composite build (`includeBuild`) | When you rebuild often and want changes without publishing. Check that Grails picks the plugin up this way before relying on it |
| A shared company repository | When other teams consume it. Released versions should never be overwritten there |

Republishing the **same** version to `mavenLocal` overwrites it. A host may keep using a cached copy until you run `./gradlew --refresh-dependencies bootRun` or `./gradlew --stop`. That is fine on your own machine, but never re-release a version other people already downloaded.

---

## Versioning and changelog

The plugin follows [semantic versioning](https://semver.org): `MAJOR.MINOR.PATCH`.

| Bump | When | Example |
|---|---|---|
| PATCH (0.1.1) | Bug fix, no behaviour hosts rely on changes | A timeout was ignored in one case |
| MINOR (0.2.0) | New optional feature, nothing breaks | A per-service timeout override |
| MAJOR (1.0.0) | Anything that can break a host | Renaming `healthcheck.services`, changing the JSON shape, dropping a Grails version |

Hosts pin an exact version, so a new release never changes a host until its owner edits the dependency line and restarts. Property names and the response format count as the public contract.

### Changelog

#### 0.1.0

- First release.
- Reads `healthcheck.services` (name and URL) from the host's configuration.
- One health component per service, named after the service.
- Status from the HTTP status code (2xx UP, anything else DOWN, no answer DOWN).
- Configurable per-service timeout.
- Errors reported by type only, never by message.
- Defaults are safe: an empty or missing list registers nothing.

---

## Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| `Could not find my.health:my-health-plugin:0.1.0` | `mavenLocal()` is missing from the host's `repositories`, or the plugin was not published. Check that `~/.m2/repository/my/health/my-health-plugin/0.1.0/` exists. |
| The host starts but nothing from the plugin happens | Stale dependency cache (`./gradlew --refresh-dependencies bootRun`), or the descriptor class name does not end in `GrailsPlugin`. |
| `/actuator/health` returns 404 | Actuator is not in the host's dependencies, or `health` is not exposed. |
| `/actuator/health` redirects (302) to a login page | Spring Security is protecting it. Add a `permitAll` rule for the health path. |
| Response has no `components` | `show-details` is not `always` (or `when-authorized` for an authorized caller). |
| No service components, but `components` is present | The `healthcheck.services` list is empty, missing, or mis-indented. Check the plugin's startup log line, or `configprops`. |
| A service shows DOWN though it is running | Its health URL redirects to a login page (3xx), needs authentication, or is slower than `timeout-ms`. Call it with `curl -i` from the host's machine. |
| A service shows DOWN for roughly the timeout value | It is too slow. Compare `responseTimeMs` with `timeout-ms`. |
| The host refuses to start naming a health group member | A name in `management.endpoint.health.group.*.include` does not match any component. Fix the name or remove it. |
| Compile errors on `HealthIndicator` or `Health` | Spring Boot 4 package change. Use `org.springframework.boot.health.contributor.*`. |
| Compile errors in the plugin on the Actuator classes | Add the `compileOnly` Actuator dependency to the plugin's `build.gradle`. |
| Health seems stale after a service recovers | The cache is still holding the DOWN result. Wait for the TTL to end. |
| `@ConfigurationProperties` values are all defaults | The settings bean was not registered, or the prefix does not match. Check the `beans` and `configprops` endpoints. |

---

## Known limitations

- **No response-body parsing.** `UNKNOWN` (HTTP 200) shows as UP, and `OUT_OF_SERVICE` (HTTP 503) shows as DOWN. A future minor version could add optional body reading behind a setting.
- **Checks run sequentially.** Many slow services add their timeouts together.
- **GET only, no request headers or authentication.** Watched health URLs must be reachable without a login.
- **Redirects are not followed.**
- **Readiness grouping is host configuration.** The host must list the service names in its readiness group by hand and keep them in sync with the service list.
- **Service names are fixed at startup.** Changing `healthcheck.services` requires a restart.

---

## Grails 8.0.0 Documentation

- [User Guide](https://grails.apache.org/docs/8.0.0/guide/index.html)
- [API Reference](https://grails.apache.org/docs/8.0.0/api/index.html)
- [Grails Guides](https://guides.grails.org/index.html)
---

## Feature spring-boot-devtools documentation

- [Grails SpringBoot Developer Tools documentation](https://docs.spring.io/spring-boot/reference/using/devtools.html)

