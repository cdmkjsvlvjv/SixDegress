# Six Degrees 前端改造方案

- 适用前端：Vue 3 + Vite + Vue Router 4 + Pinia + Axios
- 接口依据：[完整接口文档](api.md)
- 当前后端能力：注册、登录、当前用户、用户资料查询与编辑、头像上传、修改登录密码
- 改造方式：在现有登录/注册/个人页基础上增量补全用户中心功能；如果前端尚未创建，本文档也可作为从零搭建的实施清单

---

## 1. 目标与范围

### 1.1 目标

完成一个可用的用户中心闭环：

1. 用户注册、登录后进入个人主页
2. 进入主页时通过 `getUserInfo` 回显当前用户的完整资料
3. 可以编辑文本资料（用户名、性别、签名）
4. 可以上传并展示头像
5. 可以修改登录密码
6. 401 / 403 / 400 等错误有统一、可理解的交互
7. 开发环境和生产环境都能正确访问接口与头像文件

### 1.2 本次改造包含

| 能力 | 对应后端接口 |
| --- | --- |
| 登录与当前登录用户恢复 | `POST /api/auth/login`、`GET /api/auth/me` |
| 注册 | `POST /api/auth/register` |
| 主页回显用户资料 | `GET /api/user-info/getUserInfo?userId={id}` |
| 编辑文本资料 | `POST /api/user-info/editUserInfo` |
| 上传头像 | `POST /api/user-info/editUserProfile` |
| 修改登录密码 | `POST /api/user-info/changeLoginPassword` |
| 头像访问 | `GET /uploads/**` |

### 1.3 不在本次范围

- 文件、交易、评论、标签等业务页面
- 管理员、角色、权限管理（所有登录用户权限相同）
- 修改 `money` 资产
- 查看其他用户资料（`getUserInfo` 只允许查询当前登录用户本人）
- 刷新 Token、服务端注销、Token 吊销
- 找回密码、验证码、邮箱/手机号绑定
- 对象存储、CDN（当前头像保存于后端本地磁盘）

---

## 2. 后端接口基线

### 2.1 接口列表

| 方法 | 路径 | 权限 | 请求格式 | 返回 |
| --- | --- | --- | --- | --- |
| POST | `/api/auth/register` | 公开 | JSON | `Result<UserLoginDto>` |
| POST | `/api/auth/login` | 公开 | JSON | `Result<LoginResponse>` |
| GET | `/api/auth/me` | 需登录 | - | `Result<UserLoginDto>` |
| GET | `/api/user-info/getUserInfo?userId={id}` | 需登录 | query `userId` | `Result<UserInfoResponse>` |
| POST | `/api/user-info/changeLoginPassword` | 需登录 | JSON | `Result<UserLoginDto>` |
| POST | `/api/user-info/editUserInfo` | 需登录 | JSON | `Result<UserInfoResponse>` |
| POST | `/api/user-info/editUserProfile` | 需登录 | multipart/form-data | `Result<UserInfoResponse>` |
| GET | `/uploads/**` | 公开 | - | 图片文件内容（非 `Result`） |

### 2.2 通用约定

- 统一响应结构：

```json
{
  "code": 200,
  "data": {},
  "message": "操作成功"
}
```

- 成功判断：HTTP 状态码为 `200` 且 `code === 200`
- 失败判断：HTTP 状态码与 `code` 一致；`data` 一般为 `{}`
- 字段校验失败：HTTP `400`，`code = 400`，`data` 为 `{ 字段名: 错误信息 }`
- 需要登录的接口统一携带：

```http
Authorization: Bearer <token>
```

- 时间字段为 ISO 8601 字符串，展示时可用 `new Date(value).toLocaleString()`
- 后端未配置 CORS，前端开发和生产都通过同源代理访问
- 完整字段说明与错误信息以 [api.md](api.md) 为准

---

## 3. 关键约束与易错点

### 3.1 两个 `userId` 必须区分

这是前端最容易接错的地方：

| 来源 | 字段 | 类型 | 含义 | 使用位置 |
| --- | --- | --- | --- | --- |
| `auth.user` | `id` | number | `tb_user_login.id` 数字主键 | `getUserInfo` 的 query `userId`；头像上传表单 `userId` |
| `auth.user` | `userId` | string | 登录账号业务标识（JWT 的 `sub`） | 修改密码请求体的 `userId` |
| `UserInfoResponse` | `userId` | number | 等于 `auth.user.id` | 仅展示/核对 |
| `UserInfoResponse` | `id` | number | `tb_user_info.id` | 仅展示 |

