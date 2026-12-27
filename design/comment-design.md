# Six Degrees 评论系统设计文档

- 文档版本：v1.0（设计稿）
- 技术基线：Java 8 / Spring Boot 2.7.18 / MyBatis-Plus 3.5.7 / MySQL 8 / Spring Security + JWT
- 关联文件系统设计：[file-system-design.md](file-system-design.md)
- 关联交易系统设计：[transaction-design.md](transaction-design.md)
- 表结构脚本：[database-init.sql](../docs/database-init.sql)
- 现有 ER 图：[docs/er-diagram.md](../docs/er-diagram.md)

## 1. 概述

### 1.1 目标

实现文件下的评论与回复能力：

1. 登录用户可以在**当前可见且上传完成**的文件下发表评论，评论保存在 `tb_comment_info`。
2. 用户可以回复顶层评论，也可以回复某一条已有回复，回复保存在 `tb_reply_info`。
3. 评论列表按最新评论优先排序，回复列表按时间正序排序，均支持分页。
4. 只有能够查看文件的用户才能查看评论、发表评论和回复；评论和在线浏览免费，不要求购买文件。
5. 评论作者可以逻辑删除自己的评论；回复作者可以逻辑删除自己的回复。删除评论时，其下回复一并逻辑删除；删除回复时，其所有后代回复一并逻辑删除。
6. 所有查询都过滤逻辑删除数据；不物理删除评论/回复，不返回已删除内容。
7. 文件删除继续遵循现有文件系统规则：`tb_comment_info` 中存在该文件的评论记录时，文件删除返回 409。

### 1.2 范围

**本设计包含：**

- `POST /api/comment/addComment`：发表评论
- `GET /api/comment/getComments`：查询文件的评论
- `POST /api/comment/addReply`：回复评论或回复某条回复
- `GET /api/comment/getReplies`：查询评论下的回复
- `POST /api/comment/deleteComment`：逻辑删除自己的评论（连带其下回复）
- `POST /api/comment/deleteReply`：逻辑删除自己的回复（连带其后代回复）
- 评论/回复与文件可见性、用户资料展示、分页、逻辑删除和并发处理规则

**本设计不包含：**

- 评论/回复的编辑、点赞、收藏、举报、置顶、精选
- 评论/回复的物理删除、回收站、恢复
- 文件所有者删除他人评论/回复的管理权限（项目当前没有管理员角色）
- 评论通知、@提及、站内信
- 匿名评论、未登录浏览评论
- 文件列表中的评论总数统计、我的评论列表、评论搜索
- 评论内容审核、敏感词过滤、图片/附件上传
- 评论置顶/排序参数（当前固定排序）
- 评论数的冗余缓存字段

> 当前版本采用“评论作者删自己的内容 + 逻辑删除 + 级联隐藏后代”的最小规则；文件所有者的管理删除权限和删除占位显示见第 12 节待确认问题。

### 1.3 术语

| 术语 | 含义 |
| --- | --- |
| 顶层评论 | `tb_comment_info` 中 `deleted = 1` 的一行，属于某个 `file_id` |
| 回复 | `tb_reply_info` 中 `deleted = 1` 的一行，通过 `comment_id` 归属于一条顶层评论 |
| 回复评论 | 新增回复时 `replied_id = NULL`，表示直接回复顶层评论 |
| 回复回复 | 新增回复时 `replied_id` 指向同一评论下的另一条回复 |
| 回复目标 | `tb_reply_info.replied_id` 指向的那条回复 |
| 回复树 | 由 `replied_id` 形成的回复引用关系；列表接口以平铺方式返回，不递归嵌套 |
| 逻辑删除 | 将 `deleted` 从 `1`（未删除）改为 `0`（删除）；记录仍留在表中，但所有查询过滤 |
| 文件可见 `canView` | 当前用户能否查看文件，详见第 2 节；不等于能否下载 |
| 回复数 | 某条顶层评论下 `deleted = 1` 的回复总数（包含多级回复） |

## 2. 与文件系统的关系

### 2.1 文件可用条件

评论系统的所有“查看/发表/回复”操作都要求文件同时满足：

1. `tb_file_basic`/`tb_file_info` 中存在该 `file_id`，否则返回 `404`。
2. `tb_file_basic.file_status = 1`，即文件已上传完成：
   - `0-上传中`：返回 `409`；
   - `2-上传失败`：返回 `409`。
3. 当前用户对文件有查看权限（`FileAccessPolicy.canView`）：
   - 当前用户是文件所有者；
   - 当前用户与文件存在成功购买记录（已购访问权）；
   - 文件当前对用户可见：`permission = 0`（公开）、`permission = 1` 且好友关系成立、或 `permission = 2` 且当前用户是所有者。

文件可见性以 [file-system-design.md](file-system-design.md) 第 7.6.3 节和 [transaction-design.md](transaction-design.md) 第 8.1 节的共享访问规则为准。购买记录只作为已购用户的查看访问权；**评论本身免费，不要求购买，也不检查 `file_price`**。

如果文件权限或价格之后发生变化：

- 评论/回复数据仍保留在数据库中；
- `getComments`/`getReplies` 按当前可见性重新判断：当前不可见即返回 `403`；
- 文件所有者、已购买用户仍按 `canView` 规则保留访问权；
- 评论系统不修改文件权限、价格、上传状态或所有者。

### 2.2 操作权限矩阵

| 操作 | 需要能查看文件 | 需要购买 | 需要的身份 | 说明 |
| --- | --- | --- | --- | --- |
| `addComment` | 是 | 否 | 已登录 | 只能在实际可见、上传完成的文件下评论 |
| `getComments` | 是 | 否 | 已登录 | 无权查看文件时不返回评论列表 |
| `addReply` | 是 | 否 | 已登录 | 评论和回复目标都必须有效 |
| `getReplies` | 是 | 否 | 已登录 | 评论所属文件当前必须可查看 |
| `deleteComment` | 否 | 否 | 评论作者 | 作者即使已失去文件可见性，也可删除自己的内容 |
| `deleteReply` | 否 | 否 | 回复作者 | 作者即使已失去文件可见性，也可删除自己的内容 |

说明：

- 文件所有者、已购买用户只是可以查看文件并参与评论/回复，没有额外的评论删除权。
- 当前不限制同一用户多次评论或回复；重复提交/防刷见第 12 节。

### 2.3 与文件删除的关系

现有文件系统设计规定：

- `tb_comment_info` 通过外键引用 `tb_file_basic.file_id`；
- 文件删除前只要 `tb_comment_info` 中存在该 `file_id` 的记录，就返回 `409`，不删除文件。

评论系统使用逻辑删除后，`deleted = 0` 的评论和回复**仍然占用评论行**，因此：

- 一个文件一旦有评论，当前文件删除接口会返回 `409`；
- 即使评论作者删除了评论，`tb_comment_info` 中仍保留该行，文件删除仍会返回 `409`；
- 评论/回复不会因为文件删除而级联删除（文件删除本来就被阻止）；
- 这不是评论接口能够单独解决的策略，需要文件系统和评论系统共同确定“文件下架”或“已删除评论物理清理”的方案，见第 12 节。

> 本文不修改文件删除规则；文件删除行为仍以 [file-system-design.md](file-system-design.md) 第 7.4 节为准。

### 2.4 文件状态变化的影响

