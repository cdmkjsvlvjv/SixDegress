# Six Degrees 文件系统设计文档

- 文档版本：v2.0（设计稿，按评审意见修订；帖子 Service/Controller 已移除）
- 修订说明：确认全局 HASH 去重、异步收尾与 `2-上传失败` 状态、接口命名；删除方案改为新增 `tb_file_delete` 快照表后物理删除文件表记录；补充视频播放票据、Range 流式播放和文件下载接口，访问票据机制统一支持播放/下载两种用途；付费文件改为浏览/在线播放免费、购买不是播放前置条件（下载需要购买）；补充评论系统设计链接；补充帖子系统设计链接，在文件删除引用检查中加入 `tb_post_file`，并注明帖子逻辑删除后关联行仍会阻塞文件删除；评论改为关联帖子（`tb_comment_info.post_id`），不再通过 `file_id` 引用文件，文件删除引用检查中移除 `tb_comment_info` 及评论阻塞说明；帖子附件上传的 Service 层和 Controller 已移除，文件表结构与设计文档保留，完整文件系统的异步收尾、删除、搜索、播放和下载接口尚未实现
- 技术基线：Java 8 / Spring Boot 2.7.18 / MyBatis-Plus 3.5.7 / MySQL 8 / Spring Security + JWT
- 相关表：[tb_file_basic、tb_file_info](../docs/database-init.sql)；本设计新增 `tb_file_delete`
- 现有接口文档：[docs/api.md](../docs/api.md)
- 现有数据库设计：[docs/er-diagram.md](../docs/er-diagram.md)
- 交易系统设计：[transaction-design.md](transaction-design.md)
- 评论系统设计：[comment-design.md](comment-design.md)
- 帖子系统设计：[post-design.md](post-design.md)

## 1. 概述

### 1.1 目标

为 Six Degrees 实现用户文件的上传、删除、信息编辑和搜索，满足以下需求：

1. 上传时校验文件大小，超过 200MB 的文件拒绝上传并明确提示。
2. 上传后计算文件 HASH，重复文件不再保存，也不产生新的文件记录。
3. 上传校验通过后立即返回成功，用户可以在文件列表中查看上传状态（上传中 / 上传完成 / 上传失败）。
4. 用户只能删除自己的文件。
5. 用户可以编辑文件的文本信息、价格和权限，但不能修改文件内容本身。
6. 支持按条件搜索文件；不传查询条件时返回最后上传的十个文件。
7. 支持浏览器在线播放 MP4/WebM 等浏览器原生支持的视频文件（浏览/播放在可见范围内免费，通过短期播放票据和 HTTP Range 流式接口）。
8. 支持按原文件名下载文件（通过短期下载票据，下载接口以附件形式流式输出；付费文件下载需要成功购买记录）。

### 1.2 范围

**本设计包含：**

- `POST /api/file/uploadFile`：上传文件
- `DELETE /api/file/deleteFile`：删除自己的文件
- `POST /api/file/editFileInfo`：编辑文件文本信息、价格和权限
- `POST /api/file/searchFile`：搜索文件 / 查看文件列表及上传状态
- `POST /api/file/playTicket`：申请短期视频播放票据（本版新增）
- `GET /api/file/play/{fileId}?ticket=...`：带 Range 的流式播放接口（本版新增）
- `POST /api/file/downloadTicket`：申请短期文件下载票据（本版新增）
- `GET /api/file/download/{fileId}?ticket=...`：以附件形式流式下载文件（本版新增）
- 与上述接口相关的存储、去重、状态流转、事务一致性、校验、权限和票据鉴权设计
- 所需的数据表调整与配置调整

**本设计不包含：**

- 批量下载、下载限速、专用断点续传客户端；单文件下载接口本身支持 HTTP Range，可供浏览器/下载器断点续传
- 视频转码、HLS/DASH 自适应流；本版只播放浏览器原生支持的视频容器
- 充值、第三方支付、退款等交易系统自身功能；交易接口、余额结算和购买校验规则见 [transaction-design.md](transaction-design.md)
- 评论、回复、标签接口；评论/回复接口设计见 [comment-design.md](comment-design.md)
- 帖子、帖子文件关联接口；帖子模块设计见 [post-design.md](post-design.md)
- 好友管理接口（“仅好友可见”依赖已有的 `tb_user_friend` 表）
- 管理员后台、内容审核、病毒扫描

> 除流式播放接口 `GET /api/file/play/{fileId}` 和下载接口 `GET /api/file/download/{fileId}` 使用短期访问票据鉴权外，其余文件接口都要求 JWT 登录。项目当前没有管理员角色，所有登录用户权限相同。

### 1.3 术语与约定

| 术语 | 含义 |
| --- | --- |
| `userId`（数字） | `tb_user_login.id`，登录表主键。接口中的数字 `userId`、`ownerId` 以及上传表单里的 `userId` 都指这个值 |
| `userId`（字符串） | 登录账号，JWT 的 `sub`，注册和登录接口里使用的 `userId`。它**不是**接口中的数字 `userId` |
| `fileId` | `tb_file_basic.file_id`，文件的对外业务标识，同时也是 `tb_file_info.file_id` |
| `ownerId` | `tb_file_info.owner_id`，文件所有者，关联 `tb_user_login.id` |
| 删除快照 | 文件被删除时写入 `tb_file_delete` 的一条记录，字段为 `id`、`file_id`、`file_url`、`create_time`、`update_time` |
| 文件收尾 | 上传请求返回后，把暂存文件移动到最终路径并将状态更新为 `1` 的后台步骤 |
| 文件列表 | 使用 `searchFile` 并传入当前用户 `ownerId` 得到的“我的文件”列表，可查看上传状态 |
| 播放票据 | 由 `playTicket` 接口签发的短期、单文件、单观看者的签名凭证，`purpose = file-play`，用于让 `<video>` 请求在不能携带 JWT 请求头的情况下访问播放流 |
| 下载票据 | 由 `downloadTicket` 接口签发的短期、单文件、单观看者的签名凭证，`purpose = file-download`，用于浏览器原生下载或下载器访问下载接口 |
| Range 请求 | 浏览器/下载器通过 `Range: bytes=...` 请求文件的一部分字节，服务端返回 `206 Partial Content`，用于边下边播、拖动进度或断点续传 |

### 1.4 与现有项目的关系

