# Six Degrees 交易系统设计文档

- 文档版本：v1.1（设计稿）
- 修订说明：调整为“浏览/在线播放免费，购买不是播放前置条件”；购买主要用于解锁下载权限，已购买用户的访问权继续保留
- 技术基线：Java 8 / Spring Boot 2.7.18 / MyBatis-Plus 3.5.7 / MySQL 8 / Spring Security + JWT
- 关联文件系统设计：[file-system-design.md](file-system-design.md)
- 现有数据库脚本：[database-init.sql](../docs/database-init.sql)
- 现有 ER 图：[docs/er-diagram.md](../docs/er-diagram.md)

## 1. 概述

### 1.1 目标

实现一个基于用户余额的文件交易系统：

1. 用户可以查看付费文件的购买状态和下载权限。
2. 付费文件只有完成支付（购买成功）后才允许下载；免费文件不需要交易；文件浏览、元数据查看和在线播放在可见范围内免费。
3. 购买成功后，买家余额扣款，卖家余额入账，并生成不可变的交易记录。
4. 同一用户不能对同一个文件重复扣款；重复请求返回已有购买结果。
5. 用户可以查询自己的购买记录和销售记录。
6. 交易系统的购买记录作为文件**下载权限**的判断依据；在线播放对可见用户免费，购买不是播放的前置条件。

### 1.2 范围

**本设计包含：**

- `POST /api/transaction/buyFile`：使用余额购买文件
- `GET /api/transaction/getPurchaseStatus`：查询当前用户对某个文件的购买/下载权限状态
- `GET /api/transaction/getMyPurchases`：查询我的购买记录
- `GET /api/transaction/getMySales`：查询我的销售记录
- 买卖双方钱包更新、卖家收益计算、交易记录保存、并发与幂等处理
- 与文件系统下载票据的购买权限衔接；文件浏览和在线播放对可见用户免费，购买不是播放的前置条件

**本设计不包含：**

- 充值和第三方支付渠道（支付宝、微信、银行卡等）
- 先创建订单、再支付、支付回调的异步支付状态机
- 退款、撤销购买、交易申诉、退款后的权限回收
- 平台资金账户、提现、结算打款、发票、税务
- 优惠券、会员折扣、订阅、批量购买、竞价
- 管理员强制修改余额、手工补单

> 当前设计采用**平台内余额即时购买**：使用现有 `tb_user_info.money` 作为买家/卖家钱包；用户余额如何充值到账不在本期设计范围。

### 1.3 术语

| 术语 | 含义 |
| --- | --- |
| 买家 `buyer` | 当前登录并购买文件的用户，其数字主键为 `tb_user_login.id` |
| 卖家 `seller` | 被购买文件的所有者，即 `tb_file_info.owner_id`，交易时刻快照到 `tb_transaction_info.seller_id` |
| 文件价格 `filePrice` | `tb_file_info.file_price`，交易时作为成交价快照保存 |
| 余额 `money` | `tb_user_info.money`，目前作为买家和卖家的钱包余额 |
| 交易记录 | `tb_transaction_info` 中的一行成功购买记录；同一条记录既是对账凭证，也是买家的购买凭证 |
| 购买权限 | 买家拥有该文件的一条成功交易记录；用 `buyer_id + file_id` 唯一确定 |
| 浏览/播放权限 | 文件对当前用户当前可见时允许在线播放，不要求购买；所有者和已购买用户也保留播放访问权 |
| 下载权限 | 文件模块对当前用户是否允许申请下载票据的判断结果；付费文件需要所有者或成功购买者，免费文件按可见性 |
| 平台分成 | 买家支付金额减去卖家收益后的差额；本设计只保存卖家收益，不单独记平台账户 |
| 交易号 `transactionId` | `tb_transaction_info.transaction_id`；数据库为 `BIGINT UNSIGNED`，接口中以字符串返回以避免 JavaScript 精度丢失 |

## 2. 与文件系统的关系

### 2.1 现有文件字段

- `tb_file_basic.file_status`：文件上传状态，只有 `1-上传完成` 的文件可购买。
- `tb_file_info.file_price`：文件价格；`0.00` 表示免费，`> 0` 表示付费。
- `tb_file_info.owner_id`：文件所有者，也是交易卖家。
- `tb_file_info.permission`：公开/好友/自己，决定谁有权看到和购买文件。
- `tb_user_info.money`：现有余额字段，本设计不新增钱包表。

### 2.2 浏览、播放与下载的访问规则

购买记录是付费文件**下载权限**的来源；浏览、元数据查看和在线播放在可见范围内免费，购买不是播放的前置条件。访问判断分为两条：

| 判断 | 规则 |
| --- | --- |
| 浏览/在线播放 | `file_status = 1` 且（当前用户是所有者，或存在成功购买记录，或文件当前对当前用户可见） |
| 下载 | `file_status = 1` 且（当前用户是所有者，或存在成功购买记录，或 `file_price = 0` 且文件当前对当前用户可见） |

具体场景：

| 场景 | 浏览/在线播放 | 下载 |
| --- | --- | --- |
| 免费文件，所有者 | 允许 | 允许 |
| 免费文件，非所有者当前可见 | 允许（免费） | 允许（免费文件无需购买） |
| 免费文件，非所有者当前不可见且未购买 | 不允许 | 不允许 |
| 付费文件，所有者 | 允许 | 允许 |
| 付费文件，非所有者当前可见且未购买 | 允许（免费播放） | 不允许，需先购买 |
| 付费文件，非所有者已购买 | 允许 | 允许 |
| 付费文件，非所有者当前不可见且未购买 | 不允许 | 不允许 |
| 付费文件，非所有者当前不可见但已购买 | 允许（购买访问权持久） | 允许 |
| 已购买用户（文件之后改为免费或权限收紧） | 允许 | 允许 |

说明：

- **购买只能发生在购买时文件对买家可见的情况下**：公开文件任何登录用户可买；好友文件需要当前好友关系；仅自己可见的文件只有所有者可见，其他人不能购买。
- 在线播放不以购买为前置条件：只要付费文件当前对用户可见，未购买用户也可以申请播放票据并在线播放；但不能下载。
- 浏览/在线播放免费指不收取购买费用，不改变文件可见性和登录要求；未登录用户仍然不能访问文件业务接口。
- 购买成功后，买家获得该文件的下载权限；购买记录同时作为已购买用户的访问凭证，之后卖家将权限收紧为“仅好友”或“仅自己”时，买家仍保留播放/下载访问权，不再受价格修改影响。该规则是为了保证“付费获得的授权”可持久使用。
- 文件模块每次播放/下载请求仍然校验 `file_status = 1`、所有权、购买记录和当前可见性；如果文件已被删除，即使曾经购买也无法访问。
- 本设计当前不提供退款，因此不涉及退款后撤销下载权限。
- 文件删除接口目前会在 `tb_transaction_info` 存在该 `file_id` 时拒绝物理删除（409），这与已购买用户的访问权保持一致；已售文件的删除/下架策略见第 13 节。