使用规则：

```text
getUserInfo：       params.userId  = auth.user.id（数字，例如 1）
editUserProfile：   form.userId    = auth.user.id（数字，例如 1）
changeLoginPassword：body.userId   = auth.user.userId（字符串，例如 "alice"）
editUserInfo：      不传 userId，后端从 Token 识别当前用户
```

- 所有身份字段都由前端从登录状态自动填入，不要做成可编辑输入项
- 后端会比对它们与 Token 用户是否一致，不一致返回 `403`
- 修改密码虽然复用了 `LoginRequest`，但真正用于修改的仍是 Token 中的用户

### 3.2 Token 与登录态

- 登录成功后保存 `result.data.token`
- 登录响应中的 `data.user` 是 `UserLoginDto`，只有账号信息，不包含资料字段
- 刷新页面时先调用 `GET /api/auth/me` 恢复登录状态
- 任何接口返回 `401` 时清除本地登录状态并跳转 `/login`
- 登录、注册请求不要携带旧 Token，使用独立的公开请求客户端
- 退出登录只需前端清除 Token；后端没有注销接口

### 3.3 资料加载顺序

```text
进入受保护页面
   │
   ├─ 没有 Token → 跳转 /login
   │
   └─ 有 Token
        ├─ auth.user 为空 → GET /api/auth/me 恢复 auth.user
        └─ 调用 getUserInfo(auth.user.id) 获取 UserInfoResponse
```

- 不要把 `UserInfoResponse` 当成登录接口的返回值
- 资料查询使用 `/api/auth/me` 返回的 `user.id`，不是 `user.userId`
- 首次调用 `getUserInfo` 时如果还没有资料记录，后端会自动创建默认资料并返回
- 修改资料、上传头像后，用接口返回的完整 `UserInfoResponse` 更新页面状态

### 3.4 修改密码的约束

- 请求体：`{ "userId": "登录账号", "password": "新密码" }`
- `password` 是**新密码**，不需要、也不应该提交旧密码
- 新密码：8–72 个字符，UTF-8 编码后不超过 72 字节
- `userId` 来自 `auth.user.userId`，必须与 Token 一致，否则 `403`
- 修改成功后旧密码立即不能登录，但已签发的 Token 在有效期内仍然有效
- 推荐前端在改密成功后清除本地登录态并跳转登录页，让用户用新密码重新登录

### 3.5 头像与文件访问

- 上传字段：

| 字段 | 类型 | 要求 |
| --- | --- | --- |
| `image` | File | JPEG / PNG / GIF / WEBP，单文件不超过 5MB |
| `userId` | number | `auth.user.id`，必须与 Token 用户一致 |

- 不要手动设置 multipart 的 `Content-Type`，交给浏览器/Axios 生成 `boundary`
- 返回的 `userProfile` 是相对路径，例如 `/uploads/avatars/xxx.png`
- 该路径公开可访问，可以直接作为 `<img src>`，不需要 Token
- 开发环境需要代理 `/uploads`，生产环境同样需要代理到后端
- 上传新头像不会删除旧文件；每次上传都会生成新的 UUID 文件名
- 头像存在本地磁盘，不适合直接用于多实例共享部署（属于后端后续优化）

### 3.6 `editUserInfo` 的签名语义

- 请求体只接受 `userName`、`userGender`、`userSignature`
- `userSignature` 省略或传 `null` 时会被写成 `null`，**不是保留原值**
- 编辑其他字段时，务必把当前签名一并提交，避免签名被清空
- 本接口不修改 `userProfile`、`money`、`userId`、`id`

---

## 4. 数据模型与 TypeScript 类型

