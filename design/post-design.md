# Six Degrees 帖子系统设计文档

- 文档版本：v1.4（数据库与接口设计稿；帖子 Service/Controller 已移除）
- 技术基线：Java 8 / Spring Boot 2.7.18 / MyBatis-Plus 3.5.7 / MySQL 8 / Spring Security + JWT
- 表结构脚本：[database-init.sql](../docs/database-init.sql)
- 现有 ER 图：[docs/er-diagram.md](../docs/er-diagram.md)
- 文件系统设计：[file-system-design.md](file-system-design.md)
- 评论系统设计：[comment-design.md](comment-design.md)
- 用户系统相关表：`tb_user_login`、`tb_user_info`（见 [database-init.sql](../docs/database-init.sql)）

> 实现状态：当前仓库已按用户要求移除帖子系统的 Service 层和 Controller（`PostService` 接口、`PostServiceImpl`、`FileStorageService`、`PostController` 及相关测试）。数据库脚本、实体、Mapper、Repository、SDK 请求/响应模型和本文设计内容保留；下文接口与实现说明作为设计记录，当前不提供帖子 HTTP 接口。

## 1. 概述

### 1.1 目标

为帖子模块定义数据库结构和关联关系：

1. 帖子保存在 `tb_post_info`，记录帖子 ID、发帖人、帖子描述、发帖时间和更新时间。
2. 帖子与文件通过 `tb_post_file` 建立多对多关联，同一帖子可以关联多个文件，同一文件也可以出现在多个帖子中。
3. 同一帖子内的文件通过 `file_order` 排序，顺序从 1 开始递增；同一帖子内同一文件只能出现一次，同一顺序只能出现一次。
4. 帖子采用逻辑删除：删除只将 `tb_post_info.deleted` 更新为 `0`，不物理删除帖子行，也不删除 `tb_post_file` 关联行。
5. 文件被帖子关联时，文件删除仍遵循文件系统的引用保护规则，返回 `409`。
6. 顶层评论通过 `tb_comment_info.post_id` 归属帖子，回复继续通过 `comment_id` 归属顶层评论；评论具体规则见 [comment-design.md](comment-design.md)。
7. 用户可以查询自己上传过且可用的文件，并把选中的已有文件直接关联到新帖子，不需要重新上传。

### 1.2 范围

**本设计包含：**

- `tb_post_info`、`tb_post_file` 的表结构、字段、索引、唯一约束和外键
- 帖子与用户、文件、评论的关系
- 帖子描述、发帖时间与更新时间、逻辑删除和文件顺序的约定
- 创建帖子、上传并关联文件、查询自己上传过的文件、从已上传文件添加关联、编辑帖子描述、逻辑删除帖子六个接口的设计（当前 Service/Controller 已移除，无 HTTP 实现）
- 文件删除引用保护中新增 `tb_post_file` 的联动规则

**本设计不包含：**

- 帖子标题、长正文、状态、审核、标签、附件封面等字段
- 文件排序、文件移除、帖子恢复、帖子详情/列表查询接口
- 帖子的可见性、权限判定规则（当前仅校验登录和发帖人本人）
- 独立文件接口的上传、搜索、播放、下载和删除（见 [file-system-design.md](file-system-design.md)）

### 1.3 术语

| 术语 | 含义 |
| --- | --- |
| 帖子 | `tb_post_info` 中的一行，以 `post_id` 标识，`deleted = 1` 表示未删除 |
| 帖子描述 | `tb_post_info.description`，最多 512 个字符；无描述时保存空字符串 |
| 帖子文件关联 | `tb_post_file` 中的一行，表示某个帖子包含某个文件以及该文件的顺序 |
| 文件顺序 | `tb_post_file.file_order`，同一帖子内从 1 开始的显示顺序，升序展示 |
| 逻辑删除 | 将 `deleted` 从 `1`（未删除）更新为 `0`（删除）；查询过滤 `deleted = 1` |
| 多对多 | 一个帖子关联多个文件，一个文件可以被多个帖子关联 |

## 2. 数据模型

### 2.1 `tb_post_info`