### 2.3 搜索与购买状态的关系

- 文件搜索仍按 `permission`、好友关系决定是否展示元数据，不因为用户购买过就突破搜索权限。
- 已购买但当前搜索不可见的文件，仍可以通过“我的购买”列表、`getPurchaseStatus` 和播放/下载票据接口访问；建议前端同时展示“我的购买”入口。
- 搜索接口不返回 `purchased`/`canDownload`，前端可在需要时调用 `getPurchaseStatus`；后续优化方案见第 13 节。

## 3. 设计决策摘要

| 主题 | 决策 |
| --- | --- |
| 支付方式 | 平台内余额即时扣款，不经过第三方支付，不设计待支付订单 |
| 钱包 | 复用 `tb_user_info.money`，买家扣减、卖家入账 |
| 交易凭证 | 每个成功的购买在 `tb_transaction_info` 插入一条不可变记录 |
| 重复购买 | 由 `(buyer_id, file_id)` 唯一索引保证只扣款一次；重复请求返回已有交易并标记 `alreadyPurchased = true` |
| 交易号 | 服务端生成全局唯一 `transaction_id`，接口中以字符串返回 |
| 买卖双方 | 买家来自 JWT；卖家来自文件所有者，不接受客户端指定 |
| 价格 | 成交价以数据库当前 `file_price` 为准；客户端可传 `expectedPrice` 做价格一致性校验 |
| 卖家收益 | 按平台配置的卖家分成比例计算，交易时快照保存 `profit_percent`、`user_profit` |
| 浏览/在线播放 | 可见用户免费播放，不要求购买；所有者和已购买用户额外保留播放访问权 |
| 下载权限 | 付费文件：所有者或已有成功购买记录才可下载；免费文件按可见性，无需购买 |
| 权限持久性 | 购买后下载权限和已购访问权不受后续权限、价格修改影响，但受文件是否存在、状态是否为完成影响 |
| 余额来源 | 目前由现有用户资料中的 `money` 字段提供，充值和第三方支付另行设计 |

## 4. 数据模型与数据库调整

### 4.1 交易表 `tb_transaction_info`

现有字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `BIGINT` | 自增主键，内部使用 |
| `transaction_id` | `BIGINT UNSIGNED` | 交易号，唯一 |
| `file_id` | `BIGINT` | 被交易文件，关联 `tb_file_basic.file_id` |
| `file_price` | `DECIMAL(18,2)` | 交易价格快照 |
| `user_profit` | `DECIMAL(18,2)` | 卖家收益 |
| `profit_percent` | `DECIMAL(5,2)` | 本次交易使用的卖家分成比例（百分比） |
| `create_time` | `DATETIME(6)` | 交易创建时间 |
| `update_time` | `DATETIME(6)` | 最后更新时间 |

需要补充的字段和约束：

| 字段/索引 | 类型 | 说明 |
| --- | --- | --- |
| `buyer_id` | `BIGINT NOT NULL` | 买家，关联 `tb_user_login.id` |
| `seller_id` | `BIGINT NOT NULL` | 卖家（文件所有者快照），关联 `tb_user_login.id` |
| `uk_tb_transaction_info_buyer_file` | 唯一索引 | `(buyer_id, file_id)`，防止同一买家重复购买同一文件；同时用于购买记录查询 |
| `idx_tb_transaction_info_buyer_time` | 普通索引 | `(buyer_id, create_time)`，支持“我的购买”按时间倒序分页 |
| `idx_tb_transaction_info_seller_time` | 普通索引 | `(seller_id, create_time)`，支持“我的销售”按时间倒序分页 |
| `fk_tb_transaction_info_buyer_login` | 外键 | `buyer_id → tb_user_login.id` |
| `fk_tb_transaction_info_seller_login` | 外键 | `seller_id → tb_user_login.id` |

建议的 `ALTER TABLE`：

```sql
ALTER TABLE tb_transaction_info
    ADD COLUMN buyer_id BIGINT NOT NULL
        COMMENT '买家ID，关联 tb_user_login.id' AFTER file_id,
    ADD COLUMN seller_id BIGINT NOT NULL
        COMMENT '卖家ID，关联 tb_user_login.id' AFTER buyer_id,
    ADD UNIQUE KEY uk_tb_transaction_info_buyer_file (buyer_id, file_id),
    ADD KEY idx_tb_transaction_info_buyer_time (buyer_id, create_time),
    ADD KEY idx_tb_transaction_info_seller_time (seller_id, create_time),
    ADD CONSTRAINT fk_tb_transaction_info_buyer_login
        FOREIGN KEY (buyer_id) REFERENCES tb_user_login (id),
    ADD CONSTRAINT fk_tb_transaction_info_seller_login
        FOREIGN KEY (seller_id) REFERENCES tb_user_login (id);
```

说明：

- 交易表只保存**成功交易**；没有待支付、已取消、已退款等状态。失败或余额不足的请求不会插入交易记录。
- `(buyer_id, file_id)` 唯一意味着同一买家对同一文件最多一条交易记录。当前不支持退款后重新购买；如果未来支持退款，需要重新评估该唯一约束（可能需要增加交易状态或单独的购买权限表）。
- `transaction_id` 由服务端生成全局唯一值（例如雪花算法或等价发号器），数据库唯一索引兜底；不要使用客户端传入的交易号。
- 不需要新增单独的“购买权限表”：成功交易记录本身就是购买凭证；下载权限查询使用 `buyer_id + file_id` 的唯一索引。
- 已有数据库中的 `tb_transaction_info` 若已有历史数据，需要先处理 `buyer_id`/`seller_id` 的填充或清空策略；当前项目文件/交易 Java 代码尚未实现，预期无生产数据。
- 现有 `tb_user_info.money`、`tb_file_info.file_price`、`tb_file_basic.file_status` 不需要修改字段定义。
- 实施时同步修改 [docs/database-init.sql](../docs/database-init.sql)、运行时建表脚本、`schema-test.sql` 和 [docs/er-diagram.md](../docs/er-diagram.md)，并更新交易表的注释。

### 4.2 钱包字段和交易快照

- 买家钱包：`tb_user_info.money`，按 `tb_user_info.user_id = 买家 tb_user_login.id` 查询。
- 卖家钱包：`tb_user_info.money`，按 `tb_user_info.user_id = 卖家 tb_user_login.id` 查询。
- 钱包读写必须使用数据库原子更新，不使用“先查询余额再写回”的方式。
- 交易成功后保存以下快照，后续修改文件价格或分成比例不影响历史交易：
  - `file_price`：成交价；
  - `profit_percent`：本次卖家分成比例；
  - `user_profit`：本次卖家收益；
  - `seller_id`：当时的文件所有者；
  - `buyer_id`：买家。