```ts
export interface Result<T> {
  code: number
  data: T
  message: string
}

export interface FieldErrors {
  [field: string]: string
}

export type UserGender = 0 | 1 | 2

export const USER_GENDER_OPTIONS: Array<{ value: UserGender; label: string }> = [
  { value: 0, label: '男性' },
  { value: 1, label: '女性' },
  { value: 2, label: '神秘性别' }
]

export interface UserLoginDto {
  id: number          // 数字主键
  userId: string      // 登录账号
  deleted: number
  createTime: string
  updateTime: string
}

export interface LoginResponse {
  token: string
  tokenType: 'Bearer'
  expiresIn: number
  expiresAt: string
  user: UserLoginDto
}

export interface UserInfoRequest {
  userName: string
  userGender: UserGender
  userSignature?: string | null
}

export interface UserInfoResponse {
  id: number
  userId: number      // 数字主键，对应 auth.user.id
  userName: string
  userGender: UserGender
  userSignature: string | null
  userProfile: string | null
  money: number
  createTime: string
  updateTime: string
}

export interface ChangeLoginPasswordRequest {
  userId: string      // auth.user.userId，注意是字符串
  password: string    // 新密码
}
```

字段校验规则：

| 接口 | 字段 | 规则 |
| --- | --- | --- |
| 注册/登录 | `userId` | 非空，最多 32 个字符 |
| 注册/改密 | `password` | 非空，注册/改密为 8–72 字符，UTF-8 后 ≤72 字节 |
| 登录 | `password` | 非空，最多 72 字符 |
| 编辑资料 | `userName` | 必填，非空，最多 32 字符 |
| 编辑资料 | `userGender` | 必填，只能是 `0`、`1`、`2` |
| 编辑资料 | `userSignature` | 可选，最多 128 字符 |
| 头像上传 | `image` | 图片格式、内容校验、≤5MB |
| 头像上传 | `userId` | 必填，数字主键 |
| 查询资料 | `userId` | 必填，数字主键 |

---

## 5. 目标前端结构

以下以常规 Vue 3 + Vite 工程为例，实际目录可按项目现状调整：

```text
src/
├─ api/
│  ├─ http.js                # publicHttp / authHttp 拦截器
│  ├─ auth.js                # 登录、注册、/auth/me
│  └─ userInfo.js            # 资料、头像、改密
├─ stores/
│  └─ auth.js                # token、user、profile 与相关 actions
├─ types/
│  └─ userInfo.ts            # 上述类型与性别选项
├─ utils/
│  └─ file.js                # 头像地址解析、文件校验
├─ views/
│  ├─ LoginView.vue          # 已有则保持
│  ├─ RegisterView.vue       # 已有则保持
│  └─ ProfileView.vue        # 主要改造页面
├─ components/
│  ├─ ChangePasswordDialog.vue
│  └─ EditUserInfoDialog.vue
└─ router/
   └─ index.js               # 路由守卫
```

文件改造清单：

| 文件 | 动作 | 说明 |
| --- | --- | --- |
| `src/api/http.js` | 检查/沿用 | 保持 `publicHttp` / `authHttp` 分离；401 清理登录态 |
| `src/api/userInfo.js` | 新增 | 四个用户信息接口封装 |
| `src/types/userInfo.ts` | 新增 | 类型、性别选项 |
| `src/stores/auth.js` | 修改 | 增加 `profile`、`loadProfile`、`saveUserInfo`、`uploadProfile` |
| `src/views/ProfileView.vue` | 重点改造 | 主页回显、编辑资料、头像、改密、退出入口 |
| `src/components/EditUserInfoDialog.vue` | 新增（可选） | 编辑类型、性别、签名表单 |
| `src/components/ChangePasswordDialog.vue` | 新增（可选） | 新密码 + 确认密码表单 |
| `vite.config.js` | 修改 | 代理 `/api` 和 `/uploads` |
| `router/index.js` | 检查 | 公开路由与受保护路由分离 |

> 如果当前页面已经存在：保留登录、注册、退出流程，只增量接入用户资料相关能力，并删除任何旧的 `username`、`role`、`isAdmin`、`/api/persons` 等遗留逻辑。

---

## 6. 状态管理与数据流

### 6.1 Pinia 状态设计

建议在 `auth` store 中维护：

```js
state: () => ({
  token: localStorage.getItem(TOKEN_KEY) || '',
  user: null,       // UserLoginDto
  profile: null     // UserInfoResponse，来自 getUserInfo / 编辑 / 上传接口
})
```

不建议把 `profile` 持久化到 `localStorage`，避免资料过期和切换账号后残留；刷新后通过接口重新获取。

