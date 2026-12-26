# Six Degrees 前端接口文档

本文档面向前端开发，描述当前后端提供的 REST 接口、JWT 登录流程、统一响应格式、字段约束和错误处理约定。

- 后端：Spring Boot 2.7.18 / Java 8
- 鉴权：无状态 JWT Bearer Token
- 数据存储：本机 MySQL（本地开发，数据库 `sixdegrees`）
- 相关文档：前端项目创建步骤见 [Vue 前端创建文档](vue-frontend-setup.md)

## 1. 联调地址与环境

### 1.1 本地服务地址

```text
后端：http://localhost:8080
前端开发服务器：http://localhost:5173
```

所有接口路径都以 `/api` 开头。

后端和前端分开运行时，开发环境建议通过 Vite 代理访问 `/api`：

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

前端代码统一请求相对路径，例如 `/api/auth/login` 和 `/api/persons`。

### 1.2 本地测试账号

默认启动时会创建管理员账号：

```text
用户名：admin
密码：Admin@123456
```

说明：

- 该账号仅用于本地开发和联调
- 普通用户没有默认账号，需要通过 `POST /api/auth/register` 注册
- 管理员账号在启动时仅在用户名不存在的情况下创建
- 可以通过环境变量覆盖管理员配置：
  - `APP_BOOTSTRAP_ADMIN_USERNAME`
  - `APP_BOOTSTRAP_ADMIN_PASSWORD`
  - `APP_BOOTSTRAP_ADMIN_ENABLED`
- 当前使用本地 MySQL，正常重启后端不会清空数据；如需重置本地数据，需要手动删除或重建数据库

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

- 路径参数和查询参数按接口说明传递
- 字段名区分大小写

### 2.2 统一响应格式

成功和失败响应都使用 `Result` 结构：

```json
{
  "code": 200,
  "data": {},
  "message": "操作成功"
}
```

字段说明：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `code` | number | 业务/HTTP 状态码；成功为 `200` |
| `data` | object / array / null | 业务数据；删除成功和无额外数据的错误返回 `{}` |
| `message` | string | 成功或错误提示 |

约定：

- 成功：HTTP 状态码与 `code` 均为 `200`
- 失败：HTTP 状态码与 `code` 保持一致
- 前端判断成功建议同时检查 HTTP 状态码和 `code === 200`
- 复杂数据在 `data` 中，例如数组、人物对象、登录结果
- 校验失败时 `data` 是字段错误映射
- 不要把 `message` 用作程序判断条件，程序判断应使用 HTTP 状态码或 `code`

### 2.3 时间格式

`createdAt`、`expiresAt` 等时间字段为 ISO 8601 格式字符串，例如：

```text
2026-12-26T06:00:00Z
```

前端展示时可使用：

```js
new Date(value).toLocaleString()
```

### 2.4 权限和角色

系统有两种角色：

```text
USER    普通用户
ADMIN   管理员
```

权限规则：

- 未登录用户只能调用注册和登录接口
- 已登录用户可以查询和新增人物
- 只有管理员可以删除人物
- 前端隐藏按钮只是界面处理，最终权限由后端校验

## 3. 登录与 Token

### 3.1 登录流程

1. 前端调用 `POST /api/auth/login`，提交用户名和密码
2. 后端返回 JWT、过期时间和当前用户信息
3. 前端保存 `data.token`
4. 后续请求在请求头中携带：

```http
Authorization: Bearer <token>
```

5. 页面刷新后，前端从存储中恢复 Token，并调用 `GET /api/auth/me` 校验登录状态
6. 任何需要登录的接口返回 `401` 时，前端清除本地 Token 并跳转登录页

### 3.2 Token 特性

- 类型：JWT（HS256 签名）
- 默认有效期：`2h`（`expiresIn = 7200`，单位为秒）
- 没有 Refresh Token，过期后需要重新登录
- 后端不保存 Session，不使用 Cookie
- 退出登录只需前端清除 Token
- 前端不要依赖解析 JWT 来判定权限，应以后端返回的 `/me` 和 `401/403` 为准

### 3.3 登录请求

```http
POST /api/auth/login
Content-Type: application/json
```

请求体：

```json
{
  "username": "admin",
  "password": "Admin@123456"
}
```

字段规则：