## 5. 购买与结算规则

### 5.1 购买条件

只有同时满足以下条件才能创建新交易：

1. 当前用户已登录且账号有效。
2. 文件记录存在（`deleted` 已从文件表移除；文件不存在即无记录）且 `file_status = 1`。
3. 文件价格 `file_price > 0`；免费文件不需要也不允许购买。
4. 买家不是文件所有者；所有者直接拥有访问权，不能购买自己的文件。
5. 买家在购买时满足文件系统设计第 7.6.3 节的文件可见性规则：
   - 公开文件：所有登录用户可购买；
   - 仅好友可见：买家必须是所有者好友；
   - 仅自己可见：只有所有者可见，其他用户不能购买。
6. 如果请求传入 `expectedPrice`，它必须等于当前 `tb_file_info.file_price`；不一致时不扣款并返回 409。
7. 买家余额不少于 `file_price`；余额不足不创建交易、不扣款。

已存在成功交易时，购买接口直接返回已有交易，不重复扣款、不再校验当前价格/可见性/余额，见第 7.1 节。

### 5.2 买卖双方和卖家收益

- 买家：当前 JWT 用户。
- 卖家：交易时 `tb_file_info.owner_id`，快照到 `seller_id`。
- 卖家分成比例由平台配置 `app.transaction.profit-percent` 决定，取值 `0.00–100.00`，表示卖家获得的百分比。
- 计算公式：

```text
userProfit     = round(filePrice × profitPercent / 100, 2)
platformProfit = filePrice - userProfit
```

- 使用 `BigDecimal` 和 `RoundingMode.HALF_UP`，结果保留两位小数；禁止使用 `double` 计算金额。
- 买家扣减 `filePrice`，卖家增加 `userProfit`；`platformProfit` 是两者的差额，本设计不写入独立平台账户。
- 平台分成比例在启动时校验范围；交易时使用当前配置值并快照到交易记录。比例的具体默认值属于业务决策，配置示例见第 10.1 节。

### 5.3 购买成功后能获得什么

- 成功交易后，买家获得该文件的购买凭证，可以申请 `downloadTicket` 下载文件，并保留已购买用户的播放访问权。
- **在线播放对可见用户免费**：浏览/播放不需要购买；购买记录的核心新增权限是下载。购买后即使文件权限收紧，已购买用户仍可播放/下载。
- 购买不会修改文件内容、文件名、权限或价格，也不会改变文件的 `owner_id`。
- 购买不会自动增加 `file_view` 或 `file_download` 计数；统计方案见第 13 节。

### 5.4 价格、权限变化和退款

- 购买时的 `file_price`、`profit_percent`、`user_profit`、`seller_id` 都作为交易快照保存。
- 卖家之后修改价格，已完成的交易不补差价、不退款；新购买按新价格计算。
- 未购买但当前可见的用户仍然可以免费在线播放，只是不能下载。
- 买家购买后，卖家将文件权限收紧为“仅好友”或“仅自己”时，已购买买家仍保留播放/下载权限；搜索列表可能按当前权限不再展示该文件，但“我的购买”和下载票据仍可使用。
- 本设计不支持退款，因此也不支持退款后回收权限；未来增加退款时需要定义权限撤销、卖家收益扣回及交易唯一约束的处理方式。

## 6. 接口设计

### 6.1 通用约定

- 服务地址：`http://localhost:8080`
- 统一前缀：`/api/transaction`
- 认证：所有接口都需要 `Authorization: Bearer <token>`；未认证返回 `401`
- 响应：统一使用 `Result<T>`；成功 `code = 200`，失败 HTTP 状态码与 `code` 一致
- 金额：使用 `BigDecimal`，JSON 为数字，保留两位小数
- 时间：ISO 8601 UTC 字符串
- 文件所有者/卖家、买家都由服务端根据 JWT 和文件记录确定，请求不能指定 `buyerId`/`sellerId`
- 交易号 `transactionId` 以字符串返回；数据库仍保存为 `BIGINT UNSIGNED`
- 余额查询复用现有 `GET /api/user-info/getUserInfo` 返回的 `money`，本模块不新增余额查询接口；充值不在本期范围

### 6.2 接口总览

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/transaction/buyFile` | 需登录 | 使用余额购买文件 |
| `GET` | `/api/transaction/getPurchaseStatus?fileId={fileId}` | 需登录 | 查询当前用户对文件的购买/下载权限状态 |
| `GET` | `/api/transaction/getMyPurchases?pageNum=1&pageSize=20` | 需登录 | 查询我的购买记录 |
| `GET` | `/api/transaction/getMySales?pageNum=1&pageSize=20` | 需登录 | 查询我的销售记录 |

### 6.3 购买文件

```http
POST /api/transaction/buyFile
Content-Type: application/json
Authorization: Bearer <token>
```

权限：需要登录；买家必须是当前登录用户。

#### 6.3.1 请求

```json
{
  "fileId": 10001,
  "expectedPrice": 9.90
}
```

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `fileId` | number | 是 | 大于 0，且必须是付费、上传完成的文件 |
| `expectedPrice` | number | 否 | 非负、最多两位小数；若传入，必须等于当前 `file_price`；不一致返回 409，不扣款 |

`expectedPrice` 用于防止“页面显示价格为旧值、后端已经改价”导致用户按未预期价格成交；前端建议始终传入页面展示的当前价格。不传时按数据库当前价格成交。

#### 6.3.2 处理规则

1. 读取文件记录；不存在返回 404。
2. 文件状态必须为 `1`：`0-上传中` 返回 `409 文件尚未上传完成，暂不可购买`，`2-上传失败` 返回 `409 文件上传失败，暂不可购买`。
3. 如果当前买家与该 `file_id` 已存在成功交易，直接返回该交易，`alreadyPurchased = true`，**不再次扣款**（该幂等返回优先于价格、可见性、余额检查）。
4. 新购买时校验：
   - 文件价格必须大于 0，否则返回 `400 免费文件无需购买`；
   - 当前用户不能是文件所有者，否则返回 `409 不能购买自己的文件`；
   - 当前用户必须能看到该文件（公开/好友规则），否则返回 `403 无权购买该文件`；
   - 如传入 `expectedPrice`，必须与当前文件价格相等，否则返回 `409 文件价格已变化，请刷新后重试`；
   - 买家余额必须不少于 `file_price`，否则返回 `400 余额不足，无法购买`。
5. 在同一数据库事务中完成买家扣款、卖家入账和交易记录插入，详见第 7 节。
6. 返回交易结果；`balanceAfter` 是请求完成时买家的当前余额。

#### 6.3.3 成功响应

首次购买：

```json
{
  "code": 200,
  "data": {
    "transactionId": "202612271030150001",
    "fileId": 10001,
    "filePrice": 9.90,
    "alreadyPurchased": false,
    "balanceAfter": 90.10,
    "purchasedAt": "2026-12-27T10:30:15Z"
  },
  "message": "操作成功"
}
```

重复请求（已经购买过）：

```json
{
  "code": 200,
  "data": {
    "transactionId": "202612271030150001",
    "fileId": 10001,
    "filePrice": 9.90,
    "alreadyPurchased": true,
    "balanceAfter": 90.10,
    "purchasedAt": "2026-12-27T10:30:15Z"
  },
  "message": "操作成功"
}
```

说明：

- 重复购买返回原交易的 `transactionId`、原成交价 `filePrice` 和原购买时间 `purchasedAt`，`balanceAfter` 为当前余额，不重复扣款。
- `filePrice` 是成交价快照；对于新购买，它等于当前文件价格；对于重复购买，它可能不同于当前文件价格（卖家后来改价不影响历史成交价）。
- 首次购买的交易号是服务端生成的全局唯一值，不保证为自增数字。

#### 6.3.4 错误响应

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` / `请求参数错误` | `fileId` 缺失/非数字/小于等于 0；`expectedPrice` 格式错误 |
| `400` | `免费文件无需购买` | `file_price = 0` |
| `400` | `余额不足，无法购买` | 买家钱包余额小于文件价格，或买家没有钱包记录视为余额 0 |
| `401` | `未认证或令牌无效，请先登录` | 未携带或携带无效 JWT |
| `403` | `无权购买该文件` | 文件仅好友可见但不是好友，或仅自己可见等不可见状态 |
| `404` | `文件不存在` | 文件记录不存在或已物理删除 |
| `409` | `不能购买自己的文件` | 当前用户是文件所有者 |
| `409` | `文件尚未上传完成，暂不可购买` / `文件上传失败，暂不可购买` | `file_status` 为 `0` 或 `2` |
| `409` | `文件价格已变化，请刷新后重试` | 传入了 `expectedPrice` 且与当前文件价格不一致 |
| `500` | `购买失败，请稍后重试` | 钱包更新、交易记录写入等数据库异常 |

