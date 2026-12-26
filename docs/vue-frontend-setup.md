# Six Degrees Vue 前端创建文档

本文档说明如何为当前 Six Degrees 后端创建一个独立的 Vue 3 前端项目，并完成登录、JWT 存储、请求封装和人物列表页面。

> 本文档只提供创建指南，不会在实际创建前端项目时自动执行。前端项目建议作为独立目录、独立 Git 仓库维护。

## 1. 总体要求

- 前端框架：**Vue 3**
- 构建工具：**Vite**
- Node.js：建议 **20.19+** 或更高的 LTS 版本
- 当前本机已验证环境：Node `v24.19.0`、npm `11.17.0`
- 包管理器：使用 npm 即可，当前机器没有安装 pnpm
- 浏览器：现代浏览器（Chrome、Edge、Firefox、Safari），不支持 IE11
- 后端：Spring Boot 2.7.18 / JDK 8，继续作为纯 REST API 服务运行
- 登录认证：JWT，不使用 Session、Cookie 或服务端登录页

Vue 使用 Node.js 构建，与后端使用的 JDK 8 没有直接依赖关系，不需要为了前端修改 Java 版本。

## 2. 项目命名与位置

推荐名称：

```text
six-degrees-frontend
```

推荐放在后端目录之外：

```text
D:\SixDegress\                 后端项目
D:\six-degrees-frontend\       前端项目，独立 Git 仓库
```

不要将前端命名为 `web` 或 `six-degrees-web`，因为后端已经有 `six-degrees-web` Maven 模块，容易混淆。

## 3. 创建 Vue 项目

### 3.1 检查 Node.js 和 npm

```powershell
node --version
npm --version
```

### 3.2 创建 Vite 项目

```powershell
cd D:\
npm create vite@latest six-degrees-frontend -- --template vue
```

如果 npm 提示首次安装 `create-vite`，输入 `y` 确认。

### 3.3 安装依赖

```powershell
cd D:\six-degrees-frontend
npm install
npm install vue-router@4 pinia axios
```

安装完成后，初始可以运行：

```powershell
npm run dev
```

Vite 默认地址通常为：

```text
http://localhost:5173
```

开始接入后端前，请先确认后端服务运行在：

```text
http://localhost:8080
```

## 4. 推荐目录结构

创建完成后，建议整理为以下结构：

```text
six-degrees-frontend/
├─ src/
│  ├─ api/
│  │  ├─ http.js
│  │  ├─ auth.js
│  │  └─ person.js
│  ├─ router/
│  │  └─ index.js
│  ├─ stores/
│  │  └─ auth.js
│  ├─ views/
│  │  ├─ LoginView.vue
│  │  └─ PersonsView.vue
│  ├─ App.vue
│  ├─ main.js
│  └─ style.css
├─ .env.development
├─ .gitignore
├─ index.html
├─ package.json
└─ vite.config.js
```

可以删除 Vite 模板中不需要的 `src/components/HelloWorld.vue`、`src/assets/vue.svg` 等示例文件。

## 5. 配置 Vite 代理

### 5.1 为什么需要代理

后端当前没有配置 CORS。开发时 Vite 运行在 `5173`，后端运行在 `8080`，浏览器直接访问会被同源策略拦截。

最方便的方式是让 Vite 把 `/api` 请求代理给后端：

```text
浏览器 -> http://localhost:5173/api/... -> http://localhost:8080/api/...
```

这样浏览器始终认为请求来自同一个地址，不会触发跨域限制。

### 5.2 修改 `vite.config.js`

```js
import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
})
```

说明：

- `@` 别名指向 `src` 目录
- 前端请求统一使用相对路径 `/api/...`
- 不要把 `http://localhost:8080` 写死在前端业务代码中；生产环境一般由 Nginx 反向代理

### 5.3 创建 `.env.development`

```dotenv
VITE_API_BASE_URL=/api
```

如果后续需要访问不同域名或独立部署的后端，再通过环境变量覆盖。