- 文件状态从 `0` 变为 `1` 后才可以评论；上传失败 `2` 的文件不能评论。
- 文件被物理删除后，文件不存在，评论接口返回 `404`。按当前文件删除规则，有评论的文件不会被物理删除。
- 文件权限收紧后，已失去可见性的用户无法再读取该文件评论；其已发表的评论保留，作者仍可通过删除接口移除自己的评论/回复。
- 文件价格变化不影响评论权限；评论不涉及购买。

## 3. 设计决策摘要

| 主题 | 决策 |
| --- | --- |
| 数据表 | 复用现有 `tb_comment_info`、`tb_reply_info`，不新增表 |
| 评论归属 | 顶层评论通过 `tb_comment_info.file_id` 归属文件；回复通过 `tb_reply_info.comment_id` 归属顶层评论 |
| 作者身份 | 当前登录用户即作者，不接受客户端传 `commenterUserId`/`replyUserId` |
| 文件资格 | 文件存在、`file_status = 1`、当前用户 `canView = true`；评论免费，无购买校验 |
| 评论列表 | 只查 `deleted = 1`；按 `create_time DESC, id DESC` 排序；默认 20 条，最大 50 条；不返回总数 |
| 回复列表 | 只查 `deleted = 1`；按 `create_time ASC, reply_id ASC` 排序；平铺返回所有层级；默认 20 条，最大 50 条；不返回总数 |
| 回复目标 | `replied_id = NULL` 表示回复顶层评论；非空时必须指向同一 `comment_id` 下、未删除的回复 |
| 回复数 | `CommentResponse.replyCount` 动态统计该评论下未删除回复数量，不存冗余字段 |
| 逻辑删除 | `tb_comment_info.deleted`、`tb_reply_info.deleted`：`0-删除`，`1-未删除`；所有读取过滤 `deleted = 1` |
| 删除权限 | 仅评论/回复作者本人；文件所有者暂无删除他人评论的权限 |
| 删除级联 | 删除评论时逻辑删除其下全部回复；删除回复时逻辑删除其后代回复；不物理删除、不恢复、不展示已删除占位 |
| 内容校验 | 去除首尾空白后长度 1–1000 个 Unicode 字符；按纯文本保存，不解析 HTML/Markdown |
| 用户展示 | 联表 `tb_user_info` 返回用户名和头像；资料缺失时使用数字用户 ID 作为名称、头像为空字符串 |
| 排序/分页 | 评论最新优先、回复最早优先；返回 `List` 不带总条数，后续可扩展分页响应 |
| 错误码 | 沿用现有 `400/401/403/404/409/500`，不新增 `ResultCode` |

## 4. 数据模型

### 4.1 `tb_comment_info`

| 数据库字段 | 类型 | 说明 | 接口字段 |
| --- | --- | --- | --- |
| `id` | `BIGINT` 自增主键 | 评论 ID | `commentId` |
| `file_id` | `BIGINT` | 所属文件，外键 `tb_file_basic.file_id` | `fileId` |
| `commenter_user_id` | `BIGINT` | 评论人，外键 `tb_user_login.id` | `commenterUserId` |
| `comment` | `TEXT` | 评论内容 | `content` |
| `deleted` | `TINYINT` | `0-删除`，`1-未删除`；查询过滤 `deleted = 1` | 不返回 |
| `create_time` | `DATETIME(6)` | 创建时间 | `createTime` |
| `update_time` | `DATETIME(6)` | 更新时间；逻辑删除时更新 | 不返回 |

对应 DTO：`CommentResponse`。

### 4.2 `tb_reply_info`

| 数据库字段 | 类型 | 说明 | 接口字段 |
| --- | --- | --- | --- |
| `reply_id` | `BIGINT` 自增主键 | 回复 ID | `replyId` |
| `comment_id` | `BIGINT` | 所属顶层评论，外键 `tb_comment_info.id` | `commentId` |
| `reply_user_id` | `BIGINT` | 回复人，外键 `tb_user_login.id` | `replyUserId` |
| `replied_id` | `BIGINT NULL` | 被回复的回复 ID，自引用外键；回复顶层评论时为 `NULL` | `repliedId` |
| `reply_comment` | `TEXT` | 回复内容 | `content` |
| `deleted` | `TINYINT` | `0-删除`，`1-未删除`；查询过滤 `deleted = 1` | 不返回 |
| `create_time` | `DATETIME(6)` | 创建时间 | `createTime` |
| `update_time` | `DATETIME(6)` | 更新时间；逻辑删除时更新 | 不返回 |

对应 DTO：`ReplyResponse`。

### 4.3 回复关系约束

- `tb_reply_info.reply_id` 是回复主键；`replied_id` 指向同表另一条回复。
- 新增回复时，`commentId` 必须是未删除的顶层评论；`repliedId` 为空表示直接回复顶层评论。
- `repliedId` 非空时：
  - 目标回复必须存在且未删除；
  - 目标回复的 `comment_id` 必须等于本次请求的 `commentId`；
  - 目标回复不能属于另一条评论或另一个文件。
- 回复树没有数据库层的环检测；回复只能指向已存在的更早回复，应用层只允许创建新回复，因此新数据不会成环。正常接口不提供修改 `replied_id`。
- 回复的 `comment_id` 在创建后不可修改；数据层面由外键保证评论存在。

### 4.4 逻辑删除语义

- `deleted` 的既有定义保持不变：`0-删除`，`1-未删除`；注意不是常见的“0 未删除、1 删除”。
- 新增记录写入 `deleted = 1`（使用表默认值或显式写入）。
- 删除操作将目标记录的 `deleted` 更新为 `0`：
  - 删除评论：`tb_comment_info.deleted = 0`，同时把该 `comment_id` 下所有回复更新为 `deleted = 0`；
  - 删除回复：`tb_reply_info.deleted = 0`，同时递归把其后代回复更新为 `deleted = 0`。
- 所有查询必须显式带 `deleted = 1`，包括：
  - 评论/回复列表；
  - 评论回复数统计；
  - 回复目标校验；
  - 评论是否存在的校验。
- 不提供恢复接口；逻辑删除后的内容不出现在任何用户可见响应中。
- 逻辑删除不会删除 `tb_comment_info`/`tb_reply_info` 行，因此不会释放文件外键引用；文件删除策略见第 2.3 节。

### 4.5 用户展示信息

- 评论/回复接口不保存用户名或头像快照，展示信息从 `tb_user_info` 实时获取：
  - 用户名取 `tb_user_info.user_name`；
  - 头像取 `tb_user_info.user_profile`；
  - 用户资料不存在时，`commenterName`/`replyUserName`/`repliedUserName` 使用数字用户 ID 的字符串形式，头像返回空字符串 `""`。
- 对回复的目标用户信息，通过 `tb_reply_info.replied_id` 自连接目标回复，再关联目标回复人的 `tb_user_info`。
- 如果目标回复被逻辑删除，按当前整体级联策略，其所有后代也会一并逻辑删除，因此正常读取的回复列表不会出现“引用已删除目标”的活跃回复。极端历史数据下如目标缺失，目标用户字段返回 `null`。

### 4.6 索引建议

现有表已有 `file_id`、`commenter_user_id`、`deleted`、`comment_id`、`reply_user_id`、`replied_id` 索引。评论列表通常按文件 + 删除状态 + 时间排序，回复列表按评论 + 删除状态 + 时间排序，建议在实施时评估增加以下联合索引（不改变表结构语义）：

```sql
ALTER TABLE tb_comment_info
    ADD KEY idx_tb_comment_info_file_time (file_id, deleted, create_time, id);

ALTER TABLE tb_reply_info
    ADD KEY idx_tb_reply_info_comment_time (comment_id, deleted, create_time, reply_id);
```