### 6.4 查询购买/下载权限状态

```http
GET /api/transaction/getPurchaseStatus?fileId=10001
Authorization: Bearer <token>
```

权限：需要登录；查询当前用户自己的购买状态。

请求参数：

| 参数 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `fileId` | number | 是 | 大于 0 |

成功响应：

```json
{
  "code": 200,
  "data": {
    "fileId": 10001,
    "filePrice": 9.90,
    "owner": false,
    "purchased": false,
    "requiresPurchase": true,
    "canDownload": false,
    "transactionId": null,
    "purchasedAt": null
  },
  "message": "操作成功"
}
```

已购买时的响应示例：

```json
{
  "code": 200,
  "data": {
    "fileId": 10001,
    "filePrice": 19.90,
    "owner": false,
    "purchased": true,
    "requiresPurchase": false,
    "canDownload": true,
    "transactionId": "202612271030150001",
    "purchasedAt": "2026-12-27T10:30:15Z"
  },
  "message": "操作成功"
}
```

字段说明：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `fileId` | number | 文件 ID |
| `filePrice` | number | 当前 `tb_file_info.file_price`，不代表历史成交价；历史成交价在购买记录/交易记录中 |
| `owner` | boolean | 当前用户是否为文件所有者 |
| `purchased` | boolean | 当前用户是否存在成功购买记录 |
| `requiresPurchase` | boolean | `filePrice > 0 && !owner && !purchased`；是否还需要购买 |
| `canDownload` | boolean | 是否具备下载权限：所有者为 true；否则存在成功购买记录为 true；否则仅免费且当前可见时为 true，其余为 false |
| `transactionId` | string \| null | 成功交易的交易号；未购买时为 `null` |
| `purchasedAt` | string \| null | 成功购买时间；未购买时为 `null` |

说明：该接口返回的是购买/下载权限状态，不是在线播放权限；在线播放对当前可见用户免费，具体由文件模块的播放票据校验。`requiresPurchase` 表示下载该付费文件是否需要购买，不表示不能在线播放。

判定规则：

1. 文件记录不存在（含已删除）返回 `404`。
2. 文件状态不为 `1` 时返回 `409`（文件未完成或失败，暂不提供购买状态）。
3. 如果当前用户是文件所有者，直接返回 `owner = true`、`canDownload = true`、`requiresPurchase = false`。
4. 否则，如果存在成功购买记录：
   - `purchased = true`、`canDownload = true`、`requiresPurchase = false`；
   - 即使当前权限已经收紧、文件价格已经变化，也仍然返回可下载；这是已购买权限的持久性规则。
5. 否则（未购买的非所有者）：
   - 文件当前对用户不可见（仅好友但不是好友、仅自己可见等）返回 `403 无权查看该文件`；
   - 文件免费时：`purchased = false`、`requiresPurchase = false`、`canDownload = true`（免费文件无需购买）；
   - 文件付费时：`purchased = false`、`requiresPurchase = true`、`canDownload = false`。
6. `canDownload` 表示购买/权限层面的授权，不保证物理文件存在；实际申请下载票据时仍会检查文件状态和物理文件。

错误响应：

| HTTP 状态码 / `code` | `message` | 触发场景 |
| --- | --- | --- |
| `400` | `请求参数校验失败` / `请求参数错误` | `fileId` 缺失/非数字/小于等于 0 |
| `401` | `未认证或令牌无效，请先登录` | 未携带或携带无效 JWT |
| `403` | `无权查看该文件` | 当前用户非所有者、未购买，且文件当前不可见 |
| `404` | `文件不存在` | 文件记录不存在或已物理删除 |
| `409` | 文件状态冲突消息 | `file_status` 不是 `1` |
| `500` | `操作失败，请稍后重试` | 数据库查询异常 |

### 6.5 我的购买记录

```http
GET /api/transaction/getMyPurchases?pageNum=1&pageSize=20
Authorization: Bearer <token>
```

权限：需要登录；只返回当前用户作为买家的成功交易。

请求参数：

| 参数 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| `pageNum` | number | 否 | 默认 1，最小值 1 |
| `pageSize` | number | 否 | 默认 20，范围 1–50 |

成功响应：

```json
{
  "code": 200,
  "data": [
    {
      "transactionId": "202612271030150001",
      "fileId": 10001,
      "fileName": "2026年度报告.pdf",
      "filePrice": 9.90,
      "createTime": "2026-12-27T10:30:15Z"
    }
  ],
  "message": "操作成功"
}
```

说明：