## 6. 封装 API 请求

### 6.1 `src/api/http.js`

```js
import axios from 'axios'

export const TOKEN_KEY = 'six-degrees-token'

const baseURL = import.meta.env.VITE_API_BASE_URL || '/api'

function createClient(withAuth) {
  const client = axios.create({
    baseURL,
    timeout: 10000
  })

  if (withAuth) {
    client.interceptors.request.use((config) => {
      const token = localStorage.getItem(TOKEN_KEY)
      if (token) {
        config.headers = config.headers ?? {}
        config.headers.Authorization = `Bearer ${token}`
      }
      return config
    })
  }

  client.interceptors.response.use(
    (response) => {
      const result = response.data
      if (result && result.code === 200) {
        return result
      }
      return Promise.reject({
        status: response.status,
        code: result?.code ?? response.status,
        message: result?.message ?? '请求失败',
        data: result?.data ?? null
      })
    },
    (error) => {
      const response = error.response
      const result = response?.data

      if (response?.status === 401) {
        localStorage.removeItem(TOKEN_KEY)
        if (window.location.pathname !== '/login') {
          window.location.href = '/login'
        }
      }

      return Promise.reject({
        status: response?.status,
        code: result?.code ?? response?.status,
        message: result?.message ?? '无法连接服务器，请稍后重试',
        data: result?.data ?? null
      })
    }
  )

  return client
}

/** 公开接口：登录、注册，不携带旧 Token */
export const publicHttp = createClient(false)

/** 需要登录的接口：自动携带 Authorization 请求头 */
export const authHttp = createClient(true)
```

注意：

- `publicHttp` 用于 `/auth/login`、`/auth/register`
- `authHttp` 用于 `/auth/me`、`/persons`
- `publicHttp` 不携带 `Authorization`，避免旧 Token 失效时把登录请求提前拦截成 401
- 后端成功返回 `Result<T>`，拦截器直接返回 `{ code, data, message }`
- 遇到 401 时清除 Token 并回到登录页

### 6.2 `src/api/auth.js`

```js
import { publicHttp, authHttp } from './http'

export function loginRequest(data) {
  return publicHttp.post('/auth/login', data)
}

export function registerRequest(data) {
  return publicHttp.post('/auth/register', data)
}

export function getMe() {
  return authHttp.get('/auth/me')
}
```

### 6.3 `src/api/person.js`

```js
import { authHttp } from './http'

export function listPersons(keyword) {
  return authHttp.get('/persons', {
    params: keyword ? { keyword } : {}
  })
}

export function createPerson(data) {
  return authHttp.post('/persons', data)
}

export function deletePerson(id) {
  return authHttp.delete(`/persons/${id}`)
}
```

## 7. 登录状态管理

### 7.1 安装并使用 Pinia

创建项目时已经安装 Pinia。新增 `src/stores/auth.js`：

```js
import { defineStore } from 'pinia'
import { TOKEN_KEY } from '@/api/http'
import { getMe, loginRequest } from '@/api/auth'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    user: null
  }),

  getters: {
    isAuthenticated: (state) => Boolean(state.token),
    isAdmin: (state) => state.user?.role === 'ADMIN'
  },

  actions: {
    async login(credentials) {
      const result = await loginRequest(credentials)
      this.token = result.data.token
      this.user = result.data.user
      localStorage.setItem(TOKEN_KEY, this.token)
    },

    async loadMe() {
      const result = await getMe()
      this.user = result.data
    },

    logout() {
      this.token = ''
      this.user = null
      localStorage.removeItem(TOKEN_KEY)
    }
  }
})
```

### 7.2 路由配置 `src/router/index.js`