```js
import {
  getUserInfo,
  editUserInfo,
  editUserProfile
} from '@/api/userInfo'

actions: {
  setProfile(userInfo) {
    this.profile = userInfo
    return userInfo
  },

  async loadProfile() {
    if (!this.user) {
      await this.loadMe()
    }
    const { data } = await getUserInfo(this.user.id)
    return this.setProfile(data)
  },

  async saveUserInfo(payload) {
    const { data } = await editUserInfo(payload)
    return this.setProfile(data)
  },

  async uploadProfile(image) {
    const { data } = await editUserProfile({
      image,
      userId: this.user.id
    })
    return this.setProfile(data)
  }
}
```

登录和退出时的处理：

```js
login(credentials) {
  // 调用登录接口后
  this.token = result.data.token
  this.user = result.data.user
  this.profile = null
  localStorage.setItem(TOKEN_KEY, this.token)
}

logout() {
  this.token = ''
  this.user = null
  this.profile = null
  localStorage.removeItem(TOKEN_KEY)
}
```

### 6.2 页面加载时序

```text
页面刷新
  │
  ▼
路由守卫：无 Token → /login
  │ 有 Token 且 user 为空
  ▼
GET /api/auth/me → auth.user
  │
  ▼
ProfileView onMounted → auth.loadProfile()
  │
  ▼
GET /api/user-info/getUserInfo?userId={auth.user.id}
  │
  ├─ 200 → auth.profile = data → 渲染主页
  ├─ 401 → 拦截器清理登录态并跳转 /login
  └─ 403/其他 → 展示错误并提供重试
```

### 6.3 写操作后的状态更新

```text
编辑资料：editUserInfo → 响应 data → auth.profile = data → 表单/卡片刷新
上传头像：editUserProfile → 响应 data → auth.profile = data → 头像刷新
修改密码：changeLoginPassword → 200 → logout() → /login
```

所有写操作都应直接使用后端返回的完整 `UserInfoResponse` 更新状态，不要只改本地某一个字段。

---

## 7. 模块改造设计

### 7.1 请求层：`src/api/http.js`

现有约定应保持：

- `publicHttp`：用于注册、登录，不携带 Token
- `authHttp`：用于其他业务接口，自动附加 `Authorization: Bearer <token>`
- 响应拦截器统一判断 `code === 200` 并抛出带 `status`、`code`、`message`、`data` 的错误对象
- `401` 时清除 Token 并跳转 `/login`
- 注意避免在 `/login` 页面重复跳转

补充建议：

- 不要手动为 FormData 配置 `Content-Type`
- 对非 `Result` 结构（代理错误、网络错误、Spring 默认错误页）按 HTTP 状态兜底
- 错误对象保留 `data`，用于映射字段校验错误

### 7.2 API 层：`src/api/userInfo.js`

```js
import { authHttp } from './http'

export function getUserInfo(userId) {
  return authHttp.get('/user-info/getUserInfo', { params: { userId } })
}

export function editUserInfo(data) {
  return authHttp.post('/user-info/editUserInfo', data)
}

export function editUserProfile({ image, userId }) {
  const form = new FormData()
  form.append('image', image)
  form.append('userId', String(userId))
  return authHttp.post('/user-info/editUserProfile', form)
}

export function changeLoginPassword(data) {
  return authHttp.post('/user-info/changeLoginPassword', data)
}
```

- `authHttp.baseURL` 已经是 `/api`，路径不要重复写 `/api`
- `getUserInfo` 使用 `params` 传 query，`userId` 保持数字类型
- `changeLoginPassword` 的 `data` 由调用方组装：`{ userId: auth.user.userId, password: 新密码 }`

### 7.3 路由与守卫

建议路由：

```text
/login      → LoginView       公开
/register   → RegisterView    公开
/profile    → ProfileView     需要登录（默认主页）
/           → 重定向 /profile
*           → 重定向 /
```

- 修改密码建议做成主页内弹窗/抽屉，不强制单独路由；若做独立页面，则同样需要登录
- 路由守卫只负责恢复 `auth.user`（`/api/auth/me`），不要同时加载资料，避免重复请求和守卫逻辑过重
- 进入 `ProfileView` 后由页面负责调用 `loadProfile()`
- 已登录访问 `/login`、`/register` 时重定向 `/profile`
- `redirect` 只允许站内路径

### 7.4 个人主页：`ProfileView.vue`

页面结构建议：

```text
顶部：头像（可点击更换） / 用户名 / 签名 / 性别标签
信息区：用户ID（auth.user.userId）、资料ID、资产（只读）、创建时间、更新时间
操作区：编辑资料 / 更换头像 / 修改密码 / 退出登录
```

