# Six Degrees 前端接口文档

本文档面向前端开发，描述当前后端提供的注册、登录和当前用户接口，以及 JWT 使用约定。

- 后端：Spring Boot 2.7.18 / Java 8
- 鉴权：无状态 JWT Bearer Token
- 用户表：`tb_user_login`
- 接口状态：当前只实现了用户登录相关接口，文件、交易、评论、标签等其他表尚未暴露 API
- 前端项目创建步骤见 [Vue 前端创建文档](vue-frontend-setup.md)

## 1. 联调地址与环境

```text
后端：http://localhost:8080
前端开发服务器：http://localhost:5173
```

所有接口路径以 `/api` 开头。

开发环境建议通过 Vite 代理访问后端：

```js
// vite.config.js
server: {
  proxy: {
    '/api': {
      target: 'http://localhost:8080',
      changeOrigin: true
    }
  }
}
```

前端代码统一请求相对路径：

```text
/api/auth/register
/api/auth/login
/api/auth/me
```

### 1.1 没有默认账号

项目启动时不会创建管理员或普通用户账号。首次使用需要先调用注册接口创建用户：

```json
{
  "userId": "alice",
  "password": "StrongPass123!"
}
```

所有登录用户权限相同，不存在 `ADMIN` / `USER` 角色。

## 2. 通用约定

### 2.1 请求格式

- 请求体：JSON
- 请求头：

```http
Content-Type: application/json
Accept: application/json
```

- 需要登录的接口还必须携带：

```http
Authorization: Bearer <token>
```

- 字段名区分大小写

### 2.2 统一响应格式

所有接口返回 `Result` 结构：

```json
{
  "code": 200,
  "data": {},
  "message": "操作成功"
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `code` | number | 业务/HTTP 状态码 |
| `data` | object / array / null | 业务数据；无数据时为 `{}` |
| `message` | string | 成功或错误提示 |

约定：

- 成功：HTTP 状态码与 `code` 均为 `200`
- 失败：HTTP 状态码与 `code` 保持一致
- 前端判断成功应同时检查 HTTP 状态码和 `code === 200`
- 不要把 `message` 作为程序判断条件
- 参数校验失败时，`data` 是字段错误映射

### 2.3 时间格式

`createTime`、`updateTime`、`expiresAt` 都是 ISO 8601 格式字符串，例如：

```text
2026-12-27T00:00:00Z
```

前端可使用：

```js
new Date(value).toLocaleString()
```

### 2.4 权限

当前只有两类接口访问权限：

- 公开：注册、登录
- 需要登录：其他所有接口，包括当前用户接口

没有角色区别，所有已登录用户的权限相同。

## 3. 登录与 Token

### 3.1 登录流程

1. 前端调用 `POST /api/auth/login`，提交 `userId` 和 `password`
2. 后端返回 JWT、过期时间和当前用户信息
3. 前端保存 `data.token`
4. 后续请求携带：

```http
Authorization: Bearer <token>
```

5. 页面刷新后，前端读取本地 Token 并调用 `GET /api/auth/me` 校验登录状态
6. 任何接口返回 `401` 时，清除本地 Token 并跳转登录页

### 3.2 Token 特性

- 类型：JWT，HS256 签名
- 默认有效期：2 小时（`expiresIn = 7200`，单位为秒）
- JWT 的 `sub` 是用户 `userId`
- 没有 Refresh Token
- 后端不保存 Session，不使用 Cookie
- 退出登录只需前端清除 Token
- 用户被逻辑删除后不能登录，`/api/auth/me` 也不会返回该用户

### 3.3 登录请求

```http
POST /api/auth/login
Content-Type: application/json
```

```json
{
  "userId": "alice",
  "password": "StrongPass123!"
}
```

字段规则：

| 字段 | 必填 | 规则 |
| --- | --- | --- |
| `userId` | 是 | 非空，最多 32 个字符；后端会去除首尾空格 |
| `password` | 是 | 非空，最多 72 个字符 |

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 7200,
    "expiresAt": "2026-12-27T02:00:00Z",
    "user": {
      "id": 1,
      "userId": "alice",
      "deleted": 1,
      "createTime": "2026-12-27T00:00:00Z",
      "updateTime": "2026-12-27T00:00:00Z"
    }
  },
  "message": "操作成功"
}
```

登录失败：HTTP `401`