```js
import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true }
    },
    {
      path: '/',
      redirect: '/persons'
    },
    {
      path: '/persons',
      name: 'persons',
      component: () => import('@/views/PersonsView.vue')
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/'
    }
  ]
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()

  if (!auth.token) {
    return to.meta.public ? true : {
      name: 'login',
      query: { redirect: to.fullPath }
    }
  }

  if (!auth.user) {
    try {
      await auth.loadMe()
    } catch (error) {
      auth.logout()
      return { name: 'login' }
    }
  }

  if (to.name === 'login') {
    return { name: 'persons' }
  }

  return true
})

export default router
```

### 7.3 `src/main.js`

```js
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './style.css'

createApp(App)
  .use(createPinia())
  .use(router)
  .mount('#app')
```

Pinia 必须在 Router 之前安装，因为路由守卫中会使用 `useAuthStore()`。

### 7.4 `src/App.vue`

```vue
<template>
  <RouterView />
</template>

<script setup>
import { RouterView } from 'vue-router'
</script>
```

## 8. 页面示例

### 8.1 登录页面 `src/views/LoginView.vue`

```vue
<template>
  <main class="login-page">
    <form class="login-card" @submit.prevent="submit">
      <h1>Six Degrees 登录</h1>
      <p class="subtitle">使用后端账号登录</p>

      <label>
        用户名
        <input
          v-model.trim="form.username"
          name="username"
          autocomplete="username"
          maxlength="50"
          required
        />
      </label>

      <label>
        密码
        <input
          v-model="form.password"
          name="password"
          type="password"
          autocomplete="current-password"
          required
        />
      </label>

      <button type="submit" :disabled="loading">
        {{ loading ? '登录中...' : '登录' }}
      </button>

      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </form>
  </main>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const form = reactive({
  username: '',
  password: ''
})
const loading = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  loading.value = true

  try {
    await auth.login({
      username: form.username,
      password: form.password
    })

    const rawRedirect = route.query.redirect
    const redirect = typeof rawRedirect === 'string' && rawRedirect.startsWith('/')
      ? rawRedirect
      : '/persons'

    await router.replace(redirect)
  } catch (e) {
    error.value = e?.message || '登录失败，请稍后重试'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  background: linear-gradient(135deg, #eef2ff, #f8fafc);
}

.login-card {
  width: 100%;
  max-width: 380px;
  padding: 32px;
  border-radius: 20px;
  background: #fff;
  box-shadow: 0 20px 60px rgba(15, 23, 42, 0.12);
}

.login-card h1 {
  margin: 0 0 8px;
  font-size: 26px;
}

.subtitle {
  margin: 0 0 24px;
  color: #667085;
}

.login-card label {
  display: block;
  margin-top: 16px;
  font-weight: 600;
}

.login-card input {
  display: block;
  width: 100%;
  height: 42px;
  margin-top: 8px;
  padding: 0 12px;
  border: 1px solid #d0d5dd;
  border-radius: 10px;
  box-sizing: border-box;
}

.login-card button {
  width: 100%;
  height: 44px;
  margin-top: 22px;
  border: 0;
  border-radius: 10px;
  background: #4f7cff;
  color: #fff;
  font-weight: 600;
  cursor: pointer;
}

.login-card button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.error {
  margin: 14px 0 0;
  color: #d92d20;
}
</style>
```

### 8.2 人物列表页面 `src/views/PersonsView.vue`

