# Six Degrees Vue 前端创建文档

本文档说明如何为当前 Six Degrees 后端创建独立的 Vue 3 前端项目，并完成用户注册、登录、JWT 保存和当前用户页面。

当前后端只提供以下三个接口：

- `POST /api/auth/register`
- `POST /api/auth/login`
- `GET /api/auth/me`

完整的字段和错误说明见 [前端接口文档](frontend-api.md)。

> 本文档只提供创建指南，不会自动创建前端项目。前端项目建议作为独立目录、独立 Git 仓库维护。

## 1. 总体要求

- 前端框架：Vue 3
- 构建工具：Vite
- Node.js：建议 20.19+ 或更高 LTS 版本
- 本机已验证环境：Node `v24.19.0`、npm `11.17.0`
- 包管理器：使用 npm；当前机器没有安装 pnpm
- 浏览器：现代浏览器，不支持 IE11
- 后端：Spring Boot 2.7.18 / JDK 8
- 认证：JWT，不使用 Session 或 Cookie
- 当前没有管理员角色，所有登录用户权限相同
- 当前没有默认账号，首次使用前需要先注册

Vue 使用 Node.js 构建，与后端 JDK 8 没有直接依赖关系。

## 2. 项目命名与位置

推荐项目名：

```text
six-degrees-frontend
```

推荐放在后端目录之外：

```text
D:\SixDegress\                 后端项目
D:\six-degrees-frontend\       前端项目，独立 Git 仓库
```

不要命名为 `web` 或 `six-degrees-web`，避免与后端 `six-degrees-web` Maven 模块混淆。

## 3. 创建项目

### 3.1 检查环境

```powershell
node --version
npm --version
```

### 3.2 创建 Vite 项目

```powershell
cd D:\
npm create vite@latest six-degrees-frontend -- --template vue
```

如果提示安装 `create-vite`，输入 `y` 确认。

### 3.3 安装依赖

```powershell
cd D:\six-degrees-frontend
npm install
npm install vue-router@4 pinia axios
```

## 4. 推荐目录结构

```text
six-degrees-frontend/
├─ src/
│  ├─ api/
│  │  ├─ http.js
│  │  └─ auth.js
│  ├─ router/
│  │  └─ index.js
│  ├─ stores/
│  │  └─ auth.js
│  ├─ views/
│  │  ├─ LoginView.vue
│  │  ├─ RegisterView.vue
│  │  └─ ProfileView.vue
│  ├─ App.vue
│  ├─ main.js
│  └─ style.css
├─ .env.development
├─ .gitignore
├─ index.html
├─ package.json
└─ vite.config.js
```

可以删除 Vite 模板中的 `src/components/HelloWorld.vue`、`src/assets/vue.svg` 等示例文件。

## 5. 配置 Vite

```js
// vite.config.js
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

`.env.development`：

```dotenv
VITE_API_BASE_URL=/api
```

后端当前没有配置 CORS。开发环境通过 Vite 代理访问后端，避免跨域问题；生产环境建议由 Nginx 同源代理 `/api`。

## 6. API 请求封装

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

/** 注册、登录使用，不携带旧 Token */
export const publicHttp = createClient(false)

/** 需要登录的接口使用，自动携带 Authorization */
export const authHttp = createClient(true)
```

注意：

- 注册和登录使用 `publicHttp`
- `/auth/me` 使用 `authHttp`
- 不要给登录请求附加已过期的旧 Token
- 401 时清除本地 Token 并回到登录页

### 6.2 `src/api/auth.js`

```js
import { publicHttp, authHttp } from './http'

export function registerRequest(data) {
  return publicHttp.post('/auth/register', data)
}

export function loginRequest(data) {
  return publicHttp.post('/auth/login', data)
}

export function getMe() {
  return authHttp.get('/auth/me')
}
```

## 7. 登录状态管理

### 7.1 `src/stores/auth.js`