| 字段 | 必填 | 规则 |
| --- | --- | --- |
| `username` | 是 | 非空，登录时后端会去除首尾空格 |
| `password` | 是 | 非空，长度不超过 72 个字符 |

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 7200,
    "expiresAt": "2026-12-26T08:00:00Z",
    "user": {
      "id": 1,
      "username": "admin",
      "role": "ADMIN",
      "enabled": true,
      "createdAt": "2026-12-26T06:00:00Z"
    }
  },
  "message": "操作成功"
}
```

登录失败响应：HTTP `401`

```json
{
  "code": 401,
  "data": {},
  "message": "用户名或密码错误"
}
```

登录请求不要携带旧 Token。前端应使用不添加 `Authorization` 请求头的公开客户端调用登录接口。

## 4. 数据模型

### 4.1 AppUserDto

用户信息：

```json
{
  "id": 1,
  "username": "admin",
  "role": "ADMIN",
  "enabled": true,
  "createdAt": "2026-12-26T06:00:00Z"
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | number | 用户 ID |
| `username` | string | 用户名 |
| `role` | string | `USER` 或 `ADMIN` |
| `enabled` | boolean | 是否启用 |
| `createdAt` | string | 创建时间，ISO 8601 |

响应中不会返回密码或密码哈希。

### 4.2 LoginResponse

登录成功的 `data`：

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresIn": 7200,
  "expiresAt": "2026-12-26T08:00:00Z",
  "user": {}
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `token` | string | JWT 字符串 |
| `tokenType` | string | 固定为 `Bearer` |
| `expiresIn` | number | 有效秒数，默认 7200 |
| `expiresAt` | string | 过期时间，ISO 8601 |
| `user` | object | `AppUserDto` |

### 4.3 PersonDto

人物信息：

```json
{
  "id": 1,
  "name": "Alice",
  "bio": "first person",
  "createdAt": "2026-12-26T06:00:00Z"
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | number | 人物 ID |
| `name` | string | 姓名 |
| `bio` | string / null | 简介，可能为 `null` |
| `createdAt` | string | 创建时间，ISO 8601 |

### 4.4 TypeScript 类型参考

```ts
export interface Result<T> {
  code: number
  data: T
  message: string
}

export interface AppUserDto {
  id: number
  username: string
  role: 'USER' | 'ADMIN'
  enabled: boolean
  createdAt: string
}

export interface LoginResponse {
  token: string
  tokenType: 'Bearer'
  expiresIn: number
  expiresAt: string
  user: AppUserDto
}

export interface PersonDto {
  id: number
  name: string
  bio: string | null
  createdAt: string
}

export interface PersonRequest {
  name: string
  bio?: string
}

export interface LoginRequest {
  username: string
  password: string
}

export interface RegisterRequest {
  username: string
  password: string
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
  "username": "alice",
  "password": "StrongPass123!"
}
```

字段规则：

| 字段 | 必填 | 规则 |
| --- | --- | --- |
| `username` | 是 | 3–50 位，只能包含字母、数字、下划线（`A-Za-z0-9_`） |
| `password` | 是 | 8–72 个字符，UTF-8 编码后不超过 72 字节 |

规则说明：

- 注册用户默认角色为 `USER`
- 注册成功后不会返回密码或密码哈希
- 用户名首尾空格会被去除
- 同一用户名重复注册返回 `409`

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {
    "id": 2,
    "username": "alice",
    "role": "USER",
    "enabled": true,
    "createdAt": "2026-12-26T06:10:00Z"
  },
  "message": "操作成功"
}
```

用户名重复：HTTP `409`

```json
{
  "code": 409,
  "data": {},
  "message": "用户名已存在：alice"
}
```

参数不合法：HTTP `400`

```json
{
  "code": 400,
  "data": {
    "username": "username 只能包含字母、数字、下划线，长度 3-50"
  },
  "message": "请求参数校验失败"
}
```

### 5.2 登录

见“3.3 登录请求”。

- 成功：HTTP `200`，`data` 为 `LoginResponse`
- 用户名或密码错误：HTTP `401`，`message` 为 `用户名或密码错误`
- 请求参数为空或格式错误：HTTP `400`

### 5.3 当前用户

```http
GET /api/auth/me
```

权限：已登录。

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
    "username": "admin",
    "role": "ADMIN",
    "enabled": true,
    "createdAt": "2026-12-26T06:00:00Z"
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

### 5.4 查询人物列表

```http
GET /api/persons
```

权限：已登录。

查询参数：

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `keyword` | 否 | 按姓名进行不区分大小写的模糊匹配；为空或仅空格时不过滤 |

示例：

```http
GET /api/persons
GET /api/persons?keyword=ali
```

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": [
    {
      "id": 2,
      "name": "Secure Alice",
      "bio": "created by a JWT user",
      "createdAt": "2026-12-26T06:20:00Z"
    },
    {
      "id": 1,
      "name": "Bob",
      "bio": null,
      "createdAt": "2026-12-26T06:15:00Z"
    }
  ],
  "message": "操作成功"
}
```

说明：

- 按 `id` 倒序返回，最新创建的在前面
- 无数据时 `data` 为 `[]`
- 前端如果展示搜索，需要把关键词做 URL 编码

### 5.5 查询人物详情

```http
GET /api/persons/{id}
```

权限：已登录。

路径参数：

| 参数 | 类型 | 说明 |
| --- | --- | --- |
| `id` | number | 人物 ID |

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {
    "id": 1,
    "name": "Alice",
    "bio": "first person",
    "createdAt": "2026-12-26T06:00:00Z"
  },
  "message": "操作成功"
}
```