```vue
<template>
  <main class="persons-page">
    <header class="header">
      <div>
        <h1>人物列表</h1>
        <p class="subtitle">
          当前账号：{{ auth.user?.username }}
          <span class="role">{{ roleLabel }}</span>
        </p>
      </div>
      <button type="button" class="ghost" @click="logout">退出登录</button>
    </header>

    <p v-if="error" class="error" role="alert">{{ error }}</p>

    <form class="create-form" @submit.prevent="create">
      <input
        v-model.trim="form.name"
        placeholder="姓名"
        maxlength="100"
        required
      />
      <input
        v-model.trim="form.bio"
        placeholder="简介（可选）"
        maxlength="500"
      />
      <button type="submit" :disabled="saving">
        {{ saving ? '提交中...' : '新增人物' }}
      </button>
    </form>

    <div class="toolbar">
      <span>共 {{ persons.length }} 条</span>
      <button type="button" class="ghost" :disabled="loading" @click="load">
        {{ loading ? '加载中...' : '刷新' }}
      </button>
    </div>

    <div class="table-wrap">
      <table>
        <thead>
        <tr>
          <th>ID</th>
          <th>姓名</th>
          <th>简介</th>
          <th>创建时间</th>
          <th v-if="auth.isAdmin">操作</th>
        </tr>
        </thead>
        <tbody>
        <tr v-for="person in persons" :key="person.id">
          <td>{{ person.id }}</td>
          <td>{{ person.name }}</td>
          <td>{{ person.bio || '-' }}</td>
          <td>{{ formatTime(person.createdAt) }}</td>
          <td v-if="auth.isAdmin">
            <button type="button" class="danger" @click="remove(person)">删除</button>
          </td>
        </tr>
        <tr v-if="!loading && persons.length === 0">
          <td :colspan="auth.isAdmin ? 5 : 4" class="empty">暂无人物数据</td>
        </tr>
        </tbody>
      </table>
    </div>
  </main>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { createPerson, deletePerson, listPersons } from '@/api/person'

const router = useRouter()
const auth = useAuthStore()

const persons = ref([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const form = reactive({
  name: '',
  bio: ''
})

const roleLabel = computed(() => {
  if (auth.user?.role === 'ADMIN') {
    return '管理员'
  }
  if (auth.user?.role === 'USER') {
    return '普通用户'
  }
  return auth.user?.role || '-'
})

async function load() {
  loading.value = true
  error.value = ''

  try {
    const result = await listPersons()
    persons.value = result.data
  } catch (e) {
    error.value = e?.message || '加载人物列表失败'
  } finally {
    loading.value = false
  }
}

async function create() {
  saving.value = true
  error.value = ''

  try {
    await createPerson({
      name: form.name,
      bio: form.bio
    })
    form.name = ''
    form.bio = ''
    await load()
  } catch (e) {
    error.value = e?.message || '新增人物失败'
  } finally {
    saving.value = false
  }
}

async function remove(person) {
  if (!window.confirm(`确认删除人物「${person.name}」？`)) {
    return
  }

  error.value = ''
  try {
    await deletePerson(person.id)
    await load()
  } catch (e) {
    error.value = e?.message || '删除失败'
  }
}

function logout() {
  auth.logout()
  router.replace({ name: 'login' })
}

function formatTime(value) {
  if (!value) {
    return '-'
  }
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString()
}

onMounted(load)
</script>

<style scoped>
.persons-page {
  max-width: 1000px;
  margin: 0 auto;
  padding: 32px 20px;
}

.header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 24px;
}

.header h1 {
  margin: 0 0 8px;
}

.subtitle {
  margin: 0;
  color: #667085;
}

.role {
  margin-left: 8px;
  padding: 2px 8px;
  border-radius: 999px;
  background: #eef2ff;
  color: #315be0;
  font-size: 12px;
}

.create-form {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 18px;
}

.create-form input {
  flex: 1 1 220px;
  height: 40px;
  padding: 0 12px;
  border: 1px solid #d0d5dd;
  border-radius: 8px;
}

button {
  height: 40px;
  padding: 0 16px;
  border: 0;
  border-radius: 8px;
  background: #4f7cff;
  color: #fff;
  font-weight: 600;
  cursor: pointer;
}

button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.ghost {
  background: #eef2ff;
  color: #315be0;
}

.danger {
  height: 32px;
  padding: 0 12px;
  background: #fee4e2;
  color: #b42318;
}

.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  color: #667085;
}

.table-wrap {
  overflow-x: auto;
  border: 1px solid #e4e7ec;
  border-radius: 12px;
}

table {
  width: 100%;
  border-collapse: collapse;
}

th,
td {
  padding: 12px;
  border-bottom: 1px solid #e4e7ec;
  text-align: left;
}

th {
  color: #667085;
  font-size: 13px;
  white-space: nowrap;
}

tbody tr:last-child td {
  border-bottom: 0;
}

.empty {
  padding: 28px;
  text-align: center;
  color: #667085;
}

.error {
  margin: 0 0 14px;
  color: #d92d20;
}
</style>
```