```sql
CREATE TABLE IF NOT EXISTS tb_post_info (
    post_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '帖子ID',
    poster_id BIGINT NOT NULL COMMENT '发帖人ID，关联 tb_user_login.id',
    description VARCHAR(512) NULL COMMENT '帖子描述',
    deleted TINYINT NOT NULL DEFAULT 1 COMMENT '是否删除：0-删除，1-未删除',
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '发帖时间（创建时间）',
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    PRIMARY KEY (post_id),
    KEY idx_tb_post_info_poster_id (poster_id),
    KEY idx_tb_post_info_deleted (deleted),
    CONSTRAINT fk_tb_post_info_poster_login
        FOREIGN KEY (poster_id) REFERENCES tb_user_login (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='帖子表';
```

| 字段 | 类型 | 约束/默认值 | 说明 |
| --- | --- | --- | --- |
| `post_id` | `BIGINT` | 自增主键 | 帖子 ID |
| `poster_id` | `BIGINT` | 非空，外键 `fk_tb_post_info_poster_login` | 发帖人，关联 `tb_user_login.id` |
| `description` | `VARCHAR(512)` | 可空，接口层统一保存为去除首尾空白后的字符串 | 帖子描述，接口默认返回空字符串 |
| `deleted` | `TINYINT` | 非空，默认 `1` | `0-删除`，`1-未删除` |
| `create_time` | `DATETIME(6)` | 非空，默认 `CURRENT_TIMESTAMP(6)` | 发帖时间，同时作为记录创建时间 |
| `update_time` | `DATETIME(6)` | 非空，默认 `CURRENT_TIMESTAMP(6)`，更新时自动刷新 | 更新时间 |

说明：

- 发帖时间直接使用 `create_time`，不另设 `post_time`；如果有草稿、定时发布等需求，再评估增加独立发布时间字段。
- `poster_id` 关联登录表的数字主键 `tb_user_login.id`，不是登录账号字符串 `tb_user_login.user_id`。
- `description` 是当前帖子的文本内容字段，接口层限制最多 512 个字符；当前表没有标题、审核状态等字段，后续需要时再同步调整表结构和本文档。
- `deleted` 沿用项目现有逻辑删除语义，即 `0-删除、1-未删除`，与常见约定相反；所有帖子查询都需要显式过滤 `deleted = 1`。

### 2.2 `tb_post_file`

```sql
CREATE TABLE IF NOT EXISTS tb_post_file (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    post_id BIGINT NOT NULL COMMENT '帖子ID，关联 tb_post_info.post_id',
    file_id BIGINT NOT NULL COMMENT '文件ID，关联 tb_file_basic.file_id',
    file_order INT UNSIGNED NOT NULL COMMENT '文件顺序（同一帖子内从 1 开始）',
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间',
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_post_file_post_file (post_id, file_id),
    UNIQUE KEY uk_tb_post_file_post_order (post_id, file_order),
    KEY idx_tb_post_file_file_id (file_id),
    CONSTRAINT fk_tb_post_file_post_info
        FOREIGN KEY (post_id) REFERENCES tb_post_info (post_id),
    CONSTRAINT fk_tb_post_file_file_basic
        FOREIGN KEY (file_id) REFERENCES tb_file_basic (file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='帖子文件关联表';
```

| 字段 | 类型 | 约束/默认值 | 说明 |
| --- | --- | --- | --- |
| `id` | `BIGINT` | 自增主键 | 关联记录 ID，沿用现有 `tb_file_tag`、`tb_user_friend` 的自增主键风格 |
| `post_id` | `BIGINT` | 非空，外键 `fk_tb_post_file_post_info` | 帖子 ID，关联 `tb_post_info.post_id` |
| `file_id` | `BIGINT` | 非空，外键 `fk_tb_post_file_file_basic` | 文件 ID，关联 `tb_file_basic.file_id` |
| `file_order` | `INT UNSIGNED` | 非空 | 文件在帖子内的顺序，同一帖子内从 1 开始，升序展示 |
| `create_time` | `DATETIME(6)` | 非空，默认 `CURRENT_TIMESTAMP(6)` | 关联记录创建时间 |
| `update_time` | `DATETIME(6)` | 非空，默认 `CURRENT_TIMESTAMP(6)`，更新时自动刷新 | 关联记录更新时间 |

约束和索引说明：

- `uk_tb_post_file_post_file (post_id, file_id)`：防止同一帖子重复关联同一文件。
- `uk_tb_post_file_post_order (post_id, file_order)`：保证同一帖子内文件顺序唯一。重排文件顺序时需要在事务中处理唯一约束冲突，例如先写入临时偏移值再写入目标顺序。
- `file_id` 只建普通索引，不建唯一索引：同一个文件可以出现在多个帖子中。
- `tb_post_file` 不增加 `deleted` 字段。帖子逻辑删除后关联行保留；如果后续需要从帖子中移除文件，需要另行确认是物理删除关联行还是为该表增加逻辑删除字段。