人物不存在：HTTP `404`

```json
{
  "code": 404,
  "data": {},
  "message": "未找到人物，id=1"
}
```

### 5.6 新增人物

```http
POST /api/persons
```

权限：已登录（`USER` 和 `ADMIN` 都可以调用）。

请求体：

```json
{
  "name": "Alice",
  "bio": "first person"
}
```

字段规则：

| 字段 | 必填 | 规则 |
| --- | --- | --- |
| `name` | 是 | 去除首尾空格后不能为空，最长 100 个字符 |
| `bio` | 否 | 最长 500 个字符；去除首尾空格后为空时保存为 `null` |

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {
    "id": 3,
    "name": "Alice",
    "bio": "first person",
    "createdAt": "2026-12-26T06:25:00Z"
  },
  "message": "操作成功"
}
```

参数校验失败：HTTP `400`

```json
{
  "code": 400,
  "data": {
    "name": "name 不能为空"
  },
  "message": "请求参数校验失败"
}
```

### 5.7 删除人物

```http
DELETE /api/persons/{id}
```

权限：仅 `ADMIN`。

路径参数：

| 参数 | 类型 | 说明 |
| --- | --- | --- |
| `id` | number | 人物 ID |

成功响应：HTTP `200`

```json
{
  "code": 200,
  "data": {},
  "message": "操作成功"
}
```

普通用户调用：HTTP `403`

```json
{
  "code": 403,
  "data": {},
  "message": "权限不足"
}
```

人物不存在：HTTP `404`

```json
{
  "code": 404,
  "data": {},
  "message": "未找到人物，id=1"
}
```

未登录：HTTP `401`

```json
{
  "code": 401,
  "data": {},
  "message": "未认证或令牌无效，请先登录"
}
```

## 6. 权限矩阵

| 接口 | 未登录 | USER | ADMIN |
| --- | --- | --- | --- |
| `POST /api/auth/register` | 允许 | 允许 | 允许 |
| `POST /api/auth/login` | 允许 | 允许 | 允许 |
| `GET /api/auth/me` | 401 | 允许 | 允许 |
| `GET /api/persons` | 401 | 允许 | 允许 |
| `GET /api/persons/{id}` | 401 | 允许 | 允许 |
| `POST /api/persons` | 401 | 允许 | 允许 |
| `DELETE /api/persons/{id}` | 401 | 403 | 允许 |

## 7. 错误码与错误处理

### 7.1 常见错误

| HTTP 状态 | body.code | message 示例 | 场景 |
| --- | --- | --- | --- |
| 400 | 400 | `请求参数校验失败` | `@Valid` 校验失败，`data` 为字段错误 |
| 400 | 400 | `name 不能为空` | 服务层参数校验失败 |
| 401 | 401 | `未认证或令牌无效，请先登录` | 未携带 Token、Token 无效或过期 |
| 401 | 401 | `用户名或密码错误` | 登录账号或密码错误 |
| 403 | 403 | `权限不足` | 已登录但角色权限不足 |
| 404 | 404 | `未找到人物，id=1` | 人物不存在 |
| 409 | 409 | `用户名已存在：alice` | 注册用户名冲突 |

### 7.2 前端处理建议

- `400`：展示 `message`；如果 `data` 是对象，可以按字段显示表单错误
- `401`：清除本地 Token，跳转登录页
- `403`：提示“权限不足”，不要自动退出登录
- `404`：提示资源不存在
- `409`：提示用户名已存在，让用户修改用户名
- 网络错误、跨域错误或未定义异常可能不是 `Result` 结构，应按 HTTP 状态和通用提示兜底

校验失败时：

```json
{
  "code": 400,
  "data": {
    "username": "username 只能包含字母、数字、下划线，长度 3-50",
    "password": "password 长度需为 8-72 个字符"
  },
  "message": "请求参数校验失败"
}
```

## 8. 前端实现要求

### 8.1 Token 保存

推荐使用 Pinia 保存当前状态，同时把 Token 保存到 `localStorage` 或 `sessionStorage`：

```js
// 登录成功后
localStorage.setItem('six-degrees-token', result.data.token)