回显字段与展示映射：

| 数据 | 来源 | 展示建议 |
| --- | --- | --- |
| 登录账号 | `auth.user.userId` | 普通文本 |
| 用户名 | `profile.userName` | 标题 |
| 性别 | `profile.userGender`（0/1/2） | 用 `USER_GENDER_OPTIONS` 映射为男性/女性/神秘性别 |
| 签名 | `profile.userSignature` | 为空时展示占位文案 |
| 头像 | `profile.userProfile` | 为空时展示默认头像，地址经 `resolveFileUrl` 处理 |
| 资产 | `profile.money` | 只读展示，可用 `Number(money).toFixed(2)` |
| 创建/更新时间 | `profile.createTime` / `updateTime` | 格式化为本地时间 |

加载状态要求：

- 首次进入显示 loading/skeleton，不先闪烁空表单
- `getUserInfo` 失败时显示错误信息和“重试”按钮
- 401 交给全局拦截器
- 403 通常是身份字段用错或登录态过期，提示后刷新登录状态
- 在资料未加载完成前，禁用编辑、上传等写操作

### 7.5 编辑资料

表单字段：

- 用户名：`userName`，必填，`maxlength="32"`
- 性别：`userGender`，下拉选择 0/1/2
- 签名：`userSignature`，`maxlength="128"`，可为空

要点：

- 表单初始值来自 `auth.profile`；若 `profile` 为空，先 `loadProfile()` 再打开弹窗
- 提交时**始终携带当前签名**，否则签名会被清空为 `null`
- 提交成功后把返回的 `UserInfoResponse` 写回 `auth.profile`
- `400` 字段错误映射到对应输入框，例如：

```js
try {
  await auth.saveUserInfo(form)
  // 成功提示
} catch (error) {
  if (error.status === 400 && error.data) {
    // error.data: { userName: 'userName 不能为空', ... }
  } else {
    // 展示 error.message
  }
}
```

- 提交期间禁用保存按钮，防止重复提交
- 对 `userName` 做 `trim` 后校验非空

### 7.6 头像上传

前端预检：

```js
const ALLOWED_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']
const MAX_IMAGE_SIZE = 5 * 1024 * 1024

function validateImage(file) {
  if (!file) return '请选择图片文件'
  if (!ALLOWED_IMAGE_TYPES.includes(file.type)) {
    return '仅支持 JPEG、PNG、GIF、WEBP 格式的图片'
  }
  if (file.size > MAX_IMAGE_SIZE) {
    return '图片不能超过 5MB'
  }
  return ''
}
```

上传流程：

1. 隐藏 `<input type="file" accept="image/jpeg,image/png,image/gif,image/webp">`
2. 选择文件后先执行 `validateImage`
3. 调用 `auth.uploadProfile(file)`（内部使用 `auth.user.id`）
4. 成功后用返回的 `userProfile` 更新头像展示
5. 错误按 `400 / 403 / 401` 分别处理
6. 上传期间使用 loading 态，禁止重复点击

头像地址解析建议：

```js
const fileBaseUrl = import.meta.env.VITE_FILE_BASE_URL || ''

export function resolveFileUrl(url) {
  if (!url) return ''
  if (/^https?:\/\//i.test(url)) return url
  return `${fileBaseUrl}${url}`
}
```

### 7.7 修改密码

建议做成弹窗，字段：

- 新密码（`type="password"`，`autocomplete="new-password"`）
- 确认新密码

校验规则：

```js
function validatePassword(password) {
  if (!password) return '请输入新密码'
  if (password.length < 8 || password.length > 72) {
    return '密码长度需为 8–72 个字符'
  }
  if (new TextEncoder().encode(password).length > 72) {
    return '密码 UTF-8 编码后不能超过 72 字节'
  }
  return ''
}
```

提交逻辑：

```js
await changeLoginPassword({
  userId: auth.user.userId, // 字符串登录账号，不是 auth.user.id
  password: form.password
})

auth.logout()
await router.replace('/login')
```

注意：

- 不需要旧密码输入框
- 两次密码不一致只在前端校验
- 修改成功后清除本地 Token 和 `profile`，跳转登录页
- 旧 Token 在过期前仍可能有效，这是后端已知限制；前端主动重新登录是推荐做法

### 7.8 退出登录

- 清除 `token`、`user`、`profile`
- 清除本地 Token 存储
- 跳转 `/login`
- 不调用后端接口（当前没有注销接口）

