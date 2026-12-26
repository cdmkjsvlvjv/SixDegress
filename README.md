# Six Degrees

基于 **Java 8 + Spring Boot 2.7.18** 的多模块项目，依赖方向为：

```text
starter ──▶ web ──▶ service ──▶ mapper ──▶ repository
               │          │
               └──────────┴──▶ sdk
```

项目包含：

- `starter` 模块负责启动类、配置、安全、异常处理和运行资源，`web` 模块只保留 REST Controller
- `repository` 模块只保留实体类，`mapper` 模块使用 MyBatis-Plus 的 `BaseMapper` 与函数式条件构造器作为数据库操作层
- `sdk` 模块提供服务接口、业务异常、请求/响应模型与 DTO，`service` 只保留这些接口的实现类
- `Person` 示例 CRUD，打通 Controller → Service → Mapper → MySQL
- **Spring Security 5.7.11** 安全集成
- 数据库用户 + BCrypt 密码
- **JWT 无状态认证**（注册、登录、当前用户）
- 角色授权：`USER` / `ADMIN`，删除人物仅限管理员
- 统一的 `Result<T>` 响应格式（`code` / `data` / `message`）

## 模块职责

| 模块 | 职责 | 依赖 |
| --- | --- | --- |
| `starter` | Spring Boot 启动入口、`application.yml`、`schema.sql`、Spring Security 配置、JWT 与认证服务实现、配置属性、全局异常处理、启动信息打印 | `web`、`sdk` + Spring Boot Security/OAuth2 Resource Server/MySQL（测试使用 H2） |
| `web` | 只保留 REST Controller：`AuthController`、`PersonController` | `service`、`sdk` + Spring Web/Validation |
| `service` | 业务实现类：业务逻辑、事务边界、用户注册与查询、`UserDetailsService` 实现、实体到 SDK 数据模型的转换 | `repository`、`mapper`、`sdk` + Spring Security Core/Crypto |
| `mapper` | MyBatis-Plus 数据库操作层：Mapper 继承 `BaseMapper`，业务查询使用 `LambdaQueryWrapper` | `repository` + MyBatis-Plus Boot Starter |
| `repository` | 实体类（`Person`、`AppUser`、`Role`），通过 `@TableName`、`@TableId` 映射表结构 | 无内部模块依赖 |
| `sdk` | 服务接口（`PersonService`、`AppUserService`、`AuthService`）、业务异常、请求/响应模型、统一响应类 `Result<T>`、结果码枚举 `ResultCode`、DTO（`PersonDto`、`AppUserDto`） | 无内部模块依赖 |

> `BaseMapper` 与 `LambdaQueryWrapper` 属于 **MyBatis-Plus**，不是原生 MyBatis 自带能力。原生 MyBatis 只提供 Mapper 接口、XML 映射和注解 SQL；本项目已引入 MyBatis-Plus，因此 Mapper 可以直接继承 `BaseMapper` 并使用 Lambda 条件构造器。

核心约束：`starter` 只负责启动与配置，`web` 只保留 Controller，`web` 不直接访问 Mapper 或 Repository，`service` 只保留 SDK 接口的实现类并通过 Mapper 访问数据库，`mapper` 基于 MyBatis-Plus 的 `BaseMapper` 负责数据库操作，`repository` 只保留实体类，`sdk` 不依赖 `repository`、`mapper`、`service`、`web`。

## 数据访问

- `repository` 模块只包含 JavaBean 实体类，已移除 JPA 依赖和 JPA 注解；实体通过 `@TableName`、`@TableId` 映射数据库表和主键
- `mapper` 模块引入 `mybatis-plus-boot-starter` 3.5.7，Mapper 接口直接继承 `BaseMapper<T>`，通用的增删改查无需手写
- `PersonServiceImpl` 使用 `Wrappers.lambdaQuery()`、`LambdaQueryWrapper` 和 `Person::getId` 等函数式写法构造查询条件
- `AppUserServiceImpl`、`AppUserDetailsService` 使用 Lambda 条件构造器按用户名查询或统计
- `application.yml` 默认连接本机 MySQL 数据库 `sixdegrees`，使用 `mysql-connector-j` 驱动
- 表结构由 `starter/src/main/resources/schema.sql` 初始化，`spring.sql.init.mode=always`
- MySQL 建表脚本使用 `AUTO_INCREMENT`、InnoDB 和 `utf8mb4`，支持中文字符
- `application.yml` 开启 `mybatis-plus.configuration.map-underscore-to-camel-case`，用于映射 `created_at`、`password_hash` 等字段
- 启动类上的 `@MapperScan("com.sixdegrees.mapper")` 负责扫描 Mapper 接口
- H2 仅保留在 test scope，用于自动化测试，不影响默认运行数据库