- 现有单列索引保留，不新增表、不修改字段。
- 如果数据库初始化脚本暂不调整索引，接口功能仍可实现，但评论量较大时应补充。
- 回复目标的校验/删除级联可继续使用已有的 `replied_id` 索引；回复数统计可使用 `idx_tb_reply_info_comment_time`。
- 当前没有评论/回复总数缓存字段，不引入额外一致性维护。

## 5. 接口通用约定

- 服务地址：`http://localhost:8080`
- 统一前缀：`/api/comment`
- 认证：所有接口都需要 `Authorization: Bearer <token>`；未登录返回 `401`。评论和在线浏览免费，但**仍要求登录**。
- 响应：统一使用 `Result<T>`；成功 HTTP 状态码与 `code` 均为 `200`，失败时 HTTP 状态码与 `code` 一致。
- 标识：`fileId`、`commentId`、`replyId` 均为大于 0 的 JSON 数字；对外 `commentId` 对应 `tb_comment_info.id`，`replyId` 对应 `tb_reply_info.reply_id`。
- 内容：请求中的 `content` 对应数据库 `tb_comment_info.comment` 或 `tb_reply_info.reply_comment`；保存前去除首尾空白，长度按 Unicode 码点计算为 1–1000。
- 时间：返回 ISO 8601 UTC 字符串。
- 分页参数：`pageNum` 默认 1、最小 1；`pageSize` 默认 20、范围 1–50；非法参数返回 `400`。
- 列表响应：沿用项目现有列表风格，直接返回 `List`，不返回总条数；页面需要总数时再扩展带 `total` 的响应结构。
- 删除接口：采用 `POST` + JSON（不使用带请求体的 `DELETE`）；成功时 `data` 为 `null`。
- 客户端不能指定评论作者、回复作者、逻辑删除字段或文件所有者；作者始终由 JWT 用户确定。

## 6. 接口设计