### 7.9 代理与部署

开发环境 `vite.config.js`：

```js
server: {
  proxy: {
    '/api': {
      target: 'http://localhost:8080',
      changeOrigin: true
    },
    '/uploads': {
      target: 'http://localhost:8080',
      changeOrigin: true
    }
  }
}
```

生产环境 Nginx（同源部署推荐）：

```nginx
location /api/ {
    proxy_pass http://127.0.0.1:8080;
}

location /uploads/ {
    proxy_pass http://127.0.0.1:8080;
}
```

可选环境变量：

```dotenv
VITE_API_BASE_URL=/api
VITE_FILE_BASE_URL=
```

- 默认情况下图片使用相对路径 `/uploads/...`，依赖同源代理
- 如果图片由单独域名提供，可把 `VITE_FILE_BASE_URL` 设为后端域名
- 后端没有配置 CORS，不要用浏览器跨域直连方式绕过代理

---

## 8. 错误与交互规范

| 场景 | HTTP/code | 前端处理 |
| --- | --- | --- |
| 字段校验失败 | 400 | 展示字段错误映射，聚焦第一个错误字段 |
| 业务校验失败（密码过短、图片格式等） | 400 | 展示 `message`，不覆盖表单内容 |
| 未登录 / Token 无效或过期 | 401 | 清除登录态并跳转 `/login` |
| 身份不一致（userId 与 Token 不符） | 403 | 提示只能操作本人数据，检查身份字段来源 |
| 注册账号重复 | 409 | 提示更换登录账号 |
| 网络、代理、非 `Result` 异常 | 无固定结构 | 展示通用错误，提供重试 |

交互建议：

- 所有写操作使用 loading 状态并禁用提交按钮
- 成功使用轻提示（toast/message）提示“保存成功”“头像已更新”等
- 失败不要把 `message` 当作程序判断条件，应按 HTTP 状态与 `code` 分支
- 不要把异常堆栈、Token 或密码输出到控制台
- 上传失败保留已选文件，允许用户重新提交

---

## 9. 实施步骤与里程碑

| 阶段 | 内容 | 产出 | 验收标准 |
| --- | --- | --- | --- |
| 1 | 接口层与类型 | `userInfo.js`、类型定义 | 四个接口函数可调用，参数类型正确 |
| 2 | 代理与请求层 | Vite `/api`、`/uploads` 代理；`authHttp` 检查 | 页面能访问接口与头像，401 可跳转登录 |
| 3 | 登录态恢复 | `loadMe`、路由守卫、`auth.user` | 刷新后仍保持登录 |
| 4 | 主页回显 | `loadProfile`、ProfileView | 进入主页展示 `UserInfoResponse` 全量字段 |
| 5 | 编辑资料 | 编辑弹窗/表单 | 保存后主页更新，签名不被意外清空 |
| 6 | 头像上传 | 文件选择、校验、上传、展示 | 支持格式/大小校验，上传后头像立即可见 |
| 7 | 修改密码 | 改密弹窗、成功后重新登录 | 新密码可登录，旧密码不可登录 |
| 8 | 细节与测试 | 错误处理、loading、验收用例 | 验收清单全部通过 |

依赖关系：阶段 1–3 是所有后续页面的基础；阶段 4 完成后才能可靠进行 5–7。

---

## 10. 测试方案

### 10.1 单元测试建议

- 密码校验函数：空、7 位、8 位、72 位、73 位、多字节字符
- 图片校验函数：类型、大小边界（5MB）
- `resolveFileUrl`：空值、相对路径、绝对路径
- Pinia actions：用 mock 的 API 验证 `loadProfile`、`saveUserInfo`、`uploadProfile` 的状态更新和错误透传

### 10.2 联调场景