```js
import { defineStore } from 'pinia'
import { TOKEN_KEY } from '@/api/http'
import { getMe, loginRequest, registerRequest } from '@/api/auth'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    user: null
  }),

  getters: {
    isAuthenticated: (state) => Boolean(state.token)
  },

  actions: {
    async register(credentials) {
      const result = await registerRequest(credentials)
      return result.data
    },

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

用户对象包含 `id`、`userId`、`deleted`、`createTime`、`updateTime`，不包含密码，也没有 `role` 字段。

### 7.2 `src/router/index.js`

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
      path: '/register',
      name: 'register',
      component: () => import('@/views/RegisterView.vue'),
      meta: { public: true }
    },
    {
      path: '/',
      redirect: '/profile'
    },
    {
      path: '/profile',
      name: 'profile',
      component: () => import('@/views/ProfileView.vue')
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/'
    }
  ]
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  const isPublic = to.meta.public === true

  if (!auth.token) {
    return isPublic ? true : {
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

  if (isPublic) {
    return { name: 'profile' }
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

Pinia 要在 Router 之前安装，因为路由守卫中会使用 `useAuthStore()`。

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
  <main class="auth-page">
    <form class="auth-card" @submit.prevent="submit">
      <h1>Six Degrees 登录</h1>
      <p class="subtitle">使用注册的用户 ID 和密码登录</p>

      <label>
        用户 ID
        <input
          v-model.trim="form.userId"
          name="userId"
          autocomplete="username"
          maxlength="32"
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
      <p class="switch">
        没有账号？<RouterLink to="/register">去注册</RouterLink>
      </p>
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
  userId: '',
  password: ''
})
const loading = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  loading.value = true

  try {
    await auth.login({
      userId: form.userId,
      password: form.password
    })

    const rawRedirect = route.query.redirect
    const redirect = typeof rawRedirect === 'string' && rawRedirect.startsWith('/')
      ? rawRedirect
      : '/profile'

    await router.replace(redirect)
  } catch (e) {
    error.value = e?.message || '登录失败，请稍后重试'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  background: #f5f7fb;
}

.auth-card {
  width: 100%;
  max-width: 380px;
  padding: 32px;
  border-radius: 20px;
  background: #fff;
  box-shadow: 0 20px 60px rgba(15, 23, 42, 0.12);
}

.auth-card h1 {
  margin: 0 0 8px;
  font-size: 26px;
}

.subtitle {
  margin: 0 0 24px;
  color: #667085;
}

.auth-card label {
  display: block;
  margin-top: 16px;
  font-weight: 600;
}

.auth-card input {
  display: block;
  width: 100%;
  height: 42px;
  margin-top: 8px;
  padding: 0 12px;
  border: 1px solid #d0d5dd;
  border-radius: 10px;
  box-sizing: border-box;
}

.auth-card button {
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

.auth-card button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.error {
  margin: 14px 0 0;
  color: #d92d20;
}

.switch {
  margin: 16px 0 0;
  font-size: 14px;
  color: #667085;
}
</style>
```

### 8.2 注册页面 `src/views/RegisterView.vue`