- 只返回当前用户 `buyer_id` 对应的交易；列表按 `create_time DESC, id DESC` 排序。
- `filePrice` 是成交价快照，不是文件当前价格。
- `fileName` 取 `tb_file_info.file_name` 当前值；文件展示名被卖家修改后，历史购买列表中显示的是当前名称。
- 当前分页接口沿用 `List` 响应，不返回总条数；如需前端分页器，可后续扩展带 `total` 的响应结构。
- 购买记录中的文件如果因异常而不可用，仍可看到记录；实际下载时由 `downloadTicket` 再做文件状态/物理存在性校验。

错误响应：`400` 分页参数非法、`401` 未认证、`500` 数据库异常；无文件级 403/404（列表只包含自己的交易）。

### 6.6 我的销售记录

```http
GET /api/transaction/getMySales?pageNum=1&pageSize=20
Authorization: Bearer <token>
```

权限：需要登录；只返回当前用户作为卖家的成功交易。

请求参数同 `getMyPurchases`：`pageNum` 默认 1，`pageSize` 默认 20，最大 50。

成功响应：

```json
{
  "code": 200,
  "data": [
    {
      "transactionId": "202612271030150001",
      "fileId": 10001,
      "fileName": "2026年度报告.pdf",
      "filePrice": 9.90,
      "profitPercent": 80.00,
      "userProfit": 7.92,
      "createTime": "2026-12-27T10:30:15Z"
    }
  ],
  "message": "操作成功"
}
```

说明：

- 只返回当前用户 `seller_id` 对应的交易；按 `create_time DESC, id DESC` 排序。
- `filePrice` 为成交价快照，`profitPercent` 为本次卖家分成比例，`userProfit` 为卖家实际入账金额；平台分成 = `filePrice - userProfit`。
- 当前接口不返回买家昵称/买家 ID，避免向卖家暴露不必要的买家信息；需要时再评审增加。
- 列表不返回总条数；当前只展示交易列表，卖家余额可复用 `GET /api/user-info/getUserInfo` 的 `money` 字段查看。

错误响应：`400` 分页参数非法、`401` 未认证、`500` 数据库异常。

## 7. 购买事务与一致性

### 7.1 处理流程

```mermaid
sequenceDiagram
    autonumber
    actor Client as 客户端
    participant Controller as TransactionController
    participant Service as TransactionServiceImpl
    participant DB as MySQL

    Client->>Controller: POST /api/transaction/buyFile
    Controller->>Service: buyFile(currentUser, request)
    Service->>DB: 查询 file_basic + file_info
    alt 已存在 buyer_id + file_id 交易
        DB-->>Service: 已有交易
        Service-->>Controller: BuyFileResponse(alreadyPurchased=true)
    else 不存在交易
        Service->>Service: 校验文件状态、价格、可见性、expectedPrice
        Service->>DB: 开启事务，锁定文件记录
        Service->>DB: 确保/锁定买家、卖家 tb_user_info 钱包行
        Service->>DB: 条件扣减买家余额、增加卖家余额
        Service->>DB: 插入 tb_transaction_info
        DB-->>Service: 提交事务
        Service-->>Controller: BuyFileResponse(alreadyPurchased=false)
    end
    Controller-->>Client: Result.success / Result.error
```

### 7.2 数据库事务步骤

1. 开始事务。
2. 读取并锁定文件基础/信息记录（必要时 `SELECT ... FOR UPDATE`），获得一致的 `owner_id`、`file_price`、`file_status`。
3. 在事务内再次查询 `buyer_id + file_id` 的交易记录，避免两个并发请求都通过事务外的预检查；如果已存在，结束当前事务并返回已有交易。
4. 执行第 5.1 节的资格校验；校验失败则回滚，不产生任何余额变化或交易记录。
5. 确保卖家已有 `tb_user_info` 记录；若没有，按现有 `UserInfo.newUserInfo` 的默认规则创建后再入账。买家没有 `tb_user_info` 记录时，视为余额不足，不能完成购买。
6. 按 `user_id` 升序锁定/更新买家、卖家钱包，避免 A 买 B 的文件、B 买 A 的文件时产生死锁。
7. 使用条件更新扣减买家余额：

```sql
UPDATE tb_user_info
SET money = money - #{filePrice},
    update_time = CURRENT_TIMESTAMP(6)
WHERE user_id = #{buyerId}
  AND money >= #{filePrice}
```

   如果影响 0 行，表示余额不足或钱包行不存在，回滚并返回 400。

8. 增加卖家余额：

```sql
UPDATE tb_user_info
SET money = money + #{userProfit},
    update_time = CURRENT_TIMESTAMP(6)
WHERE user_id = #{sellerId}
```

9. 生成唯一 `transaction_id`，插入 `tb_transaction_info`（成交价、分成比例、卖家收益、买家/卖家 ID、文件 ID）。
10. 提交事务；任一数据库操作失败都回滚，买家和卖家余额、交易记录必须保持原子性。

### 7.3 并发场景

| 场景 | 处理方式 |
| --- | --- |
| 同一买家并发购买同一文件 | 文件行与事务内检查串行化；`uk_tb_transaction_info_buyer_file` 唯一索引兜底；只有一个事务扣款成功，另一个捕获唯一键冲突后回滚并返回已有交易（`alreadyPurchased = true`） |
| 同一买家并发购买不同文件、余额不足 | 条件扣减保证余额不会变成负数；只有一个购买成功，另一个回滚并返回 400 |
| 不同买家购买同一文件 | 允许；每个买家生成一条独立交易，卖家每次增加对应 `userProfit` |
| 买卖双方互相购买 | 钱包按 `user_id` 升序加锁/更新，避免互相等待；必要时对数据库死锁异常重试 |
| 购买期间卖家改价/修改权限 | 购买事务锁定文件记录后读取价格；卖家编辑需等待锁；`expectedPrice` 作为客户端层保护；以最终成交时的文件快照为准 |
| 购买期间卖家删除文件 | 文件删除与购买都会访问文件记录；购买插入的交易记录有 `file_id` 外键，文件删除必须保留交易引用；当前文件删除规则在存在交易时返回 409 |
| 交易记录插入失败 | 回滚钱包扣款/入账，不留下交易记录；返回 500 |
| 客户端重试购买请求 | 已存在交易时返回原交易，`alreadyPurchased = true`，不重复扣款 |
| 服务端发号器冲突 | `transaction_id` 唯一索引兜底，重新发号或回滚，不能覆盖已有交易 |

### 7.4 幂等性

- 购买接口以 `(buyer_id, file_id)` 作为天然幂等键；同一买家、同一文件最多只能成功扣款一次。
- 如果第一次请求已成功但客户端没有收到响应，重试时会得到 200 和原交易（`alreadyPurchased = true`）。
- 返回值中的 `transactionId` 和 `purchasedAt` 始终指向原交易；`balanceAfter` 是重试时的当前余额。
- 并发重试时，唯一索引冲突必须回滚当前事务后再查询已有交易，不能继续提交半完成的数据。