| 场景 | 步骤 | 预期 |
| --- | --- | --- |
| 未登录访问主页 | 直接访问 `/profile` | 跳转 `/login` |
| 登录后进入主页 | 登录 → 进入 `/profile` | 调用 `getUserInfo(auth.user.id)` 并展示资料 |
| 刷新主页 | 刷新页面 | 先 `/api/auth/me`，再 `getUserInfo`，资料正常回显 |
| 首次无资料记录 | 新注册用户直接进入主页 | 后端创建默认资料，页面正常展示 |
| 编辑资料成功 | 修改用户名/性别/签名并保存 | 返回 200，页面状态同步更新 |
| 编辑资料校验失败 | 清空用户名或传非法性别 | 返回 400，字段错误显示在对应输入框 |
| 编辑资料保留签名 | 只改用户名，未修改签名 | 签名保持原值（提交时带上原签名） |
| 上传合法头像 | 选择 PNG/JPEG 并上传 | 返回 `/uploads/...`，页面头像刷新 |
| 上传非法文件 | 选择文本文件或伪造图片 | 返回 400，展示图片格式错误 |
| 上传超大图片 | 选择超过 5MB 图片 | 返回 400，展示大小限制提示 |
| 头像身份不一致 | 传入他人数字 userId | 返回 403，不修改数据 |
| 修改密码成功 | 输入两次一致的新密码 | 返回 200，跳转登录页 |
| 修改密码身份不一致 | 提交错误字符串 userId | 返回 403 |
| 改密后登录 | 旧密码登录 / 新密码登录 | 旧密码 401，新密码 200 |
| Token 过期 | 使用过期 Token 请求资料 | 返回 401，清理登录态并跳转登录页 |

---

## 11. 验收清单

- [ ] 登录、注册、退出登录流程正常
- [ ] 刷新页面后能恢复登录状态和主页资料
- [ ] `getUserInfo` 使用 `auth.user.id`（数字），不使用字符串账号
- [ ] 主页能展示头像、用户名、性别、签名、资产、时间等字段
- [ ] 编辑资料只提交 `userName`、`userGender`、`userSignature`
- [ ] 编辑资料时签名不会被意外清空
- [ ] 头像上传使用 `image` + 数字 `userId` 两个表单字段
- [ ] 头像上传有格式与 5MB 大小预检
- [ ] 头像相对路径能通过 `/uploads` 代理正常显示
- [ ] 修改密码使用 `auth.user.userId`（字符串）作为 `userId`
- [ ] 修改密码只需要新密码和确认密码
- [ ] 改密成功后清除本地登录态并跳转登录页
- [ ] 400 字段错误能映射到表单
- [ ] 401 能清理登录态并跳转 `/login`
- [ ] 403 有明确的“只能操作本人数据”提示
- [ ] 刷新页面不会重复触发资料请求或出现闪烁空状态
- [ ] 切换账号后不会残留上一个账号的 `profile`
- [ ] 生产环境 `/api` 和 `/uploads` 都有代理配置

---

## 12. 已知限制与风险

| 限制 | 影响 | 建议 |
| --- | --- | --- |
| `getUserInfo` 资料不存在时会自动创建 | GET 请求可能写入默认资料 | 前端按成功处理即可，不要假设资料一定已存在 |
| 修改密码不校验旧密码 | 持有有效 Token 即可改密 | 后续如需提高安全性，由后端增加旧密码校验 |
| 改密后 JWT 仍有效 | 旧 Token 在过期前仍可使用 | 前端改密后主动退出并重新登录 |
| 头像存本地磁盘且不删旧文件 | 磁盘会累积历史文件 | 后端后续增加清理或对象存储 |
| `/uploads/**` 公开访问 | 拿到链接的人都能查看头像 | 不要上传敏感图片 |
| 只允许查询本人资料 | 无法做他人主页 | 后续如需要，由后端新增公开资料接口 |
| 无 CORS 配置 | 不能跨域直连 | 使用 Vite 代理和 Nginx 同源代理 |
| 无状态 JWT、无注销接口 | 服务端无法主动让 Token 失效 | 退出登录只清前端状态 |
| 未定义的 404/405/500 等错误可能不是 `Result` 结构 | 统一错误处理可能有缺口 | 按 HTTP 状态兜底并展示通用提示 |

---

## 13. 交付物清单

- [ ] `src/api/userInfo.js`（四个接口封装）
- [ ] `src/types/userInfo.ts`（类型与性别枚举）
- [ ] `src/stores/auth.js`（`profile` 状态与 actions）
- [ ] `src/views/ProfileView.vue`（主页回显、编辑、上传、改密入口）
- [ ] 编辑资料弹窗组件
- [ ] 修改密码弹窗组件
- [ ] `vite.config.js` 代理 `/api` 与 `/uploads`
- [ ] 生产环境 Nginx 配置说明
- [ ] 单元测试与联调验收记录

接口字段、请求示例、响应示例和错误文案的最终依据统一为 [api.md](api.md)。