### 8.3 基础全局样式 `src/style.css`

建议替换 Vite 模板的默认内容，至少保留：

```css
* {
  box-sizing: border-box;
}

body {
  margin: 0;
  min-height: 100vh;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI",
    "PingFang SC", "Microsoft YaHei", sans-serif;
  color: #172033;
  background: #f5f7fb;
}

button,
input {
  font: inherit;
}
```

## 9. 后端接口约定

### 9.1 统一响应格式

所有接口返回：

```json
{
  "code": 200,
  "data": {},
  "message": "操作成功"
}
```

判断请求是否成功时，应同时检查：

```js
response.ok && result.code === 200
```

但本前端示例中的 Axios 拦截器已经统一处理了这两层，业务代码只需处理拦截器返回的 `result.data`。

### 9.2 接口列表

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | 公开 | 注册普通用户 |
| POST | `/api/auth/login` | 公开 | 登录并获取 JWT |
| GET | `/api/auth/me` | 已登录 | 当前用户信息 |
| GET | `/api/persons` | 已登录 | 人物列表，支持 `?keyword=` |
| GET | `/api/persons/{id}` | 已登录 | 人物详情 |
| POST | `/api/persons` | 已登录 | 新增人物 |
| DELETE | `/api/persons/{id}` | `ADMIN` | 删除人物 |

### 9.3 登录响应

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

前端从 `result.data.token` 读取 Token，后续请求使用：

```http
Authorization: Bearer <token>
```

### 9.4 常见错误码

| HTTP 状态 | body.code | 场景 |
| --- | --- | --- |
| 400 | 400 | 参数校验失败、请求参数错误 |
| 401 | 401 | 未登录、Token 失效、用户名或密码错误 |
| 403 | 403 | 权限不足，例如普通用户删除人物 |
| 404 | 404 | 人物不存在 |
| 409 | 409 | 用户名重复 |

校验失败时：

```json
{
  "code": 400,
  "data": {
    "name": "name 不能为空"
  },
  "message": "请求参数校验失败"
}
```

前端的错误处理统一在 Axios 拦截器中把 `message` 提取为 `error.message`，字段错误可从 `error.data` 读取。

### 9.5 字段规则

- 用户名：3–50 位，只能包含字母、数字、下划线
- 密码：8–72 个字符，且 UTF-8 编码后不超过 72 字节
- 人物姓名 `name`：必填，最长 100 字符
- 人物简介 `bio`：可选，最长 500 字符
- 角色：`USER` 或 `ADMIN`
- 普通用户只能查看和新增人物
- 管理员可以删除人物

## 10. 启动与验证

### 10.1 启动顺序

1. 启动后端 `SixDegreesApplication`，确认日志输出：

```text
Service URL  : http://localhost:8080
```

2. 启动前端：

```powershell
cd D:\six-degrees-frontend
npm run dev
```

3. 浏览器打开：

```text
http://localhost:5173
```

### 10.2 验证步骤

- 未登录访问 `/persons` 会自动跳转到 `/login`
- 使用后端本地管理员账号登录：

```text
用户名：admin
密码：Admin@123456
```

- 登录成功后进入人物列表页面
- 浏览器开发者工具的 Network 面板确认：
  - `POST /api/auth/login` 返回 200，响应体 `code = 200`
  - 后续请求携带 `Authorization: Bearer ...`
  - `GET /api/persons` 返回 200
- 刷新页面后仍保持登录
- 点击退出登录后回到登录页
- 使用普通用户登录时，删除按钮不显示
- 普通用户直接调用删除接口仍然返回 403

> 默认管理员账号只用于本地开发，生产环境必须使用环境变量覆盖密码。