- `docs/database-init.sql` 已经定义 `tb_file_basic`、`tb_file_info`；当前 Java 代码只实现用户认证和用户资料业务接口，帖子/文件相关的实体、Mapper、Repository 仍保留，但帖子 Service/Controller 已移除，完整文件模块接口尚未实现。
- 文件模块不再使用逻辑删除。删除文件时先把 `id`、`file_id`、`file_url` 快照写入新增的 `tb_file_delete`（`create_time`、`update_time` 由数据库自动维护），再物理删除 `tb_file_info` 和 `tb_file_basic` 中的记录；`tb_file_basic.deleted` 字段不再参与文件业务，建议在实施时从建表语句中移除。
- 现有 `tb_file_basic` 只有 `0-上传中`、`1-上传完成` 两种状态。本设计建议增加 `2-上传失败`，原因见 [第 5.2 节](#52-枚举设计)。
- 运行时 `schema.sql` 保留 `tb_file_basic`、`tb_file_info` 和帖子相关表结构；文件相关的 Service/Controller 已移除，完整文件模块的 `tb_file_delete` 和本文其余文件接口尚未实现。

## 2. 原始设计的规范化

原始需求中有若干拼写、类型写法和路径格式需要统一。本文后续统一使用“规范写法”，前端如果已经按原始名称对接，可以在实施时一次性改名，或者在 Controller 中做兼容映射。

| 原始设计 | 本设计 | 说明 |
| --- | --- | --- |
| `post:/uploadFile` | `POST /api/file/uploadFile` | 沿用项目 `/api` 前缀，动作名不变 |
| `formatdata` | `multipart/form-data` | 表单上传的 Content-Type |
| `mulitpart:file` | 表单字段 `file` | multipart 文件字段 |
| `long:userId` | `Long userId` | 数字主键，不是登录账号字符串 |
| `string:filename` | `String fileName` | 文件名，与表字段 `file_name` 和现有 camelCase 风格一致 |
| `string:description` | `String description` | 文件描述 |
| `int:permission` | `Integer permission` | 0-所有人可见，1-仅好友可见，2-仅自己可见 |
| `bigdecimal:price` | `BigDecimal filePrice` | 与表字段 `file_price` 对应 |
| `delete:/deltedFile` | `DELETE /api/file/deleteFile` | 修正 `delted` 拼写，建议不要保留旧拼写 |
| `fileRequest` | `FileEditRequest` | 编辑请求 DTO |
| `fileResponse` | `FileInfoResponse` | 文件信息响应 DTO |
| `fileSeachRequest` | `FileSearchRequest` | 修正 `Seach` 拼写 |
| `List<FileInfoReponse>` | `List<FileInfoResponse>` | 修正 `Reponse` 拼写 |
| `Result.success<>` | `Result<FileUploadResponse>` 等 | 返回体带具体数据类型，见第 7 节；流式播放成功时直接返回二进制，不使用 `Result` |

> 路径前缀 `/api/file` 是本文的规范路径。若前端或网关已经固定为原始路径 `/uploadFile` 等，可以保留原始路径，接口语义不变；但建议在实现前统一路径和字段拼写，避免把拼写错误长期固化到接口契约中。
>
> `playTicket`、`play`、`downloadTicket`、`download` 是本版为在线视频播放和文件下载新增的接口，没有原始设计中的对应项；其余原始接口的映射见上表。

## 3. 设计决策摘要

| 主题 | 本设计的决策 |
| --- | --- |
| 认证 | 除播放流、下载流接口外，其余接口都要求 JWT 登录；播放/下载流接口使用短期访问票据鉴权，文件所有者/观看者/下载者由票据和 Token 确定 |
| 上传所有者 | 表单 `userId` 保留，但必须等于当前登录用户的数字主键，否则返回 403 |
| 大小限制 | 单文件 `≤ 200MB`（`209,715,200` 字节），恰好 200MB 允许，超过拒绝；空文件拒绝 |
| 去重算法 | SHA-256，小写十六进制字符串，长度 64，正好匹配 `file_hash VARCHAR(64)` |
| 去重范围 | 全局按 `tb_file_basic.file_hash` 唯一索引去重；存在 `file_status` 为 `0` 或 `1` 的同 HASH 记录时拒绝上传；不向调用方暴露已有文件的所有者或名称 |
| 上传流程 | 请求线程完成校验、暂存、HASH、去重和建记录；提交事务后异步收尾；接口立即返回 `fileStatus = 0` |
| 上传状态 | 保留 `0-上传中`、`1-上传完成`，新增 `2-上传失败` |
| 删除 | 先写入 `tb_file_delete` 删除快照（`id`、`file_id`、`file_url`，时间字段由数据库自动维护），再物理删除 `tb_file_info` 和 `tb_file_basic` 记录；仅所有者可删除 |
| 删除与引用 | 如果文件已被交易、标签或帖子引用，保留现有外键并拒绝删除（409）；这些模块的后续策略见第 13 节 |
| 编辑 | 全量更新 `fileName`、`description`、`permission`、`filePrice`，只允许编辑自己且已上传完成的文件，文件二进制内容不可编辑 |
| 搜索 | 无参数返回当前用户可见且已完成的最近 10 个文件；按权限过滤；传入 `ownerId = 当前用户` 时进入“我的文件”模式，可查看上传中/失败状态 |
| 存储 | 文件保存到独立于 `/uploads/**` 的私有存储目录，接口不返回物理路径和 HASH |
| 视频播放 | 通过 `playTicket` 申请短期票据，再用 `GET /api/file/play/{fileId}?ticket=...` 内联播放；支持 Range（200/206/416），视频以流式方式输出，不整块读入内存 |
| 文件下载 | 通过 `downloadTicket` 申请短期票据，再用 `GET /api/file/download/{fileId}?ticket=...` 以附件、`application/octet-stream` 流式下载；支持 Range（200/206/416），不整块读入内存 |
| 访问票据 | 播放票据和下载票据共用同一套签名密钥和校验组件，通过 `purpose`（`file-play` / `file-download`）区分，不能互换使用 |
| 播放格式 | 首版只允许浏览器原生支持容器的白名单（MP4/WebM 等），按 `file_url` 扩展名映射 `Content-Type`；MKV/AVI 等需转码，转码/HLS 不在本版 |
| 付费文件 | 浏览/在线播放免费（可见用户无需购买，所有者和已购买用户保留访问）；下载需要成功购买记录；免费文件下载按可见性；购买后权限不受后续权限/价格变化影响，详见 [transaction-design.md](transaction-design.md) |
| 删除与 HASH 兼容 | 物理删除 `tb_file_basic` 记录后 `file_hash` 唯一约束自然释放，相同内容可以重新上传；不使用逻辑删除或生成列 |

> 浏览/在线播放免费仅指不收取购买费用，不改变登录、可见性和文件状态要求；付费文件的下载仍需要成功购买记录。

## 4. 总体架构

### 4.1 分层与模块职责

沿用项目现有的依赖方向：

```text
starter ──▶ web ──▶ service ──▶ repository ──▶ mapper ──▶ entity
               │          │
               └──────────┴──▶ sdk
```

| 模块 | 新增内容 | 职责 |
| --- | --- | --- |
| `entity` | `FileBasic`、`FileInfo`、`FileDelete`、`FileStatus`、`FilePermission`，以及搜索联表查询的投影对象 | 数据库实体与枚举；查询投影不依赖 `sdk` |
| `mapper` | `FileBasicMapper`、`FileInfoMapper`、`FileDeleteMapper`，搜索联表 SQL | MyBatis-Plus Mapper；搜索使用自定义 SQL |
| `repository` | `FileBasicRepository`、`FileInfoRepository`、`FileDeleteRepository` 及实现类 | 封装 Mapper；提供删除快照、物理删除、去重查询、状态条件更新、搜索查询 |
| `sdk` | `FileUploadRequest`、`FileEditRequest`、`FileDeleteRequest`、`FileSearchRequest`、`FileUploadResponse`、`FileInfoResponse`、`FilePlayTicketRequest`、`FilePlayTicketResponse`、`FileDownloadTicketRequest`、`FileDownloadTicketResponse`、文件异常类 | 对外契约，不依赖 Spring Web |
| `service` | `FileServiceImpl`、`FileStorageService`、`FileFinalizeService`（可选的 `FileRecoveryJob`）、`FilePlaybackService`、`FileDownloadService`、`FileAccessTicketService` | 业务校验、所有权校验、流式暂存与 HASH、事务、异步收尾、搜索业务、播放/下载票据签发与校验、播放入口和下载入口解析 |
| `web` | `FileController`、`FilePlaybackController`、`FileDownloadController` | `FileController` 提供原有四个接口及 `playTicket`/`downloadTicket`；`FilePlaybackController` 处理播放流，`FileDownloadController` 处理下载流的 Range 请求和附件响应 |
| `starter` | 文件存储配置、访问票据配置、异步收尾线程池、`SecurityConfig` 放行播放/下载流路径、异常映射、运行时建表脚本 | 基础设施装配 |

说明：

- `MultipartFile` 只出现在 `web` 层参数中；`sdk` 的 `FileUploadRequest` 只承载 `userId`、`fileName`、`description`、`permission`、`filePrice` 等文本字段，避免 `sdk` 依赖 Spring Web。
- 上传文件的流式读写、HASH 计算放在 `FileStorageService`，业务编排放在 `FileServiceImpl`。
- 搜索联表结果由 Mapper 返回投影对象，由 `service` 映射为 `FileInfoResponse`，遵守 `repository/mapper` 不依赖 `sdk` 的现有约束。
- 播放/下载接口拆成两条链路：`playTicket`/`downloadTicket` 由已登录用户调用对应的 `FilePlaybackService`/`FileDownloadService`，再由 `FileAccessTicketService` 使用 `purpose` 区分并签发短期票据；`FilePlaybackController`/`FileDownloadController` 校验票据并解析 `file_url`、`Content-Type`、文件大小，再由 Web 层使用 `Resource`/`ResourceRegion` 输出流。`service` 不直接返回 Spring Web 的 `ResponseEntity`，便于以后复用到对象存储。
- 异步收尾和请求线程不要放在同一个 Bean 中自调用，避免 `@Async` 代理不生效；建议使用独立的 `FileFinalizeService` 或直接向命名线程池提交任务。

### 4.2 典型调用链

```mermaid
flowchart LR
    C[客户端] -->|JWT + 原四个接口/票据申请| W[web: FileController]
    W --> S[service: FileServiceImpl]
    W -->|playTicket| PS[service: FilePlaybackService]
    W -->|downloadTicket| DS[service: FileDownloadService]
    S --> ST[FileStorageService]
    S --> R[repository]
    R --> M[mapper]
    M --> DB[(MySQL)]
    S -->|afterCommit 提交任务| F[FileFinalizeService]
    F --> ST
    F --> R
    ST --> FS[(私有文件目录)]
    C -->|GET play + ticket + Range| PB[web: FilePlaybackController]
    PB --> PS
    C -->|GET download + ticket + Range| DW[web: FileDownloadController]
    DW --> DS
    PS --> T[FileAccessTicketService]
    DS --> T
    PS --> R
    PS --> ST
    DS --> R
    DS --> ST
```

## 5. 数据模型与数据库调整

### 5.1 涉及的数据表

| 表 | 作用 | 关键字段 |
| --- | --- | --- |
| `tb_file_basic` | 文件基础信息、物理存储、大小、HASH、上传状态 | `file_id`、`file_url`、`file_status`、`file_size`、`file_hash` |
| `tb_file_info` | 文件展示信息、所有者、权限、价格、浏览下载计数 | `info_id`、`file_id`（唯一）、`file_name`、`description`、`owner_id`、`permission`、`file_price` |
| `tb_file_delete`（新增） | 文件删除快照 | `id`、`file_id`、`file_url`、`create_time`、`update_time` |
| `tb_user_login` | 所有者用户 | `id`，被 `tb_file_info.owner_id` 引用 |
| `tb_user_friend` | “仅好友可见”判定 | `user_id`、`friend_id` |
| `tb_post_file` | 帖子文件关联（引用保护） | `id`、`post_id`、`file_id`、`file_order`；`post_id`、`file_id` 外键 |

关系约定：

- 一个文件对应一条 `tb_file_basic` 和一条 `tb_file_info`，通过 `file_id` 一对一关联；对外统一使用 `fileId`。
- 文件所有者只保存在 `tb_file_info.owner_id`，`tb_file_basic` 本身没有所有者字段。
- 文件模块使用物理删除：删除时先把 `tb_file_basic.file_url` 与 `file_id` 写入 `tb_file_delete`，再删除 `tb_file_info`、`tb_file_basic` 记录。删除后文件表里没有该记录，因此 `tb_file_info` 不需要 `deleted` 字段，`tb_file_basic.deleted` 也不再参与文件业务。
- `tb_transaction_info`、`tb_file_tag`、`tb_post_file` 都通过外键引用 `tb_file_basic.file_id`。物理删除文件记录前必须检查这些引用；本设计当前选择“存在引用则拒绝删除”，不删除或修改交易、标签、帖子关联记录，也不移除它们的外键。
- `tb_comment_info` 已改为通过 `post_id` 关联帖子（见 [comment-design.md](comment-design.md)），不再引用 `tb_file_basic.file_id`，因此文件删除的引用检查不包含评论或回复；评论的保留与清除由帖子、评论模块负责。
- `tb_post_info` 由帖子系统使用逻辑删除（`deleted = 0` 表示删除，`1` 表示未删除，见 [post-design.md](post-design.md)）。逻辑删除后帖子行仍留在 `tb_post_info` 中，`tb_post_file` 的关联行也不会删除，当前文件删除引用检查仍会把关联行视为引用并返回 `409`；文件删除不会级联删除帖子或关联记录。
- `tb_file_delete` 不对 `tb_file_basic` 建外键（因为 `tb_file_basic` 的记录随后会被删除），只保存删除瞬间的 `file_id`、`file_url` 快照。

### 5.2 枚举设计

#### 文件状态 `FileStatus`

| 值 | 枚举名 | 含义 | 说明 |
| --- | --- | --- | --- |
| `0` | `UPLOADING` | 上传中 | 记录已创建，等待异步收尾（移动文件并更新状态）；只有所有者能在“我的文件”模式看到；参与 HASH 去重 |
| `1` | `COMPLETED` | 上传完成 | 最终文件已就位，可按权限被搜索到；参与 HASH 去重 |
| `2` | `FAILED` | 上传失败 | 收尾失败或超时回收；只有所有者能看到；记录仍占用 `file_hash`。用户再次上传相同内容或主动删除该记录时，都会先写入 `tb_file_delete` 快照并物理删除该失败记录；重新上传时随后创建新记录 |

> `2-上传失败` 是对现有表注释的扩展。现有 `tb_file_basic.file_status` 注释只写了 `0-上传中，1-上传完成`，实施时同步修改 `docs/database-init.sql`、`starter/src/main/resources/schema.sql` 和建表注释。

#### 文件权限 `FilePermission`

| 值 | 枚举名 | 含义 |
| --- | --- | --- |
| `0` | `PUBLIC` | 所有人可见（实际指所有已登录用户；未登录用户不能申请播放/下载票据） |
| `1` | `FRIENDS` | 仅好友可见（所有者本人 + 好友） |
| `2` | `SELF` | 仅自己可见（仅所有者本人） |

实体枚举建议参照 `UserGender` 的实现：使用 `@EnumValue` 标注数据库值，并提供 `fromCode(Integer)` 做入参校验。

### 5.3 状态流转

```mermaid
stateDiagram-v2
    [*] --> 上传中: 暂存 + HASH 通过 + 插入记录(status=0)
    上传中 --> 上传完成: 异步收尾成功(status=1)
    上传中 --> 上传失败: 收尾失败或超时回收(status=2)
    上传中 --> 已删除: 写入删除快照并删除文件表记录
    上传完成 --> 已删除: 写入删除快照并删除文件表记录
    上传失败 --> 已删除: 写入删除快照并删除文件表记录
    已删除 --> [*]
```

说明：

- `已删除` 不是 `file_status` 的取值，也不是 `tb_file_basic.deleted` 标记。删除后 `tb_file_basic`、`tb_file_info` 中已经没有该文件记录，只在 `tb_file_delete` 中保留一条快照。
- 只有 `上传完成` 状态允许编辑文件信息。
- 编辑、删除在查询校验后仍要使用条件更新/条件删除，并校验所有者（编辑还要求 `file_status = 1`）；如果影响 0 行，应重新读取文件状态并按 404/403/409 返回，避免校验后被并发删除或状态变化。
- 删除接口对 `上传中`、`上传完成`、`上传失败` 都可用：对 `上传中` 相当于取消并触发收尾清理，对 `上传失败` 相当于清理失败记录。
- `上传中` 只能由初始化插入产生，`上传完成/上传失败` 由收尾任务通过条件更新产生；上传失败后重新上传相同内容时，服务端会先把失败记录写入 `tb_file_delete` 并删除旧记录，再创建新记录，新记录使用新的 `file_id`。

### 5.4 文件删除表与物理删除

原设计中的“逻辑删除 + 生成列唯一索引”方案不再使用。按确认的方案，新建文件删除表 `tb_file_delete`：删除文件时先写入被删除文件的快照（`id`、`file_id`、`file_url`，`create_time`/`update_time` 由数据库自动维护），再删除 `tb_file_info` 和 `tb_file_basic` 中的对应记录。`tb_file_basic.file_hash` 的原始唯一索引保留不变，文件记录物理删除后 HASH 自然释放，用户可以重新上传相同内容。

#### 5.4.1 删除表结构

```sql
CREATE TABLE IF NOT EXISTS tb_file_delete (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '删除记录ID',
    file_id BIGINT NOT NULL COMMENT '被删除文件ID（原 tb_file_basic.file_id）',
    file_url VARCHAR(512) NOT NULL COMMENT '被删除文件的物理存储引用（删除瞬间的快照）',
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间',
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_file_delete_file_id (file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='文件删除快照表';
```

字段和约束说明：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `BIGINT` | 删除记录主键，自增 |
| `file_id` | `BIGINT` | 被删除文件的原 `tb_file_basic.file_id`；唯一索引防止同一文件重复写入删除快照 |
| `file_url` | `VARCHAR(512)` | 删除瞬间从 `tb_file_basic.file_url` 复制的物理文件引用，用于后续清理或审计 |
| `create_time` | `DATETIME(6)` | 创建时间，插入时由数据库默认值填充 |
| `update_time` | `DATETIME(6)` | 最后更新时间，插入时填充，记录被更新时由数据库自动更新 |

- 这里确认的“引用”是文件在存储层的引用 `file_url`，不是交易、标签、帖子关联表的外键引用。表在需求的 `id`、`file_id`、`file_url` 三个字段基础上，按项目现有表约定增加 `create_time`、`update_time`；如后续需要删除人、清理状态等信息，再评审增加。
- `tb_file_delete` 不建指向 `tb_file_basic` 的外键，因为快照写入后 `tb_file_basic` 的记录就会被删除。
- `file_url` 不唯一；不同文件理论上可能有不同 UUID 路径，即使内容相同也会生成不同的存储引用。
- `file_id` 唯一：`tb_file_basic.file_id` 自增且不复用，同一个原文件只应产生一条删除快照。

#### 5.4.2 删除步骤与一致性

1. 在事务中按 `file_id` 查询 `tb_file_basic JOIN tb_file_info`，校验文件存在、所有者为当前用户。
2. 检查引用表：如果 `tb_transaction_info`、`tb_file_tag`、`tb_post_file` 中存在该 `file_id`，则不能删除，抛出 409。现有外键也会阻止物理删除，应用层先检查以返回明确提示。
3. 从 `tb_file_basic` 读取 `file_url`，向 `tb_file_delete` 插入一条 `(file_id, file_url)` 快照。
4. 删除 `tb_file_info` 中对应记录（它是 `tb_file_basic` 的子表，必须先删）。
5. 删除 `tb_file_basic` 中对应记录。此时 `file_hash` 不再占用唯一索引，相同内容可以重新上传。
6. 事务提交后，可以使用快照中的 `file_url` 异步清理物理文件；物理文件清理失败不影响文件表记录已删除，`tb_file_delete` 保留的快照可用于重试或审计。

一致性要点：

- 快照写入和两个文件表删除必须在同一个事务中；任意一步失败都回滚，不会出现“文件记录已删但没有快照”或“有快照但文件记录还在”的半完成状态。
- 如果在应用层检查引用之后、真正删除之前有并发请求新增了交易/标签/帖子关联，数据库外键会阻止删除；捕获完整性异常后回滚事务并返回 409 即可。
- 删除 `上传中` 的文件时，收尾任务可能仍在运行；收尾任务更新或读取不到文件记录时应清理自己产生的暂存/最终文件，不能把已删除文件重新标记为完成，详见第 8.3 节。
- 删除只负责移除文件表和释放 HASH；物理文件清理异步执行，`tb_file_delete` 记录当前保留，不随文件表删除而删除。

#### 5.4.3 上传失败记录的处理

上传失败（`file_status = 2`）的记录仍在 `tb_file_basic` 中，因此仍占用 `file_hash`。为了允许用户用相同内容重试，且不改动 `uk_tb_file_basic_file_hash`：

- 用户主动删除失败文件时，走第 7.4 节的删除接口：先写删除快照，再删除文件表记录。
- 用户再次上传相同内容时，服务端在本次上传的事务中检测到失败记录后，先检查其引用关系，然后写入 `tb_file_delete` 快照并删除旧的 `tb_file_info`、`tb_file_basic` 记录，再插入新的上传记录。旧失败记录消失，新记录使用新的 `file_id`，状态从 `0` 开始；旧快照中的 `file_url` 同样进入物理文件清理流程。
- 多个重试请求并发时，由 `tb_file_delete.file_id` 唯一索引和 `tb_file_basic.file_hash` 唯一索引保证只有一个成功，其余请求回滚并返回 409。

#### 5.4.4 与现有表和外键的关系

- `tb_transaction_info`、`tb_file_tag`、`tb_post_file` 继续保留对 `tb_file_basic.file_id` 的外键；本次不修改它们的外键，也不级联删除交易、标签、帖子关联。
- 因此当前版本只允许删除**没有任何交易/标签/帖子引用**的文件；有引用时返回 409。后续如果希望删除有引用的文件，需要由交易/标签/帖子模块先明确数据归档或保留策略，再调整外键或删除表结构。
- `tb_file_basic.deleted` 在文件模块中不再使用。建议在实施时从 `tb_file_basic` 建表语句中删除该列和 `idx_tb_file_basic_deleted` 索引；若暂不改列，则文件模块不再读写它，不能再用它判断文件是否存在。

#### 5.4.5 实施时需要同步修改

- [docs/database-init.sql](../docs/database-init.sql)：新增 `tb_file_delete`；`tb_file_basic` 删除 `deleted` 列及索引；`file_status` 注释增加 `2-上传失败`；保留 `uk_tb_file_basic_file_hash`。
- 当前 `starter/src/main/resources/schema.sql` 和 `starter/src/test/resources/schema-test.sql` 已包含 `tb_file_basic`、`tb_file_info`；实现本设计的删除能力时再加入 `tb_file_delete`。
- `docs/er-diagram.md` 同步补充 `tb_file_delete` 并移除文件表的逻辑删除说明。
- 运行时 `schema.sql` 已包含 `tb_file_basic`、`tb_file_info` 及帖子相关表；本设计需要的 `tb_file_delete` 等尚未加入。建表顺序为先 `tb_file_basic`、再 `tb_file_info`，`tb_file_delete` 无外键依赖。

### 5.5 索引建议

以下索引用于搜索和列表场景，属于性能优化建议，不影响接口语义；实施时结合实际数据量和 `EXPLAIN` 结果决定：

```sql
ALTER TABLE tb_file_basic
    ADD KEY idx_tb_file_basic_status_create_time (file_status, create_time);

ALTER TABLE tb_file_info
    ADD KEY idx_tb_file_info_owner_create_time (owner_id, create_time);

ALTER TABLE tb_file_info
    ADD KEY idx_tb_file_info_permission_create_time (permission, create_time);
```

说明：

- 默认搜索按 `tb_file_basic.create_time DESC` 排序，并按 `file_status` 过滤，复合索引可以避免大范围排序。
- `tb_file_delete` 已有主键 `id` 和唯一索引 `uk_tb_file_delete_file_id`，无需额外索引。
- `file_hash` 的全局唯一性由原有 `uk_tb_file_basic_file_hash` 承担，用于并发去重，不需要生成列。
- `keyword` 使用 `LIKE '%keyword%'` 模糊匹配时无法使用普通 B+ 树索引；文件量很大时可后续评估 MySQL `ngram` 全文索引，本设计不强制。

## 6. 文件存储设计

### 6.1 存储目录与路径

新增独立的文件存储根目录，默认 `file-data/`，通过 `app.file.storage-dir` 配置：

```text
file-data/
├─ .staging/                       # 上传暂存区
│  └─ <uuid>.part
└─ files/                          # 最终文件区
   └─ <yyyy>/<MM>/<uuid>.<ext>
```

- `tb_file_basic.file_url` 保存**相对存储根目录的路径**，例如 `files/2026/12/9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d.pdf`。
- 存储路径由服务端生成，**不使用客户端传来的文件名拼接路径**。
- 扩展名从上传时的文件扩展名中提取（实现时固定一个来源，建议取上传表单 `fileName` 的扩展名），只保留字母数字扩展名（如 `pdf`、`mp4`），否则不保留扩展名；最终文件名主体使用去掉连字符的 UUID。`file_url` 生成后不随后续编辑 `fileName` 改变，播放接口以此扩展名判断 `Content-Type`。
- `file_url` 在插入 `tb_file_basic` 时即写入最终相对路径，即使此时文件还在暂存区；`file_status = 0` 表示该路径尚不可用，收尾任务完成后才变为 `1`。
- 删除文件时，`file_url` 会连同 `file_id` 复制到 `tb_file_delete` 作为删除快照，然后再删除 `tb_file_info`、`tb_file_basic` 记录；快照保留物理文件引用，供后续清理和审计。
- 暂存区和最终文件区放在同一个文件系统根目录下，收尾时可以使用原子移动（`Files.move`，优先 `ATOMIC_MOVE`），移动完成后同一存储根目录下的路径即可用。
- 不要把用户文件目录配置到 `app.upload.dir`（默认 `uploads/`）下，因为 `UploadResourceConfig` 会将 `/uploads/**` 全部公开映射到该目录。两者必须隔离，见 [第 6.3 节](#63-私有存储与静态资源隔离)。

### 6.2 HASH 与流式处理

- 算法：**SHA-256**，输出小写十六进制字符串，长度 `64`，与 `tb_file_basic.file_hash VARCHAR(64)` 匹配。
- 计算方式：使用 `MessageDigest`（或 `DigestOutputStream`）在写入暂存文件的同时流式计算，一遍完成，不对 200MB 文件调用 `getBytes()` 或加载到内存。
- 校验大小：以实际读到的字节数为准，不信任客户端 `Content-Length`；读取过程中一旦超过 200MB，立即中止并清理暂存文件。
- 空文件（0 字节）不允许上传。
- 计算完成后，用 HASH 查询 `tb_file_basic` 中是否已有相同记录：状态 `0/1` 为重复，状态 `2` 的失败记录按第 5.4.3 节归档删除后再继续，见上传流程。
- 不使用 MD5：MD5 存在碰撞风险，SHA-256 更符合“相同内容去重”的安全性要求；列长度已经按 64 位哈希预留。

### 6.3 私有存储与静态资源隔离

现有头像保存在 `app.upload.dir`（默认 `uploads/`），并且 `/uploads/**` 在 `SecurityConfig` 中被无条件放行。用户文件绝不能使用这条静态映射路径，否则公开、好友、仅自己三种权限都形同虚设。

因此：

- 用户文件保存到独立的 `app.file.storage-dir`，不映射为静态资源。
- 本设计的搜索、编辑响应**不返回** `fileUrl` 和 `fileHash`，只返回业务字段；播放/下载接口返回文件字节流，同样不暴露存储路径。
- 播放接口必须通过 `playTicket` 签发的短期票据鉴权，并重新校验 `tb_file_basic`/`tb_file_info` 记录是否存在、`file_status = 1`、权限（公开/好友/自己，另包含所有者/已购买访问权）和格式白名单，但**不把购买作为播放前置条件**（可见用户播放免费，已购买用户保留访问权）；下载接口必须通过 `downloadTicket` 签发的票据鉴权，执行记录/状态/权限/付费校验，但下载接口不限制文件类型，并强制以附件方式返回。两者都不能直接映射静态路径访问。
- 删除文件后，已签发播放/下载票据的后续 Range/流请求会因文件记录不存在而返回 `404`；已开始的流可能读取到本次响应结束。历史下载链接不能因为物理文件仍在磁盘上就可访问；后续所有访问都必须使用带鉴权的接口，而不是静态资源路径。
- 物理文件在数据库删除事务提交后异步清理；即使清理失败或尚未完成，文件表记录也已删除，`tb_file_delete` 保留的 `file_url` 可用于重试清理。Windows 等环境清理被播放/下载中的文件占用时，清理任务需要稍后重试。

### 6.4 存储抽象与部署限制

- `FileStorageService` 封装暂存、HASH、移动到最终路径、解析播放/下载路径、删除暂存/最终文件等操作；后续接入对象存储时替换实现即可，业务层不直接拼路径。
- 当前本地磁盘方案适用于单实例部署，视频播放和文件下载都直接从本机磁盘流式读取。多实例部署时，各节点本地磁盘不共享，上传暂存、异步收尾和后续的播放/下载 Range 请求都必须能访问同一个文件；需要改为共享文件系统或对象存储方案。
- 建议在 `.gitignore` 中增加 `file-data/`（或实际配置的存储根目录），避免本地运行产生的文件被提交。

## 7. 接口设计

### 7.1 通用约定

- 服务地址：`http://localhost:8080`
- 统一前缀：`/api/file`
- 认证：除 `GET /api/file/play/{fileId}`、`GET /api/file/download/{fileId}` 外，其余接口都需要请求头 `Authorization: Bearer <token>`，未认证返回 `401`；播放/下载流接口使用 `playTicket`/`downloadTicket` 签发的短期票据鉴权，不要求 JWT 请求头，`playTicket`/`downloadTicket` 本身仍需 JWT
- 响应：业务接口统一使用 `Result<T>`；成功 HTTP 状态码 `200`、`code = 200`、`message = 操作成功`；失败时 HTTP 状态码与 `code` 一致。播放/下载成功时直接返回二进制（`200` 完整内容或 `206` 部分内容），不使用 `Result`；播放/下载错误仍可返回 `Result` JSON
- 时间：ISO 8601 UTC 字符串，例如 `2026-12-27T10:00:00Z`
- 字段命名：camelCase，与表字段一一对应
- 文件所有者：以 Token 对应的 `tb_user_login.id` 为唯一依据；接口中出现数字 `userId` 时只用于校验身份一致性，不能用来指定上传给他人

### 7.2 接口总览

| 方法 | 规范路径 | 原始设计 | 请求类型 | 响应 |
| --- | --- | --- | --- | --- |
| `POST` | `/api/file/uploadFile` | `POST /uploadFile` | `multipart/form-data` | `Result<FileUploadResponse>` |
| `DELETE` | `/api/file/deleteFile` | `DELETE /deltedFile` | `application/json` | `Result<Void>` |
| `POST` | `/api/file/editFileInfo` | `POST /editFileInfo` | `application/json` | `Result<FileInfoResponse>` |
| `POST` | `/api/file/searchFile` | `POST /searchFile` | `application/json`，允许无请求体 | `Result<List<FileInfoResponse>>` |
| `POST` | `/api/file/playTicket` | 本版新增 | `application/json` | `Result<FilePlayTicketResponse>` |
| `GET` | `/api/file/play/{fileId}?ticket=...` | 本版新增 | 无请求体，可带 `Range` 请求头 | 二进制流（`200`/`206`）或错误 `Result` |
| `POST` | `/api/file/downloadTicket` | 本版新增 | `application/json` | `Result<FileDownloadTicketResponse>` |
| `GET` | `/api/file/download/{fileId}?ticket=...` | 本版新增 | 无请求体，可带 `Range` 请求头 | 附件二进制流（`200`/`206`）或错误 `Result` |

### 7.3 上传文件

```http
POST /api/file/uploadFile
Content-Type: multipart/form-data
Authorization: Bearer <token>
```

权限：需要登录，只能上传到自己名下。

#### 7.3.1 表单字段

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `file` | file | 是 | 文件内容；`1` 字节 ≤ 大小 ≤ `209,715,200` 字节（200MB）；不限制扩展名和 MIME 类型 |
| `userId` | number | 是 | 当前登录用户的数字主键 `tb_user_login.id`，必须与 Token 对应用户一致，否则 `403` |
| `fileName` | string | 是 | 去除首尾空格后长度 1–255；不能包含 `/`、`\` 或控制字符；仅作为展示文件名，不参与存储路径 |
| `description` | string | 否 | 长度 ≤ 512；可为空 |
| `permission` | number | 是 | 只能是 `0`、`1`、`2` |
| `filePrice` | number | 是 | 非负，最多两位小数，整数部分最多 16 位（对应 `DECIMAL(18,2)`） |

说明：

- `fileName` 与 multipart 的原始文件名是两回事。服务端以 `fileName` 作为展示名，忽略客户端原始文件名中的路径部分；存储路径完全由服务端生成。
- `userId` 保留是为了兼容原始接口设计。服务端最终以 Token 解析出的用户为准，参数不匹配时返回 `403`，避免越权替他人上传。
- 200MB 按二进制换算：`200 × 1024 × 1024 = 209,715,200` 字节。恰好 200MB 允许上传，超过 1 字节即拒绝。
- 原设计未明确 `permission`、`filePrice` 的默认值，本设计一律设为必填，避免用户漏传时意外公开文件或产生错误价格。如果产品希望免费文件默认 `filePrice = 0.00`、私有文件默认 `permission = 2`，可在评审后改为可选并明确默认值，但必须写进接口文档。

#### 7.3.2 处理流程

```mermaid
sequenceDiagram
    autonumber
    actor Client as 客户端
    participant Controller as FileController
    participant Service as FileServiceImpl
    participant Storage as FileStorageService
    participant DB as MySQL
    participant Worker as FileFinalizeService

    Client->>Controller: POST /api/file/uploadFile
    Controller->>Service: upload(principal, request, file)
    Service->>Service: 鉴权、参数校验、大小预检、userId 一致性校验
    Service->>Storage: 流式写入暂存区并计算 SHA-256
    Storage-->>Service: stagingPath、hash、actualSize
    Service->>DB: 按 file_hash 查询 tb_file_basic
    alt 存在状态为 0 或 1 的相同 HASH 记录
        Service->>Storage: 删除暂存文件
        Service-->>Controller: 抛出 FileAlreadyExistsException
        Controller-->>Client: 409 Result.error
    else 无记录，或只有状态为 2 的失败记录
        opt 存在状态为 2 的失败记录
            Service->>DB: 写入 tb_file_delete 快照并删除旧 tb_file_info/tb_file_basic
        end
        Service->>DB: 事务插入新 tb_file_basic(status=0) + tb_file_info
        DB-->>Service: 提交成功
        Service->>Worker: afterCommit 提交收尾任务
        Service-->>Controller: FileUploadResponse(fileStatus=0)
        Controller-->>Client: 200 Result.success
        Worker->>Storage: staging 移动到最终路径
        Worker->>DB: 条件更新 status=0 -> 1
    end
```

详细步骤：

1. Spring Security 校验 JWT；`principal.getName()` 是登录账号字符串，通过用户仓库解析出当前有效用户的数字主键 `id` 并检查账号未被逻辑删除。
2. 校验 `file` 非空、大小为 `1..209,715,200` 字节；如果 Spring multipart 层已因超限拒绝请求，由全局异常处理器转换为统一的 400 响应。
3. 校验 `userId` 等于当前登录用户数字主键，否则抛出 `ForbiddenException`（403）；校验 `fileName`、`description`、`permission`、`filePrice`。
4. 生成最终存储路径（UUID + 规范化扩展名），以流式方式把上传内容写入暂存文件，同时计算 SHA-256 并统计实际字节数。写入失败或大小超限时删除暂存文件并返回相应错误。
5. 按 HASH 查询 `tb_file_basic`：
   - 如果存在 `file_status = 0` 或 `1` 的相同 HASH 记录，删除暂存文件，返回 409，不插入任何记录；
   - 如果只有 `file_status = 2` 的上传失败记录，进入第 6 步事务时先归档删除该失败记录；
   - 如果没有相同 HASH 记录，正常插入新记录。
6. 在一个本地事务中处理去重并插入 `tb_file_basic` 和 `tb_file_info`：
   - 若第 5 步发现失败记录：检查其是否存在交易/标签/帖子引用，写入 `tb_file_delete` 快照（`file_id`、`file_url`，`create_time`/`update_time` 使用默认值），再删除旧 `tb_file_info`、旧 `tb_file_basic`；
   - 插入新 `tb_file_basic`：`file_url` 写入最终相对路径，`file_status = 0`，`file_size = actualSize`，`file_hash = sha256`；
   - 插入新 `tb_file_info`：`file_id`、`file_name`、`description`、`owner_id = 当前用户 id`、`permission`、`file_price`，浏览量/下载量使用默认值 0；
   - `tb_file_basic.file_hash` 的唯一索引是并发去重的最终保障。如果插入或归档时抛出 `DuplicateKeyException` / `DataIntegrityViolationException`，回滚事务、删除暂存文件，并转换为 409；旧失败记录若已回滚则保持原状。
7. 事务提交后（`TransactionSynchronization.afterCommit`）把收尾任务提交给有界线程池；不要在事务提交前提交，否则可能出现“异步先执行、事务回滚”或更新阻塞。
8. 请求线程立即返回 `Result.success(FileUploadResponse)`，此时 `fileStatus = 0`。HTTP 上传的网络传输进度由客户端展示；服务端的 `0-上传中` 表示请求体已接收、正在做异步文件收尾，不表示 HTTP 传输进度。
9. 收尾任务把暂存文件移动到最终路径，然后条件更新：
   ```sql
   UPDATE tb_file_basic
   SET file_status = 1
   WHERE file_id = #{fileId}
     AND file_status = 0
   ```
   如果文件记录已被删除，更新影响 0 行，收尾任务需要清理自己产生的最终文件。更新成功表示上传完成，返回给用户的文件列表从此可以看到 `fileStatus = 1`。
10. 收尾失败（磁盘错误、移动失败等）时，条件更新 `file_status = 2`（仅当仍为 `0` 且记录存在）；清理暂存文件，记录错误日志。失败记录仍占用 `file_hash`，但用户再次上传相同内容时会自动走第 5.4.3 节的归档删除流程；也可以主动调用删除接口清理该失败记录。
11. 用户通过 `POST /api/file/searchFile` 并传入 `ownerId = 当前用户 id` 查看“我的文件”列表及上传状态；如果只需要看仍在处理的文件，可传 `fileStatus = 0`。

#### 7.3.3 成功响应

```json
{
  "code": 200,
  "data": {
    "fileId": 10001,
    "fileName": "2026年度报告.pdf",
    "fileStatus": 0,
    "createTime": "2026-12-27T10:00:00Z"
  },
  "message": "操作成功"
}
```

- 原始设计写的是 `Result.success<>`，本文补充 `FileUploadResponse`，至少返回 `fileId` 和 `fileStatus`，否则前端无法定位刚创建的文件，也无法判断是否还在收尾。
- 响应中的 `fileStatus` 是请求返回时刻的状态，通常为 `0`；收尾很快时，紧接着查询列表可能已经是 `1`，最终状态以查询结果为准。
- `createTime` 来自 `tb_file_basic.create_time`（上传记录创建时间）。

#### 7.3.4 错误响应

| HTTP 状态码 / `code` | `message` 示例 | 触发场景 |
| --- | --- | --- |
| `400` | `缺少必要的请求参数` | 缺少 `file` 表单字段 |
| `400` | `文件内容不能为空` | 上传 0 字节文件 |
| `400` | `文件大小不能超过 200MB，无法上传` | 单文件超过 200MB，或整个 multipart 请求超过配置上限 |
| `400` | `请求参数校验失败`（`data` 为字段错误映射） | `fileName` 为空/过长/含非法字符、`description` 超过 512、`permission` 非 0/1/2、`filePrice` 为空/为负/小数位超限等 |
| `400` | `请求参数错误` | 数字、金额等表单字段格式无法转换，或 multipart 格式错误 |
| `401` | `未认证或令牌无效，请先登录` | 未携带 Token 或 Token 无效 |
| `403` | `userId 与当前登录用户不一致` | 表单 `userId` 不是当前登录用户的数字主键 |
| `409` | `文件内容已存在，无需重复上传` | 存在 `file_status` 为 `0` 或 `1` 的相同 SHA-256 记录；不返回已有文件信息 |
| `500` | `保存文件失败，请稍后重试` | 请求线程暂存写入或磁盘操作失败；异步收尾移动失败不会改变已返回的成功响应，而是体现为列表中的 `fileStatus = 2`；不向客户端暴露物理路径 |

响应示例（重复文件，HTTP `409`）：

```json
{
  "code": 409,
  "data": {},
  "message": "文件内容已存在，无需重复上传"
}
```

响应示例（文件超限，HTTP `400`）：

```json
{
  "code": 400,
  "data": {},
  "message": "文件大小不能超过 200MB，无法上传"
}
```

说明：

- 大小超过限制可能由 Spring 的 multipart 解析器在进入 Controller 之前拦截（抛出 `MaxUploadSizeExceededException`），也可能由 `FileStorageService` 的流式计数发现；两种路径都返回相同的 400 提示。
- 重复判断针对 `tb_file_basic` 中 `file_status = 0/1` 的记录。已删除的文件记录已经从 `tb_file_basic` 物理删除，不占用 HASH；上传失败（`file_status = 2`）的记录仍占用 HASH，但重试上传时会先归档删除，再创建新记录。
- 由于去重按文件内容全局生效（`tb_file_basic.file_hash` 唯一索引），任何用户上传与已有文件内容相同的数据都会得到 409，哪怕原文件是“仅自己可见”。这是当前全局去重方案的已知隐私权衡（已确认保留全局去重）；响应中不返回原文件的所有者、名称或 `fileId`，只提示内容已存在。
- 上传前必须提高 multipart 全局上限并补充头像的 5MB 显式校验，见第 10.1 节。

### 7.4 删除文件

```http
DELETE /api/file/deleteFile
Content-Type: application/json
Authorization: Bearer <token>
```

请求体：

```json
{
  "fileId": 10001
}
```

权限：需要登录，只能删除自己的文件。

#### 7.4.1 规则

- `fileId` 必填，作为 JSON 数字传递，必须大于 0。
- 先按 `file_id` 查询 `tb_file_basic JOIN tb_file_info`：
  - 不存在（包括已经被物理删除）：返回 `404`；
  - 所有者不是当前用户：返回 `403`。
- 删除前检查引用表 `tb_transaction_info`、`tb_file_tag`、`tb_post_file`：只要存在该 `file_id` 的记录，就返回 `409`，不删除任何数据。原因是这些表当前有指向 `tb_file_basic.file_id` 的外键，且本次删除表设计只保存 `file_id`、`file_url` 及时间快照，不承接交易、标签、帖子关联的历史。帖子采用逻辑删除，已逻辑删除帖子对应的 `tb_post_file` 关联行同样阻止文件删除；评论已改为关联帖子，不参与文件删除引用检查。
- 引用检查通过后，在**同一个事务**中执行：
  1. 从 `tb_file_basic` 读取当前记录的 `file_url`，向 `tb_file_delete` 插入一条 `(file_id, file_url)` 快照（`id` 自增）；
  2. 删除 `tb_file_info` 中对应记录；
  3. 删除 `tb_file_basic` 中对应记录。
  任意一步失败都回滚，删除快照不会残留；如果在引用检查后、删除前有并发请求新增了交易/标签/帖子关联，数据库外键会阻止删除，捕获完整性异常后回滚并返回 409。
- 删除对 `file_status = 0/1/2` 均可用：
  - `0-上传中`：相当于取消上传。收尾任务随后更新时会发现文件记录已不存在，不再把状态改成 `1`，并负责清理自己产生的暂存/最终文件；
  - `1-上传完成`：文件和元数据记录被物理删除，之后的搜索、编辑、删除都查不到；
  - `2-上传失败`：失败记录和元数据一起删除，失败记录不再占用 `file_hash`。
- 删除后 `tb_file_basic.file_hash` 唯一索引自然释放，用户可以重新上传相同内容的文件。
- 物理文件清理在事务提交后异步执行，以 `tb_file_delete.file_url` 为依据；清理失败不影响删除接口成功，后续可凭删除快照重试。删除表记录不随文件表记录一起删除。
- 重复删除同一个文件：第二次返回 `404`（记录已不存在）；并发删除时由 `tb_file_delete.file_id` 唯一索引和条件删除保证只有一个成功，其余请求返回 404/409。
- 该接口对 `DELETE` 携带 JSON 请求体。Spring MVC 支持这种写法，但部分网关、代理或 HTTP 客户端可能丢弃 DELETE 请求体；如部署环境如此，需要在联调前改为 `POST /api/file/deleteFile` 或 `DELETE /api/file/deleteFile?fileId=...`，不能在不说明的情况下更换。

#### 7.4.2 成功响应

`Result<Void>`，`data` 为 `null`：

```json
{
  "code": 200,
  "data": null,
  "message": "操作成功"
}
```

#### 7.4.3 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` / `请求参数错误` | `fileId` 缺失、非数字、小于等于 0、请求体不是合法 JSON |
| `401` | `未认证或令牌无效，请先登录` | 未携带或携带无效 Token |
| `403` | `无权操作该文件` | 文件存在但所有者不是当前用户 |
| `404` | `文件不存在` | `fileId` 不存在（含已经物理删除） |
| `409` | `文件存在交易、标签或帖子引用，无法删除` | 交易/标签/帖子关联表中存在该 `file_id` 的记录 |
| `409` | `文件状态已变化，请刷新后重试` | 并发删除导致快照唯一键冲突或条件删除影响 0 行 |
| `500` | `操作失败，请稍后重试` | 数据库更新失败 |

### 7.5 编辑文件信息

```http
POST /api/file/editFileInfo
Content-Type: application/json
Authorization: Bearer <token>
```

请求体：

```json
{
  "fileId": 10001,
  "fileName": "2026年度报告（修订版）.pdf",
  "description": "更新后的描述",
  "permission": 1,
  "filePrice": 9.90
}
```

权限：需要登录，只能编辑自己的、已上传完成的文件。

#### 7.5.1 请求字段

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `fileId` | number | 是 | 大于 0 |
| `fileName` | string | 是 | 去除首尾空格后 1–255，不能包含 `/`、`\` 或控制字符 |
| `description` | string | 否 | ≤ 512；不传或传 `null` 表示清空描述 |
| `permission` | number | 是 | 只能是 `0`、`1`、`2` |
| `filePrice` | number | 是 | 非负，最多两位小数，整数部分最多 16 位 |

语义为**全量更新**，与现有 `POST /api/user-info/editUserInfo` 的设计保持一致：除 `description` 外，所有可编辑字段都必须提供；`description` 不提供即清空。若确需“只改价格”的局部编辑，应另行增加明确的 PATCH 语义接口，避免出现字段缺失究竟表示“不修改”还是“清空”的歧义。

#### 7.5.2 规则

- 只允许编辑 `tb_file_info` 中的 `file_name`、`description`、`permission`、`file_price` 四个字段，以及自动更新的 `update_time`。
- 不能编辑文件本身：请求类型是 `application/json`，不接收 `file`、`fileUrl`、`fileHash`、`fileSize`、`fileStatus`、`ownerId`、`fileView`、`fileDownload` 等字段；即使 JSON 中带有这些字段，也不会写入数据库（Jackson 默认忽略未知字段）。
- 文件不存在或已删除返回 `404`；不是所有者返回 `403`；文件处于 `0-上传中` 或 `2-上传失败` 时返回 `409`，必须先等待上传完成或删除后重新上传。
- 权限变更立即影响后续搜索可见性。
- 价格变更只影响之后的交易；`tb_transaction_info` 中已有交易保存的是交易发生时的 `file_price` 快照，不回溯修改。
- 本接口不涉及标签、评论、交易或二进制内容；这些能力由其他模块负责。
- 不要使用 `multipart/form-data` 调用本接口，否则会得到 `415 Unsupported Media Type`。

#### 7.5.3 成功响应

返回完整的 `FileInfoResponse`：

```json
{
  "code": 200,
  "data": {
    "fileId": 10001,
    "fileName": "2026年度报告（修订版）.pdf",
    "description": "更新后的描述",
    "fileSize": 1048576,
    "fileStatus": 1,
    "permission": 1,
    "filePrice": 9.90,
    "ownerId": 1,
    "fileView": 0,
    "fileDownload": 0,
    "createTime": "2026-12-27T10:00:00Z",
    "updateTime": "2026-12-27T10:30:00Z"
  },
  "message": "操作成功"
}
```

#### 7.5.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` / `请求参数错误` | 字段校验不通过、请求体不是合法 JSON |
| `401` | `未认证或令牌无效，请先登录` | 未携带或携带无效 Token |
| `403` | `无权操作该文件` | 文件的所有者不是当前用户 |
| `404` | `文件不存在` | `fileId` 不存在或已被物理删除 |
| `409` | `文件尚未上传完成，暂不可编辑` / `文件上传失败，暂不可编辑` | 文件状态为 `0` 或 `2` |
| `415` | `不支持的媒体类型` | 使用 multipart 等非 JSON 请求 |
| `500` | `操作失败，请稍后重试` | 数据库更新失败 |

### 7.6 搜索文件 / 查看文件列表

```http
POST /api/file/searchFile
Content-Type: application/json
Authorization: Bearer <token>
```

请求体可以为空，也可以传 `{}`；两种写法等价于“不传任何查询条件”。

请求示例：

```json
{
  "keyword": "报告",
  "permission": 0,
  "minPrice": 0,
  "maxPrice": 100,
  "ownerId": 1,
  "fileStatus": 1,
  "pageNum": 1,
  "pageSize": 10
}
```

#### 7.6.1 请求字段

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `keyword` | string | 否 | 去除首尾空格后 1–100 字符；空字符串或 `null` 视为未传；对 `file_name`、`description` 做包含匹配；`%`、`_` 按字面量转义 |
| `permission` | number | 否 | 只能是 `0`、`1`、`2`；只缩小结果集，不能突破可见性规则 |
| `minPrice` | number | 否 | 非负，最多两位小数，整数部分最多 16 位；下界包含 |
| `maxPrice` | number | 否 | 规则同 `minPrice`；上界包含；必须 ≥ `minPrice`，否则 400 |
| `ownerId` | number | 否 | 大于 0；等于当前登录用户数字主键时进入“我的文件”模式 |
| `fileStatus` | number | 否 | 只能是 `0`、`1`、`2`；**仅当 `ownerId` 等于当前用户数字主键时允许**，否则 400 |
| `pageNum` | number | 否 | ≥ 1，默认 1 |
| `pageSize` | number | 否 | 1–50，默认 10 |

#### 7.6.2 默认行为

**不传任何参数（无请求体或 `{}`）时：返回当前用户可见的、上传完成的、最近上传的 10 个文件。**

- 排序：`tb_file_basic.create_time DESC, tb_file_basic.file_id DESC`；按“上传时间”倒序，不按编辑时间。
- 结果范围：`tb_file_basic` 中存在且 `file_status = 1` 的记录，并满足当前用户的可见性规则（见 7.6.3）；删除后的文件表记录已物理移除，不会再出现在结果中。
- 上限：`pageSize` 默认 10，最大 50；返回类型为 `List<FileInfoResponse>`，不包含总数。
- “最后上传的十个文件”不是全站私有文件的最新十条；未登录用户、其他用户的私有文件和未完成文件不会出现在默认结果中。

#### 7.6.3 可见性规则

搜索和 `playTicket` 都要求登录，因此下表的“所有人”指所有已登录用户；未登录调用搜索或 `playTicket` 返回 `401`。播放流接口通过票据鉴权，不在此表直接调用。

| 文件 `permission` | 所有者本人 | 好友 | 其他已登录用户 | 未登录 |
| --- | --- | --- | --- | --- |
| `0` 所有人可见 | 可见 | 可见 | 可见 | 401 |
| `1` 仅好友可见 | 可见 | 可见 | 不可见 | 401 |
| `2` 仅自己可见 | 可见 | 不可见 | 不可见 | 401 |

补充规则：

- 普通搜索只返回 `file_status = 1` 的文件；`0-上传中`、`2-上传失败` 只有所有者在“我的文件”模式下可见。
- 文件被删除后，`tb_file_basic`、`tb_file_info` 记录已经移除，对所有用户都不可见；`tb_file_delete` 中的删除快照不参与搜索。
- `permission` 查询条件只能在可见范围内进一步过滤。例如普通用户传入 `permission = 2`，不会看到别人的私有文件，只会得到自己的私有文件（如果在可见集合中）。
- 好友判定依赖 `tb_user_friend`，该表当前为有向存储且好友模块尚未实现。本设计将好友判定封装为独立查询，暂按“当前用户与文件所有者之间存在任一方向的好友记录”处理；好友模块实现后应确认好友关系是否要求双向一致，并统一判定规则（见第 13 节）。
- 价格不是搜索可见性控制。`permission = 0` 的付费文件仍可被搜索到元数据，`filePrice` 只是价格；搜索接口不实现付费可见性拦截。付费文件的在线播放按当前可见性免费，只有下载才需要当前用户存在成功购买记录，详见第 7.7/7.9 节和 [transaction-design.md](transaction-design.md)。

#### 7.6.4 “我的文件”与上传状态

用户需要查看上传状态时，调用搜索接口并传入自己的 `ownerId`：

```json
{
  "ownerId": 1,
  "pageNum": 1,
  "pageSize": 20
}
```

“我的文件”模式（`ownerId` 等于当前登录用户的数字主键）的规则：

- 返回自己名下所有仍存在的文件，**包括** `0-上传中`、`1-上传完成`、`2-上传失败` 三种状态，不再强制 `file_status = 1`；已删除文件的文件表记录已物理移除。
- 可以用 `fileStatus` 进一步筛选，例如只看上传中：`{ "ownerId": 1, "fileStatus": 0 }`；只看上传失败：`{ "ownerId": 1, "fileStatus": 2 }`。
- 仍受 `keyword`、`permission`、`minPrice`、`maxPrice` 等条件过滤；`permission` 在这里只是筛选自己的文件，不会越权。
- 上传状态通过响应中的 `fileStatus` 字段读取。前端可以在上传成功后轮询该列表，直到所有目标文件不再为 `0`；`1` 表示成功，`2` 表示失败（可提示用户重试或删除）。

如果传入的 `ownerId` 是其他用户：

- 只能看到对方的 `file_status = 1` 且满足 7.6.3 可见性规则的文件；
- `fileStatus` 参数不允许使用，传入返回 400；
- 不会看到对方的私有文件或上传中/失败记录。

#### 7.6.5 响应

返回 `Result<List<FileInfoResponse>>`。没有匹配结果时 `data` 为 `[]`，仍为成功响应。

```json
{
  "code": 200,
  "data": [
    {
      "fileId": 10001,
      "fileName": "2026年度报告.pdf",
      "description": "年度总结",
      "fileSize": 1048576,
      "fileStatus": 1,
      "permission": 0,
      "filePrice": 0.00,
      "ownerId": 1,
      "fileView": 0,
      "fileDownload": 0,
      "createTime": "2026-12-27T10:00:00Z",
      "updateTime": "2026-12-27T10:30:00Z"
    }
  ],
  "message": "操作成功"
}
```

默认搜索和普通搜索中，响应里的 `fileStatus` 恒为 `1`；“我的文件”模式才可能出现 `0` 或 `2`。

#### 7.6.6 查询逻辑示意

```sql
SELECT b.file_id,
       i.file_name,
       i.description,
       b.file_size,
       b.file_status,
       i.permission,
       i.file_price,
       i.owner_id,
       i.file_view,
       i.file_download,
       b.create_time,
       i.update_time
FROM tb_file_basic b
JOIN tb_file_info i ON i.file_id = b.file_id
WHERE (
        (i.owner_id = #{currentUserId} AND #{ownMode} = TRUE)
        OR (
            b.file_status = 1
            AND (
                i.permission = 0
                OR i.owner_id = #{currentUserId}
                OR (
                    i.permission = 1
                    AND EXISTS (
                        SELECT 1
                        FROM tb_user_friend f
                        WHERE (f.user_id = #{currentUserId} AND f.friend_id = i.owner_id)
                           OR (f.user_id = i.owner_id AND f.friend_id = #{currentUserId})
                    )
                )
            )
        )
      )
  -- 其余条件按需拼接：keyword、permission、minPrice、maxPrice、ownerId、fileStatus
ORDER BY b.create_time DESC, b.file_id DESC
LIMIT #{offset}, #{pageSize}
```

- 该 SQL 是逻辑示意，不要求逐字实现；`ownMode` 表示 `ownerId` 是否等于当前用户，`fileStatus` 过滤只在“我的文件”模式生效。
- `keyword` 需要转义 `%`、`_` 和转义符本身，防止用户输入被当成 SQL 通配符；所有参数通过 MyBatis 绑定，不能拼接字符串。
- `tb_file_info.description` 可能为 `NULL`，`LIKE` 条件应使用 `OR` 并正确处理 `NULL`。
- 搜索不增加 `file_view` 或 `file_download`；播放/下载流也不能按每次 Range 请求累加计数。后续如需统计浏览/下载量，建议在对应票据签发成功时对非所有者统一计数一次（本期不实现）。
- 分页参数转换为 `offset = (pageNum - 1) * pageSize`；返回 `List` 没有总记录数，如果后续需要前端分页器，可另行扩展为带 `total` 的响应结构。

#### 7.6.7 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` / `请求参数错误` | `permission` 不在 0/1/2、`pageSize` 超出 1–50、价格超限、`minPrice > maxPrice`、`keyword` 过长、`fileStatus` 非 0/1/2 等 |
| `400` | `fileStatus 仅支持查询自己的文件` | 未指定 `ownerId = 当前用户` 时传入 `fileStatus` |
| `400` | `请求体格式错误` | 请求体不是合法 JSON |
| `401` | `未认证或令牌无效，请先登录` | 未携带或携带无效 Token |
| `500` | `操作失败，请稍后重试` | 数据库查询失败 |

> 搜索接口不会因为单个文件越权而返回 403：越权文件直接从结果中排除。

### 7.7 申请播放票据

```http
POST /api/file/playTicket
Content-Type: application/json
Authorization: Bearer <token>
```

权限：需要登录，为当前登录用户申请其有权播放的文件票据。

请求体：

```json
{
  "fileId": 10001
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `fileId` | number | 是 | 大于 0 |

#### 7.7.1 签发规则

1. 校验 JWT，得到当前登录用户；`playTicket` 不接受其他用户 ID 参数。
2. 按 `file_id` 查询 `tb_file_basic JOIN tb_file_info`；记录不存在（含已删除）返回 `404`。
3. 文件必须处于 `file_status = 1`：`0-上传中` 返回 `409 文件尚未上传完成，暂不可播放`，`2-上传失败` 返回 `409 文件上传失败，暂不可播放`。
4. 校验访问资格：当前用户是文件所有者，或文件存在当前用户作为买家的成功交易记录（付费文件购买后即使之后权限收紧也保留访问权）时直接通过；否则按第 7.6.3 节的可见性规则校验当前用户，不可见返回 `403 无权播放该文件`。
5. **在线播放免费**：不检查 `file_price`，未购买的可见用户也可以申请播放票据；付费文件的下载权限才需要购买记录（见第 7.9 节）。所有者或已购买用户按第 4 步保留访问权。
6. 根据 `tb_file_basic.file_url` 的扩展名校验播放格式白名单，详见第 7.8.2 节；不支持返回 `400`。判断以不可被编辑修改的 `file_url` 扩展名为准，不以可编辑的 `file_name` 为准。
7. 用 `FileStorageService` 在私有存储根目录下解析 `file_url` 并确认物理文件存在；文件缺失返回 `404`。**不允许把存储根目录映射为 `/uploads/**` 或任何公开静态资源路径。**
8. 签发短期播放票据，返回 `playUrl` 和过期时间。票据只绑定当前观看者和该 `fileId`，同一票据可以被该观看者用于该文件后续的多次 Range 请求，直到过期；票据不落库，播放接口会在每次请求时重新校验文件和权限。

票据约定：

- 访问票据统一推荐使用 **HMAC-SHA256 签名**，包含 `viewerId`（观看者/下载者数字用户 ID）、`fileId`、`purpose`、`iat`、`exp` 等声明；播放票据的 `purpose = file-play`。
- 播放票据和下载票据共用同一套访问票据签名密钥和校验组件（见第 10.1 节），通过 `purpose` 区分；两者不能互换，登录 JWT 也不能当作访问票据使用。
- 默认有效期建议 `30m`，可配置；过期后前端重新调用对应票据接口即可，不提供单独刷新接口。
- 票据会出现在 URL 查询串中，属于 Bearer 凭证：设置短有效期，播放/下载链接不要写入日志、不要长期缓存或分享。
- 票据签发和播放流请求都不按次数增加 `file_view`/`file_download`；如果后续需要浏览/下载计数，建议在对应票据签发成功时统一计数（见第 7.6.6 节说明）。

#### 7.7.2 成功响应

```json
{
  "code": 200,
  "data": {
    "fileId": 10001,
    "playUrl": "/api/file/play/10001?ticket=eyJhbGciOiJIUzI1NiJ9...",
    "expiresAt": "2026-12-27T10:30:00Z"
  },
  "message": "操作成功"
}
```

- `playUrl` 是相对地址，前端拼接后端地址或通过同源代理访问后直接交给 `<video>` 的 `src`。
- 搜索响应不包含 `playUrl`；前端在用户点击播放时再申请票据。

#### 7.7.3 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` / `请求参数错误` | `fileId` 缺失、非数字、小于等于 0 |
| `400` | `该文件格式暂不支持在线播放` | 扩展名不在第 7.8.2 节白名单中 |
| `401` | `未认证或令牌无效，请先登录` | 调用 `playTicket` 时未携带或携带无效登录 JWT |
| `403` | `无权播放该文件` | 不满足公开/好友/自己三种可见性规则（所有者和已购买用户按访问权放行） |
| `404` | `文件不存在` / `文件内容不存在` | 文件表记录不存在或物理文件缺失 |
| `409` | `文件尚未上传完成，暂不可播放` / `文件上传失败，暂不可播放` | `file_status` 为 `0` 或 `2` |
| `500` | `播放票据签发失败，请稍后重试` | 票据签名或配置异常 |

### 7.8 流式播放视频

```http
GET /api/file/play/{fileId}?ticket=<ticket>
Range: bytes=0-1048575
```

权限：使用 `playTicket` 签发的票据鉴权，**不要求也不依赖 `Authorization` 请求头**；前端直接把 `playUrl` 赋给 `<video>` 即可。

成功时返回原始视频字节流，不使用 `Result` 包装；失败返回 `Result` JSON（`416` 除外，见下文）。

#### 7.8.1 播放校验

每次 HTTP 请求都必须重新校验，Range 多次请求不能跳过鉴权：

1. `ticket` 存在，签名有效，未过期，`purpose` 为 `file-play`；签名使用独立访问票据密钥。
2. 票据中的 `fileId` 与路径参数一致；不一致返回 `401 播放凭证无效或已过期`。
3. 票据中的观看者账号仍然有效，否则返回 `401`。
4. 文件记录仍存在且 `file_status = 1`，否则返回 `404` 或 `409`（文件在票据签发后被删除时返回 `404`）。
5. 重新校验访问资格：所有者和已购买用户允许（已购买用户不受后续权限收紧影响）；其他用户按第 7.6.3 节检查当前可见性，不可见返回 `403 无权播放该文件`；购买不是播放的必要条件，付费文件当前可见但未购买同样允许播放。每次 Range 请求都重新检查可见性/已购访问权。
6. 重新校验扩展名白名单，解析存储路径并确认文件仍在存储根目录内、物理文件存在；否则返回 `400` 或 `404`。解析路径后必须 `normalize()` 并确认仍位于 `app.file.storage-dir` 下，防止路径穿越。

#### 7.8.2 支持的视频格式与 Content-Type

首版只支持浏览器原生容器，不依赖转码服务：

| `file_url` 扩展名 | `Content-Type` | 说明 |
| --- | --- | --- |
| `.mp4`、`.m4v` | `video/mp4` | 最推荐；建议 H.264 + AAC，并做 `moov` 前置（faststart） |
| `.webm` | `video/webm` | Chrome/Firefox/Edge 支持较好 |
| `.ogv`、`.ogg` | `video/ogg` | 浏览器支持有限 |
| `.mov` | `video/quicktime` | 浏览器支持不一致，仅作为兼容选项 |
| 其他（`.mkv`、`.avi`、`.flv`、`.rmvb` 等） | - | 不在白名单，`playTicket` 返回 400；需要后续转码为 MP4/HLS 才能播放 |

说明：

- 这里只判断容器格式，不能保证文件内部编码一定被浏览器支持。例如 MP4 容器中的 HEVC 视频可能无法播放；这种情况需要后续转码。
- `Content-Type` 由服务端按 `file_url` 扩展名映射，不直接信任客户端的 MIME 声明。当前表没有单独的 `content_type` 字段；如后续需要支持更多容器或需要更精确的媒体类型，再评估在 `tb_file_basic` 增加该字段。
- 上传接口仍允许上传任意类型文件，只是不在白名单内的文件不能通过本播放接口在线播放。
- 当前上传上限 200MB，超过上限的视频无法上传；需要更大视频时需调整上传限制，并结合磁盘容量评估。

#### 7.8.3 Range 与响应头

| 请求场景 | HTTP 状态 | 响应头/行为 |
| --- | --- | --- |
| 不带 `Range` | `200` | 返回完整文件；`Content-Length` 为文件大小 |
| 合法单段 `Range`（`bytes=start-end`、`bytes=start-`、`bytes=-suffix`） | `206` | 返回对应字节；`Content-Range: bytes start-end/total`；`Content-Length` 为本次返回长度 |
| `Range` 超出文件范围或不可满足 | `416` | `Content-Range: bytes */<文件总大小>` |
| `Range` 语法无法解析或首版不支持多段 Range | `200` | 按 RFC 允许忽略 Range，返回完整文件（前端/浏览器通常使用单段 Range） |

成功响应的公共头：

```http
Accept-Ranges: bytes
Content-Type: video/mp4
Content-Length: 1048576
Content-Disposition: inline; filename*=UTF-8''%E5%B9%B4%E5%BA%A6%E6%8A%A5%E5%91%8A.mp4
X-Content-Type-Options: nosniff
Cache-Control: private, no-store
```

- `Content-Disposition` 使用 `inline`，文件名取 `tb_file_info.file_name`，按 RFC 5987 编码并过滤 CR/LF，不能直接拼接原始文件名。
- `Cache-Control: private, no-store` 避免私密/带票据视频被共享缓存；短票据本身也会过期。
- 服务端使用 `FileSystemResource`/`ResourceRegion` 或等价的流式实现，不能把文件整体读入 `byte[]`；读文件前完成票据和数据库校验，流式输出期间不要持有数据库事务连接。
- 不要把 `file_url` 作为原始路径直接返回或拼到 URL 中；对外只使用 `fileId`。
- 播放请求失败时，`400/401/403/404/409/500` 响应体按统一 `Result` JSON 返回；`416` 属于 Range 协议错误，可以返回空响应体并携带 `Content-Range`。

#### 7.8.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `该文件格式暂不支持在线播放` | 扩展名不在白名单 |
| `401` | `播放凭证无效或已过期` | 缺少 `ticket`、签名错误、过期、`purpose` 不正确或 `fileId` 不匹配 |
| `403` | `无权播放该文件` | 票据签发后权限/好友关系发生变化，且当前用户既不是所有者也没有成功购买记录、当前也不可见 |
| `404` | `文件不存在` / `文件内容不存在` | 文件记录已被物理删除，或存储中的物理文件缺失 |
| `409` | `文件尚未上传完成，暂不可播放` / `文件上传失败，暂不可播放` | 文件状态不是 `1` |
| `416` | `Range Not Satisfiable` | 请求的字节范围不可满足 |
| `500` | `读取文件失败，请稍后重试` | 存储读取异常；不向客户端暴露物理路径 |

#### 7.8.5 前端使用方式

前端先调用需要 JWT 的 `playTicket` 获取 `playUrl`，再直接交给视频元素：

```html
<video
  controls
  preload="metadata"
  playsinline
  src="/api/file/play/10001?ticket=eyJhbGciOiJIUzI1NiJ9..."
></video>
```

说明：

- `<video>` 元素由浏览器发起播放请求，无法自定义 `Authorization` 请求头，所以必须使用票据；不要试图把登录 JWT 直接拼到播放 URL 中长期使用。
- 浏览器会自动发起多个 Range 请求；同一票据在有效期内可重复使用，不要每次 Range 请求都重新申请票据。
- 票据过期前或播放器收到 `401` 时，前端应重新调用 `playTicket` 并更新 `src`；已缓冲的内容可能仍可播放，但后续 Seek/续播需要新票据。
- 当前后端未配置 CORS；跨域部署时需要为 `playTicket` 和 `play` 接口配置 CORS，并允许/暴露 `Range`、`Content-Range`、`Accept-Ranges`、`Content-Length` 等头。推荐使用同源代理（Vite dev proxy / Nginx）。
- 播放接口只支持内联视频白名单，不用于下载；需要下载附件时使用第 7.9 节的下载接口。

#### 7.8.6 本地存储与部署影响

- 单机开发环境使用本地私有目录即可完成视频播放，浏览器不需要访问文件系统路径；播放接口通过 `fileId` 定位 `file_url`，再流式读取本地文件。
- 多实例部署时本地磁盘不共享：同一文件的 Range 请求可能落到没有该文件的节点，必须改用共享文件系统或对象存储，或保证上传/播放路由到同一节点。租户级/大流量场景还应考虑 CDN 和分片存储。
- 播放会持续占用连接和磁盘读带宽；建议后续按文件/用户限制并发播放连接数，并监控磁盘与网络。
- 用户删除文件后，文件表记录被物理删除，之后的 `playTicket`/`downloadTicket` 返回 404；已签发的票据在播放/下载流请求中也会因记录不存在而返回 404。若播放/下载流已开始，已经打开的文件流可能继续到本次响应结束；物理清理任务在 Windows 上遇到文件占用时应重试。
- 视频转码、HLS/DASH、DRM、下载限速等不在本版范围。

### 7.9 文件下载

下载与播放采用相同的票据访问模式：先申请短期下载票据，再用下载地址以附件形式获取原始文件；下载流接口不要求 JWT 请求头，浏览器原生下载或 `<a>` 跳转可以直接使用 `downloadUrl`。

#### 7.9.1 申请下载票据

```http
POST /api/file/downloadTicket
Content-Type: application/json
Authorization: Bearer <token>
```

权限：需要登录，为当前登录用户申请其有权下载的文件票据。

请求体：

```json
{
  "fileId": 10001
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `fileId` | number | 是 | 大于 0 |

签发规则：

1. 校验 JWT，得到当前登录用户；不接受其他用户 ID 参数。
2. 按 `file_id` 查询 `tb_file_basic JOIN tb_file_info`；记录不存在（含已删除）返回 `404`。
3. 文件必须处于 `file_status = 1`：`0-上传中` 返回 `409 文件尚未上传完成，暂不可下载`，`2-上传失败` 返回 `409 文件上传失败，暂不可下载`。
4. 校验访问资格：当前用户是文件所有者，或文件存在当前用户作为买家的成功交易记录时直接通过（购买后即使文件权限收紧也保留访问权）；否则按第 7.6.3 节的可见性规则校验，不可见返回 `403 无权下载该文件`。
5. **付费文件**：如果 `file_price > 0`，当前用户不是所有者且没有成功购买记录（第 4 步已确认文件当前可见），返回 `403 需先购买该文件后才能下载`。免费文件不需要购买；购买和交易规则见 [transaction-design.md](transaction-design.md)。
6. 下载不限制文件类型和扩展名，不需要第 7.8.2 节的视频白名单；但必须确认物理文件存在并位于 `app.file.storage-dir` 之下，缺失返回 `404`。
7. 签发下载票据（`purpose = file-download`），绑定当前用户和该 `fileId`，使用与播放票据相同的访问票据密钥和默认 TTL；票据不落库，下载接口每次请求都会重新校验文件记录、状态、权限、付费限制和存储路径。
8. 同一票据在有效期内可以重复用于该文件的多次 Range 请求；下载票据不能用于播放接口，播放票据也不能用于下载接口。

#### 7.9.2 成功响应

```json
{
  "code": 200,
  "data": {
    "fileId": 10001,
    "downloadUrl": "/api/file/download/10001?ticket=eyJhbGciOiJIUzI1NiJ9...",
    "expiresAt": "2026-12-27T10:30:00Z"
  },
  "message": "操作成功"
}
```

- `downloadUrl` 是相对地址，前端拼接后端地址或通过同源代理访问。
- 搜索、文件信息响应不包含 `downloadUrl`；前端在用户点击下载时再申请下载票据。
- `file_download` 计数本期不因签发下载票据或每个 Range 请求自动增加；统计建议见第 13 节。

#### 7.9.3 下载文件

```http
GET /api/file/download/{fileId}?ticket=<ticket>
Range: bytes=0-1048575
```

权限：使用 `downloadTicket` 签发的票据鉴权，**不要求也不依赖 `Authorization` 请求头**。浏览器可以通过 `window.location`、隐藏 `<a>` 或 `downloadUrl` 直接触发下载；不要把登录 JWT 直接拼到下载 URL 中长期使用。

每次请求的校验顺序：

1. `ticket` 存在，签名有效、未过期，`purpose` 为 `file-download`；否则返回 `401 下载凭证无效或已过期`。
2. 票据中的 `fileId` 与路径参数一致；观看者/下载者账号仍然有效。
3. 文件记录仍存在且 `file_status = 1`，否则返回 `404` 或 `409`。
4. 重新校验访问资格：所有者和已购买用户允许（已购买用户不受后续权限收紧影响）；其他用户按第 7.6.3 节检查当前可见性，不可见返回 `403 无权下载该文件`；付费文件可见但未购买返回 `403 需先购买该文件后才能下载`。每次 Range 请求都重新查询购买记录。
5. 解析 `file_url`，`normalize()` 后必须仍位于 `app.file.storage-dir` 下，物理文件必须存在；否则返回 `400` 或 `404`。
6. 下载不检查视频格式白名单；任意已完成且当前用户有权访问的文件均可下载（包括 MKV、AVI、ZIP、PDF 等）。

响应头：

```http
Content-Type: application/octet-stream
Content-Disposition: attachment; filename*=UTF-8''%E5%B9%B4%E5%BA%A6%E6%8A%A5%E5%91%8A.pdf
Accept-Ranges: bytes
Content-Length: 1048576
X-Content-Type-Options: nosniff
Cache-Control: private, no-store
```

- 统一使用 `Content-Type: application/octet-stream` 并强制 `Content-Disposition: attachment`，避免浏览器把下载内容当成页面或脚本执行；不通过下载接口内联预览文件。在线视频预览使用第 7.8 节的播放接口。
- `Content-Disposition` 的文件名取 `tb_file_info.file_name`，必须过滤 CR/LF 并按照 RFC 5987 编码。
- 支持与播放接口相同的 Range 语义：无 `Range` 返回 `200` 完整文件；合法单段 `Range` 返回 `206` 和 `Content-Range`；不可满足返回 `416`；无法解析或首版不支持多段时忽略 `Range` 返回 `200`。下载管理器可利用 Range 实现断点续传。
- 流式实现与播放接口相同，使用 `FileSystemResource`/`ResourceRegion` 等；不得把整个文件读入 `byte[]`，流式传输期间不得持有数据库事务。
- 下载文件的物理路径、`file_hash` 不返回给客户端；接口只接受 `fileId` 和票据。
- `file_download` 不在每次 Range 请求时累加；如需统计，建议在下载票据签发成功时对非所有者计数一次（见第 13 节）。

#### 7.9.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` / `请求参数错误` | `fileId` 缺失、非数字、小于等于 0 |
| `401` | `未认证或令牌无效，请先登录` | 调用 `downloadTicket` 时未携带或携带无效登录 JWT |
| `401` | `下载凭证无效或已过期` | 下载接口缺少 `ticket`、签名错误、已过期、`purpose` 不是 `file-download` 或 `fileId` 不匹配 |
| `403` | `无权下载该文件` | 不满足公开/好友/自己三种可见性规则（已购买用户按交易记录放行） |
| `403` | `需先购买该文件后才能下载` | 非所有者、文件付费且未购买，但文件当前可见 |
| `404` | `文件不存在` / `文件内容不存在` | 文件记录不存在（含已删除）或物理文件缺失 |
| `409` | `文件尚未上传完成，暂不可下载` / `文件上传失败，暂不可下载` | `file_status` 为 `0` 或 `2` |
| `416` | `Range Not Satisfiable` | 请求的字节范围不可满足（`Content-Range: bytes */<文件总大小>`） |
| `500` | `下载票据签发失败，请稍后重试` / `读取文件失败，请稍后重试` | 票据签名或存储读取异常 |

#### 7.9.5 前端使用方式

```js
// 1. 使用登录 JWT 申请短期下载地址
const response = await fetch('/api/file/downloadTicket', {
  method: 'POST',
  headers: {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${token}`
  },
  body: JSON.stringify({ fileId: 10001 })
})
const result = await response.json()
if (result.code !== 200) {
  // 处理 401/403/404/409 等错误
  return
}