## 认证与授权设计

### 认证流程

1. 客户端调用 `POST /api/auth/register` 注册，密码经 BCrypt 加密后保存，默认角色为 `USER`
2. 客户端调用 `POST /api/auth/login` 提交用户名和密码
3. `AuthenticationManager` 通过数据库中的用户完成校验
4. 校验成功后签发 HS256 JWT，默认有效期 2 小时
5. 客户端在后续请求中携带请求头：

```http
Authorization: Bearer <token>
```

6. Spring Security 的 OAuth2 Resource Server 校验 JWT 签名、签发方和过期时间，并映射 `roles` 声明为权限

JWT 是**无状态**的，服务端不保存会话，也没有默认表单登录页。安全配置同时关闭了 CSRF、HTTP Basic、表单登录和默认 Logout，符合纯 REST + Bearer Token 的使用方式。

### 接口访问规则

| 方法 | 路径 | 访问要求 |
| --- | --- | --- |
| POST | `/api/auth/register` | 公开 |
| POST | `/api/auth/login` | 公开 |
| GET | `/api/auth/me` | 已登录 |
| GET | `/api/persons`、`/api/persons/{id}` | 已登录 |
| POST | `/api/persons` | 已登录 |
| DELETE | `/api/persons/{id}` | `ADMIN` |

其余请求默认要求认证。认证失败返回 `401`，已认证但权限不足返回 `403`。

### 本地开发默认管理员

默认配置会在启动时创建管理员账号（仅在用户名不存在时创建）：

- 用户名：`admin`
- 密码：`Admin@123456`
- 角色：`ADMIN`

> 该账号仅用于本地开发。生产环境必须通过环境变量覆盖管理员密码，或关闭管理员初始化后通过正式运维流程创建管理员。

## 目录结构

```text
SixDegress/
├─ pom.xml
├─ mvnw / mvnw.cmd
├─ repository/
│  └─ src/main/java/com/sixdegrees/repository/entity/
│     ├─ Person.java
│     ├─ AppUser.java
│     └─ Role.java
├─ mapper/
│  └─ src/main/java/com/sixdegrees/mapper/
│     ├─ PersonMapper.java
│     └─ AppUserMapper.java
├─ sdk/
│  └─ src/main/java/com/sixdegrees/sdk/
│     ├─ dto/
│     │  ├─ PersonDto.java
│     │  └─ AppUserDto.java
│     ├─ enums/
│     │  └─ ResultCode.java
│     ├─ exception/
│     │  ├─ PersonNotFoundException.java
│     │  └─ UsernameAlreadyExistsException.java
│     ├─ request/
│     │  ├─ PersonRequest.java
│     │  ├─ LoginRequest.java
│     │  └─ RegisterRequest.java
│     ├─ response/
│     │  └─ LoginResponse.java
│     ├─ result/
│     │  └─ Result.java
│     └─ service/
│        ├─ AppUserService.java
│        ├─ AuthService.java
│        └─ PersonService.java
├─ service/
│  └─ src/main/java/com/sixdegrees/service/
│     ├─ PersonServiceImpl.java
│     ├─ AppUserServiceImpl.java
│     └─ security/AppUserDetailsService.java
├─ web/
│  └─ src/main/java/com/sixdegrees/web/controller/
│     ├─ AuthController.java
│     └─ PersonController.java
└─ starter/
   ├─ src/main/java/com/sixdegrees/
   │  ├─ SixDegreesApplication.java
   │  └─ starter/
   │     ├─ config/
   │     │  ├─ AdminProperties.java
   │     │  ├─ BootstrapAdminInitializer.java
   │     │  ├─ JwtProperties.java
   │     │  └─ StartupInfoPrinter.java
   │     ├─ security/
   │     │  ├─ AuthServiceImpl.java
   │     │  ├─ JwtService.java
   │     │  ├─ RestAccessDeniedHandler.java
   │     │  ├─ RestAuthenticationEntryPoint.java
   │     │  └─ SecurityConfig.java
   │     └─ web/GlobalExceptionHandler.java
   ├─ src/main/resources/
   │  ├─ application.yml
   │  └─ schema.sql
   └─ src/test/
      ├─ java/com/sixdegrees/PersonApiIntegrationTest.java
      └─ resources/
         ├─ application-test.yml
         └─ schema-test.sql
```