### 6.1 接口总览

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/comment/addComment` | 需登录且文件可见 | 在文件下发表评论 |
| `GET` | `/api/comment/getComments?fileId={fileId}&pageNum=1&pageSize=20` | 需登录且文件可见 | 查询文件的顶层评论列表 |
| `POST` | `/api/comment/addReply` | 需登录且文件可见 | 回复评论或回复某条回复 |
| `GET` | `/api/comment/getReplies?commentId={commentId}&pageNum=1&pageSize=20` | 需登录且文件可见 | 查询评论下的回复列表 |
| `POST` | `/api/comment/deleteComment` | 仅评论作者 | 逻辑删除自己的评论及其下回复 |
| `POST` | `/api/comment/deleteReply` | 仅回复作者 | 逻辑删除自己的回复及其后代回复 |

### 6.2 响应模型

#### 6.2.1 `CommentResponse`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `commentId` | number | 评论 ID，对应 `tb_comment_info.id` |
| `fileId` | number | 所属文件 ID |
| `commenterUserId` | number | 评论人数字用户 ID |
| `commenterName` | string | 评论人用户名，取 `tb_user_info.user_name` |
| `commenterProfile` | string | 评论人头像相对路径，取 `tb_user_info.user_profile`；不存在时返回 `""` |
| `content` | string | 评论内容 |
| `replyCount` | number | 该评论下未删除回复总数（包含所有层级） |
| `createTime` | string | 评论创建时间 |

#### 6.2.2 `ReplyResponse`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `replyId` | number | 回复 ID，对应 `tb_reply_info.reply_id` |
| `commentId` | number | 所属评论 ID |
| `replyUserId` | number | 回复人数字用户 ID |
| `replyUserName` | string | 回复人用户名 |
| `replyUserProfile` | string | 回复人头像相对路径；不存在时返回 `""` |
| `repliedId` | number \| null | 被回复的回复 ID；回复顶层评论时为 `null` |
| `repliedUserId` | number \| null | 被回复回复的用户 ID；无目标时为 `null` |
| `repliedUserName` | string \| null | 被回复回复的用户名；无目标时为 `null` |
| `content` | string | 回复内容 |
| `createTime` | string | 回复创建时间 |

### 6.3 发表评论

```http
POST /api/comment/addComment
Content-Type: application/json
Authorization: Bearer <token>
```

权限：需要登录，且当前用户能够查看该文件。

#### 6.3.1 请求

```json
{
  "fileId": 10001,
  "content": "写得很详细，感谢分享。"
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `fileId` | number | 是 | 大于 0，文件存在且上传完成 |
| `content` | string | 是 | 去除首尾空白后 1–1000 个 Unicode 字符；不能只有空白 |

#### 6.3.2 处理规则

1. 校验 JWT，得到当前登录用户数字 ID；不接受客户端指定评论人。
2. 校验 `fileId` 和 `content`；`content` 做首尾空白裁剪，空白内容或超长返回 `400`。
3. 查询 `tb_file_basic JOIN tb_file_info`：
   - 文件不存在返回 `404`；
   - `file_status = 0` 返回 `409 文件尚未上传完成，暂不可评论`；
   - `file_status = 2` 返回 `409 文件上传失败，暂不可评论`；
   - 当前用户不满足 `FileAccessPolicy.canView` 返回 `403 无权访问该文件`。
4. 不校验 `file_price`，也不要求购买；付费文件只要可见即可评论。
5. 写入 `tb_comment_info`：
   - `file_id = fileId`；
   - `commenter_user_id = 当前用户 ID`；
   - `comment = 清洗后的 content`；
   - `deleted = 1`；
   - `create_time`/`update_time` 使用数据库默认值。
6. 返回 `CommentResponse`，其中 `replyCount = 0`，用户名和头像从 `tb_user_info` 获取（缺失时使用默认回退）。

#### 6.3.3 成功响应

```json
{
  "code": 200,
  "data": {
    "commentId": 20001,
    "fileId": 10001,
    "commenterUserId": 3,
    "commenterName": "alice",
    "commenterProfile": "/uploads/avatars/9a8b7c6d.png",
    "content": "写得很详细，感谢分享。",
    "replyCount": 0,
    "createTime": "2026-12-27T10:30:15Z"
  },
  "message": "操作成功"
}
```

#### 6.3.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` | `fileId` 缺失/非数字/小于等于 0，或 `content` 不是字符串 |
| `400` | `评论内容不能为空` | 去除首尾空白后为空 |
| `400` | `评论内容不能超过 1000 个字符` | 去除首尾空白后超过 1000 个 Unicode 码点 |
| `401` | `未认证或令牌无效，请先登录` | 未携带或携带无效 JWT |
| `403` | `无权访问该文件` | 文件不满足当前可见性/已购访问权，无法查看或评论 |
| `404` | `文件不存在` | 文件记录不存在或已被物理删除 |
| `409` | `文件尚未上传完成，暂不可评论` / `文件上传失败，暂不可评论` | `file_status` 为 `0` 或 `2` |
| `500` | `评论发表失败，请稍后重试` | 数据库写入异常 |

### 6.4 查询评论列表

```http
GET /api/comment/getComments?fileId=10001&pageNum=1&pageSize=20
Authorization: Bearer <token>
```

权限：需要登录，且当前用户能够查看该文件。

#### 6.4.1 请求参数

| 参数 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `fileId` | number | 是 | 大于 0 |
| `pageNum` | number | 否 | 默认 1，最小 1 |
| `pageSize` | number | 否 | 默认 20，范围 1–50 |

#### 6.4.2 查询规则

1. 校验 JWT 与参数。
2. 按第 2.1 节校验文件存在、状态为 `1`、当前用户可见；分别返回 `404`/`409`/`403`。
3. 查询 `tb_comment_info` 中 `file_id = ? AND deleted = 1` 的记录，按 `create_time DESC, id DESC` 排序，按分页参数分页。
4. 对每个评论：
   - 统计 `tb_reply_info` 中 `comment_id = 评论 ID AND deleted = 1` 的回复数，作为 `replyCount`；
   - 关联 `tb_user_info` 获取评论人用户名和头像。
5. 返回 `CommentResponse` 列表；没有评论时返回空数组 `[]`，不是 404。
6. 逻辑删除的评论不返回；评论被删除后其下回复通常也已逻辑删除，因此不会出现在返回中。

#### 6.4.3 成功响应

```json
{
  "code": 200,
  "data": [
    {
      "commentId": 20001,
      "fileId": 10001,
      "commenterUserId": 3,
      "commenterName": "alice",
      "commenterProfile": "/uploads/avatars/9a8b7c6d.png",
      "content": "写得很详细，感谢分享。",
      "replyCount": 2,
      "createTime": "2026-12-27T10:30:15Z"
    }
  ],
  "message": "操作成功"
}
```

说明：

- 列表只包含顶层评论，不内嵌回复内容；回复通过第 6.6 节单独查询。
- `replyCount` 是动态统计值，包含该评论下的多级回复；会随回复新增/删除变化。
- 当前不返回总评论数；如需“共 N 条评论”，可在后续增加分页总数或单独的计数接口。

#### 6.4.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` | `fileId` 非法、分页参数非法 |
| `401` | `未认证或令牌无效，请先登录` | 未认证 |
| `403` | `无权访问该文件` | 当前用户不可查看该文件 |
| `404` | `文件不存在` | 文件不存在或已被物理删除 |
| `409` | `文件尚未上传完成，暂不可查看评论` / `文件上传失败，暂不可查看评论` | `file_status` 为 `0` 或 `2` |
| `500` | `查询评论失败，请稍后重试` | 数据库查询异常 |

### 6.5 回复评论

```http
POST /api/comment/addReply
Content-Type: application/json
Authorization: Bearer <token>
```

权限：需要登录，且当前用户能够查看评论所属文件。

#### 6.5.1 请求

```json
{
  "commentId": 20001,
  "repliedId": 30001,
  "content": "我补充一点：这个版本的性能测试数据在文末。"
}
```

回复顶层评论（不指定 `repliedId`）：

```json
{
  "commentId": 20001,
  "content": "感谢分享，很有帮助。"
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `commentId` | number | 是 | 大于 0，必须指向未删除的顶层评论 |
| `repliedId` | number \| null | 否 | `null` 或省略表示回复顶层评论；填写时必须指向同一评论下未删除的回复 |
| `content` | string | 是 | 去除首尾空白后 1–1000 个 Unicode 字符；不能只有空白 |

#### 6.5.2 处理规则

1. 校验 JWT 和参数；清洗 `content`。
2. 开启数据库事务。
3. 按 `commentId` 查询并锁定 `tb_comment_info` 记录（`SELECT ... FOR UPDATE`）：
   - 评论不存在或 `deleted` 不为 `1`：返回 `404 评论不存在或已删除`；
   - 评论所属 `file_id` 必须能查询到对应文件，文件不存在返回 `404`；
   - 文件状态不是 `1`：按文件状态返回 `409`；
   - 当前用户不满足 `canView`：返回 `403`。
4. 如果 `repliedId` 非空：
   - 在评论行锁之后查询目标回复，必须存在且 `deleted = 1`，否则返回 `404 回复目标不存在`；
   - 目标回复的 `comment_id` 必须等于请求的 `commentId`，否则返回 `400 回复目标不属于该评论`；
   - 目标回复必须属于当前评论所在文件（由 `comment_id` 关联保证）；
   - 回复写操作的锁顺序保持“先评论行、后目标回复行”，与删除流程一致，详见第 7 节。
5. 向 `tb_reply_info` 插入：
   - `comment_id = 请求 commentId`；
   - `reply_user_id = 当前用户 ID`；
   - `replied_id = 请求 repliedId`（可为 `null`）；
   - `reply_comment = 清洗后的 content`；
   - `deleted = 1`。
6. 提交事务；返回 `ReplyResponse`。如果目标回复存在，响应中带目标回复的用户 ID 和用户名。
7. 不更新 `tb_comment_info` 的回复数字段（表内没有该字段）；列表中的 `replyCount` 动态统计。

> 事务中锁定评论行的目的：与 `deleteComment`、其他回复操作串行化，避免评论被删除后仍插入活跃回复；所需锁顺序见第 7 节。

#### 6.5.3 成功响应（回复某条回复）

```json
{
  "code": 200,
  "data": {
    "replyId": 30002,
    "commentId": 20001,
    "replyUserId": 4,
    "replyUserName": "bob",
    "replyUserProfile": "",
    "repliedId": 30001,
    "repliedUserId": 3,
    "repliedUserName": "alice",
    "content": "我补充一点：这个版本的性能测试数据在文末。",
    "createTime": "2026-12-27T10:35:00Z"
  },
  "message": "操作成功"
}
```

直接回复顶层评论时，`repliedId`、`repliedUserId`、`repliedUserName` 均为 `null`：

```json
{
  "code": 200,
  "data": {
    "replyId": 30003,
    "commentId": 20001,
    "replyUserId": 4,
    "replyUserName": "bob",
    "replyUserProfile": "",
    "repliedId": null,
    "repliedUserId": null,
    "repliedUserName": null,
    "content": "感谢分享，很有帮助。",
    "createTime": "2026-12-27T10:36:00Z"
  },
  "message": "操作成功"
}
```

#### 6.5.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` | `commentId` 非法、`repliedId` 非法类型、`content` 非字符串 |
| `400` | `回复内容不能为空` | 去除首尾空白后为空 |
| `400` | `回复内容不能超过 1000 个字符` | 去除首尾空白后超过 1000 个 Unicode 码点 |
| `400` | `回复目标不属于该评论` | `repliedId` 存在但属于另一条评论 |
| `401` | `未认证或令牌无效，请先登录` | 未认证 |
| `403` | `无权访问该文件` | 当前用户不可查看评论所属文件 |
| `404` | `文件不存在` | 评论所属文件不存在 |
| `404` | `评论不存在或已删除` | `commentId` 不存在或逻辑删除 |
| `404` | `回复目标不存在` | `repliedId` 不存在或已逻辑删除 |
| `409` | `文件尚未上传完成，暂不可回复` / `文件上传失败，暂不可回复` | `file_status` 为 `0` 或 `2` |
| `500` | `回复失败，请稍后重试` | 数据库写入异常 |

### 6.6 查询回复列表

```http
GET /api/comment/getReplies?commentId=20001&pageNum=1&pageSize=20
Authorization: Bearer <token>
```

权限：需要登录，且当前用户能够查看评论所属文件。

#### 6.6.1 请求参数

| 参数 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `commentId` | number | 是 | 大于 0 |
| `pageNum` | number | 否 | 默认 1，最小 1 |
| `pageSize` | number | 否 | 默认 20，范围 1–50 |

#### 6.6.2 查询规则

1. 校验 JWT 与参数。
2. 查询评论记录：
   - 不存在或 `deleted` 不为 `1`：返回 `404 评论不存在或已删除`；
   - 评论所属文件按第 2.1 节校验存在、状态为 `1`、当前用户可查看。
3. 查询 `tb_reply_info` 中 `comment_id = ? AND deleted = 1` 的记录，按 `create_time ASC, reply_id ASC` 排序并分页。
4. 对每条回复：
   - 关联 `tb_user_info` 获取回复人用户名和头像；
   - 如果 `replied_id` 非空，通过自连接目标回复并关联目标用户资料，返回 `repliedUserId`、`repliedUserName`；
   - `repliedId` 为空时对应目标字段为 `null`。
5. 返回 `ReplyResponse` 列表；无回复返回空数组 `[]`。
6. 列表以平铺方式返回评论下的所有层级回复，不构造嵌套子树；前端可根据 `repliedId`/`repliedUserName` 展示“回复 @某人”。

#### 6.6.3 成功响应

```json
{
  "code": 200,
  "data": [
    {
      "replyId": 30001,
      "commentId": 20001,
      "replyUserId": 3,
      "replyUserName": "alice",
      "replyUserProfile": "/uploads/avatars/9a8b7c6d.png",
      "repliedId": null,
      "repliedUserId": null,
      "repliedUserName": null,
      "content": "感谢分享，很有帮助。",
      "createTime": "2026-12-27T10:31:00Z"
    },
    {
      "replyId": 30002,
      "commentId": 20001,
      "replyUserId": 4,
      "replyUserName": "bob",
      "replyUserProfile": "",
      "repliedId": 30001,
      "repliedUserId": 3,
      "repliedUserName": "alice",
      "content": "我补充一点：这个版本的性能测试数据在文末。",
      "createTime": "2026-12-27T10:35:00Z"
    }
  ],
  "message": "操作成功"
}
```

说明：

- 回复列表按时间正序，方便从上到下阅读；顶层评论列表则是最新评论优先。
- 当前返回全部层级回复，不返回总条数；回复数可以从第 6.4 节评论列表的 `replyCount` 获取。
- 如果回复目标恰好被逻辑删除，按删除级联规则，其后代也会被逻辑删除，不会出现活跃子回复引用已删除父回复的情况。

#### 6.6.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` | `commentId` 非法，分页参数非法 |
| `401` | `未认证或令牌无效，请先登录` | 未认证 |
| `403` | `无权访问该文件` | 当前用户不可查看评论所属文件 |
| `404` | `评论不存在或已删除` | `commentId` 不存在或逻辑删除 |
| `404` | `文件不存在` | 评论所属文件不存在 |
| `409` | `文件尚未上传完成，暂不可查看回复` / `文件上传失败，暂不可查看回复` | 文件状态为 `0` 或 `2` |
| `500` | `查询回复失败，请稍后重试` | 数据库查询异常 |

### 6.7 逻辑删除评论

```http
POST /api/comment/deleteComment
Content-Type: application/json
Authorization: Bearer <token>
```

权限：仅评论作者（`commenter_user_id = 当前用户 ID`）。

#### 6.7.1 请求

```json
{
  "commentId": 20001
}
```

#### 6.7.2 处理规则

1. 校验 JWT 与 `commentId`。
2. 开启事务并锁定评论行（`SELECT ... FOR UPDATE`）：
   - 评论不存在或已经 `deleted = 0`：返回 `404 评论不存在或已删除`；
   - 当前用户不是 `commenter_user_id`：返回 `403 只能删除自己的评论`。
3. **不要求当前用户仍能查看该文件**：作者即使因为文件权限变更而看不到文件，也可以删除自己的评论。
4. 在同一个事务中：
   - 将 `tb_comment_info.deleted` 更新为 `0`；
   - 将该 `comment_id` 下所有 `deleted = 1` 的回复更新为 `deleted = 0`。
5. 提交事务，返回成功；`data` 为 `null`。
6. 不物理删除任何记录；不提供恢复；不修改文件记录。

#### 6.7.3 成功响应

```json
{
  "code": 200,
  "data": null,
  "message": "操作成功"
}
```

#### 6.7.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` | `commentId` 缺失/非数字/小于等于 0 |
| `401` | `未认证或令牌无效，请先登录` | 未认证 |
| `403` | `只能删除自己的评论` | 当前用户不是评论作者 |
| `404` | `评论不存在或已删除` | 评论不存在或已经逻辑删除 |
| `500` | `删除评论失败，请稍后重试` | 数据库更新异常 |

说明：

- 删除评论会连带隐藏该评论下所有回复（包括其他用户发表的回复）；这是当前版本的级联逻辑删除策略。
- 删除后的评论/回复行仍保留在数据库中，文件删除仍会因为 `tb_comment_info` 存在记录而返回 409，见第 2.3 节。
- 项目当前没有管理员角色，文件所有者也没有删除他人评论/回复的权限；如后续需要审核/管理，应在增加管理权限和展示策略后再扩展。

### 6.8 逻辑删除回复

```http
POST /api/comment/deleteReply
Content-Type: application/json
Authorization: Bearer <token>
```

权限：仅回复作者（`reply_user_id = 当前用户 ID`）。

#### 6.8.1 请求

```json
{
  "replyId": 30002
}
```

#### 6.8.2 处理规则

1. 校验 JWT 与 `replyId`。
2. 查询目标回复，得到其 `comment_id`；如果不存在或已逻辑删除，返回 `404 回复不存在或已删除`。
3. 开启事务，锁顺序固定为**先锁所属顶层评论行，再锁目标回复行**：
   - 重新确认目标回复仍存在且未删除；
   - 当前用户不是 `reply_user_id`：返回 `403 只能删除自己的回复`；
   - 如果目标回复已经不存在/被删除：返回 `404`。
4. 在当前事务中：
   - 将目标回复 `deleted = 0`；
   - 递归查询 `tb_reply_info` 中所有 `replied_id` 链路上的后代回复，并全部更新为 `deleted = 0`。
5. 提交事务，返回成功；`data` 为 `null`。
6. 不要求当前用户仍能查看文件；不物理删除；不恢复。

#### 6.8.3 成功响应

```json
{
  "code": 200,
  "data": null,
  "message": "操作成功"
}
```

#### 6.8.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` | `replyId` 缺失/非数字/小于等于 0 |
| `401` | `未认证或令牌无效，请先登录` | 未认证 |
| `403` | `只能删除自己的回复` | 当前用户不是回复作者 |
| `404` | `回复不存在或已删除` | 回复不存在或已经逻辑删除 |
| `500` | `删除回复失败，请稍后重试` | 数据库更新异常 |

说明：

- 删除回复会连带逻辑删除所有回复它的后代回复；其他用户已发表的子回复也会被隐藏。
- 当前不允许评论作者删除他人针对自己评论的回复；如需要该能力，见第 12 节待确认问题。

## 7. 处理流程与并发一致性

### 7.1 发表评论

1. 校验参数和登录态。
2. 读取文件，验证状态和当前可见性。
3. 插入 `tb_comment_info`，`deleted = 1`。
4. 读取评论人资料并返回响应。

评论插入与文件删除并发时：

- 如果文件删除事务先提交并删除文件记录，评论插入因 `tb_comment_info.file_id` 外键失败，返回文件不存在类错误；
- 如果评论先提交，文件删除的前置引用检查会看到评论并返回 `409`；
- 捕获数据库完整性异常后不得留下评论记录，并返回合适的 `404`/`409`。

### 7.2 回复评论

建议使用如下事务流程：

```mermaid
sequenceDiagram
    autonumber
    actor Client as 客户端
    participant C as CommentController
    participant S as CommentServiceImpl
    participant DB as MySQL

    Client->>C: POST /api/comment/addReply
    C->>S: addReply(currentUser, request)
    S->>DB: BEGIN
    S->>DB: SELECT 评论 FOR UPDATE
    S->>DB: 校验文件状态、canView
    alt repliedId 非空
        S->>DB: 查询并校验目标回复
    end
    S->>DB: INSERT tb_reply_info
    S->>DB: COMMIT
    S-->>C: ReplyResponse
    C-->>Client: Result.success
```

锁和事务要点：

- 所有回复写操作按同一顺序获取锁：**先评论行，后目标回复行**。
- `deleteComment` 也锁评论行，因此与 `addReply` 互斥；不会出现评论已删除但新回复仍活跃的情况。
- `deleteReply` 先按键找到目标回复的 `comment_id`，再按“评论 → 目标回复”顺序加锁；与 `addReply` 不会产生交叉锁顺序。
- 回复目标校验必须在锁内重新读取，不能只依赖事务外的预检查。

### 7.3 删除流程

- **删除评论**：
  1. 锁评论行；
  2. 校验作者；
  3. 将评论和该 `comment_id` 下所有回复更新为 `deleted = 0`；
  4. 提交。
- **删除回复**：
  1. 取得 `comment_id`；
  2. 锁评论行，再锁目标回复行；
  3. 校验作者；
  4. 递归收集 `replied_id` 后代并统一更新为 `deleted = 0`；
  5. 提交。
- 递归更新可以使用 MySQL 8 递归 CTE，或在事务中按 `comment_id` 读出该评论下的回复树后在应用层遍历；无论哪种实现都必须在一个事务中完成。
- 删除评论不需要递归查找（所有回复都直接通过 `comment_id` 关联顶层评论）；删除回复需要递归 `replied_id`。

### 7.4 并发场景

| 场景 | 处理方式 |
| --- | --- |
| `addReply` 与 `deleteComment` 并发 | 两者都锁评论行；回复先成功后删除会把新回复一并逻辑删除；删除先成功后回复返回 404 |
| `addReply` 与 `deleteReply` 并发 | 按“评论 → 回复”的固定锁顺序；目标回复先被删除则新回复返回 404；回复先提交则目标删除会级联隐藏新回复 |
| 两个线程同时删除同一评论/回复 | 锁和 `deleted` 条件更新保证只有一个成功，另一个得到 404 |
| `addComment` 与文件删除并发 | 依赖 `tb_comment_info.file_id` 外键、文件删除引用检查和异常回滚；最终只能是“评论成功/文件删除 409”或“文件已删除/评论失败” |
| 评论列表读取与删除并发 | 列表查询可能看到删除前或删除后的状态；已删除评论/回复不会出现在最终可见结果中，不要求列表查询加锁 |
| 回复列表读取与目标删除并发 | 列表查询可能返回删除前的数据；后续刷新即看不到已删除回复及其后代 |

### 7.5 幂等与重复提交

- 当前 `addComment`/`addReply` 不是幂等接口：相同用户重复发送同一内容会生成多条评论/回复。前端应在提交期间禁用按钮；防重复和评论频率限制见第 12 节。
- `deleteComment`/`deleteReply` 第二次调用会返回 `404`，不是幂等成功；客户端成功收到第一次响应后不应再重试删除。
- 评论列表和回复列表为纯查询，可安全重试。

## 8. 安全设计

### 8.1 身份与权限

- 所有接口要求有效 JWT；评论人/回复人始终取当前登录用户数字 ID，不接受请求体中的用户 ID。
- 查看/发表评论和回复时重新检查文件可见性，不能通过构造 `fileId`/`commentId` 访问不可见文件的评论。
- `getComments`/`getReplies` 返回评论所属文件的最新可见性判断结果；文件权限收紧后不再对无权用户返回评论。
- 删除接口只按作者 ID 校验，非作者返回 `403`；不允许文件所有者或普通用户删除他人内容。
- 删除接口不要求文件可见性，确保作者在文件变为不可见后仍能撤回自己的内容；接口不返回评论内容，只确认删除。

### 8.2 内容与注入防护

- `content` 按纯文本保存和返回；不解析 HTML/Markdown，不将用户输入拼接为 HTML。前端应使用文本节点渲染，不使用 `innerHTML`。
- 服务端不依赖前端校验长度；裁剪首尾空白后按 Unicode 码点校验 1–1000，拒绝空字符串和超长输入。
- 数据库访问使用参数绑定；Mapper 中不得拼接用户内容。
- JSON 响应中的引号、换行、Unicode 字符由 JSON 序列化层处理。
- 评论内容不写入日志全文，日志只记录用户 ID、文件 ID、评论/回复 ID 和结果。

### 8.3 逻辑删除与隐私

- 所有评论/回复查询显式带 `deleted = 1`；不会把逻辑删除的内容返回给任何客户端。
- 逻辑删除的评论/回复数据保留在数据库中用于审计/避免破坏引用关系；数据库行本身不通过接口暴露。
- 用户头像、用户名属于展示信息，按现有用户资料的可见性处理；接口不返回密码、签名以外的隐私字段。
- `repliedId` 不存在或不同属一条评论时不返回目标内容；非法目标直接报错。
- 评论/回复 ID 是自增数字，不是访问凭证；所有读取仍要求 JWT + 文件可见性。

### 8.4 风险与边界

- 当前没有评论内容审核、敏感词过滤、举报和封禁；UGC 上线前需要配套运营/审核机制。
- 当前没有频率限制、验证码或幂等键；可能产生重复评论和刷评论，建议后续在网关或服务层按用户/文件限制频率。
- 当前不匿名展示评论；公开文件评论仍要求登录。
- 文件所有者没有删除他人评论的管理权限；如开放该权限，需要新增权限规则并更新响应中的可删除标记/前端展示。
- 逻辑删除会导致文件无法物理删除（即使评论已隐藏）；需要与文件模块共同确定下架/清理策略。

## 9. 实现方案

### 9.1 模块与类

沿用项目现有分层：`starter → web → service → repository → mapper → entity`，`web/service → sdk`。

| 模块 | 新增/修改内容 | 职责 |
| --- | --- | --- |
| `entity` | `CommentInfo`、`ReplyInfo` | 对应 `tb_comment_info`、`tb_reply_info` 的实体 |
| `mapper` | `CommentInfoMapper`、`ReplyInfoMapper` | CRUD、列表联表/回复数统计、逻辑删除、递归更新 SQL |
| `repository` | `CommentInfoRepository`、`ReplyInfoRepository` 及实现 | 封装查询、按文件/评论分页、按作者删除、锁定评论/回复、逻辑删除级联 |
| `sdk` | `AddCommentRequest`、`AddReplyRequest`、`DeleteCommentRequest`、`DeleteReplyRequest`、`CommentResponse`、`ReplyResponse`、`CommentService` 接口、评论相关异常 | 对外接口契约 |
| `service` | `CommentServiceImpl`、内容校验器、查询 helper | 文件/评论/回复校验、分页、事务、逻辑删除、用户展示信息拼装 |
| `web` | `CommentController` | 6 个评论/回复接口 |
| `starter` | 异常映射、建表脚本同步（文件/用户表之外） | 全局异常处理与运行环境 |

- `CommentServiceImpl` 使用共享的 `FileAccessPolicy.canView` 判断文件访问资格，不重复实现权限 SQL；`FileAccessPolicy` 见 [transaction-design.md](transaction-design.md) 第 8.1 节。
- `CommentInfoMapper` 负责评论列表的路径：评论 + 用户资料 + 回复数统计（可用联表聚合或相关子查询）。
- `ReplyInfoMapper` 负责回复列表的路径：回复 + 回复人资料 + 目标回复人资料；以及删除时的后代查询/更新。
- 逻辑删除不要依赖默认的逻辑删除插件自动拼接条件；应显式使用 `deleted = 1`/`deleted = 0`，因为本表 `deleted` 的取值约定为 0 删除、1 未删除。
- 评论/回复列表查询可能关联多张表，放在 Mapper 中；`service` 只做业务判断和 DTO 拼装。

### 9.2 请求/响应 DTO

- `AddCommentRequest`：`fileId`（`@NotNull`、`@Positive`）、`content`（`@NotBlank`，服务层按码点校验最大长度）。
- `AddReplyRequest`：`commentId`（`@NotNull`、`@Positive`）、`repliedId`（可空）、`content`（同上）。
- `DeleteCommentRequest`：`commentId`。
- `DeleteReplyRequest`：`replyId`。
- `CommentResponse`：字段见第 6.2.1 节。
- `ReplyResponse`：字段见第 6.2.2 节。
- 请求中的 `content` 在进入业务后先 trim；`@NotBlank` 只能作为辅助校验，长度按 `codePointCount` 在服务层校验。

### 9.3 异常与错误码

| 异常 | HTTP / code | 使用场景 |
| --- | --- | --- |
| 现有 Bean Validation / 参数异常 | `400 / 400` | 缺少字段、非法 ID、非法分页参数 |
| 新增 `CommentContentInvalidException` | `400 / 400` | 内容为空、超过 1000 个码点等需要在服务层判断的内容错误 |
| 新增 `InvalidReplyTargetException` | `400 / 400` | 回复目标不属于当前评论 |
| 现有 `ForbiddenException` | `403 / 403` | 文件不可见、不是评论/回复作者 |
| 现有 `FileNotFoundException` | `404 / 404` | 文件不存在 |
| 新增 `CommentNotFoundException` | `404 / 404` | 评论不存在或已删除 |
| 新增 `ReplyNotFoundException` | `404 / 404` | 回复不存在/已删除，或回复目标不存在 |
| 现有 `FileStateConflictException` | `409 / 409` | 文件状态不是 `1` |
| 其他数据库异常 | `500 / 500` | 写入/更新/查询失败 |

- 不新增 `ResultCode`，沿用 `200/400/401/403/404/409/500`。
- 参数校验失败的消息按现有全局异常处理器返回；业务内容错误使用明确的 `message`，见第 6 节。

### 9.4 数据库与运行时脚本

- 不需要新增表或字段；直接使用现有 `tb_comment_info`、`tb_reply_info`。
- 实施时确认 `tb_comment_info.file_id`、`tb_reply_info.comment_id` 外键和逻辑删除字段存在；当前 `docs/database-init.sql` 已包含这些字段。
- 建议增加第 4.6 节的联合索引；如果数据库初始化脚本暂不修改，可在数据量增大后补充。
- 当前运行时 `starter/src/main/resources/schema.sql` 只初始化用户登录表，实现评论接口前需要补齐运行时建表/测试建表脚本及对应测试数据。
- 文件删除对评论引用的检查保持不变；评论/回复逻辑删除不会自动释放引用，详见第 2.3 节。

### 9.5 前端使用建议

1. 文件详情页加载时调用 `getComments`；每条评论根据 `replyCount` 展示“查看回复”入口。
2. 用户展开某条评论的回复时调用 `getReplies`；回复内容以纯文本渲染，目标用户显示为“回复 @用户名”。
3. 回复按钮：点击顶层评论时 `addReply` 不带 `repliedId`；点击某条回复时带上该回复的 `replyId`。
4. 删除按钮：当前用户 ID 与 `commenterUserId`/`replyUserId` 相等时显示；删除后刷新评论/回复列表并更新 `replyCount`。
5. 播放/浏览文件免费，评论和回复也免费；前端不应因为 `filePrice > 0` 而阻止评论或回复。
6. 处理 `403`（文件不可见/无删除权）、`404`（评论/回复已删除）、`409`（文件状态异常）时给出对应提示；`pageSize` 建议使用默认值或后端允许的范围。
7. 当前没有评论总数，页面如需要“共 N 条评论”需后续扩展计数接口；回复数由 `replyCount` 提供。

## 10. 测试方案

### 10.1 单元测试

| 模块 | 用例 |
| --- | --- |
| 发表评论-成功 | 可见且完成的文件可发表；写入 `file_id`、`commenter_user_id`、`comment`、`deleted = 1`；返回 `replyCount = 0` 和正确的用户展示信息 |
| 发表评论-资格 | 文件不存在 404；上传中/失败 409；公开/好友/仅自己权限矩阵；已购买权限变紧的用户仍可查看/评论；无权用户 403 |
| 发表评论-内容 | 空字符串/全空白 400；去除首尾空白；恰好 1000 个码点通过；1001 个码点 400；emoji/中文按码点计数；HTML 标签按纯文本保存不执行 |
| 评论列表 | 只返回 `deleted = 1`；按时间倒序；分页；空列表；回复数只统计未删除回复；用户资料缺失时的回退；文件状态/可见性 |
| 回复-成功 | 直接回复顶层评论时 `replied_id = NULL`；回复回复时 `replied_id` 正确；响应含回复人及目标用户信息 |
| 回复-目标校验 | 目标回复不存在/已删除 404；目标属于其他评论 400；评论不存在/已删除 404；文件不可见 403；文件状态异常 409 |
| 回复列表 | 只返回 `deleted = 1`；按时间正序；平铺返回多级回复；目标用户名关联；分页；空列表 |
| 删除评论 | 作者删除成功；评论和其下所有回复变为 `deleted = 0`；非作者 403；已删除/不存在 404；作者已无法查看文件时仍可删除 |
| 删除回复 | 作者删除成功；回复及所有后代变为 `deleted = 0`；非作者 403；不存在/已删除 404 |
| 逻辑删除 | 所有列表/回复数不再包含已删除数据；删除不回滚、不恢复；`deleted` 数值方向正确（0 删除、1 未删除） |
| 文件删除联动 | 文件有评论时删除返回 409；评论逻辑删除后仍因评论行存在返回 409（按当前文件设计） |

### 10.2 接口集成测试

- 覆盖 6 个接口的 JWT 认证、JSON 结构、统一 `Result`、HTTP 状态码与 `code` 一致。
- 端到端：用户 A 在文件下发评论 → 用户 B 查询评论并直接回复 → 用户 C 回复 B 的回复；分别查询评论/回复列表，确认 `replyCount`、排序、目标用户信息。
- 权限：付费文件可见但未购买的用户仍可评论/回复；文件改为好友/仅自己后，非授权用户查询返回 403；已购买/所有者保持访问。
- 内容：空内容、超长内容、emoji、HTML 字符串、中文、换行内容均按规则处理；响应不把内容当 HTML 执行。
- 删除：作者删除评论后列表看不到评论，其回复也不再返回；作者删除回复后该回复及后代不再返回；非作者、已删除评论/回复的错误码正确。
- 文件状态：上传中/失败文件下的评论/回复请求返回 409；文件删除后文件不存在返回 404。
- 文件删除：有评论的文件删除返回 409；逻辑删除评论后仍返回 409（当前策略）；文件删除与评论并发时不会产生悬空引用。
- 分页与空列表：默认分页、边界分页、无评论/回复返回空数组、非法分页返回 400。
- 用户展示：`tb_user_info` 有/无资料记录的用户名、头像回退规则。

### 10.3 并发测试

- 同一评论同时 `addReply` 与 `deleteComment`：最终不存在“评论已删除但新回复未删除”的状态。
- 对同一目标回复同时 `addReply` 与 `deleteReply`：锁顺序一致；结果只能是新回复成功后被级联删除，或新增回复收到 404。
- 同一评论/回复并发删除：至多一个成功，另一个 404。
- 相同用户重复提交 `addComment`：当前会创建多条记录，确认是否需要后续增加幂等/限流（见第 12 节）。
- 评论插入与文件删除并发：外键异常回滚，不留下半条评论或错误删除文件。

### 10.4 手工验收

1. 用两个用户分别登录，在同一个公开文件下发表评论；查询评论列表，确认最新评论在前、用户名和头像正确。
2. 对评论直接回复，再回复某一条回复；查询回复列表，确认按时间正序、平铺返回、目标用户信息正确，评论的 `replyCount` 与回复数量一致。
3. 将文件改为仅好友可见，确认非好友不能查看评论/回复、不能发表评论/回复，但已购买用户/所有者仍可访问。
4. 删除自己的评论，确认其在评论列表中消失，其下回复也无法查询；数据库评论和回复记录的 `deleted` 变为 `0`，数据未物理删除。
5. 删除自己的回复，确认该回复及所有后代回复不再出现在回复列表；其他用户的回复不受影响时仍可见。
6. 尝试删除他人评论/回复，确认返回 403；尝试对不存在或已删除目标操作，确认返回 404。
7. 发表空内容、1001 个字符的内容，确认返回 400；发表 emoji/HTML 文本，确认按纯文本保存与返回。
8. 删除一个有评论的文件，确认文件接口返回 409；删除评论后再次删除文件，确认仍为 409（当前设计）。
9. 在文件上传中/失败状态下尝试评论，确认返回 409；请求未登录评论接口，确认返回 401。

## 11. 验收标准

| 需求 | 验收结果 |
| --- | --- |
| 文件下评论 | 已登录且可查看文件、文件状态为 `1` 的用户可以发表评论；评论写入 `tb_comment_info`，包含 `file_id`、`commenter_user_id`、`comment`、`deleted = 1` |
| 评论可见性 | 只有能查看文件的用户能查询评论；公开/好友/仅自己规则及已购买访问权与文件系统一致；未购买不影响评论 |
| 评论展示 | 评论列表按最新优先，返回评论人展示信息、内容和回复数；逻辑删除的评论不返回 |
| 回复评论 | 用户可以直接回复顶层评论，也可以回复同一评论下任意未删除的回复；回复写入 `tb_reply_info`，`replied_id` 为空/对应目标 ID |
| 回复展示 | 回复列表按时间正序、平铺返回，返回回复人及目标用户信息；逻辑删除的回复不返回 |
| 删除权限 | 只有评论作者可以删除自己的评论、回复作者可以删除自己的回复；非作者返回 403；删除不要求当前文件可见 |
| 逻辑删除 | 删除评论时其下所有回复一起变为 `deleted = 0`；删除回复时其后代回复一起变为 `deleted = 0`；数据仍保留 |
| 内容校验 | 去除首尾空白后为空返回 400；超过 1000 个 Unicode 码点返回 400；内容按纯文本存储和返回 |
| 文件状态与权限 | 文件不存在 404；上传中/失败 409；无权访问 403；文件权限变更后评论访问随当前可见性变化 |
| 并发一致 | 删除评论与新增回复、删除回复与新增回复不会产生悬空活跃回复；文件删除和新增评论不会留下半完成状态 |
| 与文件删除的边界 | 文件存在评论（含逻辑删除评论）时文件删除返回 409；评论逻辑删除不会自动释放该引用 |

## 12. 待确认问题

| # | 问题 | 当前设计 | 建议 |
| --- | --- | --- | --- |
| 1 | 文件所有者是否可删除/管理他人评论和回复 | 仅评论/回复作者可以删除；文件所有者无管理权限 | 若需要社区治理，应增加文件所有者（或后续管理员角色）删除权限，并同步响应中的可删除判断和前端按钮 |
| 2 | 删除父评论/父回复时，是否保留他人的子回复并显示占位 | 当前删除评论会级联隐藏其下全部回复；删除回复会隐藏其后代回复 | 如需保留讨论上下文，可设计“内容已删除”占位、只隐藏目标行、子回复继续展示；需调整列表查询和响应模型 |
| 3 | 评论/回复逻辑删除后是否允许删除有评论的文件 | 当前文件删除检查任意评论行，逻辑删除后仍返回 409 | 可在文件模块增加“下架但保留购买者访问”的状态，或设计只由文件所有者触发的评论/回复物理清理，再解除对文件删除的阻塞 |
| 4 | 是否支持编辑评论/回复 | 不支持；只能删除后重新发表 | 可增加 PUT/PATCH 接口，要求作者身份、编辑时限和内容长度校验；同时保留原 `create_time`、更新 `update_time` |
| 5 | 是否需要点赞、举报、收藏、置顶、精选 | 均未设计 | 点赞/举报需要新增表；置顶/精选需要在评论表增加排序/状态字段并定义管理权限 |
| 6 | 是否需要评论通知、@提及、站内信 | 未设计 | 需要新增通知表、接收人规则和投递机制；不能只依赖评论表 |
| 7 | 是否允许匿名浏览/匿名评论 | 所有接口都要求登录；评论和浏览免费但仍需登录 | 如果公开页面要展示评论或允许匿名评论，需要调整 SecurityConfig、评论可见性和防刷策略；匿名评论需引入匿名标识和内容审核 |
| 8 | 评论/回复列表是否需要总数、排序切换 | 列表直接返回 `List`，没有总数；顶层评论最新优先、回复最早优先 | 如前端需要“共 N 条评论/回复”，扩展带 `total` 的分页响应；如需要热门优先，需要增加排序参数和对应字段/策略 |
| 9 | 是否需要防重复提交、频率限制和内容审核 | 当前没有幂等键、限流、敏感词过滤、举报 | 建议在网关/服务层按用户限制单位时间评论数，并增加重复提交保护（客户端禁用按钮 + 可选请求幂等键）；运营审核另行设计 |
| 10 | 用户在失去文件可见性后如何管理自己的评论 | 可通过 `getComments` 之外的删除接口直接删除自己的评论/回复；列表接口因不可见返回 403 | 如需“我的评论”页面，增加按用户查询自己评论/回复的接口，并明确是否展示其回复内容 |
| 11 | 回复列表展示为树形还是平铺 | 数据支持 `replied_id` 树形关系，接口以平铺列表返回所有层级，并用目标用户信息辅助展示 | 如产品需要折叠子树/按分支分页，需要增加树形响应或按 `replied_id` 过滤的查询协议 |
| 12 | 用户资料缺失/更名后的显示 | 评论表不保存用户名快照；联表 `tb_user_info` 实时显示，缺失时用数字用户 ID 字符串和空头像 | 如需历史快照，应在评论/回复中保存姓名/头像快照或另建快照表；当前接受用户更名后历史评论名称随之变化 |
| 13 | 内容上限和格式约定 | 1–1000 个 Unicode 码点，纯文本，不支持附件/图片 | 如需更长评论、Markdown、表情图片、附件，应调整服务端校验和前端渲染/存储方案 |

## 13. 参考文档

- [文件系统设计文档](file-system-design.md)
- [交易系统设计文档](transaction-design.md)
- [数据库初始化脚本](../docs/database-init.sql)
- [数据库 ER 图](../docs/er-diagram.md)
- [项目 README](../README.md)