### 2.3 关系与基数

```mermaid
erDiagram
    tb_user_login ||--o{ tb_post_info : "poster_id"
    tb_post_info ||--o{ tb_post_file : "post_id"
    tb_file_basic ||--o{ tb_post_file : "file_id"
    tb_post_info ||--o{ tb_comment_info : "post_id"
```

| 主表 | 从表 | 关联字段 | 基数 | 说明 |
| --- | --- | --- | --- | --- |
| `tb_user_login` | `tb_post_info` | `id` → `poster_id` | 1 : 0..* | 一个用户可以发多个帖子，每个帖子只有一个发帖人 |
| `tb_post_info` | `tb_post_file` | `post_id` → `post_id` | 1 : 0..* | 一个帖子可以关联零个或多个文件 |
| `tb_file_basic` | `tb_post_file` | `file_id` → `file_id` | 1 : 0..* | 一个文件可以被零个或多个帖子引用 |
| `tb_post_info` | `tb_comment_info` | `post_id` → `post_id` | 1 : 0..* | 一个帖子可以有多条顶层评论，评论不再直接关联文件 |

- 帖子与文件整体为多对多关系；`tb_post_file` 是关联表。
- 数据库允许帖子暂时不关联文件；如果业务要求发帖时至少包含一个文件，应由应用层校验，数据库外键无法约束零行关联。
- 两个外键均保持默认的 `RESTRICT` 删除行为，不使用级联删除：删除帖子行前必须先处理关联行，但当前帖子采用逻辑删除，不会物理删除帖子行；删除文件时会因关联行存在而被阻止。

### 2.4 逻辑删除规则

- 新增帖子必须写入 `deleted = 1`（使用表默认值或显式写入）。
- 删除帖子只更新 `tb_post_info.deleted = 0`，不物理删除帖子，也不删除 `tb_post_file` 中的关联行；`tb_comment_info`/`tb_reply_info` 中的评论记录同样保留，`update_time` 随更新自动刷新。
- 所有帖子查询都要过滤 `deleted = 1`；需要查询已删除帖子做审计或恢复时，使用单独的管理查询，不能复用普通列表查询。
- 帖子逻辑删除不会改变其关联文件本身：`tb_file_basic`、`tb_file_info` 记录保持不变，文件仍可被其他帖子关联。
- 当前没有帖子恢复接口；后续如增加恢复能力，只需把 `deleted` 更新回 `1`，关联行仍然存在。

### 2.5 文件引用保护

- `tb_post_file.file_id` 通过外键引用 `tb_file_basic.file_id`。
- 文件删除前检查 `tb_post_file` 中是否存在该 `file_id` 的记录；只要存在，就返回 `409`，不删除文件，也不修改帖子或关联记录。
- 即使对应帖子已经逻辑删除（`tb_post_info.deleted = 0`），`tb_post_file` 关联行仍然保留，因此仍会阻止文件删除。评论记录已改为通过 `post_id` 归属帖子，不再引用文件，不参与文件删除的引用检查。
- `tb_post_file` 的外键也会在数据库层阻止并发新增关联后物理删除文件；服务层应先查询引用并返回明确的 `409`，捕获外键冲突后同样回滚并返回 `409`。
- 如果后续需要支持“删除帖子后释放文件”，需要先明确关联行的归档、物理删除或逻辑删除策略，再调整文件删除检查和外键设计；当前版本不自动清理关联行。

## 3. 与其他模块的关系

### 3.1 用户系统

- 帖子只保存 `poster_id`，不保存用户名或头像快照；展示时按现有用户模块方式查询 `tb_user_info`。
- 用户表使用逻辑删除，用户行不会因为逻辑删除而消失，因此不会影响 `tb_post_info.poster_id` 外键。
- 已逻辑删除用户的历史帖子处理方式尚未定义，需要在帖子接口设计中确认。

### 3.2 文件系统

- 帖子关联文件使用 `tb_file_basic.file_id`，与交易、标签表引用同一个文件主键。
- 设计中上传接口和 `addFiles` 接口都只允许帖子作者向未逻辑删除的帖子追加文件；上传接口可复用自己已有的同内容文件，`addFiles` 可直接选择自己已上传的文件，校验规则见第 4.3、4.4、4.5 节。
- 文件删除引用检查、409 提示和相关测试项已在 [file-system-design.md](file-system-design.md) 中补充 `tb_post_file`。