## 环境要求

- JDK 8（项目以 Java 8 编译和运行）
- MySQL 8.x，默认连接本机 `127.0.0.1:3306`，数据库名 `sixdegrees`
- 无需预装 Maven：项目自带 Maven Wrapper（首次运行会下载 Maven 3.10.2）

## 快速开始

启动前请确保本地 MySQL 已启动，并且已经创建 `sixdegrees` 数据库和应用账号，具体配置见 [本地 MySQL 配置](#本地-mysql-配置)。

在项目根目录执行：

```powershell
# 1. 编译、测试并打包
.\mvnw.cmd clean package

# 2. 启动应用（默认端口 8080）
java -jar .\starter\target\six-degrees-starter-0.0.1-SNAPSHOT.jar
```

Linux / macOS：

```bash
./mvnw clean package
java -jar starter/target/six-degrees-starter-0.0.1-SNAPSHOT.jar
```

也可以把根目录的 `pom.xml` 导入 IDE，然后运行 `starter` 模块中的 `com.sixdegrees.SixDegreesApplication`。

启动成功后，控制台会直接打印一行服务地址：`Service URL  : http://localhost:8080`。

### 自定义配置（推荐）

本地开发可以直接使用默认值。为了避免使用仓库中的开发默认值，启动前可以设置环境变量：

```powershell
# 至少 32 字节，生产环境请使用随机强密钥
$env:APP_JWT_SECRET = "replace-with-a-random-secret-of-at-least-32-bytes"

# 覆盖默认管理员账号
$env:APP_BOOTSTRAP_ADMIN_USERNAME = "admin"
$env:APP_BOOTSTRAP_ADMIN_PASSWORD = "ReplaceWithAStrongPassword!"

java -jar .\starter\target\six-degrees-starter-0.0.1-SNAPSHOT.jar
```

如不需要自动创建管理员：

```powershell
$env:APP_BOOTSTRAP_ADMIN_ENABLED = "false"
```

### 本地 MySQL 配置

默认数据源配置在 `starter/src/main/resources/application.yml` 中：

- 地址：`127.0.0.1:3306`
- 数据库：`sixdegrees`
- 默认应用账号：`sixdegrees`
- 默认应用密码：`SixDegrees@Local2026`
- 驱动：`com.mysql.cj.jdbc.Driver`
- 建表脚本：`starter/src/main/resources/schema.sql`

以上默认值只用于本地开发，生产环境必须通过环境变量覆盖。

首次使用本机 MySQL 时，需要先创建数据库和应用账号：

```sql
CREATE DATABASE IF NOT EXISTS sixdegrees
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;

CREATE USER IF NOT EXISTS 'sixdegrees'@'localhost'
  IDENTIFIED BY 'SixDegrees@Local2026';
CREATE USER IF NOT EXISTS 'sixdegrees'@'127.0.0.1'
  IDENTIFIED BY 'SixDegrees@Local2026';

GRANT ALL PRIVILEGES ON sixdegrees.* TO 'sixdegrees'@'localhost';
GRANT ALL PRIVILEGES ON sixdegrees.* TO 'sixdegrees'@'127.0.0.1';
FLUSH PRIVILEGES;
```

应用启动时会自动执行 `schema.sql` 创建 `persons` 和 `app_users` 表。表已存在时使用 `CREATE TABLE IF NOT EXISTS`，不会重复创建。

可以通过环境变量覆盖数据库连接：

```powershell
$env:MYSQL_URL = "jdbc:mysql://127.0.0.1:3306/sixdegrees?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&sslMode=DISABLED&allowPublicKeyRetrieval=true"
$env:MYSQL_USERNAME = "sixdegrees"
$env:MYSQL_PASSWORD = "ReplaceWithLocalDbPassword"

java -jar .\starter\target\six-degrees-starter-0.0.1-SNAPSHOT.jar
```

自动化测试启用 `test` profile，使用 H2 内存数据库，不依赖本地 MySQL。生产环境请使用独立数据库账号、备份策略以及 Flyway/Liquibase 等迁移工具。

## 统一响应格式

所有接口统一返回 SDK 中的 `com.sixdegrees.sdk.result.Result<T>`，JSON 结构为：

```json
{
  "code": 200,
  "data": {},
  "message": "操作成功"
}
```

规则：

- 成功：HTTP 状态码 `200`，`code` 为 `200`，`message` 为 `操作成功`
- 失败：HTTP 状态码与 `code` 一致，`message` 为错误信息
- 成功有数据时，`data` 为对应对象或数组
- 删除成功、鉴权失败、资源不存在等场景，`data` 为 `{}`
- 参数校验失败时，`data` 为字段错误映射，`message` 为 `请求参数校验失败`

`Result` 位于 `sdk` 模块的 `result` 包，Controller 负责包装成功响应，`GlobalExceptionHandler` 和 Spring Security 的认证/鉴权处理器负责包装错误响应。

结果码定义在 `sdk` 模块的 `enums` 包中，对应 `com.sixdegrees.sdk.enums.ResultCode`。由于 `enum` 是 Java 关键字，不能用作包名，因此文件夹命名为 `enums`：

| 枚举值 | code | 默认 message |
| --- | --- | --- |
| `SUCCESS` | 200 | 操作成功 |
| `BAD_REQUEST` | 400 | 请求参数错误 |
| `UNAUTHORIZED` | 401 | 未认证或令牌无效，请先登录 |
| `FORBIDDEN` | 403 | 权限不足 |
| `NOT_FOUND` | 404 | 资源不存在 |
| `METHOD_NOT_ALLOWED` | 405 | 请求方法不支持 |
| `CONFLICT` | 409 | 数据冲突 |
| `INTERNAL_ERROR` | 500 | 服务器内部错误 |

特殊业务场景可以沿用同一枚举的状态码，并通过 `Result.error(resultCode, message, data)` 覆盖为更具体的提示信息。

## 认证接口

### 注册

```powershell
$registerBody = @{ username = "alice"; password = "StrongPass123!" } | ConvertTo-Json

Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/auth/register" `
  -ContentType "application/json" `
  -Body $registerBody
```

规则：

- `username`：3–50 位，只能包含字母、数字、下划线
- `password`：8–72 位，UTF-8 编码后不超过 72 字节
- 用户名重复返回 `409`
- 注册用户默认角色为 `USER`
- 响应不会返回密码或密码哈希

### 登录

```powershell
$loginBody = @{ username = "alice"; password = "StrongPass123!" } | ConvertTo-Json

$login = Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/auth/login" `
  -ContentType "application/json" `
  -Body $loginBody

$headers = @{ Authorization = "Bearer $($login.data.token)" }
```

登录响应结构：

```json
{
  "code": 200,
  "data": {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 7200,
    "expiresAt": "2026-12-26T08:00:00Z",
    "user": {
      "id": 2,
      "username": "alice",
      "role": "USER",
      "enabled": true,
      "createdAt": "2026-12-26T06:00:00Z"
    }
  },
  "message": "操作成功"
}
```

### 当前用户

```powershell
Invoke-RestMethod -Uri "http://localhost:8080/api/auth/me" -Headers $headers
```

## 人物接口

| 方法 | 路径 | 说明 | 权限 | 成功状态码 |
| --- | --- | --- | --- | --- |
| GET | `/api/persons` | 查询列表，可用 `?keyword=` 按名称模糊搜索 | 已登录 | 200 |
| GET | `/api/persons/{id}` | 查询单条 | 已登录 | 200 |
| POST | `/api/persons` | 新建人物 | 已登录 | 200 |
| DELETE | `/api/persons/{id}` | 删除人物 | `ADMIN` | 200 |

普通用户调用示例：

```powershell
$personBody = @{ name = "Alice"; bio = "first person" } | ConvertTo-Json

$person = Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/persons" `
  -Headers $headers `
  -ContentType "application/json" `
  -Body $personBody

Invoke-RestMethod -Uri "http://localhost:8080/api/persons" -Headers $headers
Invoke-RestMethod -Uri "http://localhost:8080/api/persons/$($person.data.id)" -Headers $headers
```

请求体字段：

- `name`：必填，最长 100 个字符
- `bio`：可选，最长 500 个字符

普通用户删除会返回 `403`。管理员删除示例：

```powershell
$adminBody = @{ username = "admin"; password = "Admin@123456" } | ConvertTo-Json
$adminLogin = Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/auth/login" `
  -ContentType "application/json" `
  -Body $adminBody

Invoke-RestMethod -Method Delete `
  -Uri "http://localhost:8080/api/persons/$($person.data.id)" `
  -Headers @{ Authorization = "Bearer $($adminLogin.data.token)" }
```

## 错误响应

校验失败返回 HTTP `400`、`code = 400`：

```json
{
  "code": 400,
  "data": {
    "name": "name 不能为空"
  },
  "message": "请求参数校验失败"
}
```

未认证或令牌无效返回 HTTP `401`、`code = 401`：

```json
{
  "code": 401,
  "data": {},
  "message": "未认证或令牌无效，请先登录"
}
```

权限不足返回 HTTP `403`、`code = 403`：

```json
{
  "code": 403,
  "data": {},
  "message": "权限不足"
}
```

用户名重复返回 HTTP `409`、`code = 409`；人物不存在返回 HTTP `404`、`code = 404`；登录用户名或密码错误返回 HTTP `401`、`code = 401`。错误响应同样使用 `Result` 结构。

## 安全配置

`starter` 模块的 `application.yml` 中：

```yaml
app:
  security:
    jwt:
      secret: ${APP_JWT_SECRET:...}
      expiration: 2h
      issuer: six-degrees
    bootstrap-admin:
      enabled: ${APP_BOOTSTRAP_ADMIN_ENABLED:true}
      username: ${APP_BOOTSTRAP_ADMIN_USERNAME:admin}
      password: ${APP_BOOTSTRAP_ADMIN_PASSWORD:Admin@123456}
```

| 配置项 | 说明 |
| --- | --- |
| `app.security.jwt.secret` | HS256 密钥，至少 32 字节，生产环境必须通过环境变量覆盖 |
| `app.security.jwt.expiration` | Token 有效期，默认 `2h` |
| `app.security.jwt.issuer` | Token 签发方，默认 `six-degrees` |
| `app.security.bootstrap-admin.enabled` | 是否在启动时创建管理员 |
| `app.security.bootstrap-admin.username` | 管理员用户名 |
| `app.security.bootstrap-admin.password` | 管理员初始密码，仅在账号不存在时使用 |

实现要点：

- 密码使用 `BCryptPasswordEncoder` 加密后存储，数据库中不保存明文密码
- JWT 使用 HS256 签名，资源服务器校验签名、签发方、过期时间
- 使用无状态会话策略，不创建 HTTP Session
- 用户角色由 `UserDetailsService` 从数据库加载，再写入 JWT 的 `roles` 声明
- 自定义 `AuthenticationEntryPoint` 与 `AccessDeniedHandler` 返回统一 JSON，而不是默认登录页
- 关闭了表单登录、HTTP Basic、Logout、CSRF；这是无状态 Bearer Token API 的常见组合

### 生产环境建议

- 使用足够长的随机 `APP_JWT_SECRET`，并通过密钥管理服务注入
- 修改默认管理员用户名和密码，或关闭自动初始化
- 不要使用默认数据库账号和密码；使用独立数据库账号并引入 Flyway/Liquibase
- 使用 HTTPS；如有跨域前端，按实际域名配置 CORS 白名单
- 为 Token 增加刷新、撤销或短期化策略（当前版本未实现刷新令牌）

## 测试

```powershell
.\mvnw.cmd test
```

测试覆盖：

- `service` 模块（13 个单元测试）：`PersonServiceTest`、`AppUserServiceTest`、`AppUserDetailsServiceTest`
  - 业务规则、密码加密、重复用户名、管理员初始化、角色映射
- `starter` 模块（3 个集成测试）：`PersonApiIntegrationTest`
  - 未认证请求返回 `401`、非法 Token 返回 `401`
  - 注册 / 登录 / `/me`
  - 普通用户可读、可创建，但删除返回 `403`
  - 管理员可以删除
  - 原有 `Person` CRUD 链路
  - 参数校验返回 `400`
- 集成测试启用 `test` profile，使用 H2 内存数据库和 `schema-test.sql`，不依赖本地 MySQL