```vue
<template>
  <main class="auth-page">
    <form class="auth-card" @submit.prevent="submit">
      <h1>注册</h1>
      <p class="subtitle">用户 ID 注册后不可重复使用</p>

      <label>
        用户 ID
        <input
          v-model.trim="form.userId"
          name="userId"
          autocomplete="username"
          maxlength="32"
          required
        />
      </label>

      <label>
        密码
        <input
          v-model="form.password"
          name="password"
          type="password"
          autocomplete="new-password"
          minlength="8"
          maxlength="72"
          required
        />
      </label>

      <label>
        确认密码
        <input
          v-model="form.confirmPassword"
          name="confirmPassword"
          type="password"
          autocomplete="new-password"
          minlength="8"
          maxlength="72"
          required
        />
      </label>

      <button type="submit" :disabled="loading">
        {{ loading ? '提交中...' : '注册并登录' }}
      </button>

      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p class="switch">
        已有账号？<RouterLink to="/login">去登录</RouterLink>
      </p>
    </form>
  </main>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()

const form = reactive({
  userId: '',
  password: '',
  confirmPassword: ''
})
const loading = ref(false)
const error = ref('')

async function submit() {
  error.value = ''

  if (form.password !== form.confirmPassword) {
    error.value = '两次输入的密码不一致'
    return
  }

  loading.value = true
  try {
    await auth.register({
      userId: form.userId,
      password: form.password
    })
    await auth.login({
      userId: form.userId,
      password: form.password
    })
    await router.replace('/profile')
  } catch (e) {
    error.value = e?.message || '注册失败，请稍后重试'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  background: #f5f7fb;
}

.auth-card {
  width: 100%;
  max-width: 380px;
  padding: 32px;
  border-radius: 20px;
  background: #fff;
  box-shadow: 0 20px 60px rgba(15, 23, 42, 0.12);
}

.auth-card h1 {
  margin: 0 0 8px;
  font-size: 26px;
}

.subtitle {
  margin: 0 0 24px;
  color: #667085;
}

.auth-card label {
  display: block;
  margin-top: 16px;
  font-weight: 600;
}

.auth-card input {
  display: block;
  width: 100%;
  height: 42px;
  margin-top: 8px;
  padding: 0 12px;
  border: 1px solid #d0d5dd;
  border-radius: 10px;
  box-sizing: border-box;
}

.auth-card button {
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

.auth-card button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.error {
  margin: 14px 0 0;
  color: #d92d20;
}

.switch {
  margin: 16px 0 0;
  font-size: 14px;
  color: #667085;
}
</style>
```

### 8.3 当前用户页面 `src/views/ProfileView.vue`

```vue
<template>
  <main class="profile-page">
    <header class="header">
      <h1>Six Degrees</h1>
      <button type="button" class="ghost" @click="logout">退出登录</button>
    </header>

    <section v-if="auth.user" class="card">
      <h2>当前用户</h2>
      <dl>
        <template v-for="item in userItems" :key="item.label">
          <dt>{{ item.label }}</dt>
          <dd>{{ item.value }}</dd>
        </template>
      </dl>
    </section>

    <p v-else class="hint">正在加载用户信息...</p>
  </main>
</template>

<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()

const userItems = computed(() => {
  const user = auth.user
  if (!user) {
    return []
  }
  return [
    { label: '数据库 ID', value: user.id },
    { label: '用户 ID', value: user.userId },
    { label: '删除标记', value: user.deleted === 1 ? '未删除' : '已删除' },
    { label: '创建时间', value: formatTime(user.createTime) },
    { label: '更新时间', value: formatTime(user.updateTime) }
  ]
})

function formatTime(value) {
  if (!value) {
    return '-'
  }
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString()
}

function logout() {
  auth.logout()
  router.replace({ name: 'login' })
}
</script>

<style scoped>
.profile-page {
  max-width: 720px;
  margin: 0 auto;
  padding: 32px 20px;
}

.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 24px;
}

.header h1 {
  margin: 0;
}

.ghost {
  height: 38px;
  padding: 0 16px;
  border: 0;
  border-radius: 8px;
  background: #eef2ff;
  color: #315be0;
  font-weight: 600;
  cursor: pointer;
}

.card {
  padding: 24px;
  border-radius: 16px;
  border: 1px solid #e4e7ec;
  background: #fff;
}

.card h2 {
  margin: 0 0 18px;
}

dl {
  display: grid;
  grid-template-columns: 120px 1fr;
  gap: 12px 16px;
  margin: 0;
}

dt {
  color: #667085;
}

dd {
  margin: 0;
}

.hint {
  color: #667085;
}
</style>
```