## 11. 生产构建与部署

### 11.1 构建

```powershell
cd D:\six-degrees-frontend
npm run build
```

产物在：

```text
dist/
```

### 11.2 推荐部署方式

由 Nginx 托管 `dist`，并将 `/api` 反向代理到后端：

```nginx
server {
    listen 80;
    server_name example.com;

    root /var/www/six-degrees-frontend/dist;
    index index.html;

    location / {
        try_files $uri $uri/ /index.html;
    }

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

说明：

- `try_files` 是 Vue Router history 模式必需的，否则刷新 `/persons` 会 404
- 前后端同域，不需要后端额外配置 CORS
- Nginx 的 `/api/` 代理不带尾斜杠，才能保留 `/api` 前缀
- 生产环境应启用 HTTPS

### 11.3 前端直接跨域访问后端

如果前端和后端部署在不同域名，且不使用 Nginx 同源代理，则需要在后端增加 CORS 配置。

当前后端 `SecurityConfig` 没有 CORS 配置。需要补充时至少应允许：

- 来源：明确的前端域名，例如 `https://app.example.com`
- 方法：`GET`、`POST`、`DELETE`、`OPTIONS`
- 请求头：`Authorization`、`Content-Type`
- 预检请求 `OPTIONS` 正常通过
- 在 Spring Security 中启用 `.cors()` 并配置 `CorsConfigurationSource`

不要把来源无条件配置成 `*` 并同时允许携带 Cookie；当前项目使用 `Authorization` 请求头，不使用 Cookie。

## 12. 常见问题

### 12.1 打开 `http://localhost:8080/login` 出现 401

这是正常的。后端是纯 API 服务，没有前端登录页面，`/login` 不在公开访问规则内。登录页面由前端项目提供，后端登录接口是：

```text
POST /api/auth/login
```

### 12.2 浏览器控制台出现 CORS 错误

检查是否使用 Vite 代理。开发环境应通过：

```text
http://localhost:5173/api/...
```

访问后端，不要直接在前端代码中写：

```text
http://localhost:8080/api/...
```

### 12.3 登录接口返回 401

确认：

- 请求地址是 `POST /api/auth/login`
- `Content-Type` 是 `application/json`
- 请求体包含 `username` 和 `password`
- 用户名和密码正确
- 登录请求不要携带旧的 `Authorization` 请求头

### 12.4 其他接口返回 401

确认：

- 登录成功后保存了 `data.token`
- 请求头正确设置为 `Authorization: Bearer <token>`
- Token 未过期
- 刷新页面后 Token 仍能从存储中取到

### 12.5 删除按钮显示或接口返回 403

- 删除接口只允许 `ADMIN`
- 前端隐藏删除按钮只是界面控制，真正的权限由后端校验
- 如果普通用户调用删除接口，返回 403 和 `权限不足` 是正确的

### 12.6 刷新 `/persons` 返回 404

- 开发环境：确认 Vite dev server 正常
- 生产环境：Nginx 需要配置 `try_files $uri $uri/ /index.html`

## 13. 安全注意事项

- 当前示例把 Token 存在 `localStorage`，实现简单，但需要防范 XSS
- 不要使用 `v-html` 渲染用户输入
- 不要将密码、Token 输出到日志
- 生产环境使用 HTTPS
- 退出登录会清除前端 Token；后端是无状态 JWT，不会主动吊销已签发的 Token
- 后续如果对安全性要求更高，可以改为 HttpOnly Cookie，但这需要同步修改后端登录和鉴权逻辑
- 不要在代码中写死账号密码或 JWT 密钥

## 14. 前端 Git 管理

前端项目是独立仓库，建议至少忽略：

```gitignore
node_modules/
dist/
.env.local
.env.*.local
*.log
.vscode/
.idea/
```

初始化方式：

```powershell
cd D:\six-degrees-frontend
git init
git add .
```

确认暂存内容后再按你的流程决定是否提交。不要提交 `node_modules` 和 `dist`。