## 8. 与文件系统接口的衔接

### 8.1 共享访问规则

建议在 `service` 层提取一个共享的 `FileAccessPolicy`，把“浏览/播放”和“下载”拆成两个判断：

```text
canView(viewerId, fileBasic, fileInfo):
    if fileBasic.file_status != 1: false
    if viewerId == fileInfo.owner_id: true
    if existsTransaction(buyerId = viewerId, fileId = fileBasic.file_id): true
    return visible(viewerId, fileInfo)

canDownload(viewerId, fileBasic, fileInfo):
    if fileBasic.file_status != 1: false
    if viewerId == fileInfo.owner_id: true
    if existsTransaction(buyerId = viewerId, fileId = fileBasic.file_id): true
    if fileInfo.file_price == 0: return visible(viewerId, fileInfo)
    return false
```

- `visible` 复用文件系统设计第 7.6.3 节的公开/好友/自己规则。
- `existsTransaction` 查询 `tb_transaction_info` 的 `(buyer_id, file_id)` 唯一记录。
- 在线播放使用 `canView`：只要用户能看到文件，付费文件也可以免费播放，购买不是播放的必要条件；已购买用户即使之后权限收紧也保留访问权。
- 下载使用 `canDownload`：付费文件需要所有者或成功购买记录；免费文件按当前可见性判断。
- 未购买用户可以看到、播放公开/好友的付费文件，但下载时会收到“需先购买”的提示；只有购买后才能获得下载权限。
- 文件模块的 `playTicket`/播放流使用 `canView`，`downloadTicket`/下载流使用 `canDownload`；购买接口使用单独的“付费 + 可见 + 非所有者 + 余额充足”资格校验，不能直接复用 `canView` 来绕过付款。

### 8.2 文件模块需要修改的地方

| 文件系统设计中的位置 | 本次调整后的最终规则（已同步到 file-system-design.md） |
| --- | --- |
| 7.7.1 `playTicket` | 使用 `canView`：所有者、已购买用户或当前可见用户可申请；付费文件当前可见但未购买也可播放，不再因未购买返回 403 |
| 7.8.1 播放流权限校验 | 每次 Range 请求按 `canView` 重查：可见用户或已购买用户可播放；不校验购买作为前置条件 |
| 7.9.1 `downloadTicket` | 使用 `canDownload`：所有者或成功购买者可申请；免费文件按可见性；付费文件可见但未购买返回 403，提示需先购买 |
| 7.9.3 下载流权限校验 | 每次 Range 请求按 `canDownload` 重查；已购买用户下载权限持久，未购买的付费文件返回 403 |
| 文件搜索 | 仍按 `permission` 判断可见性；购买状态通过本模块 `getPurchaseStatus` 或“我的购买”查询 |
| 文件删除 | 存在 `tb_transaction_info.file_id` 引用时返回 409；已有购买记录的文件不能物理删除 |
| `file_view`/`file_download` 统计 | 本设计不修改计数；如需统计，后续在购买/票据签发环节统一处理 |

> 以上规则已经同步到 [file-system-design.md](file-system-design.md) 第 7.7、7.8、7.9 节。

### 8.3 文件模块修改示例

- `playTicket`/播放流改为使用 `canView`：
  - 所有者、已购买用户或当前可见用户 → 允许签发/播放；
  - 付费文件当前可见但未购买 → **允许播放**，不再返回“需先购买”；
  - 文件当前不可见且没有购买记录 → 返回 `403 无权播放该文件`。
- `downloadTicket`/下载流改为使用 `canDownload`：
  - 所有者或成功购买者 → 允许签发/下载；
  - 免费文件、当前可见 → 允许；
  - 付费文件、当前可见、未购买 → 返回 `403 需先购买该文件后才能下载`；
  - 未购买且当前不可见 → 返回 `403 无权下载该文件`。
- 播放/下载流每次 Range 请求都按对应规则重新校验；购买完成后用户无需重新上传/修改文件。
- 前端流程建议：付费文件可见时先展示“播放”（免费）；“下载”按钮根据 `getPurchaseStatus` 的 `canDownload`/`requiresPurchase` 显示，未购买时先调用 `buyFile`，购买成功后再申请 `downloadTicket`。

## 9. 安全设计

### 9.1 身份与防越权

- 四个接口全部要求登录；买家只能由 JWT 确定，卖家只能由文件 `owner_id` 确定，不接受客户端传入的买家/卖家 ID。
- 购买前按当前用户重新检查文件和可见性，不能通过构造 `fileId` 购买不可见或自己的文件。
- `getMyPurchases` 只返回 `buyer_id = 当前用户` 的记录；`getMySales` 只返回 `seller_id = 当前用户` 的记录。
- 交易记录不可通过本模块修改或删除；不允许买家修改已成交价格或卖家收益。

### 9.2 金额与并发安全

- 成交价以数据库 `tb_file_info.file_price` 为准；客户端只能传 `expectedPrice` 做一致性校验，不能直接指定扣款金额。
- 卖家分成比例和收益由服务端按配置计算；买家请求中的其他金额字段一律不接受。
- 钱包扣减使用带 `money >= price` 条件的原子更新；余额不允许为负。
- 钱包更新与交易记录插入在同一数据库事务中；任何失败都回滚。
- 通过唯一索引和条件更新防止重复购买/超卖/重复入账。
- 金额计算使用 `BigDecimal`，四舍五入规则明确；不信任前端的精度。

### 9.3 购买记录和隐私

- 买家看不到卖家的收益/分成；卖家看不到买家的密码、JWT 等敏感信息；当前销售列表也不返回买家身份。
- 交易号是业务流水号，不是访问凭证；拿到交易号不能访问文件，仍需要 JWT 和购买/权限校验。
- 购买状态接口对不可见且未购买的文件返回 403，避免泄露无权访问文件的存在。
- 日志记录 `transactionId`、买卖双方数字 ID、`fileId`、金额和结果；不记录 JWT、支付凭证、密码或完整请求头。

### 9.4 余额与充值风险

- 本设计不提供充值接口；当前余额来自已有 `tb_user_info.money`。谁可以修改余额、充值渠道如何接入，需要由后续资金模块单独设计。
- 不允许用户直接调用接口修改 `money`；现有 `UserInfoService` 也没有修改余额的公开接口。
- 如果有管理员补单/调账需求，必须另行设计权限、审计和幂等机制，不能复用购买接口绕过扣款。
- 当前 `money` 字段没有交易流水表；本设计的 `tb_transaction_info` 只记录文件交易，不记录充值/提现流水。后续充值/提现需要单独流水表。

## 10. 配置与实现改造

### 10.1 配置

```yaml
app:
  transaction:
    # 卖家分成比例（%），0.00-100.00；交易时快照到 profit_percent
    # 80.00 仅为示例，实际比例需产品确认
    profit-percent: ${APP_TRANSACTION_PROFIT_PERCENT:80.00}
```