// 2. 直接跳转到下载地址，由浏览器根据 Content-Disposition: attachment 保存文件
window.location.href = result.data.downloadUrl
```

- 不要把下载地址交给 `fetch` 后再读取整个响应体转换成 Blob：对 200MB 文件会占用大量内存，并失去浏览器原生下载和断点续传能力。
- 下载票据过期后，原生下载可能直接失败；用户重新发起下载时重新申请 `downloadTicket` 即可。已开始的长下载请求在票据过期后仍可继续完成当前响应，但新的 Range/续传请求需要新票据。
- 当前后端未配置 CORS；跨域部署时需为 `downloadTicket` 和 `download` 接口配置 CORS，并暴露 `Content-Disposition`、`Content-Range`、`Accept-Ranges`、`Content-Length` 等响应头。推荐使用同源代理。
- 下载接口不支持批量下载；多个文件需要逐个申请票据和下载。

### 7.10 响应模型

#### 7.10.1 `FileUploadResponse`

| 字段 | 类型 | 来源 | 说明 |
| --- | --- | --- | --- |
| `fileId` | number | `tb_file_basic.file_id` | 新文件 ID |
| `fileName` | string | `tb_file_info.file_name` | 展示文件名 |
| `fileStatus` | number | `tb_file_basic.file_status` | 上传请求返回时的状态，通常为 `0` |
| `createTime` | string | `tb_file_basic.create_time` | 上传记录创建时间，ISO 8601 UTC |

#### 7.10.2 `FileInfoResponse`

| 字段 | 类型 | 来源 | 说明 |
| --- | --- | --- | --- |
| `fileId` | number | `tb_file_basic.file_id` | 文件 ID |
| `fileName` | string | `tb_file_info.file_name` | 展示文件名 |
| `description` | string \| null | `tb_file_info.description` | 文件描述 |
| `fileSize` | number | `tb_file_basic.file_size` | 文件大小，字节 |
| `fileStatus` | number | `tb_file_basic.file_status` | `0` 上传中，`1` 上传完成，`2` 上传失败 |
| `permission` | number | `tb_file_info.permission` | `0` 所有人可见，`1` 仅好友可见，`2` 仅自己可见 |
| `filePrice` | number | `tb_file_info.file_price` | 文件价格，最多两位小数 |
| `ownerId` | number | `tb_file_info.owner_id` | 所有者数字用户主键 |
| `fileView` | number | `tb_file_info.file_view` | 浏览量 |
| `fileDownload` | number | `tb_file_info.file_download` | 下载量 |
| `createTime` | string | `tb_file_basic.create_time` | 上传创建时间 |
| `updateTime` | string | `tb_file_info.update_time` | 文件文本信息最后更新时间（编辑接口更新） |

不返回的字段：

- `fileUrl`：物理存储相对路径，属于内部实现，避免通过接口泄露目录结构；
- `fileHash`：内部去重指纹；
- 暂存路径、磁盘绝对路径等。

#### 7.10.3 `FilePlayTicketResponse`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `fileId` | number | 申请票据的文件 ID |
| `playUrl` | string | 带短期票据的相对播放地址，可直接作为 `<video>` 的 `src` |
| `expiresAt` | string | 票据过期时间，ISO 8601 UTC 字符串 |

#### 7.10.4 `FileDownloadTicketResponse`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `fileId` | number | 申请下载票据的文件 ID |
| `downloadUrl` | string | 带短期下载票据的相对下载地址，可用于浏览器原生下载或下载器 |
| `expiresAt` | string | 下载票据过期时间，ISO 8601 UTC 字符串 |

## 8. 事务、并发与一致性

### 8.1 事务边界

- **暂存与 HASH 不在数据库事务内**：文件写入可能耗时较长，不能长时间占用数据库连接或行锁。
- **去重查询、失败记录归档和两表插入放在一个本地事务内**：保证不会出现只有 `tb_file_basic` 而没有 `tb_file_info` 的半条文件记录，也不会出现失败记录已归档但新记录未插入的状态。
- **删除快照和文件表删除放在同一个本地事务内**：先插入 `tb_file_delete`，再依次删除 `tb_file_info`、`tb_file_basic`；任一步失败都整体回滚。
- **文件移动和物理文件清理在数据库事务外异步完成**：磁盘操作和数据库事务无法组成分布式事务，本设计采用“数据库状态 + 文件状态 + 删除快照”的最终一致方案。
- **事务提交后再提交异步任务**：使用 `afterCommit` 回调；提交失败或回滚时不提交收尾任务，并清理暂存文件。
- **播放流/下载流不开启数据库事务**：`playTicket`、`downloadTicket` 和对应的流请求只做必要的数据库/票据校验，校验完成后打开文件流；流式传输期间不持有数据库事务或连接。每次 Range 请求都重新校验票据和当前权限，不能跳过。
- 请求线程的暂存写入失败直接返回 500 并清理暂存文件，此时尚未创建数据库记录；异步收尾阶段的文件系统失败以状态 `2-上传失败` 记录，由用户重试或删除。删除接口的物理文件清理失败不影响删除结果，`tb_file_delete` 中的 `file_url` 用于重试。日志记录 `fileId`、HASH 和操作阶段，不记录文件内容、Token、播放票据或下载票据。

### 8.2 并发场景

| 场景 | 处理方式 |
| --- | --- |
| 两个请求同时上传相同内容 | 都先查询不到重复，随后同时插入；`tb_file_basic.file_hash` 原有唯一索引保证只有一个成功，另一个捕获 `DuplicateKeyException`，回滚并删除自己的暂存文件，返回 409 |
| 同一用户重复上传相同内容 | 第二次查询到 `file_status = 0/1` 的相同 HASH 记录，直接返回 409，不创建记录，不保留暂存文件 |
| 删除后重新上传相同内容 | 删除事务写入 `tb_file_delete` 快照并物理删除 `tb_file_info`、`tb_file_basic`，`file_hash` 唯一索引释放；新上传创建新记录，物理清理旧文件不影响新文件 |
| 上传失败后重试 | 失败记录（`file_status = 2`）仍占用 `file_hash`；重试上传时在事务中把它写入 `tb_file_delete` 并删除旧两条文件记录，再插入新记录；并发重试由 `tb_file_delete.file_id` 唯一索引和 `file_hash` 唯一索引保护，其余请求回滚返回 409 |
| 删除与异步收尾并发 | 收尾更新条件为 `file_status = 0`；文件记录被物理删除后更新影响 0 行，收尾任务读不到记录时清理自己产生的暂存/最终文件，不把已删除文件标记为完成 |
| 收尾任务重复执行 | 收尾任务必须幂等：更新前读取记录；若已经是 `file_status = 1`，视为已完成，不重复更新、不删除最终文件；记录不存在或已失败时，才清理最终文件 |
| 编辑与收尾并发 | 编辑只允许 `file_status = 1`；文件仍在 `0` 时返回 409，避免和收尾并发修改 |
| 两个请求同时编辑同一文件 | 没有版本号字段，按后提交者覆盖处理（last-write-wins）；若后续需要乐观锁，再增加版本字段 |
| 删除与编辑并发 | 两者都在校验后使用条件更新/条件删除；删除后编辑查不到文件记录返回 404，编辑后删除正常删除文件 |
| 删除时并发新增交易/标签/帖子关联 | 应用层先检查引用；如果引用在检查后新增，数据库外键会阻止删除，捕获完整性异常后回滚事务并返回 409 |
| 进程在插入后、收尾前崩溃 | 记录停留在 `0-上传中`；定时回收任务按超时阈值（默认 10 分钟）将超时记录标记为 `2-上传失败`，并清理孤儿最终文件。失败记录占用 `file_hash`，用户重传相同内容时自动归档删除 |
| 数据库插入成功但异步任务提交失败 | 记录停留在 `0`；使用 `CallerRunsPolicy` 让任务尽量在提交线程执行，进程退出等极端情况由回收任务兜底 |
| 收尾时磁盘已满或移动失败 | 条件更新为 `2-上传失败`，清理暂存文件并记录日志；失败记录不展示为已完成，可在重试或删除时释放 HASH |
| 删除有引用的文件 | 引用检查返回 409；事务回滚，`tb_file_delete` 不产生快照，文件记录保持不变 |
| 播放/下载票据签发后文件被删除/权限变更 | 流请求每次 Range 请求重新查文件和权限，返回 404/403；已开始的文件流可能继续到本次响应结束；物理清理在 Windows 上遇到占用文件时重试 |
| 播放/下载期间修改文件权限或价格 | 下一次流请求重新校验并返回 403；票据本身不缓存权限结论 |
| 多个浏览器并发播放/下载/拖动进度 | 每个 Range 请求独立校验；服务端不按 Range 请求计数；后续建议限制单用户并发连接和带宽，当前未实现 |

### 8.3 收尾任务的状态处理

收尾任务不能简单地“更新 0 行就删除最终文件”，必须区分原因，否则重复任务可能误删已经完成的文件：

1. 移动文件前读取 `tb_file_basic` 的记录：
   - 记录不存在：说明文件已被删除，清理暂存文件以及可能已经生成的最终文件，结束；
   - `file_status = 1`：已完成，结束（幂等）；
   - `file_status = 2`：已失败，清理残留文件，结束；
   - `file_status = 0`：继续。
2. 移动暂存文件到最终路径；若暂存文件不存在但最终文件已存在，且状态仍为 0，视为上次执行已经移动，继续尝试更新状态；两者都不存在则失败。
3. 条件更新 `file_status = 1 WHERE file_id = ? AND file_status = 0`。
4. 若更新影响 0 行，重新读取记录：
   - 记录不存在或 `file_status = 2`：删除最终文件；
   - `file_status = 1`：不删除，视为重复任务。
5. 若移动或更新失败，执行条件更新 `file_status = 2 WHERE file_id = ? AND file_status = 0`，清理暂存文件；如果此时已经是 `1` 或记录已不存在，不要覆盖，也不要误删已完成文件。
6. 删除接口提交后也会根据 `tb_file_delete.file_url` 异步清理最终文件；两个清理任务可能同时执行，重复删除物理文件按成功处理。

### 8.4 超时回收与清理

- 建议增加定时任务（需要 `@EnableScheduling`）：扫描 `file_status = 0` 且 `update_time` 早于阈值的记录，标记为 `2-上传失败`，并清理 `file_url` 对应的最终孤儿文件。阈值应明显大于正常收尾耗时，默认 10 分钟，可配置。
- 暂存路径不保存在数据库中，暂存文件按时间兜底清理：清理暂存区中超过保留时间（例如 24 小时）的 `.staging` 文件，防止异常退出造成磁盘泄漏。
- 用户删除文件后，数据库事务只删除 `tb_file_info`、`tb_file_basic` 并写入 `tb_file_delete` 快照；物理文件清理在事务提交后异步执行，失败时可根据快照中的 `file_url` 重试。
- `tb_file_delete` 记录当前保留作为删除快照/审计依据，不随物理文件清理自动删除；该表有 `create_time`、`update_time` 可用于按时间清理快照，但没有物理清理状态字段，清理任务对同一 `file_url` 重复执行也必须幂等（文件不存在视为已清理）。如果后续需要跟踪清理结果，再评估增加状态字段。

## 9. 安全设计

### 9.1 认证与所有权

- 除播放流、下载流接口外，其余接口全部要求 JWT 登录；`SecurityConfig` 当前对所有未显式放行的路径执行 `anyRequest().authenticated()`。实施时需新增放行 `GET /api/file/play/**` 和 `GET /api/file/download/**`；这两个路径不使用登录 JWT，而是由对应接口内部校验 `playTicket`/`downloadTicket` 签发的短期票据，`playTicket`/`downloadTicket` 本身仍需 JWT。
- 文件所有者以 Token 对应的用户主键为准。上传接口的 `userId` 只是校验参数，不匹配返回 403；编辑、删除、我的文件列表不允许通过参数指定他人。
- 播放/下载票据绑定观看者/下载者数字 ID 和 `fileId`，`purpose` 不同不能互换，不能用于调用其他接口；其签名密钥与登录 JWT 密钥分离。
- JWT 签名有效但对应账号已被逻辑删除时，视为未认证，返回 401，不再继续执行业务操作。
- 非所有者编辑或删除返回 403；不存在或已删除（文件记录已被物理删除）返回 404。文件表查询不再依赖逻辑删除字段。
- 项目当前没有管理员角色，任何用户都不能编辑/删除他人文件。

### 9.2 越权与信息泄露

- 搜索结果的可见性规则在 SQL 中强制生效，不能通过传入 `permission = 2`、`ownerId` 或 `fileStatus` 绕过。
- 默认搜索只返回已上传完成且当前用户可见的文件；“我的文件”模式仅对 `ownerId = 当前用户` 开放。
- 响应不返回 `fileUrl`、`fileHash`、暂存路径、磁盘绝对路径。异常消息也不包含这些信息。
- 上传去重存在“存在性探测”风险：任何用户上传一段与已有文件内容相同的数据时都会收到 409，从而知道该内容已存在。当前全局去重方案接受这一权衡；若隐私要求更高，需要改为按所有者去重或引入内容加密/更复杂的内容寻址方案。
- 删除文件时，`tb_file_info`、`tb_file_basic` 记录会在事务中物理删除，`tb_file_delete` 只保留 `file_id`、`file_url` 快照；物理字节在异步清理完成前可能仍在磁盘上。本版播放/下载接口都必须先查文件记录是否存在且 `file_status = 1`，不能直接通过静态路径访问，也不能用 `tb_file_delete` 作为下载/播放依据。
- 删除表中的 `file_id`、`file_url` 属于内部数据，不通过本设计的任何接口返回；日志中也只记录必要标识。

### 9.3 路径与文件名安全

- 物理存储路径完全由服务端生成（日期目录 + UUID + 规范化扩展名），客户端 `fileName` 仅作为数据库展示字段，不参与路径拼接。
- 校验 `fileName` 不包含 `/`、`\` 和控制字符；服务端不使用 multipart 原始文件名中的路径片段。
- 播放/下载接口解析 `file_url` 时必须 `normalize()` 并校验结果仍位于 `app.file.storage-dir` 之下，拒绝 `..` 路径和绝对路径；两个接口不接受客户端传入的存储路径，只接受 `fileId`。
- 如果后续增加压缩包解压、预览等能力，必须单独做路径穿越防护，不能直接沿用本规则。

### 9.4 大小与拒绝服务

- 单文件上限 200MB，整个 multipart 请求上限 210MB；超出由 Spring 或业务层拦截，且不会写入长期存储。
- 流式读取 + HASH，禁止把 200MB 文件整体读入 `byte[]` 或 `String`；避免大文件造成堆内存溢出。
- 提高全局 multipart 上限后，**头像接口将失去原来的 5MB 隐式限制**，必须在读取 `image.getBytes()` 之前显式校验 5MB，否则恶意用户可借头像接口分配大内存。该改动列为实施必做项，见第 10.1 节。
- 暂存区需要监控磁盘配额；建议对同一用户的并发上传数量或上传频率做限流（本设计未实现，可作为后续网关/应用层增强）。
- 播放/下载接口使用 `FileSystemResource`/`ResourceRegion` 等流式方式输出，禁止把文件读入 `byte[]`；Range 每次只能读取请求范围内的字节，不能因为 `Range` 请求重复读取完整文件。建议后续对播放/下载连接数、单用户并发数和带宽做限流；当前设计未实现这些限流。
- 反向代理（Nginx 等）的请求体上限和读取超时要大于 210MB 及大文件上传耗时，否则 200MB 限制尚未生效就被代理截断；播放/下载场景还需允许长连接、透传 `Range` 并避免代理把整个文件缓冲/压缩后再返回。

### 9.5 内容安全

- 本设计不限制上传文件的扩展名和 MIME 类型，任意内容都可能被上传。文件作为不可信内容保存，不应在服务端解析执行。
- 播放接口只对第 7.8.2 节白名单内的视频容器做 `Content-Disposition: inline` 输出；HTML、SVG、JavaScript 等类型不能通过播放接口内联返回，避免同源 XSS。下载接口统一以 `application/octet-stream` + `Content-Disposition: attachment` 返回任意文件，并带 `X-Content-Type-Options: nosniff`；下载内容不能内联渲染。
- 播放接口按扩展名映射 `Content-Type`，并不解析视频编码；容器伪装或编码不兼容（如 HEVC）可能在浏览器中播放失败。不要把 `Content-Type` 当作内容安全的唯一保证。
- 病毒扫描、内容审核、敏感文件识别不在本期范围；如平台需要开放播放/下载，应在下载/转码环节增加。

### 9.6 SQL 与日志

- 搜索 SQL 使用 MyBatis 参数绑定；`keyword` 的 `%`、`_`、转义符在应用层转义后作为普通字符匹配，避免通配符语义被滥用。
- 日志只记录 `fileId`、用户数字 ID、状态变更、耗时和错误；不打印上传内容、完整 Token、播放票据、下载票据、完整 `playUrl`/`downloadUrl` 查询串、数据库连接信息或物理路径。
- 访问日志/反向代理日志也应避免记录 `ticket` 查询串；前端页面建议配置合适的 `Referrer-Policy`，避免播放/下载 URL 通过 Referer 泄露到第三方。

### 9.7 访问票据与流式接口安全

- 播放票据和下载票据使用独立于登录 JWT 的访问票据签名密钥，票据包含 `viewerId`、`fileId`、`purpose=file-play/file-download`、`iat`、`exp`；登录 JWT 不能访问播放/下载流，访问票据也不能访问其他业务接口。
- 每种票据使用独立 `purpose`，只能用于对应的播放或下载接口，不能互换；票据只绑定一个观看者/下载者和一个文件，默认有效期 `30m`。缺少、签名错误、过期、`purpose` 不符或 `fileId` 不匹配统一返回 `401`。票据不落库、不单独撤销；文件删除、权限/好友关系/价格变化时，对应接口每次请求重新校验，立即生效。
- 票据在 URL 查询串中传输，属于 Bearer 凭证：短有效期、不记录日志、不长期缓存、不通过 Referer 泄露；不要把它等同于用户的长期登录凭证。
- `GET /api/file/play/**`、`GET /api/file/download/**` 在 `SecurityConfig` 中放行，但对应 Controller/Service 必须完成票据校验；不能因为路径被放行就返回任意本地文件。不得把文件存储目录配置为静态资源目录。
- 文件删除后已签发但未使用的票据不能继续播放或下载；`tb_file_delete` 仅是删除快照，不参与播放/下载授权。
- 播放响应采用 `Cache-Control: private, no-store`，并限制可内联类型为视频白名单；下载响应使用 `Content-Type: application/octet-stream`、`Content-Disposition: attachment` 和 `X-Content-Type-Options: nosniff`，任意文件都不得内联渲染；Range 请求同样执行完整鉴权，不能通过构造 `Range` 绕过权限。
- 跨域部署需要明确的 CORS 白名单，不能使用 `*` 放宽带票据的私有视频/文件访问；推荐同源代理。

## 10. 配置与实现改造

### 10.1 配置变更

当前 `starter/src/main/resources/application.yml` 中 multipart 上限是头像使用的 5MB/6MB，文件上传需要调整：

```yaml
spring:
  servlet:
    multipart:
      max-file-size: 200MB
      max-request-size: 210MB

app:
  file:
    # 私有文件存储根目录；不要放到 app.upload.dir 下面
    storage-dir: ${APP_FILE_STORAGE_DIR:file-data}
    # 业务层单文件大小上限，供 FileStorageService 做精确校验
    max-size: ${APP_FILE_MAX_SIZE:200MB}
    # 超时未收尾的上传记录回收阈值
    stale-upload-timeout: ${APP_FILE_STALE_TIMEOUT:10m}
    # 访问票据（播放/下载）独立签名密钥，至少 32 字节；不能与 app.security.jwt.secret 相同
    access-ticket-secret: ${APP_FILE_ACCESS_TICKET_SECRET:six-degrees-local-access-ticket-secret-change-me-2026-01}
    # 访问票据（播放/下载）有效期
    access-ticket-ttl: ${APP_FILE_ACCESS_TICKET_TTL:30m}
```

注意：

- `200MB` 在 Spring 的 `DataSize` 中按二进制换算为 `209,715,200` 字节；业务层校验应保持相同口径。
- `max-request-size` 必须大于 `max-file-size`，为 multipart 边界和文本字段留出空间；210MB 是建议值，调整单文件上限时需同时调整。
- 环境变量 `APP_FILE_STORAGE_DIR` 应指向持久化目录；`file-data/` 加入 `.gitignore`。
- 如果使用网关/反向代理，同步调整其最大请求体大小和超时；播放/下载接口还要允许长连接、透传 `Range`，避免代理把文件整包缓冲后再输出或启用会改变字节范围/大小的压缩。
- **头像兼容改动（必须）**：全局 multipart 上限从 5MB/6MB 提高到 200MB/210MB 后，`UserInfoController.editUserProfile` 中的 `image.getBytes()` 之前必须先判断 `image.getSize()`，超过 5MB 直接返回 400（例如 `图片文件大小不能超过 5MB`），并更新现有接口文档和测试。头像 5MB 限制不能依赖全局 multipart 配置继续生效。
- 文件超限的全局异常处理需要区分请求来源：文件接口返回 `文件大小不能超过 200MB，无法上传`，头像接口保持原来的 `上传文件大小超出限制`（或由头像自己的显式校验覆盖 5MB 情况）。可在 `MaxUploadSizeExceededException` 处理器中根据请求路径判断，避免影响现有头像接口契约。
- 访问票据密钥必须与登录 JWT 密钥分离，生产环境通过 `APP_FILE_ACCESS_TICKET_SECRET` 覆盖本地默认值；不得把登录 JWT 当作访问票据使用。票据有效期通过 `APP_FILE_ACCESS_TICKET_TTL` 调整，过短会导致长视频续播/Seek 或大文件续传频繁失败，过长会增加 URL 泄露风险。
- 跨域部署需在 CORS 中只允许可信前端来源，并暴露 `Content-Disposition`、`Content-Range`、`Accept-Ranges`、`Content-Length` 等响应头；当前项目没有统一 CORS 配置，推荐通过同源代理访问。

### 10.2 异常与全局处理

在 `starter` 的 `GlobalExceptionHandler` 中补充：

| 新增/调整 | HTTP / code | 说明 |
| --- | --- | --- |
| `FileAlreadyExistsException` | `409 / 409` | HASH 重复（存在状态 0/1 的同 HASH 记录）；`data` 为 `{}` |
| `FileNotFoundException` | `404 / 404` | 文件不存在（删除后记录已物理删除） |
| `FileStateConflictException` | `409 / 409` | 状态不允许当前操作（如上传中编辑） |
| `FileSizeExceededException` | `400 / 400` | 业务层发现单文件超过 200MB |
| `StorageException` | `500 / 500` | 文件系统读写失败，消息使用统一安全文案 |
| `InvalidAccessTicketException` | `401 / 401` | 播放/下载票据缺失、签名错误、已过期、`purpose` 不符或 `fileId` 不匹配 |
| `UnsupportedPlaybackException` | `400 / 400` | 文件扩展名不在视频播放白名单 |
| `BindException` | `400 / 400` | multipart 表单绑定/校验失败，返回字段错误映射；现有 JSON 请求继续由 `MethodArgumentNotValidException` 处理 |
| `HttpMessageNotReadableException` | `400 / 400` | 请求体不是合法 JSON，避免返回 Spring 默认错误结构 |
| `MultipartException`（非超限） | `400 / 400` | multipart 格式错误 |
| `MaxUploadSizeExceededException` | `400 / 400` | 调整提示消息，区分文件接口与头像接口 |

- 复用已有 `ForbiddenException`（403）和 `ResultCode`，暂不新增 `ResultCode`；超过大小继续使用 400，与现有 `MaxUploadSizeExceededException` 处理保持一致。如果后续平台统一要求 413 Payload Too Large，可再新增 `ResultCode` 并调整文档/前端。
- 服务层捕获并转换的 `DuplicateKeyException` 不要直接暴露到全局异常：`tb_file_basic.file_hash` 冲突应转换为 `FileAlreadyExistsException`，`tb_file_delete.file_id` 冲突或并发删除应转换为 `FileStateConflictException`/404。
- 删除前的引用检查命中时由服务层返回 409；如果应用层检查后并发新增引用导致外键异常，由服务层转换为 409，事务回滚，不能返回 500 或泄露外键信息。
- 访问票据校验失败不要复用登录认证异常（现有处理器会返回“用户ID或密码错误”），应抛出 `InvalidAccessTicketException`；播放接口映射为 `401 播放凭证无效或已过期`，下载接口映射为 `401 下载凭证无效或已过期`。
- 播放/下载成功响应（`200`/`206` 二进制流）不经过 `Result` 包装；Range 不可满足的 `416` 由 `FilePlaybackController`/`FileDownloadController` 直接设置状态码和 `Content-Range`，不需要新增 `ResultCode`。
- 校验方式：JSON 接口使用 `@Valid @RequestBody`；上传表单建议用 `@Valid` 绑定文本字段的 `@ModelAttribute` 对象，`file` 单独作为 `@RequestParam("file") MultipartFile`，并处理 `BindException`。也可以选择在服务层手动校验并抛出 `IllegalArgumentException`，但必须保证提示一致。

### 10.3 数据与脚本变更清单

1. `docs/database-init.sql`：
   - 新增 `tb_file_delete`，字段为 `id`、`file_id`、`file_url`、`create_time`、`update_time`，主键 `id`，唯一索引 `file_id`；
   - `tb_file_basic.file_status` 注释增加 `2-上传失败`；
   - `tb_file_basic` 删除 `deleted` 列和 `idx_tb_file_basic_deleted` 索引；保留 `uk_tb_file_basic_file_hash`，不引入生成列；
   - 视情况增加第 5.5 节的查询索引。
2. `starter/src/main/resources/schema.sql`：补充 `tb_file_basic`、`tb_file_info`、`tb_file_delete` 的 `CREATE TABLE IF NOT EXISTS`，并确保运行时创建的约束与新结构一致。
3. `starter/src/test/resources/schema-test.sql`：同步测试表结构；文件表不再使用生成列，按普通表结构和唯一索引验证即可。
4. 新增的配置、异常处理、线程池配置、`FileController` 和播放/下载相关模块见上述模块清单；`SecurityConfig` 需放行 `GET /api/file/play/**` 与 `GET /api/file/download/**`，但只能由对应接口的票据校验逻辑放行，其他 `/api/file/**` 保持 JWT 保护。
5. 播放/下载接口不需要修改文件表结构：播放的 `Content-Type` 由 `file_url` 扩展名白名单映射，下载统一返回 `application/octet-stream`；如果后续要支持更多类型、可信媒体类型或转码，再评估增加 `content_type` 字段。
6. 更新 `docs/er-diagram.md`、`docs/api.md`、`README.md` 的接口与限制说明（新增删除表、移除文件表逻辑删除、200MB、头像 5MB、播放/下载接口、访问票据、视频格式限制、文件接口未实现状态改为实现后更新）。

## 11. 测试方案

### 11.1 单元测试

| 模块 | 用例 |
| --- | --- |
| 上传-大小 | 0 字节拒绝；恰好 200MB 通过；超过 200MB 拒绝；流式读取过程中超过上限时中断；测试通过可配置的 `app.file.max-size` 使用小上限，不构造真实的 200MB 文件 |
| 上传-元数据 | `fileName` 为空/超长/含 `/`、`\`、控制字符；`permission` 不在 0/1/2；`filePrice` 为负/小数位超限/超过 16 位整数；`description` 超长 |
| 上传-所有权 | `userId` 与登录用户不一致返回 403；当前用户不存在/已删除时的处理 |
| 上传-HASH | SHA-256 值与测试向量一致；相同内容得到相同 HASH；`tb_file_basic.file_hash` 唯一索引冲突转换为 409；`tb_file_delete.file_id` 唯一索引冲突不会误报为完成 |
| 上传-去重 | 状态 `0/1` 的相同 HASH 记录拒绝上传；物理删除后的文件不再占用 HASH；状态 `2` 的失败记录在重试时先写删除表快照并删除旧 info/basic，再创建新记录；错误后暂存文件被清理 |
| 上传-收尾 | 成功 `0 -> 1`；失败 `0 -> 2`；重复收尾幂等且不误删已完成文件；删除与收尾并发时清理最终文件；状态 1 不覆盖 |
| 上传-事务 | `tb_file_info` 插入失败时 `tb_file_basic` 回滚；失败记录归档删除与新记录插入在同一事务；回滚后不提交异步任务；暂存清理 |
| 删除-事务 | 快照写入失败、`tb_file_info` 删除失败或 `tb_file_basic` 删除失败时整体回滚，删除表不产生残留记录；条件删除影响 0 行时的处理 |
| 删除 | 所有者删除成功；非所有者 403；不存在/已删除 404；各状态下删除；`tb_file_delete` 写入正确快照（`id` 自增、`file_id`、`file_url` 原值、`create_time`/`update_time` 自动维护）；`tb_file_info`、`tb_file_basic` 物理删除；删除后搜索不可见且可重新上传相同内容；重复删除 404 |
| 删除-引用 | `tb_transaction_info`、`tb_file_tag`、`tb_post_file` 任一存在引用时返回 409，删除表不产生记录，`tb_file_basic`/`tb_file_info` 不变；帖子逻辑删除后的 `tb_post_file` 行仍视为引用；评论不再引用文件，评论记录不影响文件删除 |
| 编辑 | 所有者编辑四个字段；非所有者 403；上传中/失败 409；已被物理删除的文件 404；文件二进制/HASH/URL/所有者不可变；未知字段不生效；全量更新语义 |
| 搜索-默认 | 无参数返回最近 10 个已完成可见文件；按 `create_time DESC, file_id DESC` 排序；没有数据返回空列表 |
| 搜索-分页 | 默认 10；`pageSize` 上限 50；越界参数返回 400 |
| 搜索-可见性 | 公开/好友/自己三种权限分别验证所有者、好友、其他用户、未登录；已删除与未完成文件排除；`permission` 条件不能放大可见范围 |
| 搜索-我的文件 | `ownerId = 当前用户` 返回 0/1/2 状态；`fileStatus` 筛选；`ownerId` 为他人时 `fileStatus` 返回 400 |
| 搜索-筛选 | keyword 匹配 `file_name` 与 `description`；`%`、`_` 转义；价格上下界包含；`minPrice > maxPrice` 返回 400 |
| 搜索-好友 | 好友表存在关系/不存在关系时的可见性；按第 13 节确认的规则补充双向/单向测试 |
| 播放-票据 | 公开/好友/自己三种权限下各角色能否申请；状态 `0/1/2`；付费文件当前可见但未购买也能申请；所有者/已购买用户权限收紧后仍可申请；不可见且无购买记录 403；扩展名白名单；文件记录/物理文件缺失；不同密钥签发的票据不可用 |
| 播放-流 | 不带 Range 返回 200 完整字节；合法单段 Range 返回 206 且字节范围、`Content-Range`、`Content-Length` 正确；不可满足 Range 返回 416；非法/多段 Range 按约定忽略；错误票据/缺失票据 401；文件被删除 404；不可见且无购买记录 403；付费文件可见但未购买仍可播放；已购买后权限收紧仍可访问；`file_status` 不为 1 时 409；`Content-Type` 与白名单扩展名匹配 |
| 播放-安全 | 使用登录 JWT 密钥签发的票据不能访问流接口；播放票据不能作为 Bearer Token 访问登录接口；票据绑定 `fileId` 不可替换；只允许白名单视频内联返回；响应带 `X-Content-Type-Options: nosniff`；测试确认成功路径不持有数据库事务、不把文件整体读入内存 |
| 下载-票据 | 公开/好友/自己三种权限下各角色能否申请；状态 `0/1/2`；付费文件所有者可申请、非所有者未购买 403、已购买可申请；购买后权限收紧仍可申请；不限制扩展名（MKV、AVI、ZIP、PDF 等均可）；文件记录/物理文件缺失；票据 `purpose = file-download`；下载票据不能用于播放接口 |
| 下载-流 | 不带 Range 返回 200；合法 Range 返回 206 且字节范围、`Content-Range`、`Content-Length` 正确；不可满足 Range 返回 416；`Content-Type: application/octet-stream`、`Content-Disposition: attachment`、文件名编码正确；错误/过期/下载票据换成播放或换 fileId 返回 401；文件删除后 404；未购买/不可见 403；已购买后权限收紧仍可访问；`file_status` 非 1 时 409 |
| 票据-隔离 | 播放票据、下载票据使用独立 `purpose`，互换访问返回 401；两种票据都不能作为登录 JWT 访问业务接口；登录 JWT 签名密钥签发的 token 不能被访问票据校验组件接受 |

### 11.2 接口集成测试

- 使用 MockMvc 或等价方式覆盖原有四个接口及 `playTicket`/`downloadTicket` 的 HTTP 行为、统一 `Result` 结构、HTTP 状态码与 `code` 一致；播放/下载流接口单独验证二进制响应和 Range 头。
- 上传：未认证 401；`userId` 不一致 403；缺失 `file` 400；超限 400（测试 profile 使用更小的 multipart/业务上限）；重复 409；成功后查询“我的文件”能看到 `fileStatus`，等待收尾后变为 1；失败记录重试后旧删除快照存在、新记录创建。
- 删除：携带 JSON 的 `DELETE` 请求；非所有者 403；已删除 404；未认证 401；成功删除后 `tb_file_delete` 有快照且文件表记录不存在。
- 删除引用保护：交易/标签/帖子关联存在引用时 409；无引用时删除成功；评论记录不触发引用保护。
- 编辑：JSON 编辑成功返回最新信息；multipart 请求 415；上传中 409；未知字段不改变只读字段；删除后 404。
- 搜索：空请求体、`{}`、筛选组合、默认 10 条、可见性矩阵；删除后的文件不再出现。
- 播放：`playTicket` 需要有效 JWT；`play` 请求不携带 `Authorization`，用返回的 `playUrl` 访问；验证 `200`/`206`/`416`、`Content-Type`、`Content-Range`、`Accept-Ranges`；验证错误票据、过期票据、`fileId` 不匹配、非视频格式、付费文件可见未购买可播放、不可见且未购买 403、删除后访问、权限变更后已购买用户仍可访问。使用小文件测试 Range，避免集成测试构造 200MB 视频。
- 下载：`downloadTicket` 需要有效 JWT；`download` 请求不携带 `Authorization`，用返回的 `downloadUrl` 访问；验证 `200`/`206`/`416`、`Content-Type: application/octet-stream`、`Content-Disposition: attachment` 和文件名；验证非视频类型（如 PDF/ZIP）也可下载、错误/过期票据、`purpose` 不匹配、付费文件未购买 403/已购买成功、删除后访问、未购买或不可见 403、购买后权限收紧仍成功；确认不返回物理路径。
- 异步：测试线程池使用同步或可控执行器，或轮询等待状态更新；避免依赖固定 `sleep`。
- 数据库：验证 `tb_file_basic.file_hash`、`tb_file_delete.file_id` 唯一索引在 MySQL 的行为；验证删除事务的原子性（快照写入失败或 `tb_file_basic` 删除失败时全部回滚）。
- 头像回归：全局 multipart 上限提高后，超过 5MB 的头像仍返回 400，且未读取大文件到内存。

### 11.3 手工验收

1. 上传一个 201MB 文件，确认返回 `400` 且提示文件大小不能超过 200MB，数据库无新增记录、暂存区无残留。
2. 上传一个正常文件，确认返回 `200` 和 `fileId`，随后用 `searchFile` + `ownerId=当前用户` 能看到该文件，状态从 `0` 变为 `1`。
3. 再次上传相同内容的文件（可改名），确认返回 `409`，列表中没有新增记录。
4. 删除自己的文件，确认 `tb_file_delete` 新增一条 `id`、`file_id`、`file_url`、`create_time`、`update_time` 快照，`tb_file_basic`、`tb_file_info` 对应记录已删除，搜索不可见；删除他人文件返回 `403`；删除不存在的文件返回 `404`。
5. 编辑自己的文件名称、描述、权限、价格，确认返回最新信息；尝试编辑上传中/失败/他人的文件均被拒绝。
6. 不传参数搜索，确认返回最近 10 个当前用户可见且已完成的文件，顺序按上传时间倒序。
7. 分别验证公开、好友可见、仅自己可见文件对不同用户的搜索可见性。
8. 删除文件后重新上传相同内容，确认 `tb_file_basic` 中没有旧记录、新上传成功；使上传失败后重新上传相同内容，确认旧失败记录写入删除表并被删除，新记录创建成功。
9. 上传一个 5–10 秒的 MP4 和 WebM 视频，调用 `playTicket` 后用浏览器 `<video>` 直接播放，确认可播放、可拖动进度条，DevTools 中能看到多个 `206 Partial Content` 请求；检查 `Content-Type`、`Content-Range`、`Accept-Ranges` 正确。
10. 播放不支持的格式（如 MKV）时 `playTicket` 返回 400；改用错误/过期票据访问播放流返回 401；播放中再删除文件，后续请求返回 404；付费视频由非所有者未购买时，只要文件当前可见仍可免费播放；文件不可见且未购买时返回 403；下载票据仍要求购买。
11. 上传一个非视频文件（如 PDF/ZIP）和一个 MKV 视频，调用 `downloadTicket` 后用 `window.location` 或 `<a>` 触发下载，确认浏览器弹出下载并保留正确文件名、`Content-Disposition` 为 `attachment`、`Content-Type` 为 `application/octet-stream`；用下载工具验证 Range 断点续传。
12. 尝试把播放票据用于下载 URL、把下载票据用于播放 URL，均返回 401；下载票据过期、文件在下载前被删除返回相应错误；确认下载过程不会把完整文件加载为前端 Blob。

## 12. 验收标准

| 需求 | 验收结果 |
| --- | --- |
| 超过 200MB 无法上传并提示 | 返回 `400`，提示文件大小超过 200MB；无持久化文件、无数据库记录、无暂存残留；恰好 200MB 可通过 |
| 重复文件不上传 | 存在状态 `0/1` 的相同 HASH 返回 `409`，不新建记录，不保留暂存文件；并发上传同一内容也只有一个成功；状态 `2` 的失败记录重试时先归档删除再创建新记录 |
| 上传成功立即返回 | 校验通过后返回 `200` 和 `fileId`、`fileStatus = 0`；异步收尾后列表状态变为 `1`；收尾失败可见 `2` |
| 文件列表可查看上传状态 | `searchFile` 传入当前用户 `ownerId` 时返回自己名下仍存在的文件及 `fileStatus`；默认搜索不泄露他人未完成/私有文件 |
| 只能删除自己的文件 | 所有者删除成功：先写 `tb_file_delete` 快照，再删除 `tb_file_info`、`tb_file_basic` 记录；他人返回 `403`；不存在/已删除返回 `404`；有交易/标签/帖子（含逻辑删除帖子）引用时返回 `409` |
| 删除后可重新上传 | 删除事务提交后相同内容可重新上传，不受旧 `file_hash` 影响；删除快照保留 `file_id`、`file_url`，可用于物理文件清理 |
| 编辑文本、价格、权限，不编辑文件 | 仅更新 `tb_file_info` 的四个可编辑字段；文件内容、HASH、大小、存储路径、所有者不可修改；他人/未完成/失败文件不可编辑 |
| 搜索无参数返回最近十个 | 无请求体/空对象返回当前用户可见且已完成的最近 10 个文件，`create_time DESC, file_id DESC` |
| 视频在线播放 | 上传可播放的 MP4/WebM 视频后，`playTicket` 返回短期 `playUrl`；浏览器 `<video>` 可直接播放并可拖动进度，服务端返回正确的 `Content-Type`、`Accept-Ranges`、`Content-Range`（200/206/416），不把完整视频读入内存 |
| 播放权限与票据 | 播放票据绑定观看者和文件，未登录无法申请、错误/过期/换文件访问返回 401；文件删除后 404；付费文件当前可见时未购买也可播放，不可见且未购买 403，购买后权限收紧仍可访问；登录 JWT 与播放票据不能互相冒用；只有白名单视频可以内联输出 |
| 文件下载 | `downloadTicket` 返回短期 `downloadUrl`；浏览器原生下载原始文件，不需要在下载 GET 上携带 JWT；响应为 `application/octet-stream` + `Content-Disposition: attachment`，支持 200/206/416 和正确文件名；任意已完成文件类型均可下载，不返回存储路径 |
| 票据与权限 | 播放/下载票据通过 `purpose` 隔离、不能互换，也不能当作登录 JWT 使用；下载票据同样校验公开/好友/自己权限和购买记录（未购买付费文件 403，已购买可访问）；文件删除后旧票据请求返回 404；除播放/下载流外，其余接口都要求 JWT 登录 |

## 13. 待确认问题

以下事项不阻塞本次设计，但需要在对应模块或后续迭代确认：

| # | 问题 | 当前设计 | 建议 |
| --- | --- | --- | --- |
| 1 | 文件被交易/标签/帖子引用时能否删除 | 删除前检查三张引用表（`tb_transaction_info`、`tb_file_tag`、`tb_post_file`），存在引用返回 409（包括 `tb_post_info` 已逻辑删除但 `tb_post_file` 关联行仍存在的帖子）；不移除外键、不级联删除、不修改这些表 | 当前删除表只保存 `file_id`、`file_url` 快照，不承接交易/标签/帖子关联历史；如果产品要求删除有引用的文件，需要由对应模块先确定归档/保留/级联策略，再调整外键和删除表结构 |
| 2 | 删除快照的保留与物理清理 | `tb_file_delete` 记录保留；事务提交后根据快照 `file_url` 异步删除物理文件，失败可重试 | 当前字段为 `id`、`file_id`、`file_url`、`create_time`、`update_time`，没有物理清理状态；已可按 `create_time` 定期清理快照，如需跟踪清理结果需再增加状态字段并支持幂等重试 |
| 3 | 好友关系方向与互斥性 | 暂按 `tb_user_friend` 任一方向存在记录即视为好友 | 好友模块实现前确认是单向关注还是双向好友；确认后统一 SQL 判定 |
| 4 | 搜索是否需要总数和分页器 | 返回 `List`，无总数，默认 10 条、最大 50 条 | 如果前端需要页码和总数，扩展为包含 `total` 的分页响应 |
| 5 | 搜索/播放/下载是否允许匿名访问公开文件 | 不允许；搜索、`playTicket`、`downloadTicket` 都要求登录，播放/下载流使用由登录用户申请到的票据 | 若需要未登录首页展示、播放或下载公开文件，需要调整 SecurityConfig、票据签发和可见性设计 |
| 6 | 上传 `userId` 参数是否保留 | 保留并校验，服务端以 Token 为准 | 长期建议删除该参数，减少前端传错的可能；保留时必须在文档中强调数字主键含义 |
| 7 | 文件类型是否需要白名单/内容审核 | 不限制类型 | 如产品要求仅允许特定类型或需要病毒扫描，需要在保存暂存文件前后增加校验，并更新错误码 |
| 8 | 编辑是否支持局部更新 | 全量更新，`description` 可清空 | 若前端有“只改价格/权限”的快捷操作，建议改为单独接口或明确 PATCH 语义 |
| 9 | 超过 200MB 的 HTTP 状态码 | `400`，沿用现有 `MaxUploadSizeExceededException` 处理 | 若平台统一使用 `413 Payload Too Large`，需要新增结果码并同步前端和网关 |
| 10 | 是否支持 MKV/AVI 等格式或 HLS/转码 | 首版只支持 MP4/WebM 等浏览器原生容器，按白名单内联播放，不做服务端转码 | 如果用户会大量上传非 MP4 视频，需要在异步收尾阶段接入 FFmpeg 转码（MP4 faststart 或 HLS），并相应扩展存储、清理和播放接口 |
| 11 | 付费文件的浏览、购买与下载权限 | 已由 [transaction-design.md](transaction-design.md) 定义：浏览/在线播放按可见性免费（所有者和已购买用户保留访问），下载需要所有者或成功购买记录；购买后权限不受后续权限/价格变化影响 | 余额充值、第三方支付、退款、平台分成等交易系统待确认项见该文档第 13 节 |
| 12 | `Content-Type` 的来源 | 当前按 `file_url` 扩展名白名单映射，不存 MIME | 若需要支持更多类型、避免扩展名与内容不一致或支持转码，建议给 `tb_file_basic` 增加 `content_type` 字段并在上传/转码时写入 |
| 13 | 播放/下载是否计入统计 | 本版播放入口、下载入口和 Range 请求都不增加 `file_view`/`file_download` | 如需统计，建议分别在 `playTicket`/`downloadTicket` 成功签发时对非所有者累计一次，避免 Range 请求重复计数；是否区分观看/下载需产品确认 |

## 14. 参考文档

- [数据库初始化脚本](../docs/database-init.sql)
- [数据库 ER 图](../docs/er-diagram.md)
- [现有接口文档](../docs/api.md)
- [项目 README](../README.md)