```json
{
  "code": 401,
  "data": {},
  "message": "用户ID或密码错误"
}
```

登录请求不要携带旧的 `Authorization` 请求头。前端应使用独立的公开请求客户端调用登录和注册接口。

## 4. 数据模型

### 4.1 UserLoginDto

```json
{
  "id": 1,
  "userId": "alice",
  "deleted": 1,
  "createTime": "2026-12-27T00:00:00Z",
  "updateTime": "2026-12-27T00:00:00Z"
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | number | 数据库主键 |
| `userId` | string | 用户业务标识 |
| `deleted` | number | `0` 已删除，`1` 未删除 |
| `createTime` | string | 创建时间 |
| `updateTime` | string | 最后更新时间 |

响应中不会返回密码或密码哈希。

### 4.2 LoginResponse

登录成功的 `data`：

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresIn": 7200,
  "expiresAt": "2026-12-27T02:00:00Z",
  "user": {}
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `token` | string | JWT 字符串 |
| `tokenType` | string | 固定为 `Bearer` |
| `expiresIn` | number | 有效秒数，默认 7200 |
| `expiresAt` | string | 过期时间，ISO 8601 |
| `user` | object | `UserLoginDto` |

### 4.3 TypeScript 类型参考

```ts
export interface Result<T> {
  code: number
  data: T
  message: string
}

export interface UserLoginDto {
  id: number
  userId: string
  deleted: number
  createTime: string
  updateTime: string
}

export interface LoginRequest {
  userId: string
  password: string
}

export interface RegisterRequest {
  userId: string
  password: string
}

export interface LoginResponse {
  token: string
  tokenType: 'Bearer'
  expiresIn: number
  expiresAt: string
  user: UserLoginDto
}

export interface FieldErrors {
  [field: string]: string
}
```

## 5. 接口详情

### 5.1 注册

```http
POST /api/auth/register
```

权限：公开，不需要 Token。

请求体：

```json
{
  "userId": "alice",
  "password": "StrongPass123!"
}
```

字段规则：

| 字段 | 必填 | 规则 |
| --- | --- | --- |
| `userId` | 是 | 非空，最多 32 个字符；后端会去除首尾空格 |
| `password` | 是 | 8–72 个字符，UTF-8 编码后不超过 72 字节 |

说明：

- 密码使用 BCrypt 加密存储
- 注册响应不包含密码或密码哈希
- 同一个 `userId` 不能重复注册
- 没有用户名和角色字段

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {
    "id": 2,
    "userId": "alice",
    "deleted": 1,
    "createTime": "2026-12-27T00:10:00Z",
    "updateTime": "2026-12-27T00:10:00Z"
  },
  "message": "操作成功"
}
```

用户 ID 重复：HTTP `409`

```json
{
  "code": 409,
  "data": {},
  "message": "用户ID已存在：alice"
}
```

参数不合法：HTTP `400`

```json
{
  "code": 400,
  "data": {
    "userId": "userId 长度不能超过 32",
    "password": "password 长度需为 8-72 个字符"
  },
  "message": "请求参数校验失败"
}
```

### 5.2 登录

见“3.3 登录请求”。

- 成功：HTTP `200`
- 用户不存在或密码错误：HTTP `401`，`message` 为 `用户ID或密码错误`
- 请求参数格式错误：HTTP `400`

### 5.3 当前用户

```http
GET /api/auth/me
```

权限：需要登录。

请求头：