### 3.3 评论系统

- 顶层评论通过 `tb_comment_info.post_id` 外键引用 `tb_post_info.post_id`，不再通过 `file_id` 引用文件；回复通过 `tb_reply_info.comment_id` 归属顶层评论。
- 帖子逻辑删除不会删除评论和回复行，但评论接口以帖子存在且 `deleted = 1` 作为可访问条件；具体查询、发表、回复和删除规则见 [comment-design.md](comment-design.md)。
- 评论与文件删除相互独立：文件删除引用检查只包含 `tb_post_file`，不包含 `tb_comment_info`/`tb_reply_info`。

## 4. 接口设计（设计稿，当前 Service/Controller 已移除）

### 4.1 通用约定

- 服务地址：`http://localhost:8080`
- 统一前缀：`/api/post`
- 认证：所有接口都需要 `Authorization: Bearer <token>`，未登录返回 `401`；帖子作者由 JWT 对应的 `tb_user_login.id` 确定，不接受客户端指定作者。
- 响应：统一使用 `Result<T>`；成功 HTTP 状态码与 `code` 均为 `200`，失败时 HTTP 状态码与 `code` 一致。
- 时间：返回 ISO 8601 UTC 字符串。
- 可见性：当前所有登录用户权限相同；创建、编辑描述、上传文件和删除帖子都只能由帖子作者本人操作，非作者返回 `403`。
- 帖子状态：操作只接受未逻辑删除的帖子（`deleted = 1`）；不存在或已删除返回 `404`。

### 4.2 创建帖子

```http
POST /api/post/createPost
Content-Type: application/json
Authorization: Bearer <token>
```

请求体：