- 启动时校验 `0.00 <= profitPercent <= 100.00`，否则启动失败。
- 每次交易读当前配置并保存快照；修改配置只影响之后的交易。
- 卖家收益四舍五入保留 2 位小数；平台分成 = `filePrice - userProfit`。

### 10.2 数据库变更

- 在 `docs/database-init.sql` 的 `tb_transaction_info` 中增加 `buyer_id`、`seller_id`、`uk_tb_transaction_info_buyer_file`、买卖双方时间索引和外键。
- 同步 `starter/src/main/resources/schema.sql` 和 `schema-test.sql`；当前运行时 `schema.sql` 已包含文件、帖子相关表，但尚未包含交易表，接入交易模块时需要一并补齐。
- 更新 `docs/er-diagram.md`，把交易表的买家、卖家关系和唯一约束补充进去。
- 如果已有历史交易数据，先确定 `buyer_id`/`seller_id` 的补齐方案，再执行 `NOT NULL` 约束。
- 现有 `tb_transaction_info` 没有交易状态字段；本设计只插入成功交易，不新增状态。未来退款/第三方支付需要另行扩展。

### 10.3 代码模块

| 模块 | 新增/修改内容 | 职责 |
| --- | --- | --- |
| `entity` | `TransactionInfo`（对应 `tb_transaction_info`） | 交易实体 |
| `mapper` | `TransactionInfoMapper` | 交易表 CRUD、按买家/卖家/文件查询 |
| `repository` | `TransactionInfoRepository` 及实现、`UserInfoRepository` 增加钱包查询/扣款/入账方法 | 交易与钱包数据访问 |
| `sdk` | `BuyFileRequest`、`BuyFileResponse`、`PurchaseStatusResponse`、`PurchaseRecordResponse`、`SaleRecordResponse`、`TransactionService` 接口、相关异常 | 对外接口与契约 |
| `service` | `TransactionServiceImpl`；共享的 `FileAccessPolicy`/`TransactionInfoRepository` 购买校验 | 购买事务、计算分成、访问权限查询、购买记录查询 |
| `web` | `TransactionController` | 四个交易接口 |
| `starter` | 交易配置、异常映射、必要的建表脚本 | 基础设施与全局处理 |
| 文件模块 | 修改 `playTicket`/`downloadTicket` 和播放/下载流校验，接入 `FileAccessPolicy` 的 `canView`/`canDownload` | 播放免费、下载按购买记录校验 |

建议的新增/调整异常：

| 异常 | HTTP / code | 说明 |
| --- | --- | --- |
| `InsufficientBalanceException` | `400 / 400` | 余额不足、无法购买 |
| `TransactionConflictException` | `409 / 409` | 购买自己的文件、价格变化、其他并发冲突 |
| 现有 `ForbiddenException` | `403 / 403` | 文件不可见、无权购买/查看 |
| 现有 `FileNotFoundException` | `404 / 404` | 文件不存在 |
| 现有 `FileStateConflictException` | `409 / 409` | 文件状态不是 `1` |

- 所有交易接口都要求 JWT；`SecurityConfig` 现有的 `anyRequest().authenticated()` 会自动保护 `/api/transaction/**`，无需放行。
- 交易号生成建议复用项目中的分布式 ID/雪花算法；如果使用 `Long` 类型，JSON 必须按字符串输出，避免前端精度丢失。
- 购买成功响应不返回卖家收益；卖家收益只在销售记录中返回。
- 不需要新增 `ResultCode`；继续使用现有 `400/401/403/404/409/500`。是否改用 `402 Payment Required` 区分“需购买”见第 13 节。

## 11. 测试方案

### 11.1 单元测试

| 模块 | 用例 |
| --- | --- |
| 购买-成功 | 付费、可见、余额足够；买家扣 `file_price`、卖家加 `user_profit`；交易记录包含买家/卖家/成交价/分成比例/收益；返回正确的 `balanceAfter` |
| 购买-资格 | 免费文件 400；自己是卖家 409；文件上传中/失败 409；仅自己可见/非好友 403；`expectedPrice` 不一致 409 |
| 购买-余额 | 余额不足 400，无任何扣款/交易；买家没有钱包记录视为余额不足；卖家没有钱包记录时按默认资料创建后入账 |
| 购买-幂等 | 重复购买同文件返回原交易、`alreadyPurchased = true`，只扣款一次；并发重复购买只有一个扣款/交易；唯一键冲突回滚并返回已有交易 |
| 购买-收益 | 不同 `profit-percent` 下的舍入（含 0.01 边界）；`profit-percent` 范围校验；平台差额计算 |
| 购买-锁 | 文件锁、钱包按 user_id 顺序加锁；并发购买不同文件不会超扣；必要的死锁重试 |
| 查询-状态 | 所有者、免费可见、免费不可见、付费已购买、付费未购买、权限/价格变化后的状态；`transactionId`/`purchasedAt` 空值规则 |
| 查询-列表 | 只返回当前买家的购买记录/当前卖家的销售记录；排序、分页、成交价快照、卖家收益字段正确；不返回他人记录 |
| 播放-免费 | 付费文件当前可见但未购买时，可以申请 `playTicket` 并播放；文件不可见且未购买时 403；已购买用户即使权限收紧也可播放；购买不是播放的必要条件 |
| 下载衔接 | 付费未购买不能申请下载票据；购买后可以申请；购买后权限收紧仍可下载；免费文件不要求交易；每次 Range 请求重查购买状态 |
| 删除衔接 | 存在交易的文件删除返回 409；无交易文件可删除；购买与删除并发时结果一致 |

### 11.2 接口集成测试

- 覆盖四个交易接口的认证、JSON 结构、统一 `Result`、HTTP 状态码与 `code` 一致。
- 端到端：买家余额充足 → `buyFile` → `getPurchaseStatus` 返回 `purchased=true`、`canDownload=true` → `downloadTicket` 成功；未购买时先调用 `downloadTicket` 应返回 403，但付费文件当前可见时 `playTicket`/播放应成功。
- 重复请求：两次 `buyFile` 只有一次扣款；第二次 `alreadyPurchased=true`；交易表只有一条。
- 失败回滚：余额不足、价格变化、文件状态冲突、交易插入失败后，买家/卖家余额和交易记录均保持原状。
- 权限变化：购买成功后把文件改成仅自己/仅好友，买家仍能播放/下载（按已购访问权持久规则）；未购买者不可见/不可购买；对未购买的公开付费文件，播放成功但下载 403 直至购买。
- 文件删除：有交易的文件无法删除；无交易的文件可以删除。
- 并发：同一买家同一文件并发购买只产生一条交易；同一买家不同文件并发购买不能透支；卖家收益合计等于成功交易收益之和。
- 分页和隐私：买家只能查自己的购买记录，卖家只能查自己的销售记录；不泄露对方敏感信息。