### 8.4 全局样式 `src/style.css`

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

完整请求、响应和错误码见 [frontend-api.md](frontend-api.md)。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | 公开 | 注册用户，提交 `userId` 和 `password` |
| POST | `/api/auth/login` | 公开 | 登录并获取 JWT |
| GET | `/api/auth/me` | 已登录 | 当前登录用户 |

统一响应格式：

```json
{
  "code": 200,
  "data": {},
  "message": "操作成功"
}
```

登录响应中的 `data`：

```json
{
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
}
```

字段规则：

- `userId`：必填，最多 32 个字符
- `password`：8–72 个字符，UTF-8 编码后不超过 72 字节
- 重复注册：HTTP `409`
- 登录失败或 Token 无效：HTTP `401`
- 参数校验失败：HTTP `400`

## 10. 启动与验证

1. 启动后端，确认 MySQL 已运行并输出：

```text
Service URL  : http://localhost:8080
```

2. 启动前端：

```powershell
cd D:\six-degrees-frontend
npm run dev
```

3. 访问：

```text
http://localhost:5173
```

4. 验证流程：

- 没有账号时进入 `/register` 注册
- 注册成功后自动登录并进入 `/profile`
- 刷新页面后仍保持登录
- 退出登录后回到登录页
- 再次登录成功
- 未登录直接访问 `/profile` 会跳转到 `/login`
- 使用错误密码登录返回 `401`
- 使用重复 `userId` 注册返回 `409`

## 11. 生产构建与部署

```powershell
cd D:\six-degrees-frontend
npm run build
```

构建产物在 `dist/`。

Nginx 推荐配置：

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

- `try_files` 是 Vue Router history 模式必需的
- 前后端同域，不需要额外配置 CORS
- `/api/` 代理不带尾斜杠，才能保留 `/api` 前缀
- 生产环境启用 HTTPS

如果前端直接跨域访问后端，需要在后端补充 CORS 配置，至少允许：

- 明确的前端域名
- `GET`、`POST`、`OPTIONS`
- `Authorization`、`Content-Type`
- 预检请求 `OPTIONS`

当前后端 `SecurityConfig` 没有 CORS 配置。

## 12. 常见问题

### 12.1 没有默认账号，登录返回 401

项目不再自动创建管理员账号，请先调用注册接口注册账号，再登录。

### 12.2 登录接口返回 401

确认：

- 请求是 `POST /api/auth/login`
- 请求头为 `Content-Type: application/json`
- 请求体字段是 `userId` 和 `password`
- 账号已经注册且未被逻辑删除（`deleted = 1`）
- 密码正确
- 登录请求没有携带旧的 `Authorization` 请求头

### 12.3 浏览器出现 CORS 错误

开发环境通过 Vite 代理访问：

```text
http://localhost:5173/api/...
```

不要在前端代码中写死：

```text
http://localhost:8080/api/...
```

### 12.4 刷新页面后登录状态丢失

确认登录成功后已保存：

```js
localStorage.setItem('six-degrees-token', result.data.token)
```

并在请求拦截器中设置了 `Authorization` 请求头。

### 12.5 刷新 `/profile` 出现 404

- 开发环境：确认 Vite dev server 正在运行
- 生产环境：Nginx 配置 `try_files $uri $uri/ /index.html`

## 13. 安全注意事项

- 不要把 Token 打印到日志
- 不要保存明文密码
- 不要用 `v-html` 渲染用户输入
- 生产环境使用 HTTPS
- 当前 JWT 没有服务端注销机制，退出登录只清除前端 Token
- 如需更高安全性，可与后端一起改为 HttpOnly Cookie 方案

## 14. 前端 Git 管理

```gitignore
node_modules/
dist/
.env.local
.env.*.local
*.log
.vscode/
.idea/
```

```powershell
cd D:\six-degrees-frontend
git init
git add .
```