// 请求前
const token = localStorage.getItem('six-degrees-token')
if (token) {
  config.headers.Authorization = `Bearer ${token}`
}
```

- `localStorage`：关闭浏览器后仍保留
- `sessionStorage`：关闭标签页后清除
- 不要把密码保存到任何存储中
- 使用 `localStorage` 时注意防范 XSS
- 退出登录时清除 Token
- 没有 Refresh Token，Token 过期后重新登录

### 8.2 登录请求不要带旧 Token

登录接口必须使用独立的公开请求客户端，不要自动附加本地保存的旧 Token。否则当旧 Token 过期或非法时，请求可能在进入登录业务前就被 JWT 过滤器返回 `401`。

### 8.3 401 统一处理

建议在 Axios 响应拦截器中统一处理：

```js
if (error.response?.status === 401) {
  localStorage.removeItem('six-degrees-token')
  window.location.href = '/login'
}
```

### 8.4 跨域

开发环境推荐：

```text
前端使用 Vite 代理 /api -> http://localhost:8080
```

生产环境推荐：

```text
Nginx 托管前端 dist，并将 /api 反向代理到后端 8080
```

当前后端没有配置 CORS。如果前端和后端部署在不同域名且不使用同源代理，需要由后端补充 CORS 配置，至少允许：

```text
GET, POST, DELETE, OPTIONS
Authorization, Content-Type
前端实际域名
```

## 9. 联调示例

### 9.1 PowerShell 登录并调用接口

```powershell
$loginBody = @{ username = "admin"; password = "Admin@123456" } | ConvertTo-Json

$login = Invoke-RestMethod -Method Post `
  -Uri "http://localhost:8080/api/auth/login" `
  -ContentType "application/json" `
  -Body $loginBody

$headers = @{ Authorization = "Bearer $($login.data.token)" }

Invoke-RestMethod -Uri "http://localhost:8080/api/auth/me" -Headers $headers
Invoke-RestMethod -Uri "http://localhost:8080/api/persons" -Headers $headers
```

### 9.2 前端 fetch 登录示例

```js
async function login(username, password) {
  const response = await fetch('/api/auth/login', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Accept': 'application/json'
    },
    body: JSON.stringify({ username, password })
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
- [ ] 使用 `admin / Admin@123456` 登录成功
- [ ] 登录响应能从 `data.token` 取到 Token
- [ ] 后续请求携带 `Authorization: Bearer <token>`
- [ ] 刷新页面后调用 `/api/auth/me` 校验登录状态
- [ ] 401 时清除 Token 并回到登录页
- [ ] 普通用户看不到删除按钮
- [ ] 普通用户直接调用删除接口返回 403
- [ ] 接口错误能够显示 `message`
- [ ] 生产环境 `/api` 有同源代理或 CORS 配置

## 11. 安全提醒

- 不要把账号密码、JWT 或后端密钥硬编码在前端代码中
- 不要将密码或 Token 输出到控制台日志
- 不要用 `v-html` 直接渲染用户输入
- 生产环境使用 HTTPS
- 当前 JWT 无状态且没有服务端注销机制，退出登录只清除前端 Token
- 如果需要更高安全性，可以和后端一起改为 HttpOnly Cookie 方案；仅靠前端 JavaScript 无法设置 HttpOnly Cookie