### 11.3 手工验收

1. 给买家 `tb_user_info.money` 设置足够余额，上传一个 `file_price > 0` 的公开文件；未购买时 `getPurchaseStatus` 返回 `requiresPurchase=true`、`canDownload=false`，`downloadTicket` 返回 403；如果文件是视频，未购买也应能通过 `playTicket` 免费在线播放。
2. 调用 `buyFile`，确认返回交易号、`balanceAfter` 正确；`tb_user_info.money` 买家扣款、卖家增加收益；交易表新增一条记录。
3. 再调用一次 `buyFile`，确认 `alreadyPurchased=true`、无二次扣款、交易表不新增记录。
4. 调用 `getPurchaseStatus`，确认 `purchased=true`、`canDownload=true`；申请下载票据并成功下载；付费视频在购买前就可以免费播放，购买后再确认播放和下载都正常。
5. 把文件改为仅好友/仅自己后，已购买用户仍能播放/下载，未购买者不能看到/购买/播放/下载；把文件价格修改为更高价格，已购买用户不补差价，未购买的可见用户仍然可以免费在线播放、但不能下载。
6. 尝试购买自己的文件、免费文件、仅自己可见的他人文件、上传中/失败文件、余额不足的账号，确认错误码和提示，且余额和交易表不变。
7. 查看 `getMyPurchases` 和 `getMySales`，确认记录、金额、排序和分页正确；确认不会看到他人的记录。
8. 删除存在交易的文件，确认返回 409；无交易文件可正常删除。

## 12. 验收标准

| 需求 | 验收结果 |
| --- | --- |
| 付费文件必须购买后下载 | 未购买的非所有者申请下载票据返回 `403`，`getPurchaseStatus` 返回 `requiresPurchase=true`、`canDownload=false`；购买后申请成功，`canDownload=true` |
| 浏览/在线播放免费 | 付费文件当前可见时，未购买用户可申请 `playTicket` 并在线播放；不可见且未购买 403；已购买用户权限收紧后仍可播放；播放接口不以购买为前置条件 |
| 免费文件无需购买 | `file_price = 0` 的可见文件直接按文件权限申请播放/下载；调用购买接口返回 400 |
| 购买扣款正确 | 买家余额减少 `file_price`，卖家余额增加 `user_profit`，平台差额 = `file_price - user_profit`；失败请求不产生任何余额变化 |
| 交易记录完整 | 每条成功交易包含交易号、买家、卖家、文件、成交价、分成比例、卖家收益、时间；买卖双方可以分别查询自己的记录 |
| 重复请求不重复扣款 | 同一买家同一文件最多一条交易；重复购买返回原交易且 `alreadyPurchased=true`；并发重复请求也不重复扣款 |
| 权限和状态正确 | 只能购买可见、完成、付费且不是自己的文件；余额不足、价格变化、文件状态异常都拒绝；余额、交易记录和文件状态保持一致 |
| 购买后可访问 | 文件所有者或已购买用户可以申请下载票据；购买后的下载权限不受后续文件权限/价格变化影响；已购买用户也保留播放访问；文件被删除时后续请求失败 |
| 安全 | 客户端不能指定买家/卖家、成交金额、卖家收益；交易查询只能看到自己的记录；交易记录不可修改删除 |
| 与文件系统一致 | 文件播放按可见性/已购访问权判断，不要求购买；文件下载按付费购买规则判断；存在交易的文件不能被删除；文件搜索可见性仍按文件权限规则 |

## 13. 待确认问题

| # | 问题 | 当前设计 | 建议 |
| --- | --- | --- | --- |
| 1 | 卖家分成比例/平台抽成如何确定 | 通过 `app.transaction.profit-percent` 配置，示例 `80.00`；交易时快照；平台差额不单独入账 | 由产品确认比例、是否需要平台资金账户/平台收益报表；当前未设计平台账户 |
| 2 | 充值/第三方支付如何接入 | 只设计余额即时购买；余额来源依赖现有 `money` 字段 | 若需要支付宝/微信/银行卡，应增加充值/支付订单、支付渠道适配、回调验签和对账；当前接口不能安全地直接充值 |
| 3 | 是否需要“待支付订单” | 当前购买即扣款，无待支付状态；交易表只记录成功交易 | 外部支付必须引入订单/支付状态机和幂等回调；余额支付可以继续保留直接购买 |
| 4 | 是否支持退款/撤销购买 | 不支持；交易记录不可变，买家权限不撤销 | 退款需要新增交易状态或退款表，定义权限回收、卖家收益扣回、重复购买唯一约束处理 |
| 5 | 购买后权限/价格变化的持久性 | 已购买用户保留播放/下载访问；未购买但当前可见的用户也可以免费播放；价格变化不影响历史成交 | 如希望卖家收紧权限后也能撤销已购买用户的访问，需要增加撤销/退款机制；当前不提供 |
| 6 | 已售文件能否删除/下架 | 当前文件删除有交易引用时返回 409 | 若需要下架，应设计“下架但保留购买者访问”的状态，而不是删除 `tb_file_basic`/`tb_transaction_info` |
| 7 | 交易详情与分页总数 | 只有购买/销售列表，没有单独交易详情接口；列表无总条数 | 如前端需要详情页/分页器，增加 `getTransactionDetail` 和带 `total` 的响应 |
| 8 | 销售列表是否展示买家身份 | 当前不返回买家 ID/昵称 | 如卖家需要联系买家，需要产品/隐私确认后再增加 |
| 9 | 文件搜索是否直接返回 `purchased`/`canDownload` | 当前不返回，需额外调用 `getPurchaseStatus` | 可在文件搜索中联表返回购买标记，减少 N+1 请求；需要修改文件模块响应 |
| 10 | “需购买”是否使用独立状态码 | 下载付费文件时才需要购买，播放免费；下载需要购买时沿用 403，并在消息中说明需购买 | 可考虑增加 `402 Payment Required` 的 `ResultCode`，同步调整文件模块和前端，当前未采用 |
| 11 | 卖家账号被逻辑删除后的文件/交易 | 当前购买校验不额外检查卖家账号状态 | 应明确是否禁止购买已注销用户的文件、已有买家权限如何处理；建议在用户注销流程中统一处理 |
| 12 | 购买/下载/播放计数 | 当前不更新 `file_view`/`file_download` | 可在购买成功、票据签发成功时做幂等计数；是否需要区分免费/付费、所有者/买家需产品确认 |

## 14. 参考文档

- [文件系统设计文档](file-system-design.md)
- [数据库初始化脚本](../docs/database-init.sql)
- [数据库 ER 图](../docs/er-diagram.md)
- [现有接口文档](../docs/api.md)
- [项目 README](../README.md)