```http
Authorization: Bearer <token>
```

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {
    "id": 1,
    "userId": "alice",
    "deleted": 1,
    "createTime": "2026-12-27T00:00:00Z",
    "updateTime": "2026-12-27T00:00:00Z"
  },
  "message": "操作成功"
}
```

未登录、Token 无效或过期：HTTP `401`

```json
{
  "code": 401,
  "data": {},
  "message": "未认证或令牌无效，请先登录"
}
```

## 6. 访问权限

| 接口 | 未登录 | 已登录 |
| --- | --- | --- |
| `POST /api/auth/register` | 允许 | 允许 |
| `POST /api/auth/login` | 允许 | 允许 |
| `GET /api/auth/me` | 401 | 允许 |
| 其他接口 | 401 | 需要接口自行定义业务规则 |

当前没有管理员角色和角色授权接口。文件、交易、评论、标签等接口尚未生成，`/api/persons` 已不存在。

## 7. 错误码与前端处理

| HTTP 状态 | body.code | message 示例 | 场景 |
| --- | --- | --- | --- |
| 400 | 400 | `请求参数校验失败` | 参数校验失败，`data` 为字段错误 |
| 400 | 400 | `password 长度不能少于 8` | 服务层参数校验失败 |
| 401 | 401 | `未认证或令牌无效，请先登录` | 未携带 Token、Token 无效或过期 |
| 401 | 401 | `用户ID或密码错误` | 登录失败 |
| 409 | 409 | `用户ID已存在：alice` | 注册用户重复 |

前端处理建议：

- `400`：展示 `message`；`data` 是字段错误映射时按字段展示
- `401`：清除本地 Token，跳转登录页
- `409`：提示用户 ID 已存在，让用户修改
- 网络错误、跨域错误或未定义的异常可能不是 `Result` 结构，应按 HTTP 状态统一兜底

## 8. 前端实现要求

### 8.1 Token 保存

推荐同时使用 Pinia 状态和 `localStorage`（或 `sessionStorage`）：

```js
// 登录成功后
localStorage.setItem('six-degrees-token', result.data.token)

// 请求前
const token = localStorage.getItem('six-degrees-token')
if (token) {
  config.headers.Authorization = `Bearer ${token}`
}
```

- `localStorage`：关闭浏览器后保留
- `sessionStorage`：关闭标签页后清除
- 不要保存密码
- 使用 `localStorage` 时注意防范 XSS
- 退出登录时清除 Token

### 8.2 登录请求不要带旧 Token

登录和注册接口使用独立的公开请求客户端，不应附加本地保存的旧 Token；否则旧 Token 无效时可能被提前返回 `401`。

### 8.3 401 统一处理

```js
if (error.response?.status === 401) {
  localStorage.removeItem('six-degrees-token')
  window.location.href = '/login'
}
```

### 8.4 跨域

开发环境使用 Vite 代理：

```text
/api -> http://localhost:8080
```

生产环境建议由 Nginx 托管前端 `dist` 并同源代理 `/api`：

```text
Nginx -> http://127.0.0.1:8080
```

当前后端没有配置 CORS，直接使用不同域名访问前需要补充 CORS 配置。

## 9. 联调示例

### 9.1 PowerShell

```powershell
$registerBody = @{ userId = "alice"; password = "StrongPass123!" } | ConvertTo-Json

Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/auth/register" `
  -ContentType "application/json" `
  -Body $registerBody

$loginBody = @{ userId = "alice"; password = "StrongPass123!" } | ConvertTo-Json

$login = Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/auth/login" `
  -ContentType "application/json" `
  -Body $loginBody

$headers = @{ Authorization = "Bearer $($login.data.token)" }
Invoke-RestMethod -Uri "http://localhost:8080/api/auth/me" -Headers $headers
```

### 9.2 前端 fetch

```js
async function login(userId, password) {
  const response = await fetch('/api/auth/login', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Accept': 'application/json'
    },
    body: JSON.stringify({ userId, password })
  })

  const result = await response.json()

  if (!response.ok || result.code !== 200) {
    throw new Error(result.message || '登录失败')
  }

  localStorage.setItem('six-degrees-token', result.data.token)
  return result.data.user
}
```

## 10. 联调检查清单

- [ ] 后端已启动在 `http://localhost:8080`
- [ ] 前端开发服务器运行在 `http://localhost:5173`
- [ ] Vite 代理能把 `/api` 转发到后端
- [ ] 已通过 `/api/auth/register` 创建第一个用户
- [ ] 使用 `userId` 和 `password` 登录成功
- [ ] 从 `data.token` 取到 Token
- [ ] 后续请求携带 `Authorization: Bearer <token>`
- [ ] 刷新页面后调用 `/api/auth/me` 校验登录状态
- [ ] 401 时清除 Token 并返回登录页
- [ ] 重复注册显示 409 错误
- [ ] 生产环境 `/api` 有同源代理或 CORS 配置

## 11. 安全提醒

- 不要把密码、JWT 或后端密钥硬编码在前端代码中
- 不要将密码或 Token 输出到控制台日志
- 不要用 `v-html` 直接渲染用户输入
- 生产环境使用 HTTPS
- 当前 JWT 无状态且没有服务端注销机制，退出登录只清除前端 Token
- 当前没有预置账号，生产环境也不能使用仓库中的任何本地开发默认账号