```json
{
  "description": "分享一份资料"
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `description` | string | 否 | 可以为空或省略；去除首尾空白后最多 512 个字符；省略或 `null` 时保存为空字符串 |

成功响应：

```json
{
  "code": 200,
  "data": {
    "postId": 10001,
    "posterId": 3,
    "description": "分享一份资料",
    "createTime": "2026-12-29T10:00:00Z",
    "updateTime": "2026-12-29T10:00:00Z"
  },
  "message": "操作成功"
}
```

处理规则：写入 `tb_post_info` 的 `poster_id = 当前用户 id`、`description = 清洗后的描述`、`deleted = 1`；发布时间使用 `create_time`。

错误响应：`400`（参数校验失败、描述超长）、`401`（未登录）、`500`（写入失败）。

### 4.3 上传并关联文件

```http
POST /api/post/uploadFiles
Content-Type: multipart/form-data
Authorization: Bearer <token>
```

表单字段：

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `postId` | number | 是 | 大于 0，帖子必须存在、未逻辑删除且属于当前用户 |
| `files` | file[] | 是 | 一个或多个文件；字段名固定为 `files`，可重复出现；每个文件大小 1 字节至 200MB，单次请求总大小默认不超过 210MB |

处理规则：

1. 锁定并校验帖子存在、未逻辑删除且发帖人是当前用户，否则返回 `404`/`403`；非作者不会读取或保存文件。
2. 逐个读取 `files`，服务端生成存储路径（不信任客户端文件名中的路径）；文件写入私有目录 `app.file.storage-dir`（默认 `file-data/`）的 `files/yyyy/MM/` 下，存储文件名为 UUID 加规范化扩展名。
3. 流式计算 SHA-256；文件大小限制见上表，空文件返回 `400`。
4. 按哈希查询 `tb_file_basic`：
   - 不存在相同哈希：写入 `tb_file_basic`（`file_status = 1`、`deleted = 1`）和 `tb_file_info`（`owner_id = 当前用户`、`permission = 0`、`file_price = 0.00`，名称取清洗后的原始文件名，描述为空字符串），并生成新的 `fileId`；
   - 存在相同哈希：只有该文件已完成、未删除且 `tb_file_info.owner_id` 为当前用户时才复用原文件记录，不保存新物理文件；这会得到相同的 `fileId`，因此同一文件可以出现在多个帖子中；
   - 相同内容属于其他用户、文件状态不可用或当前帖子已关联该文件时返回 `409`，不暴露其他用户的文件信息。
5. 在 `tb_post_file` 中插入关联，`file_order` 取当前帖子已有最大顺序加 1，同一请求内按 `files` 出现顺序递增，从 1 开始。
6. 整个请求在一个事务中处理：任一文件失败时回滚本次新增的数据库记录，并清理本次新写入的物理文件；已存在的复用文件不受影响。
7. 文件写入采用同步落盘，成功后 `file_status = 1`；本接口不实现文件系统设计中的异步收尾、下载、播放或删除。私有目录不会被 `/uploads/**` 静态映射公开。

成功响应：

```json
{
  "code": 200,
  "data": {
    "postId": 10001,
    "files": [
      {
        "fileId": 20001,
        "fileName": "report.pdf",
        "fileOrder": 1,
        "fileSize": 102400
      }
    ]
  },
  "message": "操作成功"
}
```

错误响应：`400`（缺少 `postId`/`files`、空文件、文件数量为空、文件名或大小非法、请求总大小超限）、`401`（未登录）、`403`（不是帖子作者）、`404`（帖子不存在或已逻辑删除）、`409`（文件内容冲突、文件已关联到当前帖子、数据库唯一约束冲突）、`500`（文件存储或数据库异常）。

> 已上传过的文件不需要再次上传；前端可先调用第 4.4 节查询自己的文件，再调用第 4.5 节把选中的 `fileId` 关联到帖子。

### 4.4 查询我上传过的文件

```http
GET /api/post/getMyFiles?keyword=&pageNum=1&pageSize=20
Authorization: Bearer <token>
```

用于帖子编辑页的“从已上传文件选择”列表。只返回当前登录用户自己的、上传完成且未删除的文件，不返回其他用户的文件。

| 参数 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `keyword` | string | 否 | 去除首尾空白后最多 100 个字符；为空或省略时不按文件名过滤；按文件名做包含匹配，不区分大小写 |
| `pageNum` | number | 否 | 默认 1，最小 1 |
| `pageSize` | number | 否 | 默认 20，范围 1–50 |

查询规则：

- 关联 `tb_file_info` 与 `tb_file_basic`，条件为 `owner_id = 当前用户 id`、`file_status = 1`、`deleted = 1`。
- 按 `tb_file_basic.create_time DESC, file_id DESC` 排序，即最新上传的文件在前。
- 只返回 `fileId`、`fileName`、`fileSize`、`createTime`，不返回存储路径和文件哈希。
- 没有匹配文件时 `data` 为 `[]`，仍返回成功；不返回总数。

成功响应：

```json
{
  "code": 200,
  "data": [
    {
      "fileId": 20001,
      "fileName": "report.pdf",
      "fileSize": 102400,
      "createTime": "2026-12-29T10:00:00Z"
    }
  ],
  "message": "操作成功"
}
```

错误响应：`400`（`keyword` 超长、`pageNum` 小于 1、`pageSize` 不在 1–50）、`401`（未登录）、`500`（查询失败）。

### 4.5 从已上传文件添加关联

```http
POST /api/post/addFiles
Content-Type: application/json
Authorization: Bearer <token>
```

请求体：

```json
{
  "postId": 10001,
  "fileIds": [20001, 20002]
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `postId` | number | 是 | 大于 0，帖子必须存在、未逻辑删除且发帖人是当前用户 |
| `fileIds` | number[] | 是 | 至少 1 个、最多 50 个、不能重复，每个都大于 0；文件必须属于当前用户且上传完成、未删除 |

处理规则：

- 先锁定帖子并校验发帖人；非作者返回 `403`，帖子不存在或已逻辑删除返回 `404`。
- 按 `fileIds` 请求顺序追加关联，`file_order` 从当前帖子已有最大顺序加 1 开始递增。
- 不复制、不修改原有的 `tb_file_basic`、`tb_file_info` 记录，只新增 `tb_post_file` 行；因此同一文件可以出现在多个帖子中。
- 任一文件不存在、不可用、不属于当前用户或已经关联到当前帖子时，整个请求失败并回滚本次新增关联。
- 文件不是当前用户所有返回 `403 只能选择自己上传的文件`；文件缺失、未完成或已删除返回 `404 文件不存在或不可用`；已关联返回 `409 该文件已关联到当前帖子`。

成功响应与上传接口相同（`postId` 与按关联顺序排列的 `files` 列表），其中 `fileOrder` 为本次分配的顺序。异常响应：`400`（参数校验失败、重复文件、超过 50 个文件）、`401`、`403`、`404`、`409`、`500`。

### 4.6 编辑帖子描述

```http
POST /api/post/editPostDescription
Content-Type: application/json
Authorization: Bearer <token>
```

请求体：

```json
{
  "postId": 10001,
  "description": "更新后的描述"
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `postId` | number | 是 | 大于 0，帖子必须存在、未逻辑删除且属于当前用户 |
| `description` | string | 是 | 去除首尾空白后最多 512 个字符；允许空字符串，用于清空描述；`null` 或省略返回 `400` |

成功响应为更新后的 `PostResponse`，字段同第 4.2 节；同时刷新 `update_time`。错误响应：`400`（参数缺失/记录超长）、`401`（未登录）、`403`（不是帖子作者）、`404`（帖子不存在或已逻辑删除）、`500`（更新失败）。

### 4.7 逻辑删除帖子

```http
POST /api/post/deletePost
Content-Type: application/json
Authorization: Bearer <token>
```

请求体：

```json
{
  "postId": 10001
}
```

处理规则：

- 仅帖子作者可删除；不存在或已经逻辑删除返回 `404`。
- 将 `tb_post_info.deleted` 更新为 `0`，不物理删除帖子。
- 不删除 `tb_post_file` 关联行和 `tb_file_basic`/`tb_file_info` 文件记录；帖子的评论/回复行也保留，评论接口按帖子当前状态返回 `404`。
- 成功响应 `Result<Void>`：`data` 为 `null`。

错误响应：`400`（`postId` 缺失或非法）、`401`（未登录）、`403`（不是帖子作者）、`404`（帖子不存在或已逻辑删除）、`500`（更新失败）。

### 4.8 接口范围说明

本设计包含历史文件查询和从已上传文件选择关联；不包含帖子详情、帖子列表、帖子的文件列表、文件排序、从帖子中移除文件、文件下载和文件删除接口；`tb_post_info` 的标题、审核状态、帖子可见性等也尚未设计。当前仓库已移除帖子 Service/Controller，上述接口仅为设计，不提供 HTTP 实现。

## 5. 当前代码与文档状态

- 保留：`docs/database-init.sql` 中的 `tb_post_info.description` 和帖子/文件相关表、`docs/er-diagram.md` 与 ER 图片、`starter/src/main/resources/schema.sql` 和 `schema-test.sql` 中的表结构。
- 保留：`PostInfo`、`PostFile`、`FileBasic`、`FileInfo` 实体，`OwnedFileView` 查询投影，对应 Mapper 和 Repository，SDK 请求/响应模型和异常类。
- 已移除：`PostService` 接口、`PostServiceImpl`、`FileStorageService`、`PostController`，以及 `PostApiIntegrationTest`、`FileStorageServiceTest`。
- 因此当前仓库不再提供帖子创建、上传附件、历史文件查询、文件关联、描述编辑和逻辑删除的 HTTP 接口；`getMyFiles`/`addFiles` 仅保留为设计说明。
- 运行时配置 `app.file.storage-dir`、`app.file.max-size` 和较大的 multipart 上限仍保留在 `application.yml` 中，供后续接入使用。
- 已有数据库如果已经执行过旧版 `docs/database-init.sql`，需要手工补充描述列：

```sql
ALTER TABLE tb_post_info
    ADD COLUMN description VARCHAR(512) NULL COMMENT '帖子描述' AFTER poster_id;
```

## 6. 待确认问题

| # | 问题 | 当前设计 | 后续建议 |
| --- | --- | --- | --- |
| 1 | 帖子标题、长正文、状态等字段 | 已确认 `description`；未包含标题、长正文、审核状态等字段 | 需求明确后补充字段或新增帖子内容表，并同步 ER 图和初始化 SQL |
| 2 | 从帖子中移除文件、重排文件顺序 | 当前上传只追加文件关联，未定义单条关联的删除和重排接口 | 明确是物理删除 `tb_post_file` 行、逻辑删除还是调整顺序，并同步文件删除引用规则 |
| 3 | 帖子可见性、列表和详情接口 | 当前帖子 Service/Controller 已移除，没有帖子 HTTP 接口 | 后续重新实现时补充帖子可见性/权限、列表与详情接口，以及文件状态和权限校验 |
| 4 | 已逻辑删除帖子是否继续阻止文件删除 | 阻止；`tb_post_file` 关联行保留 | 如希望释放文件，需要制定关联清理/归档策略后再调整文件删除规则 |
